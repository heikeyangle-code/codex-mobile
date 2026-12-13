package app.codex.models

import kotlinx.serialization.json.JsonObject

/**
 * Built-in flagship reference model catalog + 4-tier O(1) index matching for silent
 * capability auto-completion on Channel B endpoints.
 *
 * Matching hierarchy (never cross-matches distinct models such as `gpt-4o-mini` -> `gpt-4o`):
 *  1. Exact ID match
 *  2. Namespace-stripped match (`openai/`, `anthropic/`, `models/`, `global:`, `vertex:`, etc.)
 *  3. Canonical strict match (unifies version separators `4.5` <-> `4-5` and routing tags `:free`/`:thinking`)
 *  4. Canonical loose match (also strips `-YYYY-MM-DD` / `@YYYYMMDD` date and `-us`/`-eu`/`-sg` region suffixes)
 */
object ChannelBCatalog {

    data class CatalogModel(
        val id: String,
        val provider: String,
        val api: String,
        val name: String,
        val contextWindow: Int,
        val maxTokens: Int,
        val reasoning: Boolean,
        val acceptsImages: Boolean,
        val thinkingLevelMap: Map<String, String?> = emptyMap(),
        val costInput: Double? = null,
        val costOutput: Double? = null,
        val costCacheRead: Double? = null,
        val costCacheWrite: Double? = null,
    ) {
        fun toModelForm(overrideId: String = id): ChannelBProviderForm.ModelForm =
            ChannelBProviderForm.fromProbedModel(
                id = overrideId,
                name = name,
                contextWindow = contextWindow,
                maxTokens = maxTokens,
                reasoning = reasoning,
                acceptsImages = acceptsImages,
                thinkingLevelMap = thinkingLevelMap,
                costInput = costInput,
                costOutput = costOutput,
                costCacheRead = costCacheRead,
                costCacheWrite = costCacheWrite,
            )
    }

    data class ProbedModel(
        val id: String,
        val name: String? = null,
        val contextWindow: Int? = null,
        val maxTokens: Int? = null,
        val reasoning: Boolean? = null,
        val acceptsImages: Boolean? = null,
        val thinkingLevelMap: Map<String, String?>? = null,
        val costInput: Double? = null,
        val costOutput: Double? = null,
        val costCacheRead: Double? = null,
        val costCacheWrite: Double? = null,
        val costImageOutput: Double? = null,
        val inputLimits: JsonObject? = null,
        val metadataSource: String? = null,
        val matchedCatalogId: String? = null,
    ) {
        fun toModelForm(): ChannelBProviderForm.ModelForm =
            ChannelBProviderForm.fromProbedModel(
                id = id,
                name = name,
                contextWindow = contextWindow,
                maxTokens = maxTokens,
                reasoning = reasoning,
                acceptsImages = acceptsImages,
                thinkingLevelMap = thinkingLevelMap,
                costInput = costInput,
                costOutput = costOutput,
                costCacheRead = costCacheRead,
                costCacheWrite = costCacheWrite,
                costImageOutput = costImageOutput,
                inputLimits = inputLimits,
            )
    }

    private val ROUTING_COLON_PREFIX_RE = Regex("^(?:global|us|eu|ap|cn|jp|sg|uk|au|in|vertex|bedrock|azure|gcp|aws|proxy|custom|local):", RegexOption.IGNORE_CASE)
    private val ROUTING_TAG_SUFFIX_RE = Regex(":(?:free|beta|exacto|nitro|floor|thinking|extended|online)$", RegexOption.IGNORE_CASE)
    private val REGION_SUFFIX_RE = Regex("-(?:sg|us|eu|cn|jp|uk|global|east|west)$", RegexOption.IGNORE_CASE)
    private val DATE_SUFFIX_RE = Regex("(?:-20\\d{2}-?\\d{2}-?\\d{2}|@20\\d{6}|@latest|@default)$", RegexOption.IGNORE_CASE)
    private val VERSION_DOT_RE = Regex("(\\d)\\.(\\d)")

