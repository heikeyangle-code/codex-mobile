package app.codex.ui.models

import androidx.compose.runtime.Immutable
import app.codex.core.i18n.tr
import app.codex.models.ChannelBApiProtocol
import app.codex.models.ChannelBCatalog
import app.codex.models.ChannelBProviderForm
import java.math.BigDecimal
import java.util.Locale

/**
 * Pure presentation logic & built-in extended provider presets for the Dual-Channel Models hub.
 *
 * Ports 100% of the Channel B provider classification, search/filter ordering, capability badges,
 * pricing formatting, and ID validation rules cleanly into `app.codex.ui.models`.
 */

enum class ProviderConnection {
    Connected,
    Saved,
    Custom,
    None,
    ;

    val label: String
        get() = when (this) {
            Connected -> tr("已连接", "Connected")
            Saved -> tr("已保存", "Saved")
            Custom -> tr("自定义", "Custom")
            None -> tr("未配置", "Not Connected")
        }

    val connected: Boolean get() = this != None
}

@Immutable
data class BuiltInExtendedPreset(
    val id: String,
    val name: String,
    val defaultBaseUrl: String,
    val defaultApi: String,
    val authHeader: Boolean = true,
    val requiresApiKey: Boolean = true,
    val compat: ChannelBProviderForm.CompatForm = ChannelBProviderForm.CompatForm(),
    val starterModelIds: List<String> = emptyList(),
)

