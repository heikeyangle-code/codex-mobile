package app.codex.models

import app.codex.core.i18n.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.floor

/**
 * Supported upstream API protocols for Channel B extended providers.
 */
enum class ChannelBApiProtocol(
    val wireId: String,
    val displayName: String,
    val requiresGateway: Boolean,
    val defaultBaseUrl: String,
) {
    OpenAICompletions("openai-completions", "OpenAI Chat Completions", true, "https://api.openai.com/v1"),
    OpenAIResponses("openai-responses", "OpenAI Responses (Direct)", false, "https://api.openai.com/v1"),
    AnthropicMessages("anthropic-messages", "Anthropic Messages", true, "https://api.anthropic.com"),
    GoogleGenerativeAI("google-generative-ai", "Google Gemini", true, "https://generativelanguage.googleapis.com/v1beta"),
    AzureOpenAIResponses("azure-openai-responses", "Azure OpenAI Responses (Direct)", false, "");

    companion object {
        fun fromWire(raw: String?): ChannelBApiProtocol =
            entries.firstOrNull { it.wireId.equals(raw?.trim(), ignoreCase = true) } ?: OpenAICompletions
    }
}

/**
 * Lossless provider configuration form for Channel B extended providers.
 *
 * Preserves every unrecognized JSON key (`extra`, `CompatForm.extra`, `ModelForm.costExtra`,
 * `ModelForm.extraInputModalities`, `inputLimits`, `modelOverrides`, `oauth`, `samplingParams`)
 * verbatim across edits so saving never silently drops advanced fields.
 */
