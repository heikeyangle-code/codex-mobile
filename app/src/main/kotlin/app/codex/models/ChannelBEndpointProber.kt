package app.codex.models

import app.codex.core.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/**
 * Protocol-aware live `/models` endpoint prober for Channel B providers.
 *
 * Mirrors the complete probing pipeline:
 *  - URL planning with automatic 404 fallback chains for OpenAI, Anthropic, and Gemini
 *  - Multi-vendor JSON parser (OpenAI, OpenRouter, One-API, New-API, LiteLLM, models.dev, Anthropic, Gemini, Ollama)
 *  - Automatic extraction of context window, max tokens, reasoning/thinking levels, vision/modalities, and pricing
 *  - Silent non-destructive enrichment via [ChannelBCatalog]
 */
object ChannelBEndpointProber {

    data class ProbePlan(
        val urls: List<String>,
        val headers: Map<String, String>,
    )

    data class ProbeResult(
        val endpoint: String,
        val models: List<ChannelBCatalog.ProbedModel>,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(16, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val directHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .proxy(java.net.Proxy.NO_PROXY)
            .build()
    }

    private val ENDS_WITH_MODELS_RE = Regex("/models$", RegexOption.IGNORE_CASE)
    private val VENDOR_COLON_PREFIX_RE = Regex(
        "^(?:openai|anthropic|google|deepseek|qwen|alibaba|meta|meta-llama|mistral|mistralai|x-ai|xai|cohere|perplexity|moonshot|moonshotai|z-ai|zai|zhipu|minimax|bytedance|baidu|tencent|microsoft|nvidia|amazon|amazon-bedrock|nous|nousresearch|liquid|ai21|inflection|stepfun|xiaomi|allenai|arcee|arcee-ai|ibm|inception|meituan|morph|prime-intellect|reka|relace|sao10k|thedrummer|tng|upstage|writer)(?:\\s+[a-z0-9.+-]+){0,2}:\\s+(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val ENDS_WITH_VERSION_RE = Regex("/v\\d+(?:beta\\d*|alpha\\d*)?$", RegexOption.IGNORE_CASE)
    private val IMAGE_TOKENS = setOf("image", "images", "vision", "image_url", "multimodal")
    private val OFF_ALIASES = setOf("none", "disabled", "false", "0")
    private val THINKING_SET = ChannelBProviderForm.MODEL_THINKING_LEVELS.toSet()

    fun buildProbePlan(
        baseUrl: String,
        api: String = "",
        apiKey: String = "",
        authHeader: Boolean = false,
        customHeaders: Map<String, String> = emptyMap(),
    ): ProbePlan {
        val rawBase = baseUrl.trim()
        require(rawBase.isNotEmpty()) { tr("请先填写 Base URL 再拉取模型。", "Enter Base URL before probing models.") }
        val uri = runCatching { URI(rawBase) }.getOrNull()
            ?: throw IllegalArgumentException(tr("Base URL 格式无效：$rawBase", "Invalid Base URL: $rawBase"))
        val scheme = uri.scheme?.lowercase()
        require(scheme == "http" || scheme == "https") {
            tr("Base URL 必须以 http:// 或 https:// 开头。", "Base URL must start with http:// or https://.")
        }

        val proto = api.trim().lowercase()
        require(proto != "bedrock-converse-stream") {
            tr(
                "AWS Bedrock 需要 SigV4 签名，不支持直接拉取模型列表，请手动添加模型 ID。",
                "AWS Bedrock requires SigV4 signing; add model IDs manually.",
            )
        }

        val baseNoSlash = rawBase.trimEnd('/')
        val pathNoSlash = (uri.path ?: "").trimEnd('/')
        val endsWithModels = ENDS_WITH_MODELS_RE.containsMatchIn(pathNoSlash)
        val endsWithVersion = ENDS_WITH_VERSION_RE.containsMatchIn(pathNoSlash)

        val urls = LinkedHashSet<String>()
        val headers = LinkedHashMap<String, String>(customHeaders)
        fun hasCI(name: String): Boolean = headers.keys.any { it.equals(name, ignoreCase = true) }
        if (!hasCI("Accept")) headers["Accept"] = "application/json"

        val isAnthropic = proto == "anthropic-messages"
        val isGemini = proto in setOf("google-generative-ai", "google-interactions", "google-gemini-cli", "google-vertex")

        val key = apiKey.trim()
        when {
            isAnthropic -> {
                if (endsWithModels) urls.add(baseNoSlash)
                else if (endsWithVersion) urls.add("$baseNoSlash/models")
                else {
                    urls.add("$baseNoSlash/v1/models")
                    urls.add("$baseNoSlash/models")
                }
                if (!hasCI("anthropic-version")) headers["anthropic-version"] = "2023-06-01"
                if (key.isNotEmpty()) {
                    if (authHeader) {
                        if (!hasCI("Authorization")) headers["Authorization"] = "Bearer $key"
                    } else if (!hasCI("x-api-key") && !hasCI("Authorization")) {
                        headers["x-api-key"] = key
                    }
                }
            }

            isGemini -> {
                if (endsWithModels) urls.add(baseNoSlash)
                else if (endsWithVersion) urls.add("$baseNoSlash/models")
                else {
                    urls.add("$baseNoSlash/v1beta/models")
                    urls.add("$baseNoSlash/models")
                    urls.add("$baseNoSlash/v1/models")
                }
                if (key.isNotEmpty()) {
                    if (authHeader) {
                        if (!hasCI("Authorization")) headers["Authorization"] = "Bearer $key"
                    } else if (!hasCI("x-goog-api-key") && !hasCI("Authorization")) {
                        headers["x-goog-api-key"] = key
                    }
                }
            }

            else -> {
                if (endsWithModels) {
                    urls.add(baseNoSlash)
                } else {
                    urls.add("$baseNoSlash/models")
                    if (!endsWithVersion) urls.add("$baseNoSlash/v1/models")
                }
                if (key.isNotEmpty() && !hasCI("Authorization")) {
                    headers["Authorization"] = "Bearer $key"
                }
            }
        }
        return ProbePlan(urls = urls.toList(), headers = headers)
    }

    suspend fun probe(
        providerId: String,
        baseUrl: String,
        api: String,
        apiKey: String,
        authHeader: Boolean = false,
        headersText: String = "",
    ): Result<ProbeResult> = withContext(Dispatchers.IO) {
        runCatching {
            val customHeaders = ChannelBProviderForm.parseHeaders(headersText)
                ?: throw IllegalArgumentException(
                    tr("请求头每行需写成「名称: 值」。", "Headers must be written as \"Name: Value\" per line."),
                )
            val plan = buildProbePlan(baseUrl, api, apiKey, authHeader, customHeaders)
            var lastError = tr("无法连接到模型列表端点。", "Unable to reach /models endpoint.")

            for (url in plan.urls) {
                val reqBuilder = Request.Builder().url(url).get()
                plan.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                val req = reqBuilder.build()
                try {
                    val callResp = try {
                        httpClient.newCall(req).execute()
                    } catch (proxyErr: java.io.IOException) {
                        val msg = proxyErr.message.orEmpty()
                        if (msg.contains("ECONNREFUSED", ignoreCase = true) ||
                            msg.contains("Failed to connect", ignoreCase = true)
                        ) {
                            directHttpClient.newCall(req).execute()
                        } else {
                            throw proxyErr
                        }
                    }
                    callResp.use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.isSuccessful) {
                            val elem = json.parseToJsonElement(body)
                            val parsed = parseProbedModels(elem)
                                ?: throw IllegalStateException(
                                    tr("端点返回了无法识别的模型列表格式。", "Unrecognized /models JSON response shape."),
                                )
                            val enriched = ChannelBCatalog.enrichProbedModels(
                                probedModels = parsed,
                                providerId = providerId,
                                api = api,
                            )
                            return@runCatching ProbeResult(endpoint = url, models = enriched)
                        }
                        lastError = formatHttpError(resp.code, extractErrorDetail(body))
                        if (resp.code == 401 || resp.code == 403 || resp.code == 429) {
                            throw IllegalStateException(lastError)
                        }
                    }
                } catch (e: IllegalStateException) {
                    throw e
                } catch (t: Throwable) {
                    lastError = t.message ?: t::class.java.simpleName
                }
            }
            throw IllegalStateException(lastError)
        }
    }