/** 20 curated flagship Channel B provider presets with accurate endpoints, protocols, and starter models. */
val BUILTIN_EXTENDED_PRESETS: List<BuiltInExtendedPreset> = listOf(
    BuiltInExtendedPreset(
        id = "anthropic",
        name = "Anthropic",
        defaultBaseUrl = "https://api.anthropic.com",
        defaultApi = "anthropic-messages",
        authHeader = false,
        starterModelIds = listOf("claude-opus-4-6", "claude-sonnet-4-6", "claude-sonnet-4-5", "claude-haiku-4-5"),
    ),
    BuiltInExtendedPreset(
        id = "deepseek",
        name = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultApi = "openai-completions",
        compat = ChannelBProviderForm.CompatForm(thinkingFormat = "deepseek"),
        starterModelIds = listOf("deepseek-chat", "deepseek-reasoner", "deepseek-v3.2", "deepseek-r1"),
    ),
    BuiltInExtendedPreset(
        id = "google",
        name = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultApi = "google-generative-ai",
        authHeader = false,
        starterModelIds = listOf("gemini-3-pro-preview", "gemini-3-flash-preview", "gemini-2.5-pro", "gemini-2.5-flash"),
    ),
    BuiltInExtendedPreset(
        id = "openrouter",
        name = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultApi = "openai-completions",
        compat = ChannelBProviderForm.CompatForm(thinkingFormat = "openrouter"),
        starterModelIds = listOf("claude-sonnet-4-6", "deepseek-v3.2", "gemini-2.5-pro", "gpt-5.4"),
    ),
    BuiltInExtendedPreset(
        id = "xai",
        name = "xAI Grok",
        defaultBaseUrl = "https://api.x.ai/v1",
        defaultApi = "openai-completions",
        starterModelIds = listOf("grok-4", "grok-code-fast-1"),
    ),
    BuiltInExtendedPreset(
        id = "qwen",
        name = "Qwen (DashScope)",
        defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        defaultApi = "openai-completions",
        compat = ChannelBProviderForm.CompatForm(thinkingFormat = "qwen"),
        starterModelIds = listOf("qwen3-coder-plus", "qwen3-235b-a22b", "qwq-32b"),
    ),
    BuiltInExtendedPreset(
        id = "zai",
        name = "Zhipu GLM",
        defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
        defaultApi = "openai-completions",
        compat = ChannelBProviderForm.CompatForm(thinkingFormat = "zai"),
        starterModelIds = listOf("glm-4.7", "glm-4.5"),
    ),
    BuiltInExtendedPreset(
        id = "moonshot",
        name = "Moonshot Kimi",
        defaultBaseUrl = "https://api.moonshot.cn/v1",
        defaultApi = "openai-completions",
        starterModelIds = listOf("kimi-k2.5", "kimi-k2"),
    ),
    BuiltInExtendedPreset(
        id = "minimax",
        name = "MiniMax",
        defaultBaseUrl = "https://api.minimax.chat/v1",
        defaultApi = "openai-completions",
        starterModelIds = listOf("minimax-m2.5"),
    ),
    BuiltInExtendedPreset(
        id = "siliconflow",
        name = "SiliconFlow",
        defaultBaseUrl = "https://api.siliconflow.cn/v1",
        defaultApi = "openai-completions",
        starterModelIds = listOf("deepseek-v3.2", "deepseek-r1", "qwen3-coder-plus"),
    ),
    BuiltInExtendedPreset(
        id = "volcengine",
        name = "Volcano Ark (Doubao)",
        defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
        defaultApi = "openai-completions",
        starterModelIds = listOf("deepseek-v3.2", "deepseek-r1"),
    ),
    BuiltInExtendedPreset(
        id = "groq",
        name = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultApi = "openai-completions",
        starterModelIds = listOf("llama-4-maverick"),
    ),
    BuiltInExtendedPreset(
        id = "mistral",
        name = "Mistral AI",
        defaultBaseUrl = "https://api.mistral.ai/v1",
        defaultApi = "openai-completions",
        starterModelIds = listOf("devstral-medium"),
    ),
    BuiltInExtendedPreset(
        id = "together",
        name = "Together AI",
        defaultBaseUrl = "https://api.together.xyz/v1",
        defaultApi = "openai-completions",
        compat = ChannelBProviderForm.CompatForm(thinkingFormat = "together"),
        starterModelIds = listOf("deepseek-r1", "llama-4-maverick"),
    ),
    BuiltInExtendedPreset(
        id = "fireworks",
        name = "Fireworks AI",
        defaultBaseUrl = "https://api.fireworks.ai/inference/v1",
        defaultApi = "openai-completions",
        starterModelIds = listOf("deepseek-v3.2", "qwen3-235b-a22b"),
    ),
    BuiltInExtendedPreset(
        id = "perplexity",
        name = "Perplexity",
        defaultBaseUrl = "https://api.perplexity.ai",
        defaultApi = "openai-completions",
    ),
    BuiltInExtendedPreset(
        id = "cerebras",
        name = "Cerebras",
        defaultBaseUrl = "https://api.cerebras.ai/v1",
        defaultApi = "openai-completions",
    ),
    BuiltInExtendedPreset(
        id = "azure-openai",
        name = "Azure OpenAI",
        defaultBaseUrl = "https://YOUR_RESOURCE.openai.azure.com/openai/v1",
        defaultApi = "azure-openai-responses",
        authHeader = false,
        starterModelIds = listOf("gpt-5.4", "gpt-5-mini", "gpt-4.1"),
    ),
    BuiltInExtendedPreset(
        id = "ollama",
        name = "Ollama (Local)",
        defaultBaseUrl = "http://127.0.0.1:11434/v1",
        defaultApi = "openai-completions",
        authHeader = false,
        requiresApiKey = false,
    ),
    BuiltInExtendedPreset(
        id = "lmstudio",
        name = "LM Studio (Local)",
        defaultBaseUrl = "http://127.0.0.1:1234/v1",
        defaultApi = "openai-completions",
        authHeader = false,
        requiresApiKey = false,
    ),
)

val BUILTIN_PRESET_BY_ID: Map<String, BuiltInExtendedPreset> =
    BUILTIN_EXTENDED_PRESETS.associateBy { it.id.lowercase() }

fun BuiltInExtendedPreset.toStarterForm(apiKey: String = ""): ChannelBProviderForm {
    val models = starterModelIds.mapNotNull { mid ->
        ChannelBCatalog.defaultIndex.find(mid, providerId = id, api = defaultApi)?.toModelForm(overrideId = mid)
    }
    return ChannelBProviderForm(
        id = id,
        name = name,
        baseUrl = defaultBaseUrl,
        api = defaultApi,
        apiKey = apiKey,
        authHeader = authHeader,
        compat = compat,
        models = models,
    )
}