    val BUILTIN_MODELS: List<CatalogModel> = listOf(
        // OpenAI
        CatalogModel("gpt-5.4", "openai", "openai-responses", "GPT-5.4", 400_000, 128_000, true, true, mapOf("xhigh" to "xhigh"), 2.5, 15.0, 0.25),
        CatalogModel("gpt-5.3-codex", "openai", "openai-responses", "GPT-5.3 Codex", 400_000, 128_000, true, true, mapOf("xhigh" to "xhigh"), 2.0, 12.0, 0.2),
        CatalogModel("gpt-5.2", "openai", "openai-responses", "GPT-5.2", 400_000, 128_000, true, true, mapOf("xhigh" to "xhigh"), 1.75, 14.0, 0.175),
        CatalogModel("gpt-5", "openai", "openai-responses", "GPT-5", 400_000, 128_000, true, true, mapOf(), 1.25, 10.0, 0.125),
        CatalogModel("gpt-5-mini", "openai", "openai-responses", "GPT-5 Mini", 400_000, 128_000, true, true, mapOf(), 0.25, 2.0, 0.025),
        CatalogModel("o3", "openai", "openai-responses", "o3", 200_000, 100_000, true, true, mapOf(), 2.0, 8.0, 0.5),
        CatalogModel("o4-mini", "openai", "openai-responses", "o4-mini", 200_000, 100_000, true, true, mapOf(), 1.1, 4.4, 0.275),
        CatalogModel("gpt-4.1", "openai", "openai-completions", "GPT-4.1", 1_047_576, 32_768, false, true, mapOf(), 2.0, 8.0, 0.5),
        CatalogModel("gpt-4.1-mini", "openai", "openai-completions", "GPT-4.1 Mini", 1_047_576, 32_768, false, true, mapOf(), 0.4, 1.6, 0.1),
        CatalogModel("gpt-4o", "openai", "openai-completions", "GPT-4o", 128_000, 16_384, false, true, mapOf(), 2.5, 10.0, 1.25),
        CatalogModel("gpt-4o-mini", "openai", "openai-completions", "GPT-4o Mini", 128_000, 16_384, false, true, mapOf(), 0.15, 0.6, 0.075),
        // Anthropic Claude
        CatalogModel("claude-opus-4-6", "anthropic", "anthropic-messages", "Claude Opus 4.6", 1_000_000, 64_000, true, true, mapOf("max" to "max"), 5.0, 25.0, 0.5, 6.25),
        CatalogModel("claude-opus-4-5", "anthropic", "anthropic-messages", "Claude Opus 4.5", 200_000, 64_000, true, true, mapOf("max" to "max"), 5.0, 25.0, 0.5, 6.25),
        CatalogModel("claude-opus-4-1", "anthropic", "anthropic-messages", "Claude Opus 4.1", 200_000, 32_000, true, true, mapOf(), 15.0, 75.0, 1.5, 18.75),
        CatalogModel("claude-sonnet-4-6", "anthropic", "anthropic-messages", "Claude Sonnet 4.6", 1_000_000, 64_000, true, true, mapOf("max" to "max"), 3.0, 15.0, 0.3, 3.75),
        CatalogModel("claude-sonnet-4-5", "anthropic", "anthropic-messages", "Claude Sonnet 4.5", 200_000, 64_000, true, true, mapOf(), 3.0, 15.0, 0.3, 3.75),
        CatalogModel("claude-sonnet-4", "anthropic", "anthropic-messages", "Claude Sonnet 4", 200_000, 64_000, true, true, mapOf(), 3.0, 15.0, 0.3, 3.75),
        CatalogModel("claude-haiku-4-5", "anthropic", "anthropic-messages", "Claude Haiku 4.5", 200_000, 64_000, true, true, mapOf(), 1.0, 5.0, 0.1, 1.25),
        // Google Gemini
        CatalogModel("gemini-3-pro-preview", "google", "google-generative-ai", "Gemini 3 Pro", 1_048_576, 65_536, true, true, mapOf("max" to "max"), 2.0, 12.0, 0.2),
        CatalogModel("gemini-3-flash-preview", "google", "google-generative-ai", "Gemini 3 Flash", 1_048_576, 65_536, true, true, mapOf(), 0.5, 3.0, 0.05),
        CatalogModel("gemini-2.5-pro", "google", "google-generative-ai", "Gemini 2.5 Pro", 1_048_576, 65_536, true, true, mapOf(), 1.25, 10.0, 0.31),
        CatalogModel("gemini-2.5-flash", "google", "google-generative-ai", "Gemini 2.5 Flash", 1_048_576, 65_536, true, true, mapOf(), 0.3, 2.5, 0.075),
        // DeepSeek
        CatalogModel("deepseek-chat", "deepseek", "openai-completions", "DeepSeek V3", 128_000, 8_192, false, false, mapOf(), 0.27, 1.1, 0.07),
        CatalogModel("deepseek-reasoner", "deepseek", "openai-completions", "DeepSeek R1 / Reasoner", 128_000, 64_000, true, false, mapOf(), 0.55, 2.19, 0.14),
        CatalogModel("deepseek-v3.2", "deepseek", "openai-completions", "DeepSeek V3.2", 128_000, 64_000, true, false, mapOf(), 0.28, 0.42, 0.028),
        CatalogModel("deepseek-r1", "deepseek", "openai-completions", "DeepSeek R1", 128_000, 64_000, true, false, mapOf(), 0.55, 2.19, 0.14),
        // Qwen
        CatalogModel("qwen3-coder-plus", "qwen", "openai-completions", "Qwen3 Coder Plus", 1_000_000, 65_536, false, false, mapOf(), 1.0, 5.0),
        CatalogModel("qwen3-235b-a22b", "qwen", "openai-completions", "Qwen3 235B A22B", 131_072, 32_768, true, false, mapOf(), 0.7, 2.8),
        CatalogModel("qwq-32b", "qwen", "openai-completions", "QwQ 32B", 131_072, 16_384, true, false),
        // xAI Grok
        CatalogModel("grok-4", "xai", "openai-completions", "Grok 4", 256_000, 64_000, true, true, mapOf(), 3.0, 15.0, 0.75),
        CatalogModel("grok-code-fast-1", "xai", "openai-completions", "Grok Code Fast 1", 256_000, 64_000, true, false, mapOf(), 0.2, 1.5),
        // Zhipu GLM / Kimi / MiniMax / Meta / Mistral
        CatalogModel("glm-4.7", "zai", "openai-completions", "GLM-4.7", 200_000, 64_000, true, false, mapOf(), 0.6, 2.2),
        CatalogModel("glm-4.5", "zai", "openai-completions", "GLM-4.5", 128_000, 64_000, true, false, mapOf(), 0.6, 2.2),
        CatalogModel("kimi-k2.5", "moonshot", "openai-completions", "Kimi K2.5", 256_000, 32_768, true, true, mapOf(), 0.6, 2.5),
        CatalogModel("kimi-k2", "moonshot", "openai-completions", "Kimi K2", 128_000, 32_768, false, false, mapOf(), 0.6, 2.5),
        CatalogModel("minimax-m2.5", "minimax", "openai-completions", "MiniMax M2.5", 204_800, 64_000, true, false, mapOf(), 0.3, 1.2),
        CatalogModel("llama-4-maverick", "meta", "openai-completions", "Llama 4 Maverick", 1_000_000, 32_768, false, true),
        CatalogModel("devstral-medium", "mistral", "openai-completions", "Devstral Medium", 131_072, 32_768, false, false),
    )

