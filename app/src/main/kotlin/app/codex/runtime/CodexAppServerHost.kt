package app.codex.runtime

import android.content.Context
import android.util.Log
import app.codex.BuildConfig
import app.codex.core.i18n.tr
import app.codex.core.runtime.CodexConfigBootstrapper
import app.codex.core.runtime.CrashStore
import app.codex.core.runtime.GuestCommandLine
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.GuestTreeReaper
import app.codex.core.runtime.PersistentProcessSpawner
import app.codex.core.runtime.ProrootLaunchHandle
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxEnvironment
import app.codex.core.terminal.CodexEngineController
import app.codex.core.terminal.CodexEngineService
import app.codex.protocol.ClientInfo
import app.codex.protocol.CodexClient
import app.codex.protocol.CodexMethods
import app.codex.protocol.CodexRpcClient
import app.codex.protocol.CodexSessionState
import app.codex.protocol.CodexStateReducer
import app.codex.protocol.CodexTransport
import app.codex.protocol.InitializeCapabilities
import app.codex.protocol.StdioCodexTransport
import app.codex.protocol.ThreadResumeParams
import app.codex.protocol.WebSocketCodexTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Process-wide host owning the live local `codex app-server` daemon across both
 * Ubuntu 24.04 (4-engine container via [PersistentProcessSpawner]) and Native Termux.
 *
 * Transport policy:
 *  1. Primary: `ws://127.0.0.1:<ephemeral>` with `--ws-auth capability-token --ws-token-file <0600>`
 *     so the server survives Compose UI rebinds and supports clean `thread/resume` replay.
 *  2. Automatic fallback: `stdio://` if loopback WebSocket bind fails on a restricted ROM.
 */
class CodexAppServerHost {

    enum class TransportMode { WebSocket, Stdio, RemoteWebSocket }

    sealed interface HostStatus {
        data object Stopped : HostStatus
        data class Starting(val detail: String) : HostStatus
        data class Connected(
            val userAgent: String,
            val codexHome: String,
            val transportMode: TransportMode,
            val wsUrl: String? = null,
            val isRemote: Boolean = false,
        ) : HostStatus

        data class Failed(
            val message: String,
            val stderrTail: String = "",
        ) : HostStatus
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()

    private val _status = MutableStateFlow<HostStatus>(HostStatus.Stopped)
    val status: StateFlow<HostStatus> = _status.asStateFlow()

    private val _session = MutableStateFlow(CodexSessionState())
    val session: StateFlow<CodexSessionState> = _session.asStateFlow()

    @Volatile
    var client: CodexClient? = null
        private set

    private var serverProcess: Process? = null
    private var serverPid: Int = -1
    private var prorootHandle: ProrootLaunchHandle? = null
    private var tokenFile: File? = null
    private var stderrJob: Job? = null
    private var eventPumpJob: Job? = null
    private var requestPumpJob: Job? = null
    private var activeWsUrl: String? = null
    private var activeBearerToken: String? = null
    private var isRemoteConnection: Boolean = false
    private val stderrTail = CopyOnWriteArrayList<String>()

    private var lastContext: Context? = null
    private var lastPaths: RuntimePaths? = null
    private var lastSystem: GuestSystem = GuestSystem.Ubuntu
    private var lastEngine: GuestEngine = GuestEngine.Tawcroot

