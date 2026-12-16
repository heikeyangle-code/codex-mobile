package app.codex.models

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.Log
import app.codex.core.runtime.ChrootCommand
import app.codex.core.runtime.CodexConfigBootstrapper
import app.codex.core.runtime.GuestCommandLine
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.GuestIsolation
import app.codex.core.runtime.GuestTreeReaper
import app.codex.core.runtime.PersistentProcessSpawner
import app.codex.core.runtime.ProrootLaunchHandle
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.RuntimeProcessLease
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxEnvironment
import app.codex.protocol.ConfigEdit
import app.codex.protocol.MergeStrategy
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Isolated Channel B (`@earendil-works/pi-ai@1.10.0`) storage, lazy loopback `/v1/responses`
 * SSE gateway lifecycle, OAuth / API-key credential management, and automatic
 * `~/.codex/config.toml` + `config/batchWrite` synchronizer.
 *
 * Isolation & Routing Contracts:
 *  - ZERO Node.js is ever spawned at boot when Channel A (official Codex native) is active.
 *  - Channel B credentials & configs live strictly inside `<codexHome>/channel-b/{auth.json,models.json,prefs.json}`
 *    and NEVER touch Channel A's `<codexHome>/auth.json`.
 *  - ALL Channel B providers (all 44 built-in Pi-AI providers + OAuth subscriptions + custom `models.json`
 *    providers) route exclusively through the authenticated loopback Pi-AI gateway
 *    (`http://127.0.0.1:<port>/p/<providerId>/v1`) so raw third-party API keys are NEVER written
 *    into `~/.codex/config.toml` and EVERY Codex tool (`function`, `custom`/`apply_patch`, `namespace`,
 *    `web_search`, reasoning round-trip, multimodal) works uniformly across every provider.
 */
object ChannelBRepository {

    private const val TAG = "ChannelBRepository"
    private const val DIR_NAME = "channel-b"
    private const val MODELS_FILE = "models.json"
    private const val LEGACY_PROVIDERS_FILE = "providers.json"
    const val MANAGED_PREFIX = "cb_"
    private val GATEWAY_ASSETS = listOf(
        "package.json",
        "error-classifier.mjs",
        "catalog-builder.mjs",
        "translator.mjs",
        "pi-runtime.mjs",
        "pi-ai.bundle.mjs",
        "server.mjs",
    )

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

    private val _catalog = MutableStateFlow<ChannelBGatewayClient.PiCatalogSnapshot?>(null)
    val catalog: StateFlow<ChannelBGatewayClient.PiCatalogSnapshot?> = _catalog.asStateFlow()

    private val _prefs = MutableStateFlow(ChannelBGatewayClient.PiPrefsSnapshot())
    val prefs: StateFlow<ChannelBGatewayClient.PiPrefsSnapshot> = _prefs.asStateFlow()

    private val _gatewayState = MutableStateFlow(GatewayState())
    val gatewayState: StateFlow<GatewayState> = _gatewayState.asStateFlow()

    private var gatewayProcess: Process? = null
    private var gatewayPid: Int = -1
    private var gatewayStartTime: Long? = null
    private var gatewayProrootHandle: ProrootLaunchHandle? = null
    private var gatewayLeaseDir: File? = null
    private var activeGatewaySystem: GuestSystem? = null
    private var activeGatewayEngine: GuestEngine? = null
    private var requestedGatewayEngine: GuestEngine? = null
    private var lastGatewayPort: Int? = null
    private var lastGatewayToken: String? = null
    private var activeGatewayProxySignature: String? = null
    private var gatewayDrainJob: Job? = null
    private val gatewayLogs = CopyOnWriteArrayList<String>()

    private data class ProxyProbeCache(
        val key: String,
        val reachable: Boolean,
        val checkedAtMs: Long,
    )

    @Volatile
    private var proxyProbeCache: ProxyProbeCache? = null
    private const val PROXY_CACHE_TTL_MS = 15_000L
    private const val ASSETS_STAMP_FILE = ".gateway-assets.stamp"

    fun channelBDir(context: Context): File =
        File(runtimePaths(context).layout().hostCodexHome, DIR_NAME)

    fun configFile(context: Context): File {
        val dir = channelBDir(context)
        val modern = File(dir, MODELS_FILE)
        val legacy = File(dir, LEGACY_PROVIDERS_FILE)
        return if (modern.isFile || !legacy.isFile) modern else legacy
    }

    suspend fun load(context: Context): List<ChannelBProviderForm> = withContext(Dispatchers.IO) {
        val list = readRawMap(context).entries.map { (id, obj) ->
            ChannelBProviderForm.fromJson(id, obj)
        }.sortedBy { it.id.lowercase() }
        _providers.value = list
        list
    }