@Immutable
data class ProviderFacts(
    val id: String,
    val name: String,
    val configured: Boolean,
    val custom: Boolean,
    val overridesBuiltin: Boolean,
    val baseUrl: String?,
    val api: String,
    val modelCount: Int,
    val hasApiKey: Boolean,
    val isActiveProvider: Boolean,
    val form: ChannelBProviderForm?,
    val preset: BuiltInExtendedPreset?,
) {
    val title: String get() = name.ifBlank { id }
    val connection: ProviderConnection
        get() = when {
            configured && isActiveProvider -> ProviderConnection.Connected
            configured && hasApiKey -> ProviderConnection.Saved
            configured -> ProviderConnection.Custom
            else -> ProviderConnection.None
        }
}

enum class ProviderFilter {
    All,
    Connected,
    Custom,
    ;

    val label: String
        get() = when (this) {
            All -> tr("全部", "All")
            Connected -> tr("已连接", "Connected")
            Custom -> tr("自定义", "Custom")
        }
}

@Immutable
data class ProviderFilterCounts(
    val all: Int,
    val connected: Int,
    val custom: Int,
) {
    fun countOf(filter: ProviderFilter): Int = when (filter) {
        ProviderFilter.All -> all
        ProviderFilter.Connected -> connected
        ProviderFilter.Custom -> custom
    }
}

@Immutable
data class UnifiedProvidersView(
    val visible: List<ProviderFacts>,
    val hiddenCount: Int,
    val totalMatched: Int,
    val counts: ProviderFilterCounts,
)

private const val MIN_UNIFIED_VISIBLE = 8

private val UNIFIED_PROVIDER_ORDER = Comparator<ProviderFacts> { a, b ->
    fun tier(p: ProviderFacts): Int = when {
        p.configured && p.isActiveProvider -> 0
        p.configured -> 1
        p.custom -> 2
        else -> 3
    }
    val byTier = tier(a).compareTo(tier(b))
    if (byTier != 0) return@Comparator byTier
    if (a.preset != null && b.preset != null && !a.configured && !b.configured) {
        val ai = BUILTIN_EXTENDED_PRESETS.indexOfFirst { it.id == a.preset.id }
        val bi = BUILTIN_EXTENDED_PRESETS.indexOfFirst { it.id == b.preset.id }
        if (ai != bi) return@Comparator ai.compareTo(bi)
    }
    a.title.compareTo(b.title, ignoreCase = true)
}

fun buildProviderFactsList(
    configuredForms: List<ChannelBProviderForm>,
    activeCodexProviderId: String,
    codexIdFor: (String) -> String,
): List<ProviderFacts> {
    val byLowerId = configuredForms.associateBy { it.id.trim().lowercase() }
    val result = mutableListOf<ProviderFacts>()
    val seen = HashSet<String>()

    for (form in configuredForms) {
        val key = form.id.trim().lowercase()
        seen += key
        val preset = BUILTIN_PRESET_BY_ID[key]
        val codexId = codexIdFor(form.id)
        val isActive = activeCodexProviderId.equals(codexId, ignoreCase = true) ||
            activeCodexProviderId.equals(form.id, ignoreCase = true)
        result += ProviderFacts(
            id = form.id,
            name = form.name.ifBlank { preset?.name ?: form.id },
            configured = true,
            custom = preset == null,
            overridesBuiltin = preset != null,
            baseUrl = form.baseUrl.ifBlank { preset?.defaultBaseUrl },
            api = form.api.ifBlank { preset?.defaultApi ?: ChannelBApiProtocol.OpenAICompletions.wireId },
            modelCount = form.models.size,
            hasApiKey = form.apiKey.isNotBlank() || preset?.requiresApiKey == false,
            isActiveProvider = isActive,
            form = form,
            preset = preset,
        )
    }

    for (preset in BUILTIN_EXTENDED_PRESETS) {
        val key = preset.id.lowercase()
        if (key in seen || byLowerId.containsKey(key)) continue
        result += ProviderFacts(
            id = preset.id,
            name = preset.name,
            configured = false,
            custom = false,
            overridesBuiltin = false,
            baseUrl = preset.defaultBaseUrl,
            api = preset.defaultApi,
            modelCount = preset.starterModelIds.size,
            hasApiKey = false,
            isActiveProvider = false,
            form = null,
            preset = preset,
        )
    }
    return result
}