    suspend fun start(
        context: Context,
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
    ): Result<CodexClient> = lifecycleMutex.withLock {
        stopLocked()
        lastContext = context.applicationContext
        lastPaths = paths
        lastSystem = system
        lastEngine = engine

        val layout = paths.layoutFor(system)
        if (!layout.isCodexInstalled()) {
            val err = tr(
                "未找到 Codex 二进制文件（${layout.guestCodexBinary}）",
                "Codex binary not found (${layout.guestCodexBinary})",
            )
            _status.value = HostStatus.Failed(err)
            return Result.failure(IllegalStateException(err))
        }

        withContext(Dispatchers.IO) {
            CodexConfigBootstrapper.ensureReady(layout.hostCodexHome)
            File(layout.hostProjectsRoot, "default").mkdirs()
        }

        _status.value = HostStatus.Starting(tr("正在启动 Codex App Server…", "Starting Codex App Server…"))

        val wsAttempt = runCatching { startWebSocketDaemonLocked(paths, system, engine) }
        if (wsAttempt.isSuccess) {
            return Result.success(wsAttempt.getOrThrow())
        }
        Log.w(TAG, "WebSocket app-server start failed; falling back to stdio://", wsAttempt.exceptionOrNull())
        stopLocked()

        val stdioAttempt = runCatching { startStdioLocked(paths, system, engine) }
        if (stdioAttempt.isSuccess) {
            return Result.success(stdioAttempt.getOrThrow())
        }

        val failure = stdioAttempt.exceptionOrNull() ?: wsAttempt.exceptionOrNull()
            ?: IllegalStateException("Failed to start codex app-server")
        val tail = stderrTail.takeLast(30).joinToString("\n")
        CrashStore.recordEngineExit(
            paths = paths,
            engineName = if (system == GuestSystem.Ubuntu) engine.name else "Termux",
            exitCode = runCatching { serverProcess?.exitValue() }.getOrNull(),
            state = "app-server-start-failed",
            stderrTail = tail,
        )
        _status.value = HostStatus.Failed(
            message = failure.message ?: failure::class.java.simpleName,
            stderrTail = tail,
        )
        return Result.failure(failure)
    }

    /**
     * Connect directly to a remote or paired desktop `codex app-server` daemon (Mode B / C)
     * over WebSocket (`ws://` or `wss://`) with optional bearer capability token.
     */
    suspend fun connectRemote(
        context: Context,
        wsUrl: String,
        bearerToken: String? = null,
    ): Result<CodexClient> = lifecycleMutex.withLock {
        stopLocked()
        lastContext = context.applicationContext
        val cleanUrl = wsUrl.trim()
        if (!cleanUrl.startsWith("ws://") && !cleanUrl.startsWith("wss://")) {
            val err = tr("远程地址必须以 ws:// 或 wss:// 开头", "Remote URL must start with ws:// or wss://")
            _status.value = HostStatus.Failed(err)
            return Result.failure(IllegalArgumentException(err))
        }
        _status.value = HostStatus.Starting(tr("正在连接远程 Codex 守护进程…", "Connecting to remote Codex daemon…"))
        val attempt = runCatching {
            activeWsUrl = cleanUrl
            activeBearerToken = bearerToken?.takeIf { it.isNotBlank() }
            isRemoteConnection = true
            val transport = WebSocketCodexTransport(
                wsUrl = cleanUrl,
                bearerToken = activeBearerToken,
            )
            attachRpcClientLocked(
                transport = transport,
                mode = TransportMode.RemoteWebSocket,
                wsUrl = cleanUrl,
            )
        }
        attempt.onFailure { err ->
            isRemoteConnection = false
            _status.value = HostStatus.Failed(err.message ?: err::class.java.simpleName)
        }
        return attempt
    }