    /**
     * Lazily boots the local `@earendil-works/pi-ai@1.10.0` gateway (if not already running)
     * and fetches the live 44-provider / 1,689-model catalog + `auth.json` status + `prefs.json`.
     */
    suspend fun ensureGatewayAndCatalog(context: Context): Result<ChannelBGatewayClient.PiCatalogSnapshot> =
        mutex.withLock {
            runCatching {
                val gw = ensureGatewayRunningLocked(context)
                val port = gw.port ?: error("Gateway port unavailable")
                val token = gw.token.orEmpty()
                val snap = ChannelBGatewayClient.fetchCatalog(port, token)
                _catalog.value = snap
                _prefs.value = snap.prefs
                val forms = runCatching {
                    ChannelBGatewayClient.fetchModelsConfig(port, token).entries.map { (id, obj) ->
                        ChannelBProviderForm.fromJson(id, obj)
                    }.sortedBy { it.id.lowercase() }
                }.getOrElse {
                    readRawMap(context).entries.map { (id, obj) -> ChannelBProviderForm.fromJson(id, obj) }
                        .sortedBy { it.id.lowercase() }
                }
                _providers.value = forms
                snap
            }
        }

    suspend fun refreshCatalogIfRunning(context: Context): ChannelBGatewayClient.PiCatalogSnapshot? {
        val gw = _gatewayState.value
        if (!gw.running || gw.port == null || gatewayProcess?.isAlive != true) return _catalog.value
        return runCatching {
            val snap = ChannelBGatewayClient.fetchCatalog(gw.port, gw.token.orEmpty())
            _catalog.value = snap
            _prefs.value = snap.prefs
            snap
        }.getOrNull()
    }

    suspend fun saveApiKey(context: Context, providerId: String, apiKey: String): Result<ChannelBGatewayClient.PiCatalogSnapshot> =
        mutex.withLock {
            runCatching {
                val gw = ensureGatewayRunningLocked(context)
                val port = gw.port ?: error("Gateway port unavailable")
                val token = gw.token.orEmpty()
                ChannelBGatewayClient.setApiKey(port, token, providerId.trim(), apiKey.trim())
                val snap = ChannelBGatewayClient.fetchCatalog(port, token)
                _catalog.value = snap
                _prefs.value = snap.prefs
                snap
            }
        }

    suspend fun logoutProvider(context: Context, providerId: String): Result<ChannelBGatewayClient.PiCatalogSnapshot> =
        mutex.withLock {
            runCatching {
                val gw = ensureGatewayRunningLocked(context)
                val port = gw.port ?: error("Gateway port unavailable")
                val token = gw.token.orEmpty()
                ChannelBGatewayClient.logout(port, token, providerId.trim())
                val snap = ChannelBGatewayClient.fetchCatalog(port, token)
                _catalog.value = snap
                _prefs.value = snap.prefs
                snap
            }
        }

    suspend fun startOAuth(context: Context, providerId: String): Result<ChannelBGatewayClient.PiOAuthSession> =
        mutex.withLock {
            runCatching {
                val gw = ensureGatewayRunningLocked(context)
                ChannelBGatewayClient.startOAuth(gw.port ?: error("Gateway unavailable"), gw.token.orEmpty(), providerId)
            }
        }

    suspend fun pollOAuth(loginId: String): Result<ChannelBGatewayClient.PiOAuthSession> = runCatching {
        val gw = _gatewayState.value
        val port = gw.port ?: error("Gateway unavailable")
        ChannelBGatewayClient.getOAuthStatus(port, gw.token.orEmpty(), loginId)
    }

    suspend fun submitOAuthPrompt(loginId: String, value: String): Result<ChannelBGatewayClient.PiOAuthSession> =
        runCatching {
            val gw = _gatewayState.value
            val port = gw.port ?: error("Gateway unavailable")
            ChannelBGatewayClient.submitOAuthPrompt(port, gw.token.orEmpty(), loginId, value)
        }

    suspend fun cancelOAuth(loginId: String): Result<ChannelBGatewayClient.PiOAuthSession> = runCatching {
        val gw = _gatewayState.value
        val port = gw.port ?: error("Gateway unavailable")
        ChannelBGatewayClient.cancelOAuth(port, gw.token.orEmpty(), loginId)
    }

    suspend fun updatePrefs(
        context: Context,
        scopedModels: List<String>? = null,
        modelThinkingLevels: Map<String, String>? = null,
        cacheRetention: String? = null,
    ): Result<ChannelBGatewayClient.PiPrefsSnapshot> = mutex.withLock {
        runCatching {
            val gw = ensureGatewayRunningLocked(context)
            val updated = ChannelBGatewayClient.updatePrefs(
                port = gw.port ?: error("Gateway unavailable"),
                token = gw.token.orEmpty(),
                scopedModels = scopedModels,
                modelThinkingLevels = modelThinkingLevels,
                cacheRetention = cacheRetention,
            )
            _prefs.value = updated
            _catalog.value = _catalog.value?.copy(prefs = updated)
            updated
        }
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
        runCatching {
            val gw = _gatewayState.value
            if (gw.running && gw.port != null && gatewayProcess?.isAlive == true) {
                if (!originalId.isNullOrBlank() && originalId != cleanId) {
                    runCatching { ChannelBGatewayClient.removeProviderConfig(gw.port, gw.token.orEmpty(), originalId) }
                    withContext(Dispatchers.IO) { removeFromCodexConfig(context, originalId) }
                }
                ChannelBGatewayClient.setProviderConfig(gw.port, gw.token.orEmpty(), cleanId, payloadObj)
                val snap = ChannelBGatewayClient.fetchCatalog(gw.port, gw.token.orEmpty())
                _catalog.value = snap
                _prefs.value = snap.prefs
                val updated = ChannelBGatewayClient.fetchModelsConfig(gw.port, gw.token.orEmpty()).entries.map { (id, obj) ->
                    ChannelBProviderForm.fromJson(id, obj)
                }.sortedBy { it.id.lowercase() }
                _providers.value = updated
            } else {
                val updated = withContext(Dispatchers.IO) {
                    val current = readRawMap(context).toMutableMap()
                    if (!originalId.isNullOrBlank() && originalId != cleanId) {
                        current.remove(originalId)
                        removeFromCodexConfig(context, originalId)
                    }
                    current[cleanId] = payloadObj
                    writeRawMap(context, current)
                    current.entries.map { (id, obj) -> ChannelBProviderForm.fromJson(id, obj) }
                        .sortedBy { it.id.lowercase() }
                }
                _providers.value = updated
            }
            form.copy(id = cleanId)
        }
    }