fun buildUnifiedProviders(
    all: List<ProviderFacts>,
    query: String,
    filter: ProviderFilter = ProviderFilter.All,
    expanded: Boolean = false,
): UnifiedProvidersView {
    val counts = ProviderFilterCounts(
        all = all.size,
        connected = all.count { it.configured },
        custom = all.count { it.configured && (it.custom || it.overridesBuiltin) },
    )
    val sorted = all.filter { p ->
        val matchesFilter = when (filter) {
            ProviderFilter.All -> true
            ProviderFilter.Connected -> p.configured
            ProviderFilter.Custom -> p.configured && (p.custom || p.overridesBuiltin)
        }
        matchesFilter && matches(query, p.title, p.id, p.baseUrl.orEmpty())
    }.sortedWith(UNIFIED_PROVIDER_ORDER)

    val searchingOrFiltered = query.isNotBlank() || filter != ProviderFilter.All
    if (searchingOrFiltered || expanded) {
        return UnifiedProvidersView(
            visible = sorted,
            hiddenCount = 0,
            totalMatched = sorted.size,
            counts = counts,
        )
    }

    val pinnedCount = sorted.count { it.configured }
    val keep = maxOf(MIN_UNIFIED_VISIBLE, pinnedCount).coerceAtMost(sorted.size)
    val finalKeep = if (sorted.size - keep <= 2) sorted.size else keep
    return UnifiedProvidersView(
        visible = sorted.take(finalKeep),
        hiddenCount = (sorted.size - finalKeep).coerceAtLeast(0),
        totalMatched = sorted.size,
        counts = counts,
    )
}

fun shortEndpointHost(rawUrl: String?): String? {
    val clean = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val noProto = clean.removePrefix("https://").removePrefix("http://")
    return noProto.substringBefore('/').substringBefore('?').takeIf { it.isNotBlank() } ?: clean
}

fun matches(query: String, vararg fields: String): Boolean {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return true
    val haystack = fields.map { it.lowercase() }
    return tokens.all { t -> haystack.any { it.contains(t) } }
}

fun avatarInitial(name: String): String =
    name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"

@Immutable
data class ModelFacts(
    val providerId: String,
    val providerName: String,
    val id: String,
    val name: String,
    val reasoning: Boolean,
    val images: Boolean,
    val contextWindow: Long?,
    val maxTokens: Long? = null,
    val inputCost: Double? = null,
    val outputCost: Double? = null,
    val isNativeChannelA: Boolean = false,
    val channelBProvider: ChannelBProviderForm? = null,
) {
    val title: String get() = name.ifBlank { id }
}

fun ChannelBProviderForm.ModelForm.toModelFacts(provider: ChannelBProviderForm): ModelFacts =
    ModelFacts(
        providerId = provider.id,
        providerName = provider.name.ifBlank { provider.id },
        id = id,
        name = name.ifBlank { id },
        reasoning = reasoning,
        images = acceptsImages,
        contextWindow = contextWindow.trim().toLongOrNull()?.takeIf { it > 0L },
        maxTokens = maxTokens.trim().toLongOrNull()?.takeIf { it > 0L },
        inputCost = costInput.trim().toDoubleOrNull(),
        outputCost = costOutput.trim().toDoubleOrNull(),
        isNativeChannelA = false,
        channelBProvider = provider,
    )

fun contextLabel(tokens: Long?): String? {
    if (tokens == null || tokens <= 0) return null
    if (tokens >= 1_000_000) return trimmedDecimal(tokens / 1_000_000.0) + "M"
    if (tokens >= 1_000) {
        val k = Math.round(tokens / 1_000.0)
        return if (k >= 1_000) "1M" else "${k}K"
    }
    return tokens.toString()
}

fun formatCompactTokens(tokens: Int): String = when {
    tokens >= 1_000_000 && tokens % 1_000_000 == 0 -> "${tokens / 1_000_000}M"
    tokens >= 1_048_576 && tokens % 1_048_576 == 0 -> "${tokens / 1_048_576}M"
    tokens >= 1_000_000 -> "${String.format(Locale.US, "%.1f", tokens / 1_000_000.0)}M"
    tokens >= 1_024 && tokens % 1_024 == 0 -> "${tokens / 1_024}K"
    tokens >= 1_000 -> "${tokens / 1_000}K"
    else -> tokens.toString()
}

