package app.codex.models

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import app.codex.core.runtime.CodexConfigBootstrapper
import app.codex.core.runtime.GuestCommandLine
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.GuestTreeReaper
import app.codex.core.runtime.PersistentProcessSpawner
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxEnvironment
import app.codex.protocol.ConfigEdit
import app.codex.protocol.MergeStrategy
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Isolated storage, lazy loopback `/v1/responses` SSE gateway lifecycle, and automatic
 * `~/.codex/config.toml` + live `config/batchWrite` hot-synchronizer for Channel B
 * extended providers.
 *
 * Isolation guarantees:
 *  - Channel B credentials live strictly in `<codexHome>/channel-b/providers.json` (0600)
 *    and NEVER touch Channel A's `auth.json`.
 *  - Zero Node.js process is ever started unless a Channel B non-Responses provider is
 *    actively synced/used.
 */
object ChannelBRepository {

    private const val TAG = "ChannelBRepository"
    private const val DIR_NAME = "channel-b"
    private const val PROVIDERS_FILE = "providers.json"
    private const val MANAGED_PREFIX = "cb_"

    data class GatewayState(
        val running: Boolean = false,
        val port: Int? = null,
        val token: String? = null,
        val error: String? = null,
    )

    data class ActivationResult(
        val codexProviderId: String,
        val modelId: String,
        val configEdits: List<ConfigEdit>,
    )

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _providers = MutableStateFlow<List<ChannelBProviderForm>>(emptyList())
    val providers: StateFlow<List<ChannelBProviderForm>> = _providers.asStateFlow()

    private val _gatewayState = MutableStateFlow(GatewayState())
    val gatewayState: StateFlow<GatewayState> = _gatewayState.asStateFlow()

    private var gatewayProcess: Process? = null
    private var gatewayPid: Int = -1
    private var gatewayDrainJob: Job? = null
    private val gatewayLogs = CopyOnWriteArrayList<String>()

    fun configFile(context: Context): File {
        val paths = runtimePaths(context)
        val codexHome = paths.layout().hostCodexHome
        return File(File(codexHome, DIR_NAME), PROVIDERS_FILE)
    }

    suspend fun load(context: Context): List<ChannelBProviderForm> = withContext(Dispatchers.IO) {
        val file = configFile(context)
        if (!file.isFile) {
            _providers.value = emptyList()
            return@withContext emptyList()
        }
        val list = runCatching {
            val root = json.parseToJsonElement(file.readText()).jsonObject
            val provs = root["providers"] as? JsonObject ?: JsonObject(emptyMap())
            provs.entries.mapNotNull { (id, v) ->
                val obj = v as? JsonObject ?: return@mapNotNull null
                ChannelBProviderForm.fromJson(id, obj)
            }.sortedBy { it.id.lowercase() }
        }.getOrDefault(emptyList())
        _providers.value = list
        list
    }

    suspend fun saveProvider(
        context: Context,
        form: ChannelBProviderForm,
        originalId: String? = null,
    ): Result<ChannelBProviderForm> = mutex.withLock {
        val serialized = form.toJson()
        if (serialized is ChannelBProviderForm.SaveResult.Invalid) {
            return Result.failure(IllegalArgumentException(serialized.message))
        }
        val payloadObj = (serialized as ChannelBProviderForm.SaveResult.Ok).json
        val cleanId = form.id.trim()
        val updated = withContext(Dispatchers.IO) {
            val current = readRawMap(context).toMutableMap()
            if (!originalId.isNullOrBlank() && originalId != cleanId) {
                current.remove(originalId)
                removeFromCodexConfig(context, originalId)
            }
            current[cleanId] = payloadObj
            writeRawMap(context, current)
            syncProviderToCodexConfig(context, cleanId, form)
            current.entries.map { (id, obj) ->
                ChannelBProviderForm.fromJson(id, obj)
            }.sortedBy { it.id.lowercase() }
        }
        _providers.value = updated
        Result.success(form.copy(id = cleanId))
    }