    /**
     * Reconnect WebSocket after Android Doze / backgrounding or 1006 backpressure drop,
     * re-spawning the local daemon if reaped, and performing authoritative reconciliation
     * (`thread/read` + `thread/resume` + `thread/queue/list` + `thread/goal/get`).
     */
    suspend fun ensureConnected(activeThreadId: String? = _session.value.activeThreadId): Result<CodexClient> {
        val current = client
        val processAlive = isRemoteConnection || serverProcess?.isAlive == true
        if (current != null &&
            current.rpc.connectionState.value == CodexTransport.ConnectionState.Connected &&
            processAlive
        ) {
            return Result.success(current)
        }

        // Fast-path: remote daemon or still-running local loopback daemon — reconnect WS cleanly.
        val wsUrl = activeWsUrl
        val token = activeBearerToken
        if (processAlive && wsUrl != null) {
            val reconnected = lifecycleMutex.withLock {
                runCatching {
                    attachRpcClientLocked(
                        transport = WebSocketCodexTransport(wsUrl = wsUrl, bearerToken = token),
                        mode = if (isRemoteConnection) TransportMode.RemoteWebSocket else TransportMode.WebSocket,
                        wsUrl = wsUrl,
                    )
                }
            }
            if (reconnected.isSuccess) {
                val c = reconnected.getOrThrow()
                if (!activeThreadId.isNullOrBlank()) {
                    reconcileActiveThread(c, activeThreadId)
                }
                return Result.success(c)
            }
        }

        if (isRemoteConnection) {
            return Result.failure(IllegalStateException(tr("远程 Codex 连接已断开", "Remote Codex daemon disconnected")))
        }

        val ctx = lastContext ?: return Result.failure(IllegalStateException("CodexAppServerHost not configured"))
        val paths = lastPaths ?: return Result.failure(IllegalStateException("CodexAppServerHost missing RuntimePaths"))
        return start(ctx, paths, lastSystem, lastEngine).onSuccess { c ->
            if (!activeThreadId.isNullOrBlank()) {
                reconcileActiveThread(c, activeThreadId)
            }
        }
    }

    private suspend fun reconcileActiveThread(c: CodexClient, threadId: String) {
        runCatching {
            val resumed = c.threads.resume(ThreadResumeParams(threadId = threadId))
            val authoritative = runCatching { c.threads.read(threadId, includeTurns = true).thread }
                .getOrDefault(resumed.thread)
            val queued = runCatching { c.workflow.queueList(threadId).data }.getOrDefault(emptyList())
            val goal = runCatching { c.workflow.goalGet(threadId) }.getOrNull()
            _session.value = CodexStateReducer.onThreadHydrated(
                state = _session.value,
                thread = authoritative,
                model = resumed.model,
                modelProvider = resumed.modelProvider,
                cwd = resumed.cwd,
            ).copy(queuedTurns = queued, goal = goal)
        }
    }

    suspend fun stop() = lifecycleMutex.withLock {
        stopLocked()
        _status.value = HostStatus.Stopped
    }

    fun updateSession(transform: (CodexSessionState) -> CodexSessionState) {
        _session.value = transform(_session.value)
        syncEngineNotification(_session.value)
    }

    private suspend fun startWebSocketDaemonLocked(
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
    ): CodexClient {
        val layout = paths.layoutFor(system)
        val port = allocateEphemeralLoopbackPort()
        val token = generateCapabilityToken()
        val hostTokenFile = File(layout.hostCodexHome, ".app-server-ws-token").apply {
            parentFile?.mkdirs()
            writeText(token)
            setReadable(false, false)
            setWritable(false, false)
            setReadable(true, true)
            setWritable(true, true)
        }
        tokenFile = hostTokenFile
        val guestTokenPath = "${layout.guestCodexHome}/.app-server-ws-token"
        val listenUrl = "ws://127.0.0.1:$port"

        val guestArgv = listOf(
            layout.guestCodexBinary,
            "app-server",
            "--listen",
            listenUrl,
            "--ws-auth",
            "capability-token",
            "--ws-token-file",
            guestTokenPath,
        )
        spawnGuestProcessLocked(paths, system, engine, guestArgv)

        if (!awaitLoopbackPortReady(port, timeoutMs = 15_000L)) {
            error("Timed out waiting for codex app-server WebSocket on 127.0.0.1:$port")
        }

        activeWsUrl = listenUrl
        activeBearerToken = token
        val transport = WebSocketCodexTransport(wsUrl = listenUrl, bearerToken = token)
        return attachRpcClientLocked(transport, TransportMode.WebSocket, wsUrl = listenUrl)
    }