fun priceLabel(input: Double?, output: Double?): String? {
    if (input == null || output == null) return null
    if (!input.isFinite() || !output.isFinite() || input < 0 || output < 0) return null
    return "\$${trimmedDecimal(input)} / \$${trimmedDecimal(output)}"
}

internal fun trimmedDecimal(d: Double): String =
    BigDecimal.valueOf(d).stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }.toPlainString()

fun capabilityTags(m: ModelFacts): List<Pair<String, Boolean>> = buildList {
    if (m.reasoning) add(tr("推理", "Reasoning") to true)
    if (m.images) add(tr("视觉", "Vision") to true)
    contextLabel(m.contextWindow)?.let { add(tr("$it 上下文", "$it ctx") to false) }
    contextLabel(m.maxTokens)?.let { add(tr("输出 $it", "Out $it") to false) }
    priceLabel(m.inputCost, m.outputCost)?.let { add("$it /M" to false) }
}

@Immutable
data class ModelGroup(val providerId: String, val providerName: String, val models: List<ModelFacts>)

fun groupModels(models: List<ModelFacts>, activeProviderId: String?): List<ModelGroup> =
    models.groupBy { it.providerId }
        .map { (id, list) -> ModelGroup(id, list.first().providerName, list) }
        .sortedWith(
            compareByDescending<ModelGroup> { it.providerId.equals(activeProviderId, ignoreCase = true) }
                .thenByDescending { it.models.firstOrNull()?.isNativeChannelA == true }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.providerName },
        )

enum class IdCheck { Ok, Empty, AlreadyCustom, OverridesBuiltin }

fun checkNewProviderId(id: String, customIds: Set<String>, builtinIds: Set<String>): IdCheck {
    val t = id.trim().lowercase()
    return when {
        t.isEmpty() -> IdCheck.Empty
        t in customIds -> IdCheck.AlreadyCustom
        t in builtinIds -> IdCheck.OverridesBuiltin
        else -> IdCheck.Ok
    }
}

@Immutable
data class ApiChoice(val api: String, val label: String)

val COMMON_APIS: List<ApiChoice>
    get() = listOf(
        ApiChoice("openai-completions", tr("OpenAI 兼容", "OpenAI Compatible")),
        ApiChoice("openai-responses", "OpenAI Responses"),
        ApiChoice("anthropic-messages", "Anthropic"),
        ApiChoice("google-generative-ai", "Gemini"),
        ApiChoice("azure-openai-responses", "Azure Responses"),
    )

val COMMON_THINKING_FORMATS: List<Pair<String, String>>
    get() = listOf(
        "" to tr("自动", "Auto"),
        "openai" to "openai",
        "deepseek" to "deepseek",
        "qwen" to "qwen",
        "zai" to "zai",
        "openrouter" to "openrouter",
        "together" to "together",
        "chat-template" to "chat-template",
    )

val MAX_TOKENS_FIELD_OPTIONS: List<Pair<String, String>>
    get() = listOf(
        "" to tr("自动", "Auto"),
        "max_completion_tokens" to "max_completion_tokens",
        "max_tokens" to "max_tokens",
    )

val CONTEXT_WINDOW_PRESETS: List<Pair<String, String>> = listOf(
    "32K" to "32768",
    "64K" to "65536",
    "128K" to "128000",
    "200K" to "200000",
    "1M" to "1000000",
)

val MAX_OUTPUT_PRESETS: List<Pair<String, String>> = listOf(
    "4K" to "4096",
    "8K" to "8192",
    "16K" to "16384",
    "32K" to "32768",
    "64K" to "65536",
)

fun thinkingLevelLabel(level: String): String = when (level.lowercase()) {
    "off", "none" -> tr("关闭", "Off")
    "minimal" -> tr("极简", "Minimal")
    "low" -> tr("轻度", "Low")
    "medium" -> tr("均衡", "Med")
    "high" -> tr("深度", "High")
    "xhigh" -> tr("超深", "XHigh")
    "max" -> tr("极限", "Max")
    else -> level
}
