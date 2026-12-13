package app.codex.models

import android.content.Context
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * Isolated storage, lazy loopback `/v1/responses` SSE gateway lifecycle, and automatic
 * `~/.codex/config.toml` hot-synchronizer for Channel B extended providers.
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

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val mutex = Mutex()
    private val _providers = MutableStateFlow<List<ChannelBProviderForm>>(emptyList())
    val providers: StateFlow<List<ChannelBProviderForm>> = _providers.asStateFlow()

    private val _gatewayState = MutableStateFlow(GatewayState())
    val gatewayState: StateFlow<GatewayState> = _gatewayState.asStateFlow()

    private var gatewayProcess: Process? = null
    private var gatewayPid: Int = -1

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
            current.entries.mapNotNull { (id, v) ->
                (v as? JsonObject)?.let { ChannelBProviderForm.fromJson(id, it) }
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
            current.entries.mapNotNull { (id, v) ->
                (v as? JsonObject)?.let { ChannelBProviderForm.fromJson(id, it) }
            }.sortedBy { it.id.lowercase() }
        }
        _providers.value = updated
        if (updated.none { ChannelBApiProtocol.fromWire(it.api).requiresGateway }) {
            stopGatewayLocked()
        }
    }

    /**
     * Activate a Channel B provider + model in `~/.codex/config.toml` (lazily starting the
     * local loopback `/v1/responses` SSE gateway ONLY if the provider's protocol requires translation).
     */
    suspend fun activateModel(
        context: Context,
        provider: ChannelBProviderForm,
        modelId: String,
    ): Result<String> = mutex.withLock {
        runCatching {
            val proto = ChannelBApiProtocol.fromWire(provider.api)
            val codexProviderId = codexProviderIdFor(provider.id)
            if (proto.requiresGateway) {
                ensureGatewayRunningLocked(context)
            }
            withContext(Dispatchers.IO) {
                syncProviderToCodexConfig(context, provider.id, provider)
                val codexHome = runtimePaths(context).layout().hostCodexHome
                CodexConfigBootstrapper.upsertRootString(codexHome, "model_provider", codexProviderId)
                CodexConfigBootstrapper.upsertRootString(codexHome, "model", modelId)
            }
            codexProviderId
        }
    }

    suspend fun stopGateway() = mutex.withLock {
        stopGatewayLocked()
    }

    fun codexProviderIdFor(providerId: String): String {
        val sanitized = providerId.trim().lowercase().replace(Regex("[^a-z0-9_]"), "_")
        return if (sanitized.startsWith(MANAGED_PREFIX)) sanitized else "$MANAGED_PREFIX$sanitized"
    }

    private suspend fun ensureGatewayRunningLocked(context: Context): GatewayState {
        val current = _gatewayState.value
        if (current.running && current.port != null && gatewayProcess?.isAlive == true) {
            return current
        }
        stopGatewayLocked()

        val app = context.applicationContext
        val paths = runtimePaths(app)
        val system = RuntimePreferences.get(app).selectedSystem
        val engine = RuntimePreferences.get(app).selectedEngine
        val layout = paths.layoutFor(system)

        // Stage gateway JS files into guest directory (small ~18 KiB total).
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

        val port = ServerSocket(0, 1, InetSocketAddress("127.0.0.1", 0).address).use { it.localPort }
        val token = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val guestConfigPath = "${layout.guestCodexHome}/$DIR_NAME/$PROVIDERS_FILE"
        val guestServerJs = "${layout.guestGatewayDir}/server.mjs"
        val extraEnv = mapOf(
            "CODEX_GATEWAY_PORT" to port.toString(),
            "CODEX_GATEWAY_TOKEN" to token,
            "CODEX_GATEWAY_CONFIG" to guestConfigPath,
        )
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
                    engine = engine,
                    guestArgv = guestArgv,
                    cwd = layout.guestGatewayDir,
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
        builder.redirectErrorStream(true)

        val proc = PersistentProcessSpawner.start(builder)
        gatewayProcess = proc
        gatewayPid = runCatching {
            val f = proc.javaClass.getDeclaredField("pid")
            f.isAccessible = true
            f.getInt(proc)
        }.getOrDefault(-1)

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

        if (!ready) {
            stopGatewayLocked()
            val err = "Channel B loopback /v1/responses gateway failed to start on 127.0.0.1:$port"
            Log.w(TAG, err)
            _gatewayState.value = GatewayState(running = false, error = err)
            error(err)
        }

        val state = GatewayState(running = true, port = port, token = token, error = null)
        _gatewayState.value = state
        return state
    }

    private fun stopGatewayLocked() {
        val pid = gatewayPid
        gatewayPid = -1
        runCatching { gatewayProcess?.destroy() }
        if (pid > 0) runCatching { GuestTreeReaper.reap(pid) }
        gatewayProcess = null
        _gatewayState.value = GatewayState(running = false)
    }

    private fun syncProviderToCodexConfig(context: Context, providerId: String, form: ChannelBProviderForm) {
        val codexHome = runtimePaths(context).layout().hostCodexHome
        val configFile = CodexConfigBootstrapper.ensureReady(codexHome)
        val proto = ChannelBApiProtocol.fromWire(form.api)
        val codexId = codexProviderIdFor(providerId)
        val gw = _gatewayState.value

        val effectiveBaseUrl = if (proto.requiresGateway && gw.port != null) {
            "http://127.0.0.1:${gw.port}/p/$providerId/v1"
        } else {
            form.baseUrl.trim()
        }
        if (effectiveBaseUrl.isBlank()) return

        val displayName = form.name.ifBlank { providerId }
        val entries = mutableListOf(
            "name" to "\"${CodexConfigBootstrapper.escapeTomlString(displayName)}\"",
            "base_url" to "\"${CodexConfigBootstrapper.escapeTomlString(effectiveBaseUrl)}\"",
            "wire_api" to "\"responses\"",
        )
        if (proto.requiresGateway && !gw.token.isNullOrBlank()) {
            entries += "http_headers" to """{ Authorization = "Bearer ${gw.token}" }"""
        } else if (form.apiKey.isNotBlank()) {
            entries += "http_headers" to """{ Authorization = "Bearer ${CodexConfigBootstrapper.escapeTomlString(form.apiKey.trim())}" }"""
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

    private fun runtimePaths(context: Context): RuntimePaths {
        val app = context.applicationContext
        return RuntimePaths(
            filesDir = app.filesDir,
            nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
            systemOverride = RuntimePreferences.get(app).selectedSystem,
        )
    }
}