    private suspend fun startStdioLocked(
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
    ): CodexClient {
        val layout = paths.layoutFor(system)
        val guestArgv = listOf(
            layout.guestCodexBinary,
            "app-server",
            "--listen",
            "stdio://",
        )
        val proc = spawnGuestProcessLocked(paths, system, engine, guestArgv)
        val transport = StdioCodexTransport(
            input = proc.inputStream,
            output = proc.outputStream,
            scope = scope,
        )
        return attachRpcClientLocked(transport, TransportMode.Stdio, wsUrl = null)
    }

    private fun spawnGuestProcessLocked(
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
        guestArgv: List<String>,
    ): Process {
        val layout = paths.layoutFor(system)
        val extraEnv = mapOf(
            "CODEX_HOME" to layout.guestCodexHome,
            "HOME" to layout.guestHome,
            "TERM" to "xterm-256color",
        )
        val builder = when (system) {
            GuestSystem.Termux -> {
                val workDir = layout.hostProjectsRoot.apply { mkdirs() }
                TermuxEnvironment.configureProcessBuilder(
                    ProcessBuilder(guestArgv),
                    paths = paths.termux,
                    cwd = workDir,
                    extraEnv = extraEnv,
                )
            }

            GuestSystem.Ubuntu -> {
                val argv = GuestCommandLine.buildDirect(
                    paths = paths,
                    engine = engine,
                    guestArgv = guestArgv,
                    cwd = layout.guestProjectsRoot,
                    storage = null,
                    extraEnv = extraEnv,
                )
                val env = GuestCommandLine.environment(paths, engine, extraEnv)
                ProcessBuilder(argv).apply {
                    directory(GuestCommandLine.hostCwd(paths, engine).apply { mkdirs() })
                    environment().putAll(env)
                }
            }
        }
        builder.redirectErrorStream(false)

        if (system == GuestSystem.Ubuntu && engine == GuestEngine.Proroot) {
            prorootHandle = runCatching { ProrootLaunchHandle.arm(paths.prorootTmp) }.getOrNull()
        }

        // CRITICAL: Always spawn via immortal PersistentProcessSpawner so tawcroot PR_SET_PDEATHSIG
        // never receives SIGKILL (exit code 137) after Dispatchers.IO thread expiration.
        val proc = PersistentProcessSpawner.start(builder)
        serverProcess = proc
        serverPid = extractPid(proc)
        stderrTail.clear()
        stderrJob = scope.launch {
            runCatching {
                BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (stderrTail.size >= 80) stderrTail.removeAt(0)
                        stderrTail.add(line)
                    }
                }
            }
        }
        return proc
    }

    private suspend fun attachRpcClientLocked(
        transport: CodexTransport,
        mode: TransportMode,
        wsUrl: String?,
    ): CodexClient {
        val rpc = CodexRpcClient(transport)
        rpc.start()
        val codexClient = CodexClient(rpc)
        val init = codexClient.initialize(
            clientInfo = ClientInfo(
                name = "codex-android",
                title = "Codex for Android",
                version = BuildConfig.VERSION_NAME,
            ),
            capabilities = InitializeCapabilities(
                requiredHumanApproval = true,
                experimentalApi = true,
            ),
        )
        client = codexClient
        _session.value = CodexStateReducer.onInitialized(_session.value, init)
        _status.value = HostStatus.Connected(
            userAgent = init.userAgent,
            codexHome = init.codexHome,
            transportMode = mode,
            wsUrl = wsUrl,
            isRemote = mode == TransportMode.RemoteWebSocket,
        )
        CodexEngineController.updateStatus {
            it.copy(
                engineAttached = true,
                detail = "${init.userAgent} (${mode.name})",
            )
        }

        eventPumpJob?.cancel()
        eventPumpJob = scope.launch {
            rpc.notifications.collect { notif ->
                val next = CodexStateReducer.onNotification(_session.value, notif)
                _session.value = next
                syncEngineNotification(next)
                when (notif.method) {
                    CodexMethods.NOTIFY_THREAD_QUEUE_CHANGED -> {
                        val tid = next.activeThreadId
                        if (!tid.isNullOrBlank()) {
                            scope.launch {
                                runCatching { codexClient.workflow.queueList(tid).data }.onSuccess { q ->
                                    _session.value = _session.value.copy(queuedTurns = q)
                                }
                            }
                        }
                    }

                    CodexMethods.NOTIFY_TURN_COMPLETED -> {
                        val tid = next.activeThreadId
                        val turnId = next.activeTurnId
                        if (!tid.isNullOrBlank() && !turnId.isNullOrBlank()) {
                            scope.launch {
                                runCatching { codexClient.workflow.requestPrediction(tid, turnId) }
                            }
                        }
                    }
                }
            }
        }

        requestPumpJob?.cancel()
        requestPumpJob = scope.launch {
            rpc.serverRequests.collect { req ->
                val next = CodexStateReducer.onServerRequest(_session.value, req)
                _session.value = next
                syncEngineNotification(next)
            }
        }

        return codexClient
    }

    private fun syncEngineNotification(state: CodexSessionState) {
        val phase = when {
            state.pendingRequests.isNotEmpty() -> CodexEngineController.Phase.WaitingApproval
            state.turnInFlight -> CodexEngineController.Phase.RunningTurn
            else -> CodexEngineController.Phase.Idle
        }
        val activeTurnLabel = when (phase) {
            CodexEngineController.Phase.WaitingApproval ->
                tr("等待审批（${state.pendingRequests.size} 项）", "Needs input (${state.pendingRequests.size})")
            CodexEngineController.Phase.RunningTurn ->
                state.activeThreadName?.takeIf { it.isNotBlank() }
                    ?: tr("Codex 正在执行任务…", "Codex turn running…")
            CodexEngineController.Phase.Idle ->
                if (state.isPersistentResting) tr("Persistent 休眠中 (0 tok)", "Persistent resting (0 tok)")
                else state.activeThreadName.orEmpty()
            else -> ""
        }
        CodexEngineController.updateStatus {
            it.copy(
                phase = phase,
                engineAttached = true,
                detail = activeTurnLabel.ifBlank { it.detail },
                indeterminate = phase == CodexEngineController.Phase.RunningTurn,
            )
        }
        if (phase == CodexEngineController.Phase.RunningTurn || phase == CodexEngineController.Phase.WaitingApproval) {
            lastContext?.let { ctx ->
                runCatching { CodexEngineController.startForeground(ctx) }
            }
        }
    }

    private fun stopLocked() {
        eventPumpJob?.cancel()
        eventPumpJob = null
        requestPumpJob?.cancel()
        requestPumpJob = null
        stderrJob?.cancel()
        stderrJob = null

        runCatching { client?.rpc?.close() }
        client = null
        activeWsUrl = null
        activeBearerToken = null
        isRemoteConnection = false

        val pid = serverPid
        serverPid = -1
        runCatching { serverProcess?.destroy() }
        if (pid > 0) {
            runCatching { GuestTreeReaper.reap(pid) }
        }
        serverProcess = null

        prorootHandle?.let { runCatching { it.deleteConfig() } }
        prorootHandle = null

        tokenFile?.let { runCatching { it.delete() } }
        tokenFile = null

        CodexEngineController.updateStatus {
            it.copy(engineAttached = false, phase = CodexEngineController.Phase.Idle)
        }
    }

    private fun allocateEphemeralLoopbackPort(): Int =
        ServerSocket(0, 1, InetSocketAddress("127.0.0.1", 0).address).use { it.localPort }

    private fun generateCapabilityToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private suspend fun awaitLoopbackPortReady(port: Int, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (serverProcess?.isAlive == false) return false
            val ok = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 250)
                }
                true
            }.getOrDefault(false)
            if (ok) return true
            delay(120)
        }
        return false
    }

    private fun extractPid(proc: Process): Int = runCatching {
        val field = proc.javaClass.getDeclaredField("pid")
        field.isAccessible = true
        field.getInt(proc)
    }.getOrDefault(-1)

    companion object {
        private const val TAG = "CodexAppServerHost"
        val shared: CodexAppServerHost = CodexAppServerHost()
    }
}