    fun parseProbedModels(payload: JsonElement): List<ChannelBCatalog.ProbedModel>? {
        val list: JsonArray = when (payload) {
            is JsonArray -> payload
            is JsonObject -> (payload["data"] as? JsonArray)
                ?: (payload["models"] as? JsonArray)
                ?: (payload["items"] as? JsonArray)
                ?: (payload["result"] as? JsonArray)
                ?: return null
            else -> return null
        }

        val seen = HashSet<String>()
        val out = ArrayList<ChannelBCatalog.ProbedModel>(list.size)
        for (elem in list) {
            if (elem is JsonPrimitive && elem.isString) {
                val id = elem.content.trim().removePrefix("models/").trim()
                if (id.isNotEmpty() && seen.add(id)) {
                    out.add(ChannelBCatalog.ProbedModel(id = id))
                }
                continue
            }
            val item = elem as? JsonObject ?: continue
            val rawId = str(item["id"]) ?: str(item["model"]) ?: str(item["name"]) ?: continue
            val id = rawId.removePrefix("models/").trim()
            if (id.isEmpty() || !seen.add(id)) continue

            val rawDisplay = str(item["display_name"]) ?: str(item["displayName"])
                ?: str(item["name"])?.takeIf { it != rawId }
            val cleanedDisplay = rawDisplay?.let { d ->
                VENDOR_COLON_PREFIX_RE.matchEntire(d)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() } ?: d
            }
            val displayName = cleanedDisplay?.takeIf { it != id }

            val caps = item["capabilities"] as? JsonObject
            val capsLimits = caps?.get("limits") as? JsonObject
            val limits = (item["limits"] as? JsonObject) ?: (item["limit"] as? JsonObject)
            val topProv = item["top_provider"] as? JsonObject

            val contextWindow = positiveInt(
                item["context_window"], item["contextWindow"], item["context_length"], item["contextLength"],
                item["max_context_length"], item["max_context_tokens"], item["context_size"], item["n_ctx"],
                item["max_input_tokens"], item["maxInputTokens"], item["inputTokenLimit"], item["input_token_limit"],
                limits?.get("context"), limits?.get("max_context_window_tokens"), limits?.get("max_prompt_tokens"),
                capsLimits?.get("max_context_window_tokens"), capsLimits?.get("max_prompt_tokens"),
                topProv?.get("context_length"),
            )
            val maxTokens = positiveInt(
                item["max_completion_tokens"], item["maxCompletionTokens"], item["max_output_tokens"],
                item["maxOutputTokens"], item["max_tokens"], item["maxTokens"], item["outputTokenLimit"],
                item["output_token_limit"], limits?.get("output"), limits?.get("max_output_tokens"),
                capsLimits?.get("max_output_tokens"), topProv?.get("max_completion_tokens"),
            )
            val (hasThinkingMeta, thinkingMap) = parseThinking(item, caps)
            val reasoning = detectReasoning(item, caps, hasThinkingMeta)
            val acceptsImages = detectImages(item, caps)
            val cost = parseCost(item)
            val inputLimits = ((item["inputLimits"] ?: item["input_limits"]) as? JsonObject)?.takeIf { it.isNotEmpty() }

            val hasMeta = contextWindow != null || maxTokens != null || reasoning != null ||
                acceptsImages != null || thinkingMap != null || cost != null || inputLimits != null

            out.add(
                ChannelBCatalog.ProbedModel(
                    id = id,
                    name = displayName,
                    contextWindow = contextWindow,
                    maxTokens = maxTokens,
                    reasoning = reasoning,
                    acceptsImages = acceptsImages,
                    thinkingLevelMap = if (reasoning == true) thinkingMap else null,
                    costInput = cost?.input,
                    costOutput = cost?.output,
                    costCacheRead = cost?.cacheRead,
                    costCacheWrite = cost?.cacheWrite,
                    costImageOutput = cost?.imageOutput,
                    inputLimits = inputLimits,
                    metadataSource = if (hasMeta) "upstream" else null,
                ),
            )
        }
        return out
    }

    private data class ParsedCost(
        val input: Double,
        val output: Double,
        val cacheRead: Double,
        val cacheWrite: Double,
        val imageOutput: Double?,
    )

    private fun parseCost(item: JsonObject): ParsedCost? {
        val costObj = item["cost"] as? JsonObject
        if (costObj != null) {
            val inp = nonNeg(costObj["input"] ?: costObj["prompt"])
            val out = nonNeg(costObj["output"] ?: costObj["completion"])
            if (inp != null && out != null) {
                val cr = nonNeg(costObj["cacheRead"] ?: costObj["cache_read"] ?: costObj["input_cache_read"]) ?: 0.0
                val cw = nonNeg(costObj["cacheWrite"] ?: costObj["cache_write"] ?: costObj["input_cache_write"]) ?: 0.0
                val img = nonNeg(costObj["imageOutput"] ?: costObj["image_output"])
                return ParsedCost(roundPrice(inp), roundPrice(out), roundPrice(cr), roundPrice(cw), img?.let(::roundPrice))
            }
        }
        val pricing = item["pricing"] as? JsonObject ?: return null
        val usesPerToken = pricing.containsKey("prompt") || pricing.containsKey("completion")
        val rawIn = nonNeg(pricing["prompt"] ?: pricing["input"]) ?: return null
        val rawOut = nonNeg(pricing["completion"] ?: pricing["output"]) ?: return null
        val scale = if (usesPerToken || (rawIn > 0.0 && rawIn < 0.001) || (rawOut > 0.0 && rawOut < 0.001)) 1_000_000.0 else 1.0
        val cr = (nonNeg(pricing["input_cache_read"] ?: pricing["cache_read"] ?: pricing["cacheRead"]) ?: 0.0) * scale
        val cw = (nonNeg(pricing["input_cache_write"] ?: pricing["cache_write"] ?: pricing["cacheWrite"]) ?: 0.0) * scale
        val img = nonNeg(pricing["image_output"] ?: pricing["imageOutput"])?.times(scale)
        return ParsedCost(roundPrice(rawIn * scale), roundPrice(rawOut * scale), roundPrice(cr), roundPrice(cw), img?.let(::roundPrice))
    }

    private fun parseThinking(item: JsonObject, caps: JsonObject?): Pair<Boolean, Map<String, String?>?> {
        val rawMap = (item["thinkingLevelMap"] ?: item["thinking_level_map"]) as? JsonObject
        if (rawMap != null) {
            val cleaned = LinkedHashMap<String, String?>()
            var hasPos = false
            for (lvl in ChannelBProviderForm.MODEL_THINKING_LEVELS) {
                if (!rawMap.containsKey(lvl)) continue
                val v = rawMap[lvl]
                if (v is JsonNull) cleaned[lvl] = null
                else {
                    val s = str(v)
                    if (s != null) {
                        cleaned[lvl] = s
                        hasPos = true
                    }
                }
            }
            if (cleaned.isNotEmpty()) return hasPos to cleaned
        }

        val candidates = listOf(
            item["reasoning_levels"], item["reasoningLevels"], item["supported_reasoning_levels"],
            item["supportedReasoningLevels"], item["reasoning_effort_levels"], item["supported_reasoning_efforts"],
            item["thinking_levels"], item["thinkingLevels"], caps?.get("reasoning_levels"),
            caps?.get("supported_reasoning_levels"), caps?.get("thinking_levels"),
        )
        val arr = candidates.firstOrNull { it is JsonArray && it.isNotEmpty() } as? JsonArray ?: return false to null
        val map = LinkedHashMap<String, String?>()
        var count = 0
        for (entry in arr) {
            val raw = when (entry) {
                is JsonPrimitive -> entry.contentOrNull?.trim()
                is JsonObject -> str(entry["effort"]) ?: str(entry["level"]) ?: str(entry["id"]) ?: str(entry["value"])
                else -> null
            } ?: continue
            if (raw.isEmpty()) continue
            count++
            val lower = raw.lowercase()
            if (lower in THINKING_SET) {
                if (lower == "xhigh" || lower == "max") map[lower] = lower
            } else if (lower == "none" && !map.containsKey("off")) {
                map["off"] = "none"
            }
        }
        if (count == 0) return false to null
        return true to map.takeIf { it.isNotEmpty() }
    }

    private fun detectReasoning(item: JsonObject, caps: JsonObject?, hasThinkingMeta: Boolean): Boolean? {
        val flags = listOf(
            item["reasoning"], item["thinking"], item["supports_reasoning"], item["supportsReasoning"],
            item["supports_thinking"], item["supportsThinking"], item["reasoning_model"], item["is_reasoning"],
            caps?.get("reasoning"), caps?.get("thinking"), caps?.get("supports_reasoning"), caps?.get("supports_thinking"),
        )
        if (flags.any { (it as? JsonPrimitive)?.booleanOrNull == true }) return true
        val params = strArray(item["supported_parameters"])
        if (params.any { it in setOf("reasoning", "include_reasoning", "reasoning_effort", "thinking") }) return true
        val tags = strArray(item["tags"]) + strArray(item["features"])
        if ("reasoning" in tags || "thinking" in tags) return true
        val explicitFalse = flags.any { (it as? JsonPrimitive)?.booleanOrNull == false }
        if (hasThinkingMeta && !explicitFalse) return true
        if (explicitFalse) return false
        return null
    }

    private fun detectImages(item: JsonObject, caps: JsonObject?): Boolean? {
        val flags = listOf(
            item["supports_images"], item["supportsImages"], item["supports_vision"], item["supportsVision"],
            item["vision"], item["multimodal"], item["supports_multimodal"],
            caps?.get("vision"), caps?.get("image"), caps?.get("supports_images"), caps?.get("supports_vision"),
        )
        if (flags.any { (it as? JsonPrimitive)?.booleanOrNull == true }) return true

        val modObj = item["modalities"] as? JsonObject
        val archObj = item["architecture"] as? JsonObject
        val arrays = listOf(
            item["input"], item["input_modalities"], item["inputModalities"], item["supported_input_modalities"],
            modObj?.get("input"), item["modalities"] as? JsonArray,
            caps?.get("input_modalities"), archObj?.get("input_modalities"), archObj?.get("modalities"),
        )
        var sawModalities = false
        for (arr in arrays) {
            val tokens = strArray(arr)
            if (tokens.isEmpty()) continue
            sawModalities = true
            if (tokens.any { it in IMAGE_TOKENS }) return true
        }
        val modalityStr = str(archObj?.get("modality"))?.lowercase()
        if (modalityStr != null) {
            val inputSide = modalityStr.substringBefore("->")
            if ("image" in inputSide || "vision" in inputSide || "multimodal" in inputSide) return true
            if ("text" in inputSide) sawModalities = true
        }
        val tags = strArray(item["tags"]) + strArray(item["features"])
        if (tags.any { it in IMAGE_TOKENS }) return true
        val explicitFalse = flags.any { (it as? JsonPrimitive)?.booleanOrNull == false }
        return if (explicitFalse || sawModalities) false else null
    }

    private fun formatHttpError(code: Int, detail: String): String {
        val suffix = if (detail.isNotBlank()) " ($detail)" else ""
        return when (code) {
            401, 403 -> tr("鉴权失败（HTTP $code）：请检查 API Key 或自定义请求头$suffix", "Auth failed (HTTP $code): check API key or headers$suffix")
            404, 405 -> tr("该地址不支持模型列表接口（HTTP $code）：请检查 Base URL 是否缺少 /v1$suffix", "Endpoint does not support /models (HTTP $code): check Base URL$suffix")
            429 -> tr("上游限流（HTTP 429），请稍后重试$suffix", "Rate limited by upstream (HTTP 429)$suffix")
            else -> tr("拉取失败（HTTP $code）$suffix", "Probe failed (HTTP $code)$suffix")
        }
    }

    private fun extractErrorDetail(body: String): String {
        if (body.isBlank()) return ""
        return runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            val errObj = obj["error"] as? JsonObject
            str(errObj?.get("message")) ?: str(obj["error"]) ?: str(obj["message"]) ?: str(obj["detail"]) ?: ""
        }.getOrDefault(body.replace(Regex("<[^>]+>"), " ").trim().take(120))
    }

    private fun positiveInt(vararg elems: JsonElement?): Int? {
        for (e in elems) {
            val prim = e as? JsonPrimitive ?: continue
            val n = prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull() ?: continue
            if (n in 1..100_000_000) return n
        }
        return null
    }

    private fun nonNeg(elem: JsonElement?): Double? {
        val prim = elem as? JsonPrimitive ?: return null
        val d = prim.doubleOrNull ?: prim.contentOrNull?.trim()?.toDoubleOrNull() ?: return null
        return if (d.isFinite() && d >= 0.0) d else null
    }

    private fun roundPrice(v: Double): Double =
        ((v * 1_000_000.0).roundToLong()) / 1_000_000.0

    private fun str(elem: JsonElement?): String? =
        (elem as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun strArray(elem: JsonElement?): List<String> =
        (elem as? JsonArray)?.mapNotNull { str(it)?.lowercase() }.orEmpty()
}