    class CatalogIndex(models: List<CatalogModel>) {
        private val exact = HashMap<String, MutableList<CatalogModel>>()
        private val stripped = HashMap<String, MutableList<CatalogModel>>()
        private val canonical = HashMap<String, MutableList<CatalogModel>>()
        private val canonicalLoose = HashMap<String, MutableList<CatalogModel>>()

        init {
            for (m in models) {
                val lower = m.id.trim().lowercase()
                exact.getOrPut(lower) { ArrayList() }.add(m)

                val s = stripModelNamespaces(m.id).lowercase()
                if (s.isNotEmpty()) stripped.getOrPut(s) { ArrayList() }.add(m)

                val cStrict = canonicalModelKey(m.id, stripDate = false, stripRegion = false)
                if (cStrict.isNotEmpty()) canonical.getOrPut(cStrict) { ArrayList() }.add(m)

                val cLoose = canonicalModelKey(m.id, stripDate = true, stripRegion = true)
                if (cLoose.isNotEmpty()) canonicalLoose.getOrPut(cLoose) { ArrayList() }.add(m)
            }
        }

        fun find(rawId: String, providerId: String = "", api: String = ""): CatalogModel? {
            val lower = rawId.trim().lowercase()
            if (lower.isEmpty()) return null

            pickBest(exact[lower], providerId, api)?.let { return it }

            val s = stripModelNamespaces(lower).lowercase()
            if (s.isNotEmpty()) {
                (pickBest(exact[s], providerId, api) ?: pickBest(stripped[s], providerId, api))?.let { return it }
            }

            val cStrict = canonicalModelKey(lower, stripDate = false, stripRegion = false)
            if (cStrict.isNotEmpty()) {
                pickBest(canonical[cStrict], providerId, api)?.let { return it }
            }

            val cLoose = canonicalModelKey(lower, stripDate = true, stripRegion = true)
            if (cLoose.isNotEmpty()) {
                (pickBest(canonical[cLoose], providerId, api) ?: pickBest(canonicalLoose[cLoose], providerId, api))?.let {
                    return it
                }
            }
            return null
        }