    suspend fun deleteProvider(context: Context, providerId: String) = mutex.withLock {
        val updated = withContext(Dispatchers.IO) {
            val current = readRawMap(context).toMutableMap()
            current.remove(providerId)
            writeRawMap(context, current)
            removeFromCodexConfig(context, providerId)
            current.entries.map { (id, obj) ->
                ChannelBProviderForm.fromJson(id, obj)
            }.sortedBy { it.id.lowercase() }
        }
        _providers.value = updated
        if (updated.none { ChannelBApiProtocol.fromWire(it.api).requiresGateway }) {
            stopGatewayLocked()
        }
    }

    suspend fun exportRawProvidersMap(context: Context): Map<String, JsonObject> = withContext(Dispatchers.IO) {
        readRawMap(context)
    }

    /**
     * Bulk import or replace Channel B `providers.json` (JSON/JSONC compatible with `models.json`),
     * automatically enriching any omitted model capabilities from [ChannelBCatalog] and hot-syncing
     * every imported provider to `~/.codex/config.toml`.
     */
    suspend fun importProvidersJson(
        context: Context,
        incomingProviders: Map<String, JsonObject>,
        mergeExisting: Boolean,
    ): Result<List<ChannelBProviderForm>> = mutex.withLock {
        runCatching {
            val updated = withContext(Dispatchers.IO) {
                val current = if (mergeExisting) readRawMap(context).toMutableMap() else LinkedHashMap()
                for ((id, rawObj) in incomingProviders) {
                    val cleanId = id.trim()
                    if (cleanId.isEmpty()) continue
                    val parsed = ChannelBProviderForm.fromJson(cleanId, rawObj)
                    // Silently enrich any omitted capabilities using 4-tier catalog match without overwriting user values
                    val enrichedModels = parsed.models.map { m ->
                        val ref = ChannelBCatalog.defaultIndex.find(m.id, providerId = cleanId, api = parsed.api)
                            ?.toModelForm(overrideId = m.id)
                        if (ref != null) ChannelBProviderForm.enrichModel(m, ref).first else m
                    }
                    val enrichedForm = parsed.copy(models = enrichedModels)
                    val saved = enrichedForm.toJson()
                    if (saved is ChannelBProviderForm.SaveResult.Ok) {
                        current[cleanId] = saved.json
                        syncProviderToCodexConfig(context, cleanId, enrichedForm)
                    } else {
                        current[cleanId] = rawObj
                    }
                }
                writeRawMap(context, current)
                current.entries.map { (id, obj) ->
                    ChannelBProviderForm.fromJson(id, obj)
                }.sortedBy { it.id.lowercase() }
            }
            _providers.value = updated
            updated
        }
    }

