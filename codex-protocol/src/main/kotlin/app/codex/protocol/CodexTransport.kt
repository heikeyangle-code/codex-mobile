package app.codex.protocol

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Low-level bidirectional frame transport for `codex app-server`.
 * Supports both primary WebSocket (`ws://127.0.0.1:<port>` with capability token)
 * and fallback/test JSONL `stdio://`.
 */
interface CodexTransport : Closeable {
    enum class ConnectionState { Disconnected, Connecting, Connected, Closed }

    val state: StateFlow<ConnectionState>
    val incoming: Flow<RpcMessage>

    suspend fun connect()
    suspend fun send(message: RpcMessage)
}

/**
 * JSONL stdio transport (`codex app-server --listen stdio://`), also used directly
 * with piped streams for deterministic JVM contract tests.
 */
class StdioCodexTransport(
    private val input: InputStream,
    private val output: OutputStream,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : CodexTransport {

    private val _state = MutableStateFlow(CodexTransport.ConnectionState.Disconnected)
    override val state: StateFlow<CodexTransport.ConnectionState> = _state.asStateFlow()

    private val channel = Channel<RpcMessage>(capacity = Channel.UNLIMITED)
    override val incoming: Flow<RpcMessage> = channel.receiveAsFlow()

    private val writeLock = Any()
    private val writer = BufferedWriter(OutputStreamWriter(output, StandardCharsets.UTF_8))
    private val closed = AtomicBoolean(false)
    private var readerJob: Job? = null

    override suspend fun connect() {
        if (closed.get()) error("StdioCodexTransport already closed")
        if (_state.value == CodexTransport.ConnectionState.Connected) return
        _state.value = CodexTransport.ConnectionState.Connected
        readerJob = scope.launch(Dispatchers.IO) {
            try {
                BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
                    while (!closed.get()) {
                        val line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (trimmed.isEmpty()) continue
                        runCatching { CodexWireCodec.decode(trimmed) }
                            .onSuccess { channel.trySend(it) }
                    }
                }
            } finally {
                if (!closed.get()) {
                    _state.value = CodexTransport.ConnectionState.Disconnected
                }
                channel.close()
            }
        }
    }

    override suspend fun send(message: RpcMessage) {
        if (closed.get()) error("StdioCodexTransport is closed")
        val encoded = CodexWireCodec.encode(message)
        synchronized(writeLock) {
            writer.write(encoded)
            writer.newLine()
            writer.flush()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        _state.value = CodexTransport.ConnectionState.Closed
        readerJob?.cancel()
        runCatching { writer.close() }
        runCatching { input.close() }
        channel.close()
    }
}

/**
 * Primary loopback WebSocket transport (`ws://127.0.0.1:<ephemeral>`).
 *
 * Per upstream `codex-rs/app-server/src/transport/remote_control` & `ws_server.rs`:
 *  - Passes `Authorization: Bearer <capability-token>` when configured;
 *  - Deliberately omits any `Origin` header (browser origins are rejected with HTTP 403);
 *  - Uses OkHttp native ping frames to keep loopback sockets healthy across Doze transitions.
 */
class WebSocketCodexTransport(
    private val wsUrl: String,
    private val bearerToken: String? = null,
    private val proxy: java.net.Proxy? = null,
    private val client: OkHttpClient = defaultOkHttpClient(proxy, isLoopbackUrl(wsUrl)),
) : CodexTransport {

    private val _state = MutableStateFlow(CodexTransport.ConnectionState.Disconnected)
    override val state: StateFlow<CodexTransport.ConnectionState> = _state.asStateFlow()

    private val channel = Channel<RpcMessage>(capacity = Channel.UNLIMITED)
    override val incoming: Flow<RpcMessage> = channel.receiveAsFlow()

    @Volatile
    private var socket: WebSocket? = null
    private val closed = AtomicBoolean(false)

    override suspend fun connect() {
        if (closed.get()) error("WebSocketCodexTransport already closed")
        if (_state.value == CodexTransport.ConnectionState.Connected && socket != null) return
        _state.value = CodexTransport.ConnectionState.Connecting

        val connectedDeferred = CompletableDeferred<Unit>()
        val reqBuilder = Request.Builder().url(wsUrl)
        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }
        // Explicitly do NOT set an Origin header; codex app-server rejects browser Origin headers.

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                socket = webSocket
                _state.value = CodexTransport.ConnectionState.Connected
                connectedDeferred.complete(Unit)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val trimmed = text.trim()
                if (trimmed.isEmpty()) return
                runCatching { CodexWireCodec.decode(trimmed) }
                    .onSuccess { channel.trySend(it) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socket = null
                if (!closed.get()) _state.value = CodexTransport.ConnectionState.Disconnected
                if (!connectedDeferred.isCompleted) {
                    connectedDeferred.completeExceptionally(
                        IllegalStateException("WebSocket closed before open ($code): $reason"),
                    )
                }
                channel.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socket = null
                if (!closed.get()) _state.value = CodexTransport.ConnectionState.Disconnected
                if (!connectedDeferred.isCompleted) {
                    connectedDeferred.completeExceptionally(t)
                }
                channel.close(t)
            }
        }

        socket = client.newWebSocket(reqBuilder.build(), listener)
        connectedDeferred.await()
    }

    override suspend fun send(message: RpcMessage) {
        val active = socket ?: error("WebSocketCodexTransport not connected")
        val encoded = CodexWireCodec.encode(message)
        if (!active.send(encoded)) {
            error("WebSocket outbound queue rejected frame for $message")
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        _state.value = CodexTransport.ConnectionState.Closed
        val active = socket
        socket = null
        if (active != null) {
            val graceful = runCatching { active.close(1000, "client shutdown") }.getOrDefault(false)
            if (!graceful) {
                runCatching { active.cancel() }
            }
        }
        channel.close()
    }

    companion object {
        private val sharedBaseClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .pingInterval(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .connectTimeout(10, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        private val sharedLoopbackClient: OkHttpClient by lazy {
            sharedBaseClient.newBuilder()
                .proxy(java.net.Proxy.NO_PROXY)
                .connectTimeout(5, TimeUnit.SECONDS)
                .build()
        }

        private fun isLoopbackUrl(url: String): Boolean =
            url.startsWith("ws://127.0.0.1") ||
                url.startsWith("ws://localhost") ||
                url.startsWith("ws://[::1]")

        fun defaultOkHttpClient(
            proxy: java.net.Proxy? = null,
            loopback: Boolean = false,
        ): OkHttpClient = when {
            loopback && proxy == null -> sharedLoopbackClient
            proxy == null -> sharedBaseClient
            else -> sharedBaseClient.newBuilder().proxy(proxy).build()
        }
    }
}

/**
 * Bidirectional typed JSON-RPC client over any [CodexTransport].
 *
 * Handles:
 *  - Correlated request/response matching with configurable timeouts
 *  - Exponential backoff retry on `-32001` (`SERVER_OVERLOADED`)
 *  - Server-initiated approval / elicitation / user-input requests via [serverRequests]
 *  - High-throughput notification streaming via [notifications]
 */
class CodexRpcClient(
    private val transport: CodexTransport,
    private val defaultTimeoutMs: Long = 30_000L,
) : Closeable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val idCounter = AtomicLong(1L)
    private val pending = ConcurrentHashMap<RequestId, CompletableDeferred<JsonElement>>()
    private val closed = AtomicBoolean(false)

    private val _notifications = MutableSharedFlow<RpcMessage.Notification>(
        replay = 0,
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    val notifications: SharedFlow<RpcMessage.Notification> = _notifications.asSharedFlow()

    private val _serverRequests = MutableSharedFlow<RpcMessage.Request>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    val serverRequests: SharedFlow<RpcMessage.Request> = _serverRequests.asSharedFlow()

    val connectionState: StateFlow<CodexTransport.ConnectionState> get() = transport.state

    private var pumpJob: Job? = null

    suspend fun start() {
        transport.connect()
        if (pumpJob != null) return
        pumpJob = scope.launch {
            try {
                transport.incoming.collect { frame ->
                    when (frame) {
                        is RpcMessage.Response -> {
                            pending.remove(frame.id)?.complete(frame.result)
                        }

                        is RpcMessage.Error -> {
                            pending.remove(frame.id)?.completeExceptionally(
                                CodexRpcException(
                                    code = frame.error.code,
                                    message = frame.error.message,
                                    data = frame.error.data,
                                ),
                            )
                        }

                        is RpcMessage.Notification -> {
                            _notifications.emit(frame)
                        }

                        is RpcMessage.Request -> {
                            _serverRequests.emit(frame)
                        }
                    }
                }
            } finally {
                val err = IllegalStateException("Codex transport disconnected")
                pending.keys.toList().forEach { id ->
                    pending.remove(id)?.completeExceptionally(err)
                }
            }
        }
    }

    fun nextRequestId(): RequestId = RequestId.Number(idCounter.getAndIncrement())

    suspend fun requestRaw(
        method: String,
        params: JsonElement? = null,
        timeoutMs: Long = defaultTimeoutMs,
        maxOverloadRetries: Int = 3,
    ): JsonElement = requestRawWithId(
        id = null,
        method = method,
        params = params,
        timeoutMs = timeoutMs,
        maxOverloadRetries = maxOverloadRetries,
    )

    suspend fun requestRawWithId(
        id: RequestId?,
        method: String,
        params: JsonElement? = null,
        timeoutMs: Long = defaultTimeoutMs,
        maxOverloadRetries: Int = 3,
    ): JsonElement {
        var attempt = 0
        while (true) {
            val activeId = if (attempt == 0 && id != null) id else RequestId.Number(idCounter.getAndIncrement())
            val deferred = CompletableDeferred<JsonElement>()
            pending[activeId] = deferred
            try {
                transport.send(RpcMessage.Request(id = activeId, method = method, params = params))
                return withTimeout(timeoutMs) { deferred.await() }
            } catch (rpcErr: CodexRpcException) {
                pending.remove(activeId)
                if (rpcErr.isOverloaded && attempt < maxOverloadRetries) {
                    attempt++
                    delay(120L * (1L shl attempt))
                    continue
                }
                throw rpcErr
            } catch (t: Throwable) {
                pending.remove(activeId)
                throw t
            }
        }
    }

    suspend fun <P, R> request(
        method: String,
        params: P,
        paramsSerializer: SerializationStrategy<P>,
        resultDeserializer: DeserializationStrategy<R>,
        timeoutMs: Long = defaultTimeoutMs,
    ): R {
        val paramsElem = CodexWireCodec.json.encodeToJsonElement(paramsSerializer, params)
        val raw = requestRaw(method = method, params = paramsElem, timeoutMs = timeoutMs)
        return CodexWireCodec.json.decodeFromJsonElement(resultDeserializer, raw)
    }

    suspend fun notify(method: String, params: JsonElement? = null) {
        transport.send(RpcMessage.Notification(method = method, params = params))
    }

    suspend fun respondToServer(id: RequestId, result: JsonElement = JsonObject(emptyMap())) {
        transport.send(RpcMessage.Response(id = id, result = result))
    }

    suspend fun rejectServerRequest(id: RequestId, code: Long, message: String) {
        transport.send(
            RpcMessage.Error(
                id = id,
                error = RpcErrorBody(code = code, message = message),
            ),
        )
    }

    /**
     * Perform the official Codex App Server handshake (`initialize` -> `initialized`).
     */
    suspend fun initialize(params: InitializeParams): InitializeResponse {
        val response = request(
            method = CodexMethods.INITIALIZE,
            params = params,
            paramsSerializer = InitializeParams.serializer(),
            resultDeserializer = InitializeResponse.serializer(),
        )
        notify(CodexMethods.INITIALIZED)
        return response
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        pumpJob?.cancel()
        runCatching { transport.close() }
        val err = IllegalStateException("CodexRpcClient closed")
        pending.keys.toList().forEach { id ->
            pending.remove(id)?.completeExceptionally(err)
        }
        scope.cancel()
    }
}