        private fun pickBest(candidates: List<CatalogModel>?, providerId: String, api: String): CatalogModel? {
            if (candidates.isNullOrEmpty()) return null
            if (candidates.size == 1) return candidates[0]
            return candidates.maxByOrNull { c ->
                var score = 0
                if (providerId.isNotBlank() && c.provider.equals(providerId, ignoreCase = true)) score += 200
                if (api.isNotBlank() && c.api.equals(api, ignoreCase = true)) score += 40
                if (c.acceptsImages) score += 8
                if (c.reasoning) score += 4
                if (c.thinkingLevelMap.isNotEmpty()) score += 4
                if (c.costInput != null) score += 4
                score
            }
        }
    }

    val defaultIndex: CatalogIndex by lazy { CatalogIndex(BUILTIN_MODELS) }

    fun stripModelNamespaces(rawId: String): String {
        var s = rawId.trim()
        if (s.isEmpty()) return ""
        repeat(5) {
            val prev = s
            s = s.replace(Regex("^models/", RegexOption.IGNORE_CASE), "")
            s = s.replace(ROUTING_COLON_PREFIX_RE, "")
            val slash = s.indexOf('/')
            if (slash > 0 && slash < s.length - 1) {
                s = s.substring(slash + 1)
            }
            s = s.trim()
            if (s == prev) return s
        }
        return s
    }

    fun canonicalModelKey(rawId: String, stripDate: Boolean = false, stripRegion: Boolean = false): String {
        var s = stripModelNamespaces(rawId).lowercase()
        if (s.isEmpty()) return ""
        s = s.replace(ROUTING_TAG_SUFFIX_RE, "")
        if (stripRegion) s = s.replace(REGION_SUFFIX_RE, "")
        if (stripDate) s = s.replace(DATE_SUFFIX_RE, "")
        s = s.replace(VERSION_DOT_RE, "$1-$2")
        return s.trim()
    }

    /**
     * Silently fills any omitted capabilities on [probedModels] from the reference catalog
     * while strictly respecting every field explicitly returned by the upstream endpoint.
     */
    fun enrichProbedModels(
        probedModels: List<ProbedModel>,
        providerId: String = "",
        api: String = "",
        index: CatalogIndex = defaultIndex,
    ): List<ProbedModel> = probedModels.map { item ->
        val ref = index.find(item.id, providerId = providerId, api = api) ?: return@map item
        val hadUpstream = item.metadataSource == "upstream"
        var filledAny = false

        val name = item.name ?: ref.name.takeIf { it != item.id }
        val contextWindow = item.contextWindow ?: ref.contextWindow.also { filledAny = true }
        val maxTokens = item.maxTokens ?: ref.maxTokens.also { filledAny = true }
        val reasoning = item.reasoning ?: ref.reasoning.also { filledAny = true }
        val acceptsImages = item.acceptsImages ?: ref.acceptsImages.also { filledAny = true }
        val thinkingLevelMap = if (reasoning && item.thinkingLevelMap == null && ref.thinkingLevelMap.isNotEmpty()) {
            filledAny = true
            ref.thinkingLevelMap
        } else {
            item.thinkingLevelMap
        }
        val costInput = item.costInput ?: ref.costInput?.also { filledAny = true }
        val costOutput = item.costOutput ?: ref.costOutput
        val costCacheRead = item.costCacheRead ?: ref.costCacheRead
        val costCacheWrite = item.costCacheWrite ?: ref.costCacheWrite

        val source = when {
            filledAny && hadUpstream -> "merged"
            filledAny -> "builtin"
            else -> item.metadataSource
        }
        item.copy(
            name = name,
            contextWindow = contextWindow,
            maxTokens = maxTokens,
            reasoning = reasoning,
            acceptsImages = acceptsImages,
            thinkingLevelMap = if (reasoning) thinkingLevelMap else null,
            costInput = costInput,
            costOutput = costOutput,
            costCacheRead = costCacheRead,
            costCacheWrite = costCacheWrite,
            metadataSource = source,
            matchedCatalogId = "${ref.provider}/${ref.id}",
        )
    }

    fun matchCatalogForIds(
        ids: List<String>,
        providerId: String = "",
        api: String = "",
    ): Map<String, ChannelBProviderForm.ModelForm> {
        val out = LinkedHashMap<String, ChannelBProviderForm.ModelForm>()
        for (raw in ids) {
            val clean = raw.trim()
            if (clean.isEmpty()) continue
            val ref = defaultIndex.find(clean, providerId = providerId, api = api) ?: continue
            out[clean.lowercase()] = ref.toModelForm(overrideId = clean)
        }
        return out
    }
}