    /**
     * Called by `CodexAppServerHost.start()` BEFORE launching `codex app-server`.
     *
     * If `config.toml`'s active `model_provider` is a managed `cb_*` provider that needs
     * the loopback SSE translation gateway, this starts the gateway lazily on-demand and
     * refreshes `[model_providers.cb_<id>]` with the fresh live port & token BEFORE
     * `codex app-server` reads `config.toml`.
     *
     * Zero Node.js process is ever started when Channel A is active.
     */
    suspend fun ensureActiveGatewaySyncedForBoot(
        context: Context,
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
    ) = mutex.withLock {
        val codexHome = paths.layoutFor(system).hostCodexHome
        val activeProviderId = withContext(Dispatchers.IO) {
            CodexConfigBootstrapper.readRootString(codexHome, "model_provider")
        } ?: return@withLock
        if (!activeProviderId.startsWith(MANAGED_PREFIX)) return@withLock

        val loaded = withContext(Dispatchers.IO) {
            val file = File(File(codexHome, DIR_NAME), PROVIDERS_FILE)
            if (!file.isFile) return@withContext emptyList<ChannelBProviderForm>()
            runCatching {
                val root = json.parseToJsonElement(file.readText()).jsonObject
                val provs = root["providers"] as? JsonObject ?: return@runCatching emptyList()
                provs.entries.mapNotNull { (id, v) ->
                    (v as? JsonObject)?.let { ChannelBProviderForm.fromJson(id, it) }
                }
            }.getOrDefault(emptyList())
        }
        if (loaded.isNotEmpty()) _providers.value = loaded

        val match = loaded.firstOrNull { codexProviderIdFor(it.id) == activeProviderId } ?: return@withLock
        val proto = ChannelBApiProtocol.fromWire(match.api)
        if (!proto.requiresGateway) return@withLock

        runCatching {
            ensureGatewayRunningLocked(context, pathsOverride = paths, systemOverride = system, engineOverride = engine)
            withContext(Dispatchers.IO) {
                syncProviderToCodexConfig(context, match.id, match, codexHomeOverride = codexHome)
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to pre-warm Channel B gateway for $activeProviderId", err)
        }
    }

    /**
     * Activate a Channel B provider + model in `~/.codex/config.toml` (lazily starting the
     * local loopback `/v1/responses` SSE gateway ONLY if the provider's protocol requires translation)
     * and return exact [ConfigEdit] batch entries for live `config/batchWrite(reloadUserConfig = true)`.
     */
    suspend fun activateModel(
        context: Context,
        provider: ChannelBProviderForm,
        modelId: String,
    ): Result<ActivationResult> = mutex.withLock {
        runCatching {
            val proto = ChannelBApiProtocol.fromWire(provider.api)
            val codexProviderId = codexProviderIdFor(provider.id)
            if (proto.requiresGateway) {
                ensureGatewayRunningLocked(context)
            }
            val providerTableJson = buildProviderJsonObject(provider.id, provider)
            withContext(Dispatchers.IO) {
                syncProviderToCodexConfig(context, provider.id, provider)
                val codexHome = runtimePaths(context).layout().hostCodexHome
                CodexConfigBootstrapper.upsertRootString(codexHome, "model_provider", codexProviderId)
                CodexConfigBootstrapper.upsertRootString(codexHome, "model", modelId)
            }
            val edits = listOf(
                ConfigEdit(
                    keyPath = "model_providers.$codexProviderId",
                    value = providerTableJson,
                    mergeStrategy = MergeStrategy.Replace,
                ),
                ConfigEdit(
                    keyPath = "model_provider",
                    value = JsonPrimitive(codexProviderId),
                    mergeStrategy = MergeStrategy.Replace,
                ),
                ConfigEdit(
                    keyPath = "model",
                    value = JsonPrimitive(modelId),
                    mergeStrategy = MergeStrategy.Replace,
                ),
            )
            ActivationResult(
                codexProviderId = codexProviderId,
                modelId = modelId,
                configEdits = edits,
            )
        }
    }

    suspend fun stopGateway() = mutex.withLock {
        stopGatewayLocked()
    }

    fun codexProviderIdFor(providerId: String): String {
        val sanitized = providerId.trim().lowercase().replace(Regex("[^a-z0-9_]"), "_")
        return if (sanitized.startsWith(MANAGED_PREFIX)) sanitized else "$MANAGED_PREFIX$sanitized"
    }

    private suspend fun ensureGatewayRunningLocked(
        context: Context,
        pathsOverride: RuntimePaths? = null,
        systemOverride: GuestSystem? = null,
        engineOverride: GuestEngine? = null,
    ): GatewayState {
        val current = _gatewayState.value
        if (current.running && current.port != null && gatewayProcess?.isAlive == true) {
            return current
        }
        stopGatewayLocked()

        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        val system = systemOverride ?: prefs.selectedSystem
        val preferredEngine = engineOverride ?: prefs.selectedEngine
        val paths = pathsOverride ?: runtimePaths(app, system)
        val layout = paths.layoutFor(system)

        // Stage gateway JS files into guest directory (small ~36 KiB total).
        val hostGatewayDir = when (system) {
            GuestSystem.Ubuntu -> File(paths.rootfs, "opt/codex/gateway")
            GuestSystem.Termux -> paths.termux.gatewayDir
        }
        withContext(Dispatchers.IO) {
            hostGatewayDir.mkdirs()
            for (name in listOf("package.json", "translator.mjs", "server.mjs")) {
                app.assets.open("gateway/$name").use { inp ->
                    File(hostGatewayDir, name).outputStream().use { out -> inp.copyTo(out) }
                }
            }
        }

        val enginesToTry: List<GuestEngine> = when (system) {
            GuestSystem.Termux -> listOf(preferredEngine)
            GuestSystem.Ubuntu -> listOf(preferredEngine, GuestEngine.Proot, GuestEngine.Proroot)
                .distinct()
                .filter { isUbuntuEngineAvailable(paths, it) }
                .ifEmpty { listOf(GuestEngine.Proot) }
        }

        val proxyEnv = resolveSystemProxyEnv(app)
        var lastErr = "Channel B loopback /v1/responses gateway failed to start"

        for (candidateEngine in enginesToTry) {
            val port = ServerSocket(0, 1, InetSocketAddress("127.0.0.1", 0).address).use { it.localPort }
            val token = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val guestConfigPath = "${layout.guestCodexHome}/$DIR_NAME/$PROVIDERS_FILE"
            val guestServerJs = "${layout.guestGatewayDir}/server.mjs"
            val extraEnv = buildMap {
                put("CODEX_GATEWAY_PORT", port.toString())
                put("CODEX_GATEWAY_TOKEN", token)
                put("CODEX_GATEWAY_CONFIG", guestConfigPath)
                put("NODE_USE_ENV_PROXY", "1")
                putAll(proxyEnv)
            }
            val guestArgv = listOf(layout.guestNode, guestServerJs)
            val builder = when (system) {
                GuestSystem.Termux -> TermuxEnvironment.configureProcessBuilder(
                    ProcessBuilder(guestArgv),
                    paths = paths.termux,
                    cwd = hostGatewayDir,
                    extraEnv = extraEnv,
                )

                GuestSystem.Ubuntu -> {
                    val argv = GuestCommandLine.buildDirect(
                        paths = paths,
                        engine = candidateEngine,
                        guestArgv = guestArgv,
                        cwd = layout.guestGatewayDir,
                        storage = null,
                        extraEnv = extraEnv,
                    )
                    val env = GuestCommandLine.environment(paths, candidateEngine, extraEnv)
                    ProcessBuilder(argv).apply {
                        directory(GuestCommandLine.hostCwd(paths, candidateEngine).apply { mkdirs() })
                        environment().putAll(env)
                    }
                }
            }
            builder.redirectErrorStream(true)

            val proc = PersistentProcessSpawner.start(builder)
            gatewayProcess = proc
            gatewayPid = runCatching {
                val f = proc.javaClass.getDeclaredField("pid")
                f.isAccessible = true
                f.getInt(proc)
            }.getOrDefault(-1)

            gatewayLogs.clear()
            gatewayDrainJob = scope.launch {
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (gatewayLogs.size >= 40) gatewayLogs.removeAt(0)
                            gatewayLogs.add(line)
                            Log.d(TAG, "[gw] $line")
                        }
                    }
                }
            }

