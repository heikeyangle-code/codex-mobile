package app.codex.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Environment
import android.os.SystemClock
import android.util.Log
import app.codex.BuildConfig
import app.codex.core.i18n.tr
import app.codex.core.runtime.ChrootCommand
import app.codex.core.runtime.CodexConfigBootstrapper
import app.codex.core.runtime.CrashStore
import app.codex.core.runtime.GuestCommandLine
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.GuestIsolation
import app.codex.core.runtime.GuestTreeReaper
import app.codex.core.runtime.GuestWorkspacePath
import app.codex.core.runtime.PersistentProcessSpawner
import app.codex.core.runtime.ProrootLaunchHandle
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.RuntimeProcessLease
import app.codex.core.runtime.WorkspaceStore
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxEnvironment
import app.codex.core.terminal.CodexEngineController
import app.codex.core.terminal.CodexEngineLifecyclePolicy
import app.codex.models.ChannelBRepository
import app.codex.protocol.ClientInfo
import app.codex.protocol.CodexClient
import app.codex.protocol.CodexMethods
import app.codex.protocol.CodexRpcClient
import app.codex.protocol.CodexSessionState
import app.codex.protocol.CodexStateReducer
import app.codex.protocol.CodexTransport
import app.codex.protocol.InitializeCapabilities
import app.codex.protocol.RpcErrorCodes
import app.codex.protocol.RpcMessage
import app.codex.protocol.ServerRequestKind
import app.codex.protocol.StdioCodexTransport
import app.codex.protocol.ThreadResumeParams
import app.codex.protocol.WebSocketCodexTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-wide host owning the live local `codex app-server` daemon across both
 * Ubuntu 24.04 (4-engine container with automatic `selected -> Proot -> Proroot` fallback)
 * and Native Termux, plus Mode B/C remote daemons.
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
            val activeEngine: GuestEngine? = null,
        ) : HostStatus

        data class Failed(
            val message: String,
            val stderrTail: String = "",
        ) : HostStatus
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val ensureConnectLock = Any()
    private val lifecycleGeneration = AtomicLong(0L)
    private val stoppedByUser = AtomicBoolean(false)

    val isStoppedByUser: Boolean
        get() = stoppedByUser.get()

    @Volatile
    private var inFlightConnect: CompletableDeferred<Result<CodexClient>>? = null

    private val _status = MutableStateFlow<HostStatus>(HostStatus.Stopped)
    val status: StateFlow<HostStatus> = _status.asStateFlow()

    private val _session = MutableStateFlow(CodexSessionState())
    val session: StateFlow<CodexSessionState> = _session.asStateFlow()

    @Volatile
    var client: CodexClient? = null
        private set

    val liveNotifications: SharedFlow<RpcMessage.Notification>?
        get() = client?.rpc?.notifications

    private var serverProcess: Process? = null
    private var serverPid: Int = -1
    private var serverStartTime: Long? = null
    private var serverLeaseDir: File? = null
    private var prorootHandle: ProrootLaunchHandle? = null
    private var tokenFile: File? = null
    private var stderrJob: Job? = null
    private var eventPumpJob: Job? = null
    private var requestPumpJob: Job? = null
    private var transportWatchJob: Job? = null
    private var activeWsUrl: String? = null
    private var activeBearerToken: String? = null
    private var isRemoteConnection: Boolean = false
    private val stderrTail = CopyOnWriteArrayList<String>()
    private val networkCallbackRegistered = AtomicBoolean(false)

    private var lastContext: Context? = null
    val appContext: Context?
        get() = lastContext
    private var lastPaths: RuntimePaths? = null
    private var lastSystem: GuestSystem = GuestSystem.Ubuntu
    private var lastEngine: GuestEngine = GuestEngine.Tawcroot
    private var effectiveEngine: GuestEngine = GuestEngine.Tawcroot

    val activeSystem: GuestSystem
        get() = lastSystem

    val activeUbuntuEngine: GuestEngine
        get() = effectiveEngine

    fun activeRuntimeBadge(): String = when {
        isRemoteConnection -> tr("远程", "Remote")
        lastSystem == GuestSystem.Termux -> "Termux"
        else -> "Ubuntu · ${effectiveEngine.name}"
    }

    /**
     * Registers a process-level `ConnectivityManager.NetworkCallback` (idempotent) so Wi-Fi/5G/VPN
     * handoffs immediately refresh proxy caches, reconcile any active Channel B gateway, and kick
     * reconnection if the local/remote daemon dropped during a transient network transition.
     */
    fun installNetworkObserver(context: Context) {
        val app = context.applicationContext
        lastContext = app
        if (!networkCallbackRegistered.compareAndSet(false, true)) return
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(
                request,
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        onNetworkTopologyChanged(app)
                    }

                    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                        onNetworkTopologyChanged(app)
                    }
                },
            )
        }.onFailure {
            networkCallbackRegistered.set(false)
            Log.w(TAG, "registerNetworkCallback skipped: ${it.message}")
        }
    }

    private fun onNetworkTopologyChanged(app: Context) {
        ChannelBRepository.invalidateProxyProbeCache()
        scope.launch {
            // Reconcile running Channel B gateway only when no turn is actively mid-stream.
            if (!_session.value.turnInFlight && ChannelBRepository.gatewayState.value.running) {
                ChannelBRepository.reconcileRunningGateway(
                    context = app,
                    pathsOverride = lastPaths,
                    systemOverride = lastSystem,
                    engineOverride = effectiveEngine,
                )
            }
            // If host had fallen into Failed after a transient disconnect, immediately kick recovery.
            if (!stoppedByUser.get() && _status.value is HostStatus.Failed) {
                ensureConnected(activeThreadId = _session.value.activeThreadId, context = app)
            }
        }
    }

    /** Called by [CodexForegroundTracker] whenever the app returns from background. */
    fun onAppForegrounded(context: Context) {
        val app = context.applicationContext
        lastContext = app
        if (stoppedByUser.get()) return
        scope.launch {
            val st = _status.value
            if (st is HostStatus.Failed || (st is HostStatus.Connected && client == null)) {
                ensureConnected(activeThreadId = _session.value.activeThreadId, context = app)
            } else if (st is HostStatus.Connected) {
                // Re-verify active thread & Channel B gateway health on foreground resume.
                val providerId = _session.value.activeModelProvider.orEmpty()
                if (providerId.startsWith(ChannelBRepository.MANAGED_PREFIX, ignoreCase = true) &&
                    !_session.value.turnInFlight
                ) {
                    ChannelBRepository.reconcileRunningGateway(
                        context = app,
                        pathsOverride = lastPaths,
                        systemOverride = lastSystem,
                        engineOverride = effectiveEngine,
                    )
                }
            }
        }
    }

    suspend fun start(
        context: Context,
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
    ): Result<CodexClient> = lifecycleMutex.withLock {
        val gen = lifecycleGeneration.incrementAndGet()
        stoppedByUser.set(false)
        stopLocked()
        val app = context.applicationContext
        lastContext = app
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

        // Ordered engine candidates: on Ubuntu, automatically fall back to PRoot / Proroot
        // if the user-selected engine (e.g. Tawcroot) fails on this device's kernel or binary.
        val engineCandidates: List<GuestEngine> = when (system) {
            GuestSystem.Termux -> listOf(engine)
            GuestSystem.Ubuntu -> listOf(engine, GuestEngine.Proot, GuestEngine.Proroot)
                .distinct()
                .filter { isUbuntuEngineAvailable(paths, it) }
                .ifEmpty { listOf(GuestEngine.Proot) }
        }

        // Parallel zero-side-effect preflight: config bootstrap, stale orphan/token sweep,
        // and cached proxy resolution run concurrently before spawning the daemon.
        val proxyEnv: Map<String, String> = withContext(Dispatchers.IO) {
            coroutineScope {
                val prepJob = async {
                    CodexConfigBootstrapper.ensureReady(layout.hostCodexHome)
                    File(layout.hostProjectsRoot, "default").mkdirs()
                    GuestTreeReaper.reapOrphanLease(layout.hostLeaseDir, RuntimeProcessLease.ROLE_APP_SERVER)
                    cleanupStaleTokenFiles(layout.hostCodexHome)
                }
                val proxyJob = async { ChannelBRepository.resolveSystemProxyEnv(app) }
                prepJob.await()
                proxyJob.await()
            }
        }

        // Pre-warm Channel B gateway ONLY if config.toml already points at an active `cb_*` provider.
        ChannelBRepository.ensureActiveGatewaySyncedForBoot(app, paths, system, engineCandidates.first())

        var lastError: Throwable? = null
        for ((idx, candidateEngine) in engineCandidates.withIndex()) {
            effectiveEngine = candidateEngine
            val engineTag = if (system == GuestSystem.Ubuntu) candidateEngine.name else "Termux"
            _status.value = HostStatus.Starting(
                if (idx == 0) {
                    tr("正在启动 Codex App Server（$engineTag）…", "Starting Codex App Server ($engineTag)…")
                } else {
                    tr("正在自动回退至 $engineTag 启动 Codex…", "Falling back to $engineTag for Codex…")
                },
            )

            val wsAttempt = runCatching {
                startWebSocketDaemonLocked(app, paths, system, candidateEngine, proxyEnv, gen)
            }
            if (wsAttempt.isSuccess) {
                if (system == GuestSystem.Ubuntu && idx > 0 && ChannelBRepository.gatewayState.value.running) {
                    scope.launch {
                        ChannelBRepository.reconcileRunningGateway(app, paths, system, candidateEngine)
                    }
                }
                return Result.success(wsAttempt.getOrThrow())
            }
            Log.w(TAG, "WebSocket app-server start failed on $engineTag; trying stdio://", wsAttempt.exceptionOrNull())
            stopLocked()

            val stdioAttempt = runCatching {
                startStdioLocked(app, paths, system, candidateEngine, proxyEnv, gen)
            }
            if (stdioAttempt.isSuccess) {
                if (system == GuestSystem.Ubuntu && idx > 0 && ChannelBRepository.gatewayState.value.running) {
                    scope.launch {
                        ChannelBRepository.reconcileRunningGateway(app, paths, system, candidateEngine)
                    }
                }
                return Result.success(stdioAttempt.getOrThrow())
            }
            Log.w(TAG, "stdio:// app-server start failed on $engineTag", stdioAttempt.exceptionOrNull())
            lastError = stdioAttempt.exceptionOrNull() ?: wsAttempt.exceptionOrNull()
            stopLocked()
        }

        val failure = lastError ?: IllegalStateException("Failed to start codex app-server")
        val tail = stderrTail.takeLast(30).joinToString("\n")
        CrashStore.recordEngineExit(
            paths = paths,
            engineName = if (system == GuestSystem.Ubuntu) effectiveEngine.name else "Termux",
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
     * Restart the currently configured local `codex app-server` (e.g. after major config changes).
     */
    suspend fun restartLocal(context: Context): Result<CodexClient> {
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        val system = prefs.selectedSystem
        val engine = prefs.selectedEngine
        val paths = RuntimePaths(
            filesDir = app.filesDir,
            nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
            systemOverride = system,
        )
        return start(app, paths, system, engine)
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
        val gen = lifecycleGeneration.incrementAndGet()
        stoppedByUser.set(false)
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
                proxy = resolveAndroidSystemProxy(context, cleanUrl),
            )
            attachRpcClientLocked(
                transport = transport,
                mode = TransportMode.RemoteWebSocket,
                wsUrl = cleanUrl,
                generation = gen,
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
    suspend fun ensureConnected(
        activeThreadId: String? = _session.value.activeThreadId,
        context: Context? = null,
    ): Result<CodexClient> {
        val current = client
        val processAlive = isRemoteConnection || serverProcess?.isAlive == true
        if (current != null &&
            current.rpc.connectionState.value == CodexTransport.ConnectionState.Connected &&
            processAlive
        ) {
            return Result.success(current)
        }

        // Single-flight coalescing: concurrent callers (onResume + transportWatch + send)
        // share one reconnect attempt instead of stampeding into duplicate daemon launches.
        val existing: CompletableDeferred<Result<CodexClient>>?
        val mine: CompletableDeferred<Result<CodexClient>>?
        synchronized(ensureConnectLock) {
            val currentFlight = inFlightConnect
            if (currentFlight != null && !currentFlight.isCompleted) {
                existing = currentFlight
                mine = null
            } else {
                val created = CompletableDeferred<Result<CodexClient>>()
                inFlightConnect = created
                existing = null
                mine = created
            }
        }
        if (existing != null) {
            return existing.await()
        }
        val deferred = mine!!
        val result = try {
            ensureConnectedInternal(activeThreadId = activeThreadId, context = context)
        } finally {
            synchronized(ensureConnectLock) {
                if (inFlightConnect === deferred) {
                    inFlightConnect = null
                }
            }
        }
        deferred.complete(result)
        return result
    }

    private suspend fun ensureConnectedInternal(
        activeThreadId: String?,
        context: Context?,
    ): Result<CodexClient> {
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
                    val gen = lifecycleGeneration.get()
                    val sysProxy = (context ?: lastContext)?.let { resolveAndroidSystemProxy(it, wsUrl) }
                    attachRpcClientLocked(
                        transport = WebSocketCodexTransport(wsUrl = wsUrl, bearerToken = token, proxy = sysProxy),
                        mode = if (isRemoteConnection) TransportMode.RemoteWebSocket else TransportMode.WebSocket,
                        wsUrl = wsUrl,
                        generation = gen,
                    )
                }
            }
            if (reconnected.isSuccess) {
                val c = reconnected.getOrThrow()
                if (!isRemoteConnection) {
                    val activeProv = _session.value.activeModelProvider
                    val ctx = (context ?: lastContext)?.applicationContext
                    if (ctx != null && activeProv?.startsWith(ChannelBRepository.MANAGED_PREFIX, ignoreCase = true) == true) {
                        val edits = ChannelBRepository.ensureProviderGatewayReady(ctx, activeProv).getOrNull()
                        if (!edits.isNullOrEmpty()) {
                            runCatching { c.config.batchWrite(edits = edits, reloadUserConfig = true) }
                        }
                    }
                }
                if (!activeThreadId.isNullOrBlank()) {
                    reconcileActiveThread(c, activeThreadId)
                }
                return Result.success(c)
            }
        }

        if (isRemoteConnection) {
            return Result.failure(IllegalStateException(tr("远程 Codex 连接已断开", "Remote Codex daemon disconnected")))
        }

        val ctx = (context ?: lastContext)?.applicationContext
            ?: return Result.failure(
                IllegalStateException(
                    tr("运行环境正在准备中，请等待初始化完成…", "Codex runtime is still initializing — please wait a moment…"),
                ),
            )
        val prefs = RuntimePreferences.get(ctx)
        val system = prefs.selectedSystem
        val engine = prefs.selectedEngine
        val paths = RuntimePaths(
            filesDir = ctx.filesDir,
            nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
            systemOverride = system,
        )
        if (!paths.layoutFor(system).isCodexInstalled()) {
            return Result.failure(
                IllegalStateException(
                    tr("Codex 运行时仍在解包，请等待完成后再发送。", "Codex runtime is still unpacking; wait until ready."),
                ),
            )
        }
        return start(ctx, paths, system, engine).onSuccess { c ->
            if (!activeThreadId.isNullOrBlank()) {
                reconcileActiveThread(c, activeThreadId)
            }
        }
    }

    private suspend fun reconcileActiveThread(c: CodexClient, threadId: String) {
        runCatching {
            val resumed = c.threads.resume(ThreadResumeParams(threadId = threadId))
            // Run authoritative read, queue list, and goal fetch concurrently.
            val (authoritativeResp, queued, goal) = coroutineScope {
                val readDef = async { runCatching { c.threads.read(threadId, includeTurns = true) }.getOrNull() }
                val queueDef = async { runCatching { c.workflow.queueList(threadId).data }.getOrDefault(emptyList()) }
                val goalDef = async { runCatching { c.workflow.goalGet(threadId) }.getOrNull() }
                Triple(readDef.await(), queueDef.await(), goalDef.await())
            }
            val authoritative = authoritativeResp?.thread ?: resumed.thread
            _session.update { cur ->
                val nextReadMap = if (authoritativeResp?.readState != null) {
                    cur.readStateByThread + (threadId to authoritativeResp.readState!!)
                } else {
                    cur.readStateByThread
                }
                CodexStateReducer.onThreadHydrated(
                    state = cur,
                    thread = authoritative,
                    model = resumed.model,
                    modelProvider = resumed.modelProvider,
                    cwd = resumed.cwd,
                    turnsBackwardsCursor = resumed.turnsBackwardsCursor,
                ).copy(
                    queuedTurns = queued,
                    goal = goal,
                    readStateByThread = nextReadMap,
                )
            }
        }
    }

    suspend fun stop(byUser: Boolean = false) = lifecycleMutex.withLock {
        lifecycleGeneration.incrementAndGet()
        if (byUser) stoppedByUser.set(true)
        withContext(Dispatchers.IO) { stopLocked() }
        _status.value = HostStatus.Stopped
    }

    /**
     * Atomically stop the daemon and wipe all in-memory session state when switching
     * between Ubuntu 24.04 and Native Termux so zero threads/accounts/pending approvals
     * leak across OS boundaries.
     */
    suspend fun resetForSystemSwitch() = lifecycleMutex.withLock {
        lifecycleGeneration.incrementAndGet()
        stoppedByUser.set(false)
        withContext(Dispatchers.IO) { stopLocked() }
        lastPaths = null
        _session.value = CodexSessionState()
        _status.value = HostStatus.Stopped
    }

    fun updateSession(transform: (CodexSessionState) -> CodexSessionState) {
        _session.update(transform)
    }

    /**
     * Immediately reflect model / provider changes (from Channel A, Channel B, or Model Console)
     * in live session state.
     *
     * Because upstream `codex` pins a thread's `modelProvider` at `thread/start`, switching
     * across providers cleanly detaches the active thread ID so the next prompt starts on the
     * newly selected provider immediately, while same-provider switches update in place.
     */
    fun applyActiveModelSelection(modelId: String, providerId: String) {
        var prevThreadId: String? = null
        var providerChanged = false
        val normalizedNextProvider = providerId.trim().ifBlank { "openai" }
        _session.update { prev ->
            prevThreadId = prev.activeThreadId
            val effectivePrevProvider = prev.activeModelProvider?.trim()?.takeIf { it.isNotEmpty() } ?: "openai"
            providerChanged = !effectivePrevProvider.equals(normalizedNextProvider, ignoreCase = true)
            prev.copy(
                activeModel = modelId,
                activeModelProvider = normalizedNextProvider,
                activeThreadId = if (providerChanged) null else prev.activeThreadId,
                activeTurnId = if (providerChanged) null else prev.activeTurnId,
                lastErrorMessage = null,
            )
        }
        if (!providerChanged) {
            val tid = prevThreadId ?: return
            val c = client ?: return
            scope.launch {
                runCatching {
                    c.workflow.updateThreadSettings(
                        threadId = tid,
                        settings = buildJsonObject {
                            put("model", JsonPrimitive(modelId))
                        },
                    )
                }
            }
        }
    }

    fun refreshAccountAndConfig(forceConfigModel: Boolean = false) {
        val c = client ?: return
        scope.launch { hydrateAccountAndConfig(c, forceConfigModel = forceConfigModel) }
    }

    private fun resolveAndroidSystemProxy(context: Context, wsUrl: String): Proxy? {
        if (wsUrl.startsWith("ws://127.0.0.1") || wsUrl.startsWith("ws://localhost")) return null
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val info = cm.defaultProxy ?: return null
            val host = info.host?.takeIf { it.isNotBlank() } ?: return null
            val port = info.port
            if (port <= 0) return null
            Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
        }.getOrNull()
    }

    private fun isUbuntuEngineAvailable(paths: RuntimePaths, engine: GuestEngine): Boolean = when (engine) {
        GuestEngine.Tawcroot -> paths.missingTawcrootComponents().isEmpty()
        GuestEngine.Proroot -> paths.missingProrootComponents().isEmpty()
        GuestEngine.Proot -> paths.prootBinary().isFile && paths.prootLoader().isFile
        GuestEngine.Chroot -> ChrootCommand.isRootAvailable()
    }

    private suspend fun startWebSocketDaemonLocked(
        context: Context,
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
        proxyEnv: Map<String, String>,
        generation: Long,
    ): CodexClient {
        val layout = paths.layoutFor(system)
        val port = allocateEphemeralLoopbackPort()
        val token = generateCapabilityToken()
        val tokenFileName = "$TOKEN_FILE_PREFIX-$generation"
        val hostTokenFile = File(layout.hostCodexHome, tokenFileName).apply {
            parentFile?.mkdirs()
            writeText(token)
            setReadable(false, false)
            setWritable(false, false)
            setReadable(true, true)
            setWritable(true, true)
        }
        tokenFile = hostTokenFile
        val guestTokenPath = "${layout.guestCodexHome}/$tokenFileName"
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
        val readyHint = CompletableDeferred<Unit>()
        spawnGuestProcessLocked(
            context = context,
            paths = paths,
            system = system,
            engine = engine,
            guestArgv = guestArgv,
            proxyEnv = proxyEnv,
            portForLease = port,
            readyHint = readyHint,
        )

        if (!awaitLoopbackPortReady(port, timeoutMs = 15_000L, readyHint = readyHint)) {
            error("Timed out waiting for codex app-server WebSocket on 127.0.0.1:$port (${engine.name})")
        }

        activeWsUrl = listenUrl
        activeBearerToken = token
        val transport = WebSocketCodexTransport(wsUrl = listenUrl, bearerToken = token)
        return attachRpcClientLocked(transport, TransportMode.WebSocket, wsUrl = listenUrl, generation = generation)
    }

    private suspend fun startStdioLocked(
        context: Context,
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
        proxyEnv: Map<String, String>,
        generation: Long,
    ): CodexClient {
        val layout = paths.layoutFor(system)
        val guestArgv = listOf(
            layout.guestCodexBinary,
            "app-server",
            "--listen",
            "stdio://",
        )
        val proc = spawnGuestProcessLocked(
            context = context,
            paths = paths,
            system = system,
            engine = engine,
            guestArgv = guestArgv,
            proxyEnv = proxyEnv,
            portForLease = null,
            readyHint = null,
        )
        val transport = StdioCodexTransport(
            input = proc.inputStream,
            output = proc.outputStream,
            scope = scope,
        )
        return attachRpcClientLocked(transport, TransportMode.Stdio, wsUrl = null, generation = generation)
    }

    private fun spawnGuestProcessLocked(
        context: Context,
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
        guestArgv: List<String>,
        proxyEnv: Map<String, String> = emptyMap(),
        portForLease: Int? = null,
        readyHint: CompletableDeferred<Unit>? = null,
    ): Process {
        val layout = paths.layoutFor(system)
        val launchToken = if (system == GuestSystem.Ubuntu && (engine == GuestEngine.Proroot || engine == GuestEngine.Tawcroot)) {
            UUID.randomUUID().toString()
        } else {
            null
        }
        val extraEnv = buildMap {
            put("CODEX_HOME", layout.guestCodexHome)
            put("CODEX_SQLITE_HOME", layout.guestCodexHome)
            put("HOME", layout.guestHome)
            put("TERM", "xterm-256color")
            put("NO_PROXY", "127.0.0.1,localhost,::1")
            put("no_proxy", "127.0.0.1,localhost,::1")
            if (launchToken != null) put(ProrootLaunchHandle.TOKEN_ENV, launchToken)
            putAll(proxyEnv)
        }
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
                val storage = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
                val extraBinds = lastContext?.let { ctx ->
                    runCatching { WorkspaceStore.list(ctx) }
                        .getOrDefault(emptyList())
                        .filter { it.external && it.available && it.host.isDirectory }
                        .mapNotNull { entry ->
                            if (!GuestWorkspacePath.needsBind(paths.rootfs, entry.host, entry.guestPath)) {
                                null
                            } else {
                                File(paths.rootfs, entry.guestPath.removePrefix("/")).mkdirs()
                                entry.host.absolutePath to entry.guestPath
                            }
                        }
                        .distinct()
                }.orEmpty()
                val argv = GuestCommandLine.buildDirect(
                    paths = paths,
                    engine = engine,
                    guestArgv = guestArgv,
                    cwd = layout.guestProjectsRoot,
                    storage = storage,
                    extraBinds = extraBinds,
                    extraEnv = extraEnv,
                )
                GuestIsolation.configureUbuntuProcessBuilder(
                    builder = ProcessBuilder(argv),
                    paths = paths,
                    engine = engine,
                    extraEnv = extraEnv,
                )
            }
        }
        builder.redirectErrorStream(false)

        if (system == GuestSystem.Ubuntu && engine == GuestEngine.Proroot) {
            prorootHandle = runCatching { ProrootLaunchHandle.arm(paths.prorootTmpDir(), launchToken) }.getOrNull()
        }

        // CRITICAL: Always spawn via immortal PersistentProcessSpawner so tawcroot PR_SET_PDEATHSIG
        // never receives SIGKILL (exit code 137) after Dispatchers.IO thread expiration.
        val proc = PersistentProcessSpawner.start(builder)
        val resolvedPid = prorootHandle?.resolveLauncherPid(timeoutMs = 350L, process = proc)
            ?: GuestIsolation.extractProcessPid(proc)
            ?: -1
        val startTime = prorootHandle?.launcherStartTime
            ?: if (resolvedPid > 0) GuestIsolation.readProcStartTime(resolvedPid) else null

        serverProcess = proc
        serverPid = resolvedPid
        serverStartTime = startTime
        serverLeaseDir = layout.hostLeaseDir

        if (resolvedPid > 0) {
            RuntimeProcessLease.write(
                leaseDir = layout.hostLeaseDir,
                role = RuntimeProcessLease.ROLE_APP_SERVER,
                record = RuntimeProcessLease.Record(
                    pid = resolvedPid,
                    startTime = startTime,
                    port = portForLease,
                    system = system.name.lowercase(),
                    engine = engine.name.lowercase(),
                    tokenFile = tokenFile?.absolutePath,
                ),
            )
        }

        stderrTail.clear()
        val portStr = portForLease?.toString()
        stderrJob = scope.launch {
            runCatching {
                BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (stderrTail.size >= 80) stderrTail.removeAt(0)
                        stderrTail.add(line)
                        if (readyHint != null && !readyHint.isCompleted &&
                            (
                                (portStr != null && line.contains(":$portStr")) ||
                                    line.contains("listening", ignoreCase = true) ||
                                    line.contains("ws://127.0.0.1")
                                )
                        ) {
                            readyHint.complete(Unit)
                        }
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
        generation: Long,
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
        _session.update { CodexStateReducer.onInitialized(it, init) }
        _status.value = HostStatus.Connected(
            userAgent = init.userAgent,
            codexHome = init.codexHome,
            transportMode = mode,
            wsUrl = wsUrl,
            isRemote = mode == TransportMode.RemoteWebSocket,
            activeEngine = if (lastSystem == GuestSystem.Ubuntu && mode != TransportMode.RemoteWebSocket) effectiveEngine else null,
        )
        CodexEngineController.updateStatus {
            it.copy(
                engineAttached = true,
                runtimeBadge = activeRuntimeBadge(),
                detail = "${init.userAgent} (${mode.name})",
            )
        }

        eventPumpJob?.cancel()
        eventPumpJob = scope.launch {
            val mailbox = kotlinx.coroutines.channels.Channel<app.codex.protocol.RpcMessage.Notification>(
                capacity = kotlinx.coroutines.channels.Channel.UNLIMITED,
            )
            val feeder = launch {
                rpc.notifications.collect { mailbox.trySend(it) }
            }
            val batch = ArrayList<app.codex.protocol.RpcMessage.Notification>(16)
            try {
                for (first in mailbox) {
                    batch.clear()
                    batch.add(first)
                    // Zero-latency drain of already-buffered frames (NO delay / NO time throttle).
                    while (batch.size < 64) {
                        val next = mailbox.tryReceive().getOrNull() ?: break
                        batch.add(next)
                    }
                    var latest = _session.value
                    _session.update { cur ->
                        val reduced = CodexStateReducer.onNotificationsBatch(cur, batch)
                        latest = reduced
                        reduced
                    }
                    var triggerQueueRefresh = false
                    var triggerAccountHydrate = false
                    var triggerPrediction = false
                    for (notif in batch) {
                        when (notif.method) {
                            CodexMethods.NOTIFY_THREAD_QUEUE_CHANGED -> triggerQueueRefresh = true
                            CodexMethods.ACCOUNT_LOGIN_COMPLETED,
                            CodexMethods.ACCOUNT_UPDATED -> triggerAccountHydrate = true
                            CodexMethods.NOTIFY_TURN_COMPLETED -> triggerPrediction = true
                        }
                    }
                    if (triggerQueueRefresh) {
                        val tid = latest.activeThreadId
                        if (!tid.isNullOrBlank()) {
                            scope.launch {
                                runCatching { codexClient.workflow.queueList(tid).data }.onSuccess { q ->
                                    _session.update { it.copy(queuedTurns = q) }
                                }
                            }
                        }
                    }
                    if (triggerAccountHydrate) {
                        scope.launch { hydrateAccountAndConfig(codexClient) }
                    }
                    if (triggerPrediction) {
                        val tid = latest.activeThreadId
                        val turnId = latest.activeTurnId
                        val providerId = latest.activeModelProvider.orEmpty()
                        val isChannelB = providerId.startsWith(app.codex.models.ChannelBRepository.MANAGED_PREFIX, ignoreCase = true)
                        if (!isChannelB && !tid.isNullOrBlank() && !turnId.isNullOrBlank()) {
                            scope.launch {
                                runCatching { codexClient.workflow.requestPrediction(tid, turnId) }
                            }
                        }
                    }
                }
            } finally {
                feeder.cancel()
                mailbox.close()
            }
        }

        requestPumpJob?.cancel()
        requestPumpJob = scope.launch {
            rpc.serverRequests.collect { req ->
                val kind = ServerRequestKind.fromMethod(req.method)
                when (kind) {
                    ServerRequestKind.ChatgptAuthTokensRefresh -> {
                        // Refresh server-managed credentials if possible; otherwise reject cleanly so the turn never hangs.
                        scope.launch {
                            runCatching { codexClient.account.read(refreshToken = true) }
                            runCatching {
                                codexClient.rpc.rejectServerRequest(
                                    req.id,
                                    RpcErrorCodes.METHOD_NOT_FOUND,
                                    "Client uses Codex-managed ChatGPT authentication",
                                )
                            }
                        }
                    }

                    ServerRequestKind.AttestationGenerate -> {
                        scope.launch {
                            runCatching {
                                codexClient.rpc.rejectServerRequest(
                                    req.id,
                                    RpcErrorCodes.METHOD_NOT_FOUND,
                                    "Hardware attestation not enabled on this client",
                                )
                            }
                        }
                    }

                    else -> {
                        _session.update { cur ->
                            CodexStateReducer.onServerRequest(cur, req)
                        }
                    }
                }
            }
        }

        transportWatchJob?.cancel()
        transportWatchJob = scope.launch {
            transport.state.collect { connState ->
                if (connState != CodexTransport.ConnectionState.Disconnected) return@collect
                if (client !== codexClient) return@collect
                if (stoppedByUser.get() || lifecycleGeneration.get() != generation) return@collect
                Log.w(TAG, "WebSocket disconnected mid-session; attempting automatic reconnect")
                val delays = CodexEngineLifecyclePolicy.RECONNECT_BACKOFF_MS
                var recovered = false
                for (waitMs in delays) {
                    delay(waitMs)
                    if (client !== codexClient || stoppedByUser.get() || lifecycleGeneration.get() != generation) {
                        return@collect
                    }
                    val tid = _session.value.activeThreadId
                    val res = ensureConnected(activeThreadId = tid, context = lastContext)
                    if (res.isSuccess) {
                        recovered = true
                        Log.i(TAG, "WebSocket auto-reconnected and reconciled thread=$tid")
                        break
                    }
                }
                if (!recovered && client === codexClient && !stoppedByUser.get() && lifecycleGeneration.get() == generation) {
                    _session.update { cur ->
                        cur.copy(
                            turnInFlight = false,
                            lastErrorMessage = tr("与本地 Codex 连接中断，请重试。", "Connection to Codex interrupted; please retry."),
                        )
                    }
                    _status.value = HostStatus.Failed(
                        message = tr("Codex 连接已断开", "Codex connection lost"),
                        stderrTail = stderrTail.takeLast(12).joinToString("\n"),
                    )
                }
            }
        }

        scope.launch { hydrateAccountAndConfig(codexClient) }

        return codexClient
    }

    private suspend fun hydrateAccountAndConfig(
        codexClient: CodexClient,
        forceConfigModel: Boolean = false,
    ) {
        // Fan out all 5 independent RPC hydration reads concurrently (~4x faster post-connect readiness).
        val (acctResp, limitsResp, cfgResp, loadedIds, rcStatus) = coroutineScope {
            val acctDef = async { runCatching { codexClient.account.read(refreshToken = false) }.getOrNull() }
            val limitsDef = async { runCatching { codexClient.account.rateLimitsRead() }.getOrNull() }
            val cfgDef = async { runCatching { codexClient.config.read() }.getOrNull() }
            val loadedDef = async { runCatching { codexClient.threads.loadedList() }.getOrDefault(emptyList()) }
            val rcDef = async { runCatching { codexClient.ecosystem.remoteControlStatus() }.getOrNull() }
            HydrationBundle(acctDef.await(), limitsDef.await(), cfgDef.await(), loadedDef.await(), rcDef.await())
        }
        if (client !== codexClient) return
        val cfgModel = (cfgResp?.config?.get("model") as? JsonPrimitive)?.content
        val cfgProvider = (cfgResp?.config?.get("model_provider") as? JsonPrimitive)?.content
        _session.update { cur ->
            val mergedStatuses = cur.threadStatusByThread.toMutableMap()
            loadedIds.forEach { id -> mergedStatuses.putIfAbsent(id, "idle") }
            cur.copy(
                accountChecked = true,
                account = acctResp?.account ?: cur.account,
                requiresOpenaiAuth = acctResp?.requiresOpenaiAuth ?: cur.requiresOpenaiAuth,
                rateLimits = limitsResp?.rateLimits ?: cur.rateLimits,
                remoteControlStatus = rcStatus ?: cur.remoteControlStatus,
                threadStatusByThread = mergedStatuses,
                activeModel = if (forceConfigModel && !cfgModel.isNullOrBlank()) cfgModel else (cur.activeModel ?: cfgModel),
                activeModelProvider = if (forceConfigModel && !cfgProvider.isNullOrBlank()) cfgProvider else (cur.activeModelProvider ?: cfgProvider),
            )
        }
    }

    private data class HydrationBundle(
        val acct: app.codex.protocol.GetAccountResponse?,
        val limits: app.codex.protocol.GetAccountRateLimitsResponse?,
        val cfg: app.codex.protocol.ConfigReadResponse?,
        val loadedIds: List<String>,
        val rcStatus: app.codex.protocol.RemoteControlStatus?,
    )

    private fun stopLocked() {
        eventPumpJob?.cancel()
        eventPumpJob = null
        requestPumpJob?.cancel()
        requestPumpJob = null
        transportWatchJob?.cancel()
        transportWatchJob = null
        stderrJob?.cancel()
        stderrJob = null

        runCatching { client?.rpc?.close() }
        client = null
        activeWsUrl = null
        activeBearerToken = null
        isRemoteConnection = false

        val proc = serverProcess
        val pid = serverPid
        val startTime = serverStartTime
        val leaseDir = serverLeaseDir
        serverProcess = null
        serverPid = -1
        serverStartTime = null
        serverLeaseDir = null

        // CRITICAL: capture descendants BEFORE destroying launcher so codex/child shells never orphan.
        GuestTreeReaper.reapProcessSafely(
            process = proc,
            pid = pid,
            expectedStartTime = startTime,
            termTimeoutMs = 1_200L,
            killTimeoutMs = 800L,
        )

        prorootHandle?.let { runCatching { it.deleteConfig() } }
        prorootHandle = null

        tokenFile?.let { runCatching { it.delete() } }
        tokenFile = null

        if (leaseDir != null) {
            RuntimeProcessLease.clear(leaseDir, RuntimeProcessLease.ROLE_APP_SERVER)
        }

        CodexEngineController.updateStatus {
            it.copy(engineAttached = false, phase = CodexEngineController.Phase.Idle)
        }
    }

    private fun cleanupStaleTokenFiles(codexHome: File) {
        val files = runCatching { codexHome.listFiles() }.getOrNull() ?: return
        for (f in files) {
            if (f.isFile && (f.name == TOKEN_FILE_PREFIX || f.name.startsWith("$TOKEN_FILE_PREFIX-"))) {
                runCatching { f.delete() }
            }
        }
    }

    private fun allocateEphemeralLoopbackPort(): Int =
        ServerSocket(0, 1, InetSocketAddress("127.0.0.1", 0).address).use { it.localPort }

    private fun generateCapabilityToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private suspend fun awaitLoopbackPortReady(
        port: Int,
        timeoutMs: Long,
        readyHint: CompletableDeferred<Unit>? = null,
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var attempt = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            if (serverProcess?.isAlive == false) return false
            val ok = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 120)
                }
                true
            }.getOrDefault(false)
            if (ok) return true
            val stepMs = when {
                attempt < 5 -> 15L
                attempt < 12 -> 25L
                attempt < 24 -> 45L
                else -> 80L
            }
            attempt++
            if (readyHint != null && !readyHint.isCompleted) {
                withTimeoutOrNull(stepMs) { readyHint.await() }
            } else {
                delay(stepMs)
            }
        }
        return false
    }

    companion object {
        private const val TAG = "CodexAppServerHost"
        private const val TOKEN_FILE_PREFIX = ".app-server-ws-token"
        val shared: CodexAppServerHost = CodexAppServerHost()
    }
}
