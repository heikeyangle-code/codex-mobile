package app.codex.models

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Loopback HTTP client for the Channel B `@earendil-works/pi-ai@1.10.0` gateway management API (`/_gw/`).
 *
 * Strictly binds to `http://127.0.0.1:<port>` with the ephemeral per-launch bearer token.
 */
object ChannelBGatewayClient {

    data class PiProviderSnapshot(
        val id: String,
        val name: String,
        val builtin: Boolean,
        val configured: Boolean,
        val usingOAuth: Boolean,
        val usingSubscription: Boolean,
        val source: String,
        val offersSubscription: Boolean,
        val offersWebLogin: Boolean,
        val offersApiKey: Boolean,
        val hasAmbientAuth: Boolean,
        val oauthLabel: String,
        val signedInLabel: String,
        val custom: Boolean,
        val overridesBuiltin: Boolean,
        val customBaseUrl: String,
        val defaultBaseUrl: String,
        val defaultApi: String,
        val modelCount: Int,
    )

    data class PiModelSnapshot(
        val provider: String,
        val id: String,
        val name: String,
        val api: String,
        val baseUrl: String,
        val reasoning: Boolean,
        val acceptsImages: Boolean,
        val contextWindow: Long,
        val maxTokens: Long,
        val costInput: Double?,
        val costOutput: Double?,
        val costCacheRead: Double?,
        val costCacheWrite: Double?,
        val supportedThinkingLevels: List<String>,
        val available: Boolean,
    )

    data class PiPrefsSnapshot(
        val scopedModels: List<String> = emptyList(),
        val modelThinkingLevels: Map<String, String> = emptyMap(),
        val cacheRetention: String = "short",
    )

    data class PiCatalogSnapshot(
        val piAiVersion: String = "1.10.0",
        val configError: String? = null,
        val providers: List<PiProviderSnapshot> = emptyList(),
        val models: List<PiModelSnapshot> = emptyList(),
        val prefs: PiPrefsSnapshot = PiPrefsSnapshot(),
    )

    data class PiOAuthOption(
        val id: String,
        val label: String,
        val description: String = "",
    )

    data class PiOAuthPrompt(
        val type: String,
        val message: String,
        val placeholder: String = "",
        val options: List<PiOAuthOption> = emptyList(),
    )

    data class PiOAuthSession(
        val loginId: String,
        val providerId: String,
        val providerName: String,
        val status: String,
        val url: String? = null,
        val instructions: String? = null,
        val deviceCode: String? = null,
        val verificationUri: String? = null,
        val message: String = "",
        val error: String? = null,
        val prompt: PiOAuthPrompt? = null,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun fetchCatalog(port: Int, token: String): PiCatalogSnapshot = withContext(Dispatchers.IO) {
        val obj = requestJson(port, token, "GET", "/_gw/catalog")
        val providers = (obj["providers"] as? JsonArray).orEmpty().mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            PiProviderSnapshot(
                id = p.str("id"),
                name = p.str("name"),
                builtin = p.bool("builtin"),
                configured = p.bool("configured"),
                usingOAuth = p.bool("usingOAuth"),
                usingSubscription = p.bool("usingSubscription"),
                source = p.str("source"),
                offersSubscription = p.bool("offersSubscription"),
                offersWebLogin = p.bool("offersWebLogin"),
                offersApiKey = p.bool("offersApiKey"),
                hasAmbientAuth = p.bool("hasAmbientAuth"),
                oauthLabel = p.str("oauthLabel"),
                signedInLabel = p.str("signedInLabel"),
                custom = p.bool("custom"),
                overridesBuiltin = p.bool("overridesBuiltin"),
                customBaseUrl = p.str("customBaseUrl"),
                defaultBaseUrl = p.str("defaultBaseUrl"),
                defaultApi = p.str("defaultApi").ifBlank { "openai-completions" },
                modelCount = p.int("modelCount"),
            )
        }
        val models = (obj["models"] as? JsonArray).orEmpty().mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            val costObj = m["cost"] as? JsonObject
            PiModelSnapshot(
                provider = m.str("provider"),
                id = m.str("id"),
                name = m.str("name"),
                api = m.str("api").ifBlank { "openai-completions" },
                baseUrl = m.str("baseUrl"),
                reasoning = m.bool("reasoning"),
                acceptsImages = m.bool("acceptsImages"),
                contextWindow = m.long("contextWindow").takeIf { it > 0L } ?: 128_000L,
                maxTokens = m.long("maxTokens").takeIf { it > 0L } ?: 16_384L,
                costInput = costObj?.dbl("input"),
                costOutput = costObj?.dbl("output"),
                costCacheRead = costObj?.dbl("cacheRead"),
                costCacheWrite = costObj?.dbl("cacheWrite"),
                supportedThinkingLevels = (m["supportedThinkingLevels"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                available = m.bool("available"),
            )
        }
        val prefs = parsePrefs(obj["prefs"] as? JsonObject)
        PiCatalogSnapshot(
            piAiVersion = obj.str("piAiVersion").ifBlank { "1.10.0" },
            configError = obj["configError"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            providers = providers,
            models = models,
            prefs = prefs,
        )
    }

    suspend fun fetchModelsConfig(port: Int, token: String): Map<String, JsonObject> = withContext(Dispatchers.IO) {
        val obj = requestJson(port, token, "GET", "/_gw/models-config")
        val cfg = obj["config"] as? JsonObject ?: return@withContext emptyMap()
        val provs = cfg["providers"] as? JsonObject ?: return@withContext emptyMap()
        provs.entries.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }.toMap()
    }

    suspend fun setProviderConfig(port: Int, token: String, providerId: String, entry: JsonObject) =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(providerId, "UTF-8")
            val payload = buildJsonObject { put("entry", entry) }
            requestJson(port, token, "PUT", "/_gw/models-config/provider/$encoded", payload)
        }