            val deadline = System.currentTimeMillis() + 10_000L
            var ready = false
            while (System.currentTimeMillis() < deadline) {
                if (!proc.isAlive) break
                ready = runCatching {
                    Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", port), 200) }
                    true
                }.getOrDefault(false)
                if (ready) break
                delay(100)
            }

            if (ready) {
                val state = GatewayState(running = true, port = port, token = token, error = null)
                _gatewayState.value = state
                return state
            }

            val tail = gatewayLogs.takeLast(8).joinToString(" | ")
            lastErr = "Gateway failed ($candidateEngine, 127.0.0.1:$port)${if (tail.isNotBlank()) ": $tail" else ""}"
            Log.w(TAG, lastErr)
            stopGatewayLocked()
        }

        _gatewayState.value = GatewayState(running = false, error = lastErr)
        error(lastErr)
    }

    private fun stopGatewayLocked() {
        gatewayDrainJob?.cancel()
        gatewayDrainJob = null
        val pid = gatewayPid
        gatewayPid = -1
        runCatching { gatewayProcess?.destroy() }
        if (pid > 0) runCatching { GuestTreeReaper.reap(pid) }
        gatewayProcess = null
        _gatewayState.value = GatewayState(running = false)
    }

    private fun effectiveEndpointAndHeaders(
        providerId: String,
        form: ChannelBProviderForm,
    ): Triple<String, String?, Map<String, String>> {
        val proto = ChannelBApiProtocol.fromWire(form.api)
        val gw = _gatewayState.value
        val baseUrl = if (proto.requiresGateway && gw.port != null) {
            "http://127.0.0.1:${gw.port}/p/$providerId/v1"
        } else {
            form.baseUrl.trim()
        }
        val bearer = when {
            proto.requiresGateway && !gw.token.isNullOrBlank() -> gw.token
            !proto.requiresGateway && form.apiKey.isNotBlank() && form.authHeader -> form.apiKey.trim()
            else -> null
        }
        val customHeaders = linkedMapOf<String, String>()
        if (!proto.requiresGateway) {
            ChannelBProviderForm.parseHeaders(form.headersText)?.let { customHeaders.putAll(it) }
            if (form.apiKey.isNotBlank() && !form.authHeader) {
                customHeaders["api-key"] = form.apiKey.trim()
            }
        }
        return Triple(baseUrl, bearer, customHeaders)
    }

    private fun buildProviderJsonObject(providerId: String, form: ChannelBProviderForm): JsonObject {
        val (baseUrl, bearer, customHeaders) = effectiveEndpointAndHeaders(providerId, form)
        val displayName = form.name.ifBlank { providerId }
        return buildJsonObject {
            put("name", JsonPrimitive(displayName))
            put("base_url", JsonPrimitive(baseUrl))
            put("wire_api", JsonPrimitive("responses"))
            put("supports_websockets", JsonPrimitive(false))
            put("requires_openai_auth", JsonPrimitive(false))
            if (!bearer.isNullOrBlank()) {
                put("experimental_bearer_token", JsonPrimitive(bearer))
            }
            if (customHeaders.isNotEmpty()) {
                put(
                    "http_headers",
                    buildJsonObject {
                        for ((k, v) in customHeaders) {
                            put(k, JsonPrimitive(v))
                        }
                    },
                )
            }
        }
    }

    private fun syncProviderToCodexConfig(
        context: Context,
        providerId: String,
        form: ChannelBProviderForm,
        codexHomeOverride: File? = null,
    ) {
        val codexHome = codexHomeOverride ?: runtimePaths(context).layout().hostCodexHome
        val configFile = CodexConfigBootstrapper.ensureReady(codexHome)
        val codexId = codexProviderIdFor(providerId)
        val (effectiveBaseUrl, bearer, customHeaders) = effectiveEndpointAndHeaders(providerId, form)
        if (effectiveBaseUrl.isBlank()) return

        val displayName = form.name.ifBlank { providerId }
        val entries = mutableListOf(
            "name" to "\"${CodexConfigBootstrapper.escapeTomlString(displayName)}\"",
            "base_url" to "\"${CodexConfigBootstrapper.escapeTomlString(effectiveBaseUrl)}\"",
            "wire_api" to "\"responses\"",
            "supports_websockets" to "false",
            "requires_openai_auth" to "false",
        )
        if (!bearer.isNullOrBlank()) {
            entries += "experimental_bearer_token" to "\"${CodexConfigBootstrapper.escapeTomlString(bearer)}\""
        }
        if (customHeaders.isNotEmpty()) {
            val inline = customHeaders.entries.joinToString(", ") { (k, v) ->
                "\"${CodexConfigBootstrapper.escapeTomlString(k)}\" = \"${CodexConfigBootstrapper.escapeTomlString(v)}\""
            }
            entries += "http_headers" to "{ $inline }"
        }

        val existing = runCatching { configFile.readText() }.getOrDefault("")
        val updated = CodexConfigBootstrapper.upsertManagedTable(
            existing = existing,
            tableName = "model_providers.$codexId",
            entries = entries,
        )
        configFile.writeText(updated)
    }

    private fun removeFromCodexConfig(context: Context, providerId: String) {
        val codexHome = runtimePaths(context).layout().hostCodexHome
        val configFile = File(codexHome, CodexConfigBootstrapper.CONFIG_FILE_NAME)
        if (!configFile.isFile) return
        val existing = runCatching { configFile.readText() }.getOrDefault("")
        val updated = CodexConfigBootstrapper.removeManagedTable(
            existing = existing,
            tableName = "model_providers.${codexProviderIdFor(providerId)}",
        )
        configFile.writeText(updated)
    }

    private fun readRawMap(context: Context): Map<String, JsonObject> {
        val file = configFile(context)
        if (!file.isFile) return emptyMap()
        return runCatching {
            val root = json.parseToJsonElement(file.readText()).jsonObject
            val provs = root["providers"] as? JsonObject ?: return@runCatching emptyMap()
            provs.entries.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }.toMap()
        }.getOrDefault(emptyMap())
    }

    private fun writeRawMap(context: Context, map: Map<String, JsonObject>) {
        val file = configFile(context)
        file.parentFile?.mkdirs()
        val root = buildJsonObject {
            put("providers", JsonObject(map))
        }
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.writeText(json.encodeToString(JsonObject.serializer(), root))
        tmp.setReadable(false, false)
        tmp.setWritable(false, false)
        tmp.setReadable(true, true)
        tmp.setWritable(true, true)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
    }

    private fun isUbuntuEngineAvailable(paths: RuntimePaths, engine: GuestEngine): Boolean = when (engine) {
        GuestEngine.Tawcroot -> paths.missingTawcrootComponents().isEmpty()
        GuestEngine.Proroot -> paths.missingProrootComponents().isEmpty()
        GuestEngine.Proot -> paths.prootBinary().isFile && paths.prootLoader().isFile
        GuestEngine.Chroot -> false
    }

    internal fun resolveSystemProxyEnv(context: Context): Map<String, String> {
        val cm = runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull()
            ?: return emptyMap()
        val info = runCatching { cm.defaultProxy }.getOrNull() ?: return emptyMap()
        val host = info.host?.takeIf { it.isNotBlank() } ?: return emptyMap()
        val port = info.port
        if (port <= 0) return emptyMap()
        val proxyUrl = "http://$host:$port"
        return mapOf(
            "HTTP_PROXY" to proxyUrl,
            "HTTPS_PROXY" to proxyUrl,
            "http_proxy" to proxyUrl,
            "https_proxy" to proxyUrl,
            "ALL_PROXY" to proxyUrl,
            "NO_PROXY" to "127.0.0.1,localhost,::1",
            "no_proxy" to "127.0.0.1,localhost,::1",
        )
    }

    private fun runtimePaths(context: Context, systemOverride: GuestSystem? = null): RuntimePaths {
        val app = context.applicationContext
        return RuntimePaths(
            filesDir = app.filesDir,
            nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
            systemOverride = systemOverride ?: RuntimePreferences.get(app).selectedSystem,
        )
    }
}