data class ChannelBProviderForm(
    val id: String = "",
    val name: String = "",
    val baseUrl: String = "",
    val api: String = ChannelBApiProtocol.OpenAICompletions.wireId,
    val apiKey: String = "",
    val authHeader: Boolean = false,
    val headersText: String = "",
    val compat: CompatForm = CompatForm(),
    val models: List<ModelForm> = emptyList(),
    val extra: JsonObject = JsonObject(emptyMap()),
) {
    data class CompatForm(
        val thinkingFormat: String = "",
        val maxTokensField: String = "",
        val supportsDeveloperRole: Boolean? = null,
        val supportsReasoningEffort: Boolean? = null,
        val supportsStore: Boolean? = null,
        val extra: JsonObject = JsonObject(emptyMap()),
    ) {
        val hasUiFields: Boolean
            get() = thinkingFormat.isNotBlank() || maxTokensField.isNotBlank() ||
                supportsDeveloperRole != null || supportsReasoningEffort != null || supportsStore != null
        val isEmpty: Boolean get() = !hasUiFields && extra.isEmpty()

        fun toJsonObject(): JsonObject? {
            if (isEmpty) return null
            val out = LinkedHashMap<String, JsonElement>(extra)
            putIfNonBlank(out, "thinkingFormat", thinkingFormat)
            putIfNonBlank(out, "maxTokensField", maxTokensField)
            if (supportsDeveloperRole != null) out["supportsDeveloperRole"] = JsonPrimitive(supportsDeveloperRole)
            else out.remove("supportsDeveloperRole")
            if (supportsReasoningEffort != null) out["supportsReasoningEffort"] = JsonPrimitive(supportsReasoningEffort)
            else out.remove("supportsReasoningEffort")
            if (supportsStore != null) out["supportsStore"] = JsonPrimitive(supportsStore)
            else out.remove("supportsStore")
            return if (out.isEmpty()) null else JsonObject(out)
        }

        companion object {
            private val KNOWN_KEYS = setOf(
                "thinkingFormat",
                "maxTokensField",
                "supportsDeveloperRole",
                "supportsReasoningEffort",
                "supportsStore",
            )

            fun from(obj: JsonObject?): CompatForm {
                if (obj == null) return CompatForm()
                return CompatForm(
                    thinkingFormat = str(obj["thinkingFormat"]),
                    maxTokensField = str(obj["maxTokensField"]),
                    supportsDeveloperRole = (obj["supportsDeveloperRole"] as? JsonPrimitive)?.booleanOrNull,
                    supportsReasoningEffort = (obj["supportsReasoningEffort"] as? JsonPrimitive)?.booleanOrNull,
                    supportsStore = (obj["supportsStore"] as? JsonPrimitive)?.booleanOrNull,
                    extra = JsonObject(obj.filterKeys { it !in KNOWN_KEYS }),
                )
            }
        }
    }

    data class ModelForm(
        val id: String = "",
        val name: String = "",
        val api: String = "",
        val baseUrl: String = "",
        val reasoning: Boolean = false,
        val thinkingLevelMap: Map<String, String?> = emptyMap(),
        val acceptsImages: Boolean = false,
        val extraInputModalities: List<String> = emptyList(),
        val contextWindow: String = "",
        val maxTokens: String = "",
        val costInput: String = "",
        val costOutput: String = "",
        val costCacheRead: String = "",
        val costCacheWrite: String = "",
        val costImageOutput: String = "",
        val costExtra: JsonObject = JsonObject(emptyMap()),
        val compat: CompatForm = CompatForm(),
        val extra: JsonObject = JsonObject(emptyMap()),
    ) {
        val hasCost: Boolean
            get() = listOf(costInput, costOutput, costCacheRead, costCacheWrite, costImageOutput).any { it.isNotBlank() }

        val displayName: String get() = name.ifBlank { id }

        val isBlankPlaceholder: Boolean
            get() = id.isBlank() &&
                name.isBlank() &&
                api.isBlank() &&
                baseUrl.isBlank() &&
                !reasoning &&
                thinkingLevelMap.isEmpty() &&
                !acceptsImages &&
                extraInputModalities.isEmpty() &&
                contextWindow.isBlank() &&
                maxTokens.isBlank() &&
                !hasCost &&
                costExtra.isEmpty() &&
                compat.isEmpty &&
                extra.isEmpty()
    }

    sealed interface SaveResult {
        data class Ok(val json: JsonObject) : SaveResult
        data class Invalid(val message: String) : SaveResult
    }

    fun toJson(): SaveResult {
        val cleanId = id.trim()
        if (cleanId.isEmpty() || !PROVIDER_ID_RE.matches(cleanId)) {
            return SaveResult.Invalid(
                tr(
                    "供应商 ID 需由字母、数字、下划线或短横线组成。",
                    "Provider ID must contain only letters, digits, underscores, or hyphens.",
                ),
            )
        }
        val activeModels = models.filterNot { it.isBlankPlaceholder }
        if (activeModels.any { it.id.isBlank() }) {
            return SaveResult.Invalid(tr("有模型没有填 ID。", "A model is missing its ID."))
        }
        val ids = activeModels.map { it.id.trim() }
        ids.firstOrNull { mid -> ids.count { it == mid } > 1 }?.let { dup ->
            return SaveResult.Invalid(tr("模型 ID 重复：$dup", "Duplicate model ID: $dup"))
        }
        val headers = parseHeaders(headersText)
            ?: return SaveResult.Invalid(
                tr("请求头每行需写成「名称: 值」。", "Headers must be written as \"Name: Value\" per line."),
            )
        if (activeModels.isNotEmpty() && baseUrl.isBlank() && activeModels.any { it.baseUrl.isBlank() }) {
            return SaveResult.Invalid(
                tr("定义自定义模型时必须填写 Base URL。", "Base URL is required when defining custom models."),
            )
        }

        val out = LinkedHashMap<String, JsonElement>(extra)
        putIfNonBlank(out, "name", name)
        putIfNonBlank(out, "baseUrl", baseUrl)
        putIfNonBlank(out, "api", api)
        putIfNonBlank(out, "apiKey", apiKey)
        if (authHeader) out["authHeader"] = JsonPrimitive(true) else out.remove("authHeader")
        if (headers.isEmpty()) out.remove("headers")
        else out["headers"] = JsonObject(headers.mapValues { JsonPrimitive(it.value) })

        if (!extra.containsKey("compat")) {
            val c = compat.toJsonObject()
            if (c == null) out.remove("compat") else out["compat"] = c
        }

        val modelJson = ArrayList<JsonElement>(activeModels.size)
        for (m in activeModels) {
            val o = LinkedHashMap<String, JsonElement>(m.extra)
            o["id"] = JsonPrimitive(m.id.trim())
            putIfNonBlank(o, "name", m.name)
            putIfNonBlank(o, "api", m.api)
            putIfNonBlank(o, "baseUrl", m.baseUrl)
            if (m.reasoning) o["reasoning"] = JsonPrimitive(true) else o.remove("reasoning")

            if (!m.extra.containsKey("thinkingLevelMap")) {
                val cleanedMap = orderedThinkingLevelMap(m.thinkingLevelMap)
                if (m.reasoning && cleanedMap.isNotEmpty()) {
                    o["thinkingLevelMap"] = JsonObject(
                        cleanedMap.mapValues { (_, v) -> if (v == null) JsonNull else JsonPrimitive(v) },
                    )
                } else {
                    o.remove("thinkingLevelMap")
                }
            }

            if (!m.extra.containsKey("input")) {
                val extraMods = m.extraInputModalities
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it != "text" && it != "image" }
                    .distinct()
                if (extraMods.isNotEmpty()) {
                    val assembled = buildList {
                        add(JsonPrimitive("text"))
                        if (m.acceptsImages) add(JsonPrimitive("image"))
                        extraMods.forEach { add(JsonPrimitive(it)) }
                    }
                    o["input"] = JsonArray(assembled)
                } else if (m.acceptsImages) {
                    o["input"] = JsonArray(listOf(JsonPrimitive("text"), JsonPrimitive("image")))
                } else {
                    o.remove("input")
                }
            }

            for ((key, label, text) in listOf(
                Triple("contextWindow", tr("上下文窗口", "Context Window"), m.contextWindow),
                Triple("maxTokens", tr("最大输出", "Max Output"), m.maxTokens),
            )) {
                val t = text.trim()
                if (t.isEmpty()) {
                    o.remove(key)
                    continue
                }
                val n = t.toLongOrNull()?.takeIf { it > 0L }
                    ?: return SaveResult.Invalid(
                        tr("「${m.id}」的$label 须为正整数。", "$label for \"${m.id}\" must be a positive integer."),
                    )
                o[key] = JsonPrimitive(n)
            }

            if (!m.extra.containsKey("cost")) {
                when (val cost = costJson(m)) {
                    is CostResult.Invalid -> return SaveResult.Invalid(cost.message)
                    is CostResult.None -> o.remove("cost")
                    is CostResult.Value -> o["cost"] = cost.json
                }
            }

            if (!m.extra.containsKey("compat")) {
                val mc = m.compat.toJsonObject()
                if (mc == null) o.remove("compat") else o["compat"] = mc
            }
            modelJson += JsonObject(o)
        }
        if (modelJson.isEmpty()) out.remove("models") else out["models"] = JsonArray(modelJson)
        return SaveResult.Ok(JsonObject(out))
    }

    private sealed interface CostResult {
        data object None : CostResult
        data class Value(val json: JsonObject) : CostResult
        data class Invalid(val message: String) : CostResult
    }

    private fun costJson(m: ModelForm): CostResult {
        if (!m.hasCost) return CostResult.None
        val label = m.id.trim()
        fun parse(text: String, what: String): Any? {
            val t = text.trim()
            if (t.isEmpty()) return null
            return t.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                ?: CostResult.Invalid(
                    tr("「$label」的$what 须为不小于 0 的数字。", "$what for \"$label\" must be a number >= 0."),
                )
        }
        val parsed = listOf(
            "input" to parse(m.costInput, tr("输入价格", "Input price")),
            "output" to parse(m.costOutput, tr("输出价格", "Output price")),
            "cacheRead" to parse(m.costCacheRead, tr("缓存读取价格", "Cache read price")),
            "cacheWrite" to parse(m.costCacheWrite, tr("缓存写入价格", "Cache write price")),
            "imageOutput" to parse(m.costImageOutput, tr("图片输出价格", "Image output price")),
        )
        parsed.forEach { (_, v) -> if (v is CostResult.Invalid) return v }
        val byKey = parsed.associate { (k, v) -> k to (v as Double?) }
        if (byKey["input"] == null || byKey["output"] == null) {
            return CostResult.Invalid(
                tr(
                    "「$label」的价格须同时填写输入与输出（缓存读写默认按 0）。",
                    "Pricing for \"$label\" requires both input and output rates (cache rates default to 0).",
                ),
            )
        }
        val out = LinkedHashMap<String, JsonElement>(m.costExtra)
        for (key in listOf("input", "output", "cacheRead", "cacheWrite")) {
            out[key] = cleanNumber(byKey[key] ?: 0.0)
        }
        val imgOut = byKey["imageOutput"]
        if (imgOut != null) out["imageOutput"] = cleanNumber(imgOut) else out.remove("imageOutput")
        return CostResult.Value(JsonObject(out))
    }

    companion object {
        private val PROVIDER_ID_RE = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,47}$")
        val MODEL_THINKING_LEVELS: List<String> = listOf("off", "minimal", "low", "medium", "high", "xhigh", "max")
        private val MODEL_THINKING_LEVEL_SET: Set<String> = MODEL_THINKING_LEVELS.toSet()

        fun effectiveThinkingLevels(map: Map<String, String?>): List<String> =
            MODEL_THINKING_LEVELS.filter { level ->
                val hasKey = map.containsKey(level)
                val value = map[level]
                when {
                    hasKey && value == null -> false
                    level == "xhigh" || level == "max" -> value != null
                    else -> true
                }
            }

        fun toggleThinkingLevel(map: Map<String, String?>, level: String): Map<String, String?> {
            if (level !in MODEL_THINKING_LEVEL_SET) return map
            val effective = effectiveThinkingLevels(map)
            val enabled = level in effective
            if (enabled && effective.size <= 1) return map
            val next = LinkedHashMap<String, String?>(map)
            if (level == "xhigh" || level == "max") {
                if (enabled) next.remove(level) else next[level] = level
            } else {
                if (enabled) next[level] = null else next.remove(level)
            }
            return orderedThinkingLevelMap(next)
        }

        fun orderedThinkingLevelMap(raw: Map<String, String?>): Map<String, String?> {
            if (raw.isEmpty()) return emptyMap()
            val out = LinkedHashMap<String, String?>()
            for (lvl in MODEL_THINKING_LEVELS) {
                if (!raw.containsKey(lvl)) continue
                val v = raw[lvl]
                if (v == null) out[lvl] = null
                else if (v.isNotBlank()) out[lvl] = v.trim()
            }
            return out
        }

        fun fromJson(id: String, provider: JsonObject): ChannelBProviderForm {
            val known = setOf("name", "baseUrl", "api", "apiKey", "authHeader", "headers", "compat", "models")
            val compatObj = provider["compat"] as? JsonObject
            val headers = (provider["headers"] as? JsonObject)?.entries
                ?.joinToString("\n") { (k, v) -> "$k: ${(v as? JsonPrimitive)?.content ?: v}" }.orEmpty()
            val models = (provider["models"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { m ->
                val knownModel = setOf(
                    "id", "name", "api", "baseUrl", "reasoning", "thinkingLevelMap",
                    "input", "contextWindow", "maxTokens", "cost", "compat",
                )
                val costObj = m["cost"] as? JsonObject
                val mCompatObj = m["compat"] as? JsonObject
                val tMapObj = m["thinkingLevelMap"] as? JsonObject
                val tMapIsPlain = tMapObj != null && tMapObj.entries.all { (k, v) ->
                    k in MODEL_THINKING_LEVEL_SET &&
                        (v is JsonNull || (v is JsonPrimitive && v.isString && v.content.isNotBlank()))
                }
                val parsedThinkingMap = if (tMapIsPlain) {
                    orderedThinkingLevelMap(
                        tMapObj!!.mapValues { (_, v) ->
                            when (v) {
                                is JsonNull -> null
                                is JsonPrimitive -> v.content.trim()
                                else -> null
                            }
                        },
                    )
                } else {
                    emptyMap()
                }
                val costKeys = setOf("input", "output", "cacheRead", "cacheWrite", "imageOutput")
                val inputArr = m["input"] as? JsonArray
                val input = inputArr.orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.takeIf(String::isNotEmpty) }
                val inputIsValidArray = m["input"] == null || (inputArr != null && input.size == inputArr.size)
                val extraModalities = if (inputIsValidArray) input.filter { it != "text" && it != "image" }.distinct() else emptyList()
                ModelForm(
                    id = str(m["id"]),
                    name = str(m["name"]),
                    api = str(m["api"]),
                    baseUrl = str(m["baseUrl"]),
                    reasoning = (m["reasoning"] as? JsonPrimitive)?.booleanOrNull == true,
                    thinkingLevelMap = parsedThinkingMap,
                    acceptsImages = "image" in input,
                    extraInputModalities = extraModalities,
                    contextWindow = str(m["contextWindow"]),
                    maxTokens = str(m["maxTokens"]),
                    costInput = str(costObj?.get("input")),
                    costOutput = str(costObj?.get("output")),
                    costCacheRead = str(costObj?.get("cacheRead")),
                    costCacheWrite = str(costObj?.get("cacheWrite")),
                    costImageOutput = str(costObj?.get("imageOutput")),
                    costExtra = JsonObject(costObj?.filterKeys { it !in costKeys }.orEmpty()),
                    compat = CompatForm.from(mCompatObj),
                    extra = JsonObject(
                        m.filterKeys {
                            it !in knownModel ||
                                (it == "input" && !inputIsValidArray) ||
                                (it == "cost" && costObj == null) ||
                                (it == "compat" && mCompatObj == null) ||
                                (it == "thinkingLevelMap" && !tMapIsPlain)
                        },
                    ),
                )
            }
            return ChannelBProviderForm(
                id = id,
                name = str(provider["name"]),
                baseUrl = str(provider["baseUrl"]),
                api = str(provider["api"]).ifBlank { ChannelBApiProtocol.OpenAICompletions.wireId },
                apiKey = str(provider["apiKey"]),
                authHeader = (provider["authHeader"] as? JsonPrimitive)?.booleanOrNull == true,
                headersText = headers,
                compat = CompatForm.from(compatObj),
                models = models,
                extra = JsonObject(
                    provider.filterKeys { it !in known || (it == "compat" && compatObj == null) },
                ),
            )
        }

        fun parseHeaders(text: String): Map<String, String>? {
            val out = LinkedHashMap<String, String>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val at = line.indexOf(':')
                if (at <= 0) return null
                out[line.substring(0, at).trim()] = line.substring(at + 1).trim()
            }
            return out
        }

        fun fromProbedModel(
            id: String,
            name: String? = null,
            contextWindow: Int? = null,
            maxTokens: Int? = null,
            reasoning: Boolean? = null,
            acceptsImages: Boolean? = null,
            thinkingLevelMap: Map<String, String?>? = null,
            costInput: Double? = null,
            costOutput: Double? = null,
            costCacheRead: Double? = null,
            costCacheWrite: Double? = null,
            costImageOutput: Double? = null,
            inputLimits: JsonObject? = null,
        ): ModelForm {
            val cleanId = id.trim()
            val cleanName = name?.trim()?.takeIf { it.isNotEmpty() && it != cleanId }.orEmpty()
            val cleanedMap = orderedThinkingLevelMap(thinkingLevelMap.orEmpty())
            val effectiveReasoning = reasoning ?: cleanedMap.values.any { it != null }
            val hasValidCost = costInput != null && costOutput != null &&
                costInput.isFinite() && costOutput.isFinite() && costInput >= 0.0 && costOutput >= 0.0
            val extraMap = buildMap<String, JsonElement> {
                if (inputLimits != null && inputLimits.isNotEmpty()) put("inputLimits", inputLimits)
            }
            return ModelForm(
                id = cleanId,
                name = cleanName,
                contextWindow = contextWindow?.takeIf { it > 0 }?.toString().orEmpty(),
                maxTokens = maxTokens?.takeIf { it > 0 }?.toString().orEmpty(),
                reasoning = effectiveReasoning,
                thinkingLevelMap = if (effectiveReasoning) cleanedMap else emptyMap(),
                acceptsImages = acceptsImages == true,
                costInput = if (hasValidCost) formatPrice(costInput) else "",
                costOutput = if (hasValidCost) formatPrice(costOutput) else "",
                costCacheRead = if (hasValidCost && costCacheRead != null && costCacheRead > 0.0) formatPrice(costCacheRead) else "",
                costCacheWrite = if (hasValidCost && costCacheWrite != null && costCacheWrite > 0.0) formatPrice(costCacheWrite) else "",
                costImageOutput = if (hasValidCost && costImageOutput != null && costImageOutput >= 0.0) formatPrice(costImageOutput) else "",
                extra = JsonObject(extraMap),
            )
        }

        /**
         * Non-destructively fills missing capability fields on [current] from [reference].
         * Never overwrites values explicitly provided by the user.
         */
        fun enrichModel(current: ModelForm, reference: ModelForm): Pair<ModelForm, Int> {
            var changed = 0
            var next = current
            if (next.name.isBlank() && reference.name.isNotBlank() && reference.name != next.id.trim()) {
                next = next.copy(name = reference.name)
                changed++
            }
            if (next.contextWindow.isBlank() && reference.contextWindow.isNotBlank()) {
                next = next.copy(contextWindow = reference.contextWindow)
                changed++
            }
            if (next.maxTokens.isBlank() && reference.maxTokens.isNotBlank()) {
                next = next.copy(maxTokens = reference.maxTokens)
                changed++
            }
            if (!next.acceptsImages && reference.acceptsImages && !next.extra.containsKey("input")) {
                next = next.copy(acceptsImages = true)
                changed++
            }
            if (!next.reasoning && reference.reasoning) {
                next = next.copy(reasoning = true)
                changed++
            }
            if (next.reasoning && next.thinkingLevelMap.isEmpty() && reference.thinkingLevelMap.isNotEmpty() && !next.extra.containsKey("thinkingLevelMap")) {
                next = next.copy(thinkingLevelMap = reference.thinkingLevelMap)
                changed++
            }
            if (!next.hasCost && !next.extra.containsKey("cost") && reference.hasCost) {
                next = next.copy(
                    costInput = reference.costInput,
                    costOutput = reference.costOutput,
                    costCacheRead = reference.costCacheRead,
                    costCacheWrite = reference.costCacheWrite,
                    costImageOutput = reference.costImageOutput,
                )
                changed++
            }
            val refLimits = reference.extra["inputLimits"] as? JsonObject
            if (next.acceptsImages && !next.extra.containsKey("inputLimits") && refLimits != null && refLimits.isNotEmpty()) {
                next = next.copy(extra = JsonObject(LinkedHashMap(next.extra).apply { put("inputLimits", refLimits) }))
                changed++
            }
            return next to changed
        }

        data class EnrichBatchResult(
            val models: List<ModelForm>,
            val enrichedModelCount: Int,
            val enrichedFieldCount: Int,
        )

        fun enrichExistingModels(
            existing: List<ModelForm>,
            referencesById: Map<String, ModelForm>,
        ): EnrichBatchResult {
            var modelsTouched = 0
            var fieldsFilled = 0
            val updated = existing.map { m ->
                val ref = referencesById[m.id.trim().lowercase()] ?: return@map m
                val (next, delta) = enrichModel(m, ref)
                if (delta > 0) {
                    modelsTouched++
                    fieldsFilled += delta
                }
                next
            }
            return EnrichBatchResult(updated, modelsTouched, fieldsFilled)
        }

        fun mergeProbedModels(existing: List<ModelForm>, incoming: List<ModelForm>): List<ModelForm> {
            val kept = existing.filterNot { it.isBlankPlaceholder }.toMutableList()
            val byId = kept.associateBy { it.id.trim().lowercase() }.toMutableMap()
            for (item in incoming) {
                val key = item.id.trim().lowercase()
                if (key.isEmpty()) continue
                val prev = byId[key]
                if (prev == null) {
                    kept.add(item)
                    byId[key] = item
                } else {
                    val (enriched, _) = enrichModel(prev, item)
                    val idx = kept.indexOfFirst { it.id.trim().lowercase() == key }
                    if (idx >= 0) kept[idx] = enriched
                    byId[key] = enriched
                }
            }
            return kept
        }

        /** Strip line and block comments outside JSON string literals (JSONC). */
        fun stripJsonComments(input: String): String {
            val out = StringBuilder(input.length)
            var i = 0
            var inString = false
            var escaped = false
            while (i < input.length) {
                val c = input[i]
                if (inString) {
                    out.append(c)
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                    i++
                    continue
                }
                if (c == '"') {
                    inString = true
                    out.append(c)
                    i++
                    continue
                }
                if (c == '/' && i + 1 < input.length) {
                    val next = input[i + 1]
                    if (next == '/') {
                        i += 2
                        while (i < input.length && input[i] != '\n') i++
                        continue
                    }
                    if (next == '*') {
                        i += 2
                        while (i + 1 < input.length && !(input[i] == '*' && input[i + 1] == '/')) {
                            if (input[i] == '\n') out.append('\n')
                            i++
                        }
                        i = (i + 2).coerceAtMost(input.length)
                        continue
                    }
                }
                out.append(c)
                i++
            }
            return out.toString()
        }

        private fun formatPrice(d: Double?): String {
            if (d == null || !d.isFinite() || d < 0.0) return ""
            return BigDecimal.valueOf(d).stripTrailingZeros().let {
                if (it.scale() < 0) it.setScale(0) else it
            }.toPlainString()
        }

        private fun cleanNumber(d: Double): JsonPrimitive =
            if (d == floor(d) && abs(d) < 1e15) JsonPrimitive(d.toLong()) else JsonPrimitive(d)

        private fun putIfNonBlank(into: MutableMap<String, JsonElement>, key: String, value: String) {
            val v = value.trim()
            if (v.isEmpty()) into.remove(key) else into[key] = JsonPrimitive(v)
        }

        private fun str(elem: JsonElement?): String = when (elem) {
            is JsonPrimitive -> if (elem.isString) elem.content else elem.doubleOrNull?.let {
                if (it == floor(it) && abs(it) < 1e15) it.toLong().toString() else elem.content
            } ?: elem.content
            else -> ""
        }
    }
}