    suspend fun removeProviderConfig(port: Int, token: String, providerId: String) =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(providerId, "UTF-8")
            requestJson(port, token, "DELETE", "/_gw/models-config/provider/$encoded")
        }

    suspend fun setModelsConfig(port: Int, token: String, providersMap: Map<String, JsonObject>) =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                put("config", buildJsonObject { put("providers", JsonObject(providersMap)) })
            }
            requestJson(port, token, "PUT", "/_gw/models-config", payload)
        }

    suspend fun setApiKey(port: Int, token: String, providerId: String, apiKey: String) =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                put("providerId", providerId)
                put("apiKey", apiKey)
            }
            requestJson(port, token, "POST", "/_gw/auth/api-key", payload)
        }

    suspend fun logout(port: Int, token: String, providerId: String) = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(providerId, "UTF-8")
        requestJson(port, token, "DELETE", "/_gw/auth/$encoded")
    }

    suspend fun startOAuth(port: Int, token: String, providerId: String): PiOAuthSession = withContext(Dispatchers.IO) {
        val payload = buildJsonObject { put("providerId", providerId) }
        parseOAuthSession(requestJson(port, token, "POST", "/_gw/auth/oauth/start", payload))
    }

    suspend fun getOAuthStatus(port: Int, token: String, loginId: String): PiOAuthSession = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(loginId, "UTF-8")
        parseOAuthSession(requestJson(port, token, "GET", "/_gw/auth/oauth/status/$encoded"))
    }

    suspend fun submitOAuthPrompt(port: Int, token: String, loginId: String, value: String): PiOAuthSession =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(loginId, "UTF-8")
            val payload = buildJsonObject { put("value", value) }
            parseOAuthSession(requestJson(port, token, "POST", "/_gw/auth/oauth/prompt/$encoded", payload))
        }

    suspend fun cancelOAuth(port: Int, token: String, loginId: String): PiOAuthSession = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(loginId, "UTF-8")
        parseOAuthSession(requestJson(port, token, "POST", "/_gw/auth/oauth/cancel/$encoded", JsonObject(emptyMap())))
    }

    suspend fun updatePrefs(
        port: Int,
        token: String,
        scopedModels: List<String>? = null,
        modelThinkingLevels: Map<String, String>? = null,
        cacheRetention: String? = null,
    ): PiPrefsSnapshot = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            if (scopedModels != null) {
                put("scopedModels", buildJsonArray { scopedModels.forEach { add(JsonPrimitive(it)) } })
            }
            if (modelThinkingLevels != null) {
                put(
                    "modelThinkingLevels",
                    buildJsonObject {
                        modelThinkingLevels.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                    },
                )
            }
            if (cacheRetention != null) {
                put("cacheRetention", JsonPrimitive(cacheRetention))
            }
        }
        parsePrefs(requestJson(port, token, "PUT", "/_gw/prefs", payload))
    }

    suspend fun probeViaGateway(
        port: Int,
        token: String,
        providerId: String,
        baseUrl: String,
        api: String,
        apiKey: String,
        authHeader: Boolean,
        headers: Map<String, String>,
    ): ChannelBEndpointProber.ProbeResult = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("providerId", providerId)
            put("baseUrl", baseUrl)
            put("api", api)
            put("apiKey", apiKey)
            put("authHeader", authHeader)
            if (headers.isNotEmpty()) {
                put(
                    "headers",
                    buildJsonObject {
                        headers.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                    },
                )
            }
        }
        val obj = requestJson(port, token, "POST", "/_gw/probe", payload, readTimeoutMs = 18_000)
        val endpoint = obj.str("url")
        val models = (obj["models"] as? JsonArray).orEmpty().mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            val costObj = m["cost"] as? JsonObject
            val thinkingMap = (m["thinkingLevelMap"] as? JsonObject)
                ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }
                ?.toMap()
                ?.takeIf { it.isNotEmpty() }
            val matchedId = m.str("matchedCatalogId").ifBlank { m.str("id") }
            ChannelBCatalog.ProbedModel(
                id = m.str("id"),
                name = m.str("name").takeIf { it.isNotBlank() },
                contextWindow = m.int("contextWindow").takeIf { it > 0 },
                maxTokens = m.int("maxTokens").takeIf { it > 0 },
                reasoning = m.bool("reasoning"),
                acceptsImages = (m["input"] as? JsonArray)?.any {
                    (it as? JsonPrimitive)?.contentOrNull == "image"
                } == true,
                thinkingLevelMap = thinkingMap,
                costInput = costObj?.dbl("input"),
                costOutput = costObj?.dbl("output"),
                costCacheRead = costObj?.dbl("cacheRead"),
                costCacheWrite = costObj?.dbl("cacheWrite"),
                metadataSource = if (m.bool("matchedCatalog")) "pi-ai-catalog" else "probe",
                matchedCatalogId = if (m.bool("matchedCatalog")) matchedId else null,
            )
        }
        ChannelBEndpointProber.ProbeResult(endpoint = endpoint, models = models)
    }

    suspend fun matchCatalogViaGateway(
        port: Int,
        token: String,
        providerId: String,
        modelIds: List<String>,
    ): Map<String, ChannelBProviderForm.ModelForm> = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("providerId", providerId)
            put("modelIds", buildJsonArray { modelIds.forEach { add(JsonPrimitive(it)) } })
        }
        val obj = requestJson(port, token, "POST", "/_gw/match-catalog", payload)
        val matched = obj["matched"] as? JsonObject ?: return@withContext emptyMap()
        val out = LinkedHashMap<String, ChannelBProviderForm.ModelForm>()
        for ((id, el) in matched) {
            val m = el as? JsonObject ?: continue
            val costObj = m["cost"] as? JsonObject
            val thinkingMap = (m["thinkingLevelMap"] as? JsonObject)
                ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }
                ?.toMap()
                .orEmpty()
            out[id.lowercase()] = ChannelBProviderForm.fromProbedModel(
                id = id,
                name = m.str("name").takeIf { it.isNotBlank() },
                contextWindow = m.int("contextWindow").takeIf { it > 0 },
                maxTokens = m.int("maxTokens").takeIf { it > 0 },
                reasoning = m.bool("reasoning"),
                acceptsImages = (m["input"] as? JsonArray)?.any {
                    (it as? JsonPrimitive)?.contentOrNull == "image"
                } == true,
                thinkingLevelMap = thinkingMap,
                costInput = costObj?.dbl("input"),
                costOutput = costObj?.dbl("output"),
                costCacheRead = costObj?.dbl("cacheRead"),
                costCacheWrite = costObj?.dbl("cacheWrite"),
            )
        }
        out
    }

    private fun parsePrefs(obj: JsonObject?): PiPrefsSnapshot {
        if (obj == null) return PiPrefsSnapshot()
        val scoped = (obj["scopedModels"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val levels = (obj["modelThinkingLevels"] as? JsonObject).orEmpty()
            .mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }
            .toMap()
        val retention = obj.str("cacheRetention").ifBlank { "short" }
        return PiPrefsSnapshot(scopedModels = scoped, modelThinkingLevels = levels, cacheRetention = retention)
    }

    private fun parseOAuthSession(obj: JsonObject): PiOAuthSession {
        val promptObj = obj["prompt"] as? JsonObject
        val prompt = promptObj?.let { p ->
            PiOAuthPrompt(
                type = p.str("type").ifBlank { "text" },
                message = p.str("message"),
                placeholder = p.str("placeholder"),
                options = (p["options"] as? JsonArray).orEmpty().mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    PiOAuthOption(
                        id = o.str("id"),
                        label = o.str("label").ifBlank { o.str("id") },
                        description = o.str("description"),
                    )
                },
            )
        }
        return PiOAuthSession(
            loginId = obj.str("loginId"),
            providerId = obj.str("providerId"),
            providerName = obj.str("providerName"),
            status = obj.str("status").ifBlank { "pending" },
            url = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            instructions = obj["instructions"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            deviceCode = obj["deviceCode"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            verificationUri = obj["verificationUri"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            message = obj.str("message"),
            error = obj["error"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            prompt = prompt,
        )
    }

    private fun requestJson(
        port: Int,
        token: String,
        method: String,
        path: String,
        body: JsonObject? = null,
        readTimeoutMs: Int = 10_000,
    ): JsonObject {
        val conn = (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5_000
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                val bytes = json.encodeToString(JsonObject.serializer(), body).toByteArray(Charsets.UTF_8)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val parsed = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (code !in 200..299) {
                val msg = (parsed?.get("error") as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: text.ifBlank { "HTTP $code" }
                throw IllegalStateException(msg)
            }
            return parsed ?: JsonObject(emptyMap())
        } finally {
            conn.disconnect()
        }
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull == true

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull ?: 0

    private fun JsonObject.long(key: String): Long =
        (this[key] as? JsonPrimitive)?.longOrNull ?: 0L

    private fun JsonObject.dbl(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull
}