    suspend fun deleteProvider(context: Context, providerId: String) = mutex.withLock {
        val gw = _gatewayState.value
        if (gw.running && gw.port != null && gatewayProcess?.isAlive == true) {
            runCatching { ChannelBGatewayClient.removeProviderConfig(gw.port, gw.token.orEmpty(), providerId) }
            runCatching {
                val snap = ChannelBGatewayClient.fetchCatalog(gw.port, gw.token.orEmpty())
                _catalog.value = snap
                _prefs.value = snap.prefs
            }
        }
        val updated = withContext(Dispatchers.IO) {
            val current = readRawMap(context).toMutableMap()
            current.remove(providerId)
            writeRawMap(context, current)
            removeFromCodexConfig(context, providerId)
            current.entries.map { (id, obj) -> ChannelBProviderForm.fromJson(id, obj) }
                .sortedBy { it.id.lowercase() }
        }
        _providers.value = updated
    }

    suspend fun exportRawProvidersMap(context: Context): Map<String, JsonObject> = withContext(Dispatchers.IO) {
        val gw = _gatewayState.value
        if (gw.running && gw.port != null && gatewayProcess?.isAlive == true) {
            runCatching { ChannelBGatewayClient.fetchModelsConfig(gw.port, gw.token.orEmpty()) }.getOrElse { readRawMap(context) }
        } else {
            readRawMap(context)
        }
    }

    suspend fun importProvidersJson(
        context: Context,
        incomingProviders: Map<String, JsonObject>,
        mergeExisting: Boolean,
    ): Result<List<ChannelBProviderForm>> = mutex.withLock {
        runCatching {
            val merged = withContext(Dispatchers.IO) {
                val current = if (mergeExisting) readRawMap(context).toMutableMap() else LinkedHashMap()
                for ((id, rawObj) in incomingProviders) {
                    val cleanId = id.trim()
                    if (cleanId.isEmpty()) continue
                    val parsed = ChannelBProviderForm.fromJson(cleanId, rawObj)
                    val enrichedModels = parsed.models.map { m ->
                        val ref = ChannelBCatalog.defaultIndex.find(m.id, providerId = cleanId, api = parsed.api)
                            ?.toModelForm(overrideId = m.id)
                        if (ref != null) ChannelBProviderForm.enrichModel(m, ref).first else m
                    }
                    val saved = parsed.copy(models = enrichedModels).toJson()
                    current[cleanId] = if (saved is ChannelBProviderForm.SaveResult.Ok) saved.json else rawObj
                }
                writeRawMap(context, current)
                current
            }
            val gw = _gatewayState.value
            if (gw.running && gw.port != null && gatewayProcess?.isAlive == true) {
                runCatching {
                    ChannelBGatewayClient.setModelsConfig(gw.port, gw.token.orEmpty(), merged)
                    val snap = ChannelBGatewayClient.fetchCatalog(gw.port, gw.token.orEmpty())
                    _catalog.value = snap
                    _prefs.value = snap.prefs
                }
            }
            val list = merged.entries.map { (id, obj) -> ChannelBProviderForm.fromJson(id, obj) }
                .sortedBy { it.id.lowercase() }
            _providers.value = list
            list
        }
    }

    /**
     * Called by `CodexAppServerHost.start()` BEFORE launching `codex app-server`.
     * Starts the local Pi-AI gateway ONLY when `config.toml`'s active `model_provider` is `cb_*`,
     * refreshing `[model_providers.cb_<id>]` with the fresh live loopback port & bearer token.
     * ZERO Node.js is ever started when Channel A is active.
     */
    suspend fun ensureActiveGatewaySyncedForBoot(
        context: Context,
        paths: RuntimePaths,
        system: GuestSystem,
        engine: GuestEngine,
    ) = mutex.withLock {
        val codexHome = paths.layoutFor(system).hostCodexHome
        val activeCodexProviderId = withContext(Dispatchers.IO) {
            CodexConfigBootstrapper.readRootString(codexHome, "model_provider")
        } ?: return@withLock
        if (!activeCodexProviderId.startsWith(MANAGED_PREFIX)) return@withLock

        runCatching {
            val gw = ensureGatewayRunningLocked(context, pathsOverride = paths, systemOverride = system, engineOverride = engine)
            val port = gw.port ?: return@runCatching
            val token = gw.token.orEmpty()
            val snap = runCatching { ChannelBGatewayClient.fetchCatalog(port, token) }.getOrNull()
            if (snap != null) {
                _catalog.value = snap
                _prefs.value = snap.prefs
            }
            val piProviderId = snap?.providers?.firstOrNull { codexProviderIdFor(it.id) == activeCodexProviderId }?.id
                ?: activeCodexProviderId.removePrefix(MANAGED_PREFIX)
            val displayName = snap?.providers?.firstOrNull { it.id == piProviderId }?.name ?: piProviderId
            withContext(Dispatchers.IO) {
                syncGatewayProviderToCodexConfig(
                    context = context,
                    providerId = piProviderId,
                    displayName = displayName,
                    port = port,
                    token = token,
                    codexHomeOverride = codexHome,
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to pre-warm Channel B Pi-AI gateway for $activeCodexProviderId", err)
        }
    }

    /**
     * Ensures the local loopback Pi-AI gateway is running and refreshes `[model_providers.<cb_id>]`
     * with the live ephemeral port & bearer token without changing the global default `model_provider`.
     * Used when resuming or sending on an existing Channel B (`cb_*`) thread after a Channel A boot
     * or gateway restart.
     */
    suspend fun ensureProviderGatewayReady(
        context: Context,
        codexProviderId: String,
    ): Result<List<ConfigEdit>> = mutex.withLock {
        val cleanCodexId = codexProviderId.trim()
        if (!cleanCodexId.startsWith(MANAGED_PREFIX, ignoreCase = true)) {
            return@withLock Result.success(emptyList())
        }
        runCatching {
            val gw = ensureGatewayRunningLocked(context)
            val port = gw.port ?: error("Channel B Pi-AI gateway port unavailable")
            val token = gw.token.orEmpty()
            val snap = _catalog.value ?: runCatching { ChannelBGatewayClient.fetchCatalog(port, token) }.getOrNull()?.also {
                _catalog.value = it
                _prefs.value = it.prefs
            }
            val piProviderId = snap?.providers?.firstOrNull { codexProviderIdFor(it.id).equals(cleanCodexId, ignoreCase = true) }?.id
                ?: _providers.value.firstOrNull { codexProviderIdFor(it.id).equals(cleanCodexId, ignoreCase = true) }?.id
                ?: cleanCodexId.removePrefix(MANAGED_PREFIX)
            val displayName = snap?.providers?.firstOrNull { it.id == piProviderId }?.name
                ?: _providers.value.firstOrNull { it.id == piProviderId }?.name?.ifBlank { piProviderId }
                ?: piProviderId
            val providerTableJson = buildGatewayProviderJsonObject(piProviderId, displayName, port, token)
            withContext(Dispatchers.IO) {
                syncGatewayProviderToCodexConfig(
                    context = context,
                    providerId = piProviderId,
                    displayName = displayName,
                    port = port,
                    token = token,
                )
            }
            listOf(
                ConfigEdit(
                    keyPath = "model_providers.$cleanCodexId",
                    value = providerTableJson,
                    mergeStrategy = MergeStrategy.Replace,
                ),
            )
        }
    }

    /**
     * Activate ANY Channel B Pi-AI provider + model (built-in OAuth/API-key or custom `models.json`).
     * Always routes through the authenticated loopback Pi-AI gateway (`http://127.0.0.1:<port>/p/<id>/v1`).
     */
    suspend fun activatePiModel(
        context: Context,
        providerId: String,
        providerDisplayName: String,
        modelId: String,
    ): Result<ActivationResult> = mutex.withLock {
        runCatching {
            val cleanProviderId = providerId.trim()
            val cleanModelId = modelId.trim()
            val codexProviderId = codexProviderIdFor(cleanProviderId)
            val gw = ensureGatewayRunningLocked(context)
            val port = gw.port ?: error("Channel B Pi-AI gateway port unavailable")
            val token = gw.token.orEmpty()
            val displayName = providerDisplayName.ifBlank { cleanProviderId }
            val providerTableJson = buildGatewayProviderJsonObject(cleanProviderId, displayName, port, token)
            withContext(Dispatchers.IO) {
                syncGatewayProviderToCodexConfig(
                    context = context,
                    providerId = cleanProviderId,
                    displayName = displayName,
                    port = port,
                    token = token,
                )
                val codexHome = runtimePaths(context).layout().hostCodexHome
                CodexConfigBootstrapper.upsertRootString(codexHome, "model_provider", codexProviderId)
                CodexConfigBootstrapper.upsertRootString(codexHome, "model", cleanModelId)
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
                    value = JsonPrimitive(cleanModelId),
                    mergeStrategy = MergeStrategy.Replace,
                ),
                ConfigEdit(
                    keyPath = "memories.extract_model",
                    value = JsonPrimitive(cleanModelId),
                    mergeStrategy = MergeStrategy.Replace,
                ),
                ConfigEdit(
                    keyPath = "memories.consolidation_model",
                    value = JsonPrimitive(cleanModelId),
                    mergeStrategy = MergeStrategy.Replace,
                ),
            )
            ActivationResult(
                codexProviderId = codexProviderId,
                modelId = cleanModelId,
                configEdits = edits,
            )
        }
    }

    suspend fun activateModel(
        context: Context,
        provider: ChannelBProviderForm,
        modelId: String,
    ): Result<ActivationResult> = activatePiModel(
        context = context,
        providerId = provider.id,
        providerDisplayName = provider.name.ifBlank { provider.id },
        modelId = modelId,
    )

    suspend fun probeProviderModels(
        context: Context,
        form: ChannelBProviderForm,
    ): Result<ChannelBEndpointProber.ProbeResult> {
        val gw = _gatewayState.value
        if (gw.running && gw.port != null && gatewayProcess?.isAlive == true) {
            val headers = ChannelBProviderForm.parseHeaders(form.headersText).orEmpty()
            val viaGw = runCatching {
                ChannelBGatewayClient.probeViaGateway(
                    port = gw.port,
                    token = gw.token.orEmpty(),
                    providerId = form.id,
                    baseUrl = form.baseUrl,
                    api = form.api,
                    apiKey = form.apiKey,
                    authHeader = form.authHeader,
                    headers = headers,
                )
            }
            if (viaGw.isSuccess) return viaGw
        }
        return ChannelBEndpointProber.probe(
            providerId = form.id,
            baseUrl = form.baseUrl,
            api = form.api,
            apiKey = form.apiKey,
            authHeader = form.authHeader,
            headersText = form.headersText,
        )
    }

    suspend fun stopGateway(clearState: Boolean = false) = mutex.withLock {
        withContext(Dispatchers.IO) {
            stopGatewayLocked(clearState = clearState)
        }
    }

    /**
     * Reconciles a running Channel B gateway after a system network/proxy change or when the
     * winning Ubuntu engine differs from the initial guess. No-op when Channel B is idle.
     */
    suspend fun reconcileRunningGateway(
        context: Context,
        pathsOverride: RuntimePaths? = null,
        systemOverride: GuestSystem? = null,
        engineOverride: GuestEngine? = null,
    ): Boolean = mutex.withLock {
        if (!_gatewayState.value.running && gatewayProcess == null) return@withLock false
        invalidateProxyProbeCache()
        runCatching {
            ensureGatewayRunningLocked(
                context = context.applicationContext,
                pathsOverride = pathsOverride,
                systemOverride = systemOverride,
                engineOverride = engineOverride,
            )
            true
        }.getOrDefault(false)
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
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        val system = systemOverride ?: prefs.selectedSystem
        val preferredEngine = engineOverride ?: prefs.selectedEngine
        val paths = pathsOverride ?: runtimePaths(app, system)
        val layout = paths.layoutFor(system)
        val proxyEnv = withContext(Dispatchers.IO) { resolveSystemProxyEnv(app) }
        val proxySig = proxyEnv["HTTP_PROXY"].orEmpty()

        val current = _gatewayState.value
        val currentPort = current.port
        val sameTarget = activeGatewaySystem == system &&
            (system == GuestSystem.Termux ||
                activeGatewayEngine == preferredEngine ||
                requestedGatewayEngine == preferredEngine)
        if (current.running && currentPort != null && gatewayProcess?.isAlive == true &&
            activeGatewayProxySignature == proxySig && sameTarget
        ) {
            val healthy = withContext(Dispatchers.IO) { isGatewayHealthy(currentPort) }
            if (healthy) return current
            Log.w(TAG, "Channel B gateway on 127.0.0.1:$currentPort failed /healthz; restarting")
        }
        val systemChanged = activeGatewaySystem != null && activeGatewaySystem != system
        if (gatewayProcess?.isAlive == true && (!sameTarget || activeGatewayProxySignature != proxySig)) {
            Log.i(
                TAG,
                "Restarting Channel B gateway (system=${activeGatewaySystem}->$system, " +
                    "engine=${activeGatewayEngine}->$preferredEngine, proxy=$activeGatewayProxySignature->$proxySig)",
            )
        }
        val prevPort = if (systemChanged) null else (current.port ?: lastGatewayPort)
        val prevToken = if (systemChanged) null else (current.token ?: lastGatewayToken)
        withContext(Dispatchers.IO) {
            stopGatewayLocked(clearState = systemChanged)
            GuestTreeReaper.reapOrphanLease(layout.hostLeaseDir, RuntimeProcessLease.ROLE_CHANNEL_B_GATEWAY)
        }

        val hostGatewayDir = when (system) {
            GuestSystem.Ubuntu -> File(paths.rootfs, "opt/codex/gateway")
            GuestSystem.Termux -> paths.termux.gatewayDir
        }
        withContext(Dispatchers.IO) {
            syncGatewayAssetsIfNeeded(app, hostGatewayDir, layout.hostCodexHome)
        }

        val enginesToTry: List<GuestEngine> = when (system) {
            GuestSystem.Termux -> listOf(preferredEngine)
            GuestSystem.Ubuntu -> listOf(preferredEngine, GuestEngine.Proot, GuestEngine.Proroot)
                .distinct()
                .filter { isUbuntuEngineAvailable(paths, it) }
                .ifEmpty { listOf(GuestEngine.Proot) }
        }

        var lastErr = "Channel B Pi-AI loopback gateway failed to start"

        for (candidateEngine in enginesToTry) {
            val port = withContext(Dispatchers.IO) { allocateLoopbackPort(prevPort) }
            val token = prevToken?.takeIf { it.isNotBlank() }
                ?: ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val guestDataDir = "${layout.guestCodexHome}/$DIR_NAME"
            val guestConfigPath = "$guestDataDir/$MODELS_FILE"
            val guestServerJs = "${layout.guestGatewayDir}/server.mjs"
            val launchToken = if (system == GuestSystem.Ubuntu) {
                java.util.UUID.randomUUID().toString()
            } else {
                null
            }
            val extraEnv = buildMap {
                put("CODEX_GATEWAY_PORT", port.toString())
                put("CODEX_GATEWAY_TOKEN", token)
                put("CODEX_GATEWAY_DATA_DIR", guestDataDir)
                put("CODEX_GATEWAY_CONFIG", guestConfigPath)
                put("HOME", layout.guestHome)
                put("NO_PROXY", "127.0.0.1,localhost,::1")
                put("no_proxy", "127.0.0.1,localhost,::1")
                put("NODE_USE_ENV_PROXY", if (proxyEnv.isNotEmpty()) "1" else "0")
                if (launchToken != null) put(ProrootLaunchHandle.TOKEN_ENV, launchToken)
                putAll(proxyEnv)
            }
            val guestArgv = listOf(layout.guestNode, guestServerJs)
            val prorootHandle = if (system == GuestSystem.Ubuntu && candidateEngine == GuestEngine.Proroot) {
                runCatching { ProrootLaunchHandle.arm(paths.prorootTmpDir(), launchToken) }.getOrNull()
            } else {
                null
            }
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
                    GuestIsolation.configureUbuntuProcessBuilder(
                        builder = ProcessBuilder(argv),
                        paths = paths,
                        engine = candidateEngine,
                        extraEnv = extraEnv,
                    )
                }
            }
            builder.redirectErrorStream(true)

            val proc = PersistentProcessSpawner.start(builder)
            val resolvedPid = prorootHandle?.resolveLauncherPid(timeoutMs = 350L, process = proc)
                ?: GuestIsolation.extractProcessPid(proc)
                ?: -1
            val startTime = prorootHandle?.launcherStartTime
                ?: if (resolvedPid > 0) GuestIsolation.readProcStartTime(resolvedPid) else null

            gatewayProcess = proc
            gatewayPid = resolvedPid
            gatewayStartTime = startTime
            gatewayProrootHandle = prorootHandle
            gatewayLeaseDir = layout.hostLeaseDir

            if (resolvedPid > 0) {
                RuntimeProcessLease.write(
                    leaseDir = layout.hostLeaseDir,
                    role = RuntimeProcessLease.ROLE_CHANNEL_B_GATEWAY,
                    record = RuntimeProcessLease.Record(
                        pid = resolvedPid,
                        startTime = startTime,
                        port = port,
                        system = system.name.lowercase(),
                        engine = candidateEngine.name.lowercase(),
                    ),
                )
            }

            gatewayLogs.clear()
            val readyHint = CompletableDeferred<Unit>()
            gatewayDrainJob = scope.launch {
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (gatewayLogs.size >= 40) gatewayLogs.removeAt(0)
                            gatewayLogs.add(line)
                            Log.d(TAG, "[gw] $line")
                            if (!readyHint.isCompleted &&
                                (line.contains("127.0.0.1:$port") || line.contains("listening", ignoreCase = true))
                            ) {
                                readyHint.complete(Unit)
                            }
                        }
                    }
                }
            }

            val deadline = SystemClock.elapsedRealtime() + 14_000L
            var ready = false
            var attempt = 0
            while (SystemClock.elapsedRealtime() < deadline) {
                if (!proc.isAlive) break
                ready = withContext(Dispatchers.IO) { isGatewayHealthy(port, timeoutMs = 220) }
                if (ready) break
                val stepMs = when {
                    attempt < 4 -> 20L
                    attempt < 10 -> 35L
                    attempt < 20 -> 60L
                    else -> 100L
                }
                attempt++
                withTimeoutOrNull(stepMs) { readyHint.await() }
            }

            if (ready) {
                val endpointChanged = prevPort != port || prevToken != token
                lastGatewayPort = port
                lastGatewayToken = token
                activeGatewaySystem = system
                activeGatewayEngine = candidateEngine
                requestedGatewayEngine = preferredEngine
                activeGatewayProxySignature = proxySig
                if (endpointChanged) {
                    withContext(Dispatchers.IO) {
                        refreshAllManagedTablesInConfig(layout.hostCodexHome, port, token)
                    }
                }
                val state = GatewayState(running = true, port = port, token = token, error = null)
                _gatewayState.value = state
                return state
            }

            val tail = gatewayLogs.takeLast(8).joinToString(" | ")
            lastErr = "Gateway failed ($candidateEngine, 127.0.0.1:$port)${if (tail.isNotBlank()) ": $tail" else ""}"
            Log.w(TAG, lastErr)
            withContext(Dispatchers.IO) { stopGatewayLocked(clearState = false) }
        }

        _gatewayState.value = GatewayState(running = false, error = lastErr)
        error(lastErr)
    }

    private fun syncGatewayAssetsIfNeeded(app: Context, hostGatewayDir: File, hostCodexHome: File) {
        hostGatewayDir.mkdirs()
        File(hostCodexHome, DIR_NAME).mkdirs()
        val expectedStamp = buildGatewayAssetStamp(app)
        val stampFile = File(hostGatewayDir, ASSETS_STAMP_FILE)
        val currentStamp = runCatching { stampFile.readText().trim() }.getOrNull()
        val allPresent = currentStamp == expectedStamp &&
            GATEWAY_ASSETS.all { File(hostGatewayDir, it).let { f -> f.isFile && f.length() > 0L } }
        if (allPresent) return
        for (name in GATEWAY_ASSETS) {
            app.assets.open("gateway/$name").use { inp ->
                File(hostGatewayDir, name).outputStream().use { out -> inp.copyTo(out) }
            }
        }
        runCatching { stampFile.writeText("$expectedStamp\n") }
    }

    private fun buildGatewayAssetStamp(app: Context): String {
        val pkg = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
        val lastUpdate = pkg?.lastUpdateTime ?: 0L
        val versionName = pkg?.versionName ?: "0"
        return "$versionName:$lastUpdate:${GATEWAY_ASSETS.size}"
    }

    private fun allocateLoopbackPort(preferredPort: Int?): Int {
        if (preferredPort != null && preferredPort in 1024..65535) {
            val reused = runCatching {
                ServerSocket().use { s ->
                    s.reuseAddress = true
                    s.bind(InetSocketAddress("127.0.0.1", preferredPort), 1)
                    s.localPort
                }
            }.getOrNull()
            if (reused != null) return reused
        }
        return ServerSocket(0, 1, InetSocketAddress("127.0.0.1", 0).address).use { it.localPort }
    }

    private fun isGatewayHealthy(port: Int, timeoutMs: Int = 450): Boolean {
        return runCatching {
            val conn = (URL("http://127.0.0.1:$port/healthz").openConnection(Proxy.NO_PROXY) as HttpURLConnection)
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.instanceFollowRedirects = false
                conn.responseCode == 200
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun refreshAllManagedTablesInConfig(codexHome: File, port: Int, token: String) {
        val configFile = File(codexHome, CodexConfigBootstrapper.CONFIG_FILE_NAME)
        if (!configFile.isFile) return
        val existing = runCatching { configFile.readText() }.getOrNull() ?: return
        val tableRe = Regex("""^\[model_providers\.(cb_[A-Za-z0-9_]+)\]\s*$""", RegexOption.MULTILINE)
        val matches = tableRe.findAll(existing).map { it.groupValues[1] }.distinct().toList()
        if (matches.isEmpty()) return
        var updated = existing
        val baseUrlRe = Regex("""http://127\.0\.0\.1:\d+(/p/[^"\s]+)""")
        for (codexId in matches) {
            val sectionHeader = "[model_providers.$codexId]"
            val start = updated.indexOf(sectionHeader)
            if (start < 0) continue
            val nextHeader = updated.indexOf("\n[", start + sectionHeader.length)
            val end = if (nextHeader >= 0) nextHeader else updated.length
            var section = updated.substring(start, end)
            section = baseUrlRe.replace(section) { m -> "http://127.0.0.1:$port${m.groupValues[1]}" }
            if (token.isNotBlank()) {
                val escapedToken = CodexConfigBootstrapper.escapeTomlString(token)
                section = section.replace(
                    Regex("""^experimental_bearer_token\s*=\s*".*"$""", RegexOption.MULTILINE),
                    "experimental_bearer_token = \"$escapedToken\"",
                )
            }
            updated = updated.substring(0, start) + section + updated.substring(end)
        }
        if (updated != existing) {
            runCatching { configFile.writeText(updated) }
        }
    }

    private fun stopGatewayLocked(clearState: Boolean = false) {
        gatewayDrainJob?.cancel()
        gatewayDrainJob = null
        val proc = gatewayProcess
        val pid = gatewayPid
        val startTime = gatewayStartTime
        val prorootHandle = gatewayProrootHandle
        val leaseDir = gatewayLeaseDir
        gatewayProcess = null
        gatewayPid = -1
        gatewayStartTime = null
        gatewayProrootHandle = null
        gatewayLeaseDir = null
        activeGatewayProxySignature = null
        activeGatewaySystem = null
        activeGatewayEngine = null
        requestedGatewayEngine = null
        GuestTreeReaper.reapProcessSafely(
            process = proc,
            pid = pid,
            expectedStartTime = startTime,
            termTimeoutMs = 1_200L,
            killTimeoutMs = 800L,
        )
        runCatching { prorootHandle?.deleteConfig() }
        if (leaseDir != null) {
            RuntimeProcessLease.clear(leaseDir, RuntimeProcessLease.ROLE_CHANNEL_B_GATEWAY)
        }
        if (clearState) {
            lastGatewayPort = null
            lastGatewayToken = null
            _catalog.value = null
            _providers.value = emptyList()
            _prefs.value = ChannelBGatewayClient.PiPrefsSnapshot()
        }
        _gatewayState.value = GatewayState(running = false)
    }

    private fun buildGatewayProviderJsonObject(
        providerId: String,
        displayName: String,
        port: Int,
        token: String,
    ): JsonObject = buildJsonObject {
        put("name", JsonPrimitive(displayName))
        put("base_url", JsonPrimitive("http://127.0.0.1:$port/p/$providerId/v1"))
        put("model_catalog_url", JsonPrimitive("http://127.0.0.1:$port/p/$providerId/v1/models"))
        put("wire_api", JsonPrimitive("responses"))
        put("supports_websockets", JsonPrimitive(false))
        put("requires_openai_auth", JsonPrimitive(false))
        put("request_max_retries", JsonPrimitive(1))
        put("stream_max_retries", JsonPrimitive(1))
        put("stream_idle_timeout_ms", JsonPrimitive(300_000))
        put("capabilities", buildJsonObject {
            put("external_web_access", JsonPrimitive(true))
        })
        if (token.isNotBlank()) {
            put("experimental_bearer_token", JsonPrimitive(token))
        }
    }

    private fun syncGatewayProviderToCodexConfig(
        context: Context,
        providerId: String,
        displayName: String,
        port: Int,
        token: String,
        codexHomeOverride: File? = null,
    ) {
        val codexHome = codexHomeOverride ?: runtimePaths(context).layout().hostCodexHome
        val configFile = CodexConfigBootstrapper.ensureReady(codexHome)
        val codexId = codexProviderIdFor(providerId)
        val entries = mutableListOf(
            "name" to "\"${CodexConfigBootstrapper.escapeTomlString(displayName)}\"",
            "base_url" to "\"http://127.0.0.1:$port/p/${CodexConfigBootstrapper.escapeTomlString(providerId)}/v1\"",
            "model_catalog_url" to "\"http://127.0.0.1:$port/p/${CodexConfigBootstrapper.escapeTomlString(providerId)}/v1/models\"",
            "wire_api" to "\"responses\"",
            "supports_websockets" to "false",
            "requires_openai_auth" to "false",
            "request_max_retries" to "1",
            "stream_max_retries" to "1",
            "stream_idle_timeout_ms" to "300000",
            "capabilities" to "{ external_web_access = true }",
        )
        if (token.isNotBlank()) {
            entries += "experimental_bearer_token" to "\"${CodexConfigBootstrapper.escapeTomlString(token)}\""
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
            val clean = ChannelBProviderForm.stripJsonComments(file.readText())
            val root = json.parseToJsonElement(clean).jsonObject
            val provs = root["providers"] as? JsonObject ?: return@runCatching emptyMap()
            provs.entries.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }.toMap()
        }.getOrDefault(emptyMap())
    }

    private fun writeRawMap(context: Context, map: Map<String, JsonObject>) {
        val file = File(channelBDir(context), MODELS_FILE)
        file.parentFile?.mkdirs()
        val root = buildJsonObject { put("providers", JsonObject(map)) }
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
        GuestEngine.Chroot -> ChrootCommand.isRootAvailable()
    }

    internal fun resolveSystemProxyEnv(context: Context, forceProbe: Boolean = false): Map<String, String> {
        val cm = runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull()
            ?: return emptyMap()
        val info = runCatching { cm.defaultProxy }.getOrNull() ?: return emptyMap()
        val host = info.host?.takeIf { it.isNotBlank() } ?: return emptyMap()
        val port = info.port
        if (port <= 0) return emptyMap()
        if (!isProxyReachableCached(host, port, forceProbe = forceProbe)) {
            Log.w(TAG, "System proxy $host:$port is unreachable; bypassing proxy for direct connection")
            return emptyMap()
        }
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

    internal fun invalidateProxyProbeCache() {
        proxyProbeCache = null
    }

    private fun isProxyReachableCached(host: String, port: Int, forceProbe: Boolean = false): Boolean {
        val key = "$host:$port"
        val now = SystemClock.elapsedRealtime()
        val cached = proxyProbeCache
        if (!forceProbe && cached != null && cached.key == key && (now - cached.checkedAtMs) < PROXY_CACHE_TTL_MS) {
            return cached.reachable
        }
        val reachable = isProxyReachable(host, port)
        proxyProbeCache = ProxyProbeCache(key = key, reachable = reachable, checkedAtMs = SystemClock.elapsedRealtime())
        return reachable
    }

    private fun isProxyReachable(host: String, port: Int, timeoutMs: Int = 180): Boolean {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
            }
            true
        } catch (_: java.net.ConnectException) {
            // Fast fail on immediate ECONNREFUSED without sleeping.
            false
        } catch (_: Throwable) {
            // Retry once on transient timeout/reset.
            runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), timeoutMs)
                }
                true
            }.getOrDefault(false)
        }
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
