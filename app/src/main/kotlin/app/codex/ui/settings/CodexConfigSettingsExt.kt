package app.codex.ui.settings

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.core.runtime.CodexConfigBootstrapper
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.protocol.ConfigEdit
import app.codex.protocol.MergeStrategy
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.ServiceTier
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.chat.CodexChatController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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
import java.io.File
import java.util.Locale

/**
 * Structured snapshot of live Codex `config/read` values used by the zero-form Settings UI.
 */
data class CodexConfigSnapshot(
    val loaded: Boolean = false,
    // Tools, Approvals & Sandbox
    val approvalPolicy: String = "on-request",
    val approvalsReviewer: String = "user",
    val sandboxMode: String = "workspace-write",
    val sandboxNetworkAccess: Boolean = false,
    val webSearch: String = "cached",
    val allowLoginShell: Boolean = true,
    val backgroundTerminalMaxTimeoutMs: Long? = null,
    val codeModeEnabled: Boolean = false,
    val codeModeHostEnabled: Boolean = true,
    // Multi-Agent Concurrency (agents.max_threads, agents.max_depth)
    val agentMaxThreads: Int? = null,
    val agentMaxDepth: Int? = null,
    // Context, Reasoning, Personalization & Memory
    val personality: String = "none",
    val reasoningEffort: String = "medium",
    val planReasoningEffort: String? = null,
    val reasoningSummary: String = "auto",
    val modelVerbosity: String = "medium",
    val serviceTier: String = "default",
    val hideAgentReasoning: Boolean = false,
    val showRawAgentReasoning: Boolean = false,
    val autoCompactTokenLimit: Long? = null,
    val postTurnCompactPercent: Int? = null,
    val toolOutputTokenLimit: Long? = null,
    val includeEnvContext: Boolean = true,
    val includeEnvContextTime: Boolean = true,
    val includeAppsInstructions: Boolean = true,
    val includeCollabInstructions: Boolean = true,
    val includePermissionsInstructions: Boolean = true,
    val historyPersistence: String = "save-all",
    val memoriesUseMemories: Boolean = true,
    val memoriesGenerateMemories: Boolean = true,
    val memoriesDedicatedTools: Boolean = false,
    val memoriesExtractModel: String = "",
    val memoriesConsolidationModel: String = "",
    // Resources, Lifecycle & Privacy
    val threadUnloadDelaySecs: Long? = null,
    val projectDocMaxBytes: Long? = null,
    val analyticsEnabled: Boolean = true,
    val feedbackEnabled: Boolean = true,
    val checkForUpdateOnStartup: Boolean = true,
    val suppressUnstableWarning: Boolean = false,
    val configuredMcpNames: Set<String> = emptySet(),
    val configuredMcpServers: Map<String, McpServerConfigEntry> = emptyMap(),
)

/**
 * Full structured representation of upstream `RawMcpServerConfig` (`[mcp_servers.<name>]` in `config.toml`).
 */
data class McpServerConfigEntry(
    val name: String,
    val enabled: Boolean = true,
    val isRemoteHttp: Boolean = false,
    val url: String = "",
    val command: String = "",
    val args: List<String> = emptyList(),
    val cwd: String = "",
    val env: Map<String, String> = emptyMap(),
    val httpHeaders: Map<String, String> = emptyMap(),
    val bearerTokenEnvVar: String = "",
    val startupTimeoutSec: Double? = null,
    val toolTimeoutSec: Double? = null,
    val required: Boolean = false,
    val defaultToolsApprovalMode: String = "",
    val enabledTools: List<String> = emptyList(),
    val disabledTools: List<String> = emptyList(),
    val startupReadiness: String = "",
) {
    val endpointSummary: String
        get() = if (isRemoteHttp) {
            url
        } else {
            buildString {
                append(command)
                if (args.isNotEmpty()) {
                    append(' ')
                    append(args.joinToString(" "))
                }
            }.trim()
        }
}

/**
 * Local on-device storage breakdown for Resource Management.
 */
data class StorageBreakdown(
    val runtimeBytes: Long = 0L,
    val codexHomeBytes: Long = 0L,
    val projectsBytes: Long = 0L,
    val cacheBytes: Long = 0L,
) {
    val totalBytes: Long get() = runtimeBytes + codexHomeBytes + projectsBytes + cacheBytes
}

/**
 * Curated one-tap MCP server presets so users never need to hand-edit `[mcp_servers]` TOML.
 */
data class McpServerPreset(
    val id: String,
    val titleZh: String,
    val titleEn: String,
    val descZh: String,
    val descEn: String,
    val command: String,
    val args: List<String>,
)

internal val CURATED_MCP_PRESETS: List<McpServerPreset> = listOf(
    McpServerPreset(
        id = "filesystem",
        titleZh = "Filesystem 文件系统", // i18n-ok
        titleEn = "Filesystem",
        descZh = "安全读写本地项目文件与目录", // i18n-ok
        descEn = "Read & write workspace files safely",
        command = "npx",
        args = listOf("-y", "@modelcontextprotocol/server-filesystem", "/root/projects"),
    ),
    McpServerPreset(
        id = "fetch",
        titleZh = "Fetch 网页抓取", // i18n-ok
        titleEn = "Web Fetch",
        descZh = "抓取网页内容并转换为 Markdown", // i18n-ok
        descEn = "Fetch web pages and convert to Markdown",
        command = "npx",
        args = listOf("-y", "@modelcontextprotocol/server-fetch"),
    ),
    McpServerPreset(
        id = "memory",
        titleZh = "Memory 知识图谱", // i18n-ok
        titleEn = "Knowledge Memory",
        descZh = "持久化实体与关系记忆图谱", // i18n-ok
        descEn = "Persistent entity & relation knowledge graph",
        command = "npx",
        args = listOf("-y", "@modelcontextprotocol/server-memory"),
    ),
    McpServerPreset(
        id = "context7",
        titleZh = "Context7 最新文档", // i18n-ok
        titleEn = "Context7 Docs",
        descZh = "实时检索最新开源库 API 文档", // i18n-ok
        descEn = "Up-to-date library & framework docs",
        command = "npx",
        args = listOf("-y", "@upstash/context7-mcp@latest"),
    ),
    McpServerPreset(
        id = "sequential-thinking",
        titleZh = "Sequential Thinking", // i18n-ok
        titleEn = "Sequential Thinking",
        descZh = "结构化多步拆解与动态反思工具", // i18n-ok
        descEn = "Structured multi-step reasoning tool",
        command = "npx",
        args = listOf("-y", "@modelcontextprotocol/server-sequential-thinking"),
    ),
    McpServerPreset(
        id = "playwright",
        titleZh = "Playwright 浏览器", // i18n-ok
        titleEn = "Playwright Browser",
        descZh = "自动化网页交互、截图与端到端测试", // i18n-ok
        descEn = "Browser automation, screenshots & E2E",
        command = "npx",
        args = listOf("-y", "@playwright/mcp@latest"),
    ),
)

internal fun parseCodexConfigSnapshot(config: JsonObject): CodexConfigSnapshot {
    fun str(key: String): String? = runCatching { config[key]?.jsonPrimitive?.contentOrNull }.getOrNull()
    fun bool(key: String): Boolean? = runCatching { config[key]?.jsonPrimitive?.booleanOrNull }.getOrNull()
    fun long(key: String): Long? = runCatching { config[key]?.jsonPrimitive?.longOrNull }.getOrNull()
    fun int(key: String): Int? = runCatching { config[key]?.jsonPrimitive?.intOrNull }.getOrNull()
    fun obj(key: String): JsonObject? = runCatching { config[key]?.jsonObject }.getOrNull()

    val sandboxWs = obj("sandbox_workspace_write")
    val agentsObj = obj("agents")
    val historyObj = obj("history")
    val memoriesObj = obj("memories")
    val analyticsObj = obj("analytics")
    val feedbackObj = obj("feedback")
    val featuresObj = obj("features")
    val mcpObj = obj("mcp_servers")

    val rawApproval = when (val ap = config["approval_policy"]) {
        is JsonPrimitive -> ap.contentOrNull
        is JsonObject -> "on-request"
        else -> null
    } ?: "on-request"

    val rawReviewer = str("approvals_reviewer")?.let {
        if (it == "guardian_subagent") "auto_review" else it
    } ?: "user"

    val rawTier = str("service_tier")?.let {
        when (it.lowercase(Locale.US)) {
            "fast", "priority" -> "priority"
            "flex" -> "flex"
            else -> "default"
        }
    } ?: "default"

    return CodexConfigSnapshot(
        loaded = true,
        approvalPolicy = rawApproval,
        approvalsReviewer = rawReviewer,
        sandboxMode = str("sandbox_mode") ?: "workspace-write",
        sandboxNetworkAccess = runCatching { sandboxWs?.get("network_access")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false,
        webSearch = str("web_search") ?: "cached",
        allowLoginShell = bool("allow_login_shell") ?: true,
        backgroundTerminalMaxTimeoutMs = long("background_terminal_max_timeout"),
        codeModeEnabled = runCatching { featuresObj?.get("code_mode")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false,
        codeModeHostEnabled = runCatching { featuresObj?.get("code_mode_host")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: true,
        agentMaxThreads = runCatching { agentsObj?.get("max_threads")?.jsonPrimitive?.intOrNull }.getOrNull(),
        agentMaxDepth = runCatching { agentsObj?.get("max_depth")?.jsonPrimitive?.intOrNull }.getOrNull(),
        personality = str("personality")?.lowercase(Locale.US) ?: "none",
        reasoningEffort = str("model_reasoning_effort") ?: "medium",
        planReasoningEffort = str("plan_mode_reasoning_effort"),
        reasoningSummary = str("model_reasoning_summary") ?: "auto",
        modelVerbosity = str("model_verbosity") ?: "medium",
        serviceTier = rawTier,
        hideAgentReasoning = bool("hide_agent_reasoning") ?: false,
        showRawAgentReasoning = bool("show_raw_agent_reasoning") ?: false,
        autoCompactTokenLimit = long("model_auto_compact_token_limit"),
        postTurnCompactPercent = int("model_post_turn_compact_threshold_percent"),
        toolOutputTokenLimit = long("tool_output_token_limit"),
        includeEnvContext = bool("include_environment_context") ?: true,
        includeEnvContextTime = bool("include_environment_context_time") ?: true,
        includeAppsInstructions = bool("include_apps_instructions") ?: true,
        includeCollabInstructions = bool("include_collaboration_mode_instructions") ?: true,
        includePermissionsInstructions = bool("include_permissions_instructions") ?: true,
        historyPersistence = runCatching { historyObj?.get("persistence")?.jsonPrimitive?.contentOrNull }.getOrNull() ?: "save-all",
        memoriesUseMemories = runCatching { memoriesObj?.get("use_memories")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: true,
        memoriesGenerateMemories = runCatching { memoriesObj?.get("generate_memories")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: true,
        memoriesDedicatedTools = runCatching { memoriesObj?.get("dedicated_tools")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false,
        memoriesExtractModel = runCatching { memoriesObj?.get("extract_model")?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty(),
        memoriesConsolidationModel = runCatching { memoriesObj?.get("consolidation_model")?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty(),
        threadUnloadDelaySecs = long("thread_unload_delay_secs"),
        projectDocMaxBytes = long("project_doc_max_bytes"),
        analyticsEnabled = runCatching { analyticsObj?.get("enabled")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: true,
        feedbackEnabled = runCatching { feedbackObj?.get("enabled")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: true,
        checkForUpdateOnStartup = bool("check_for_update_on_startup") ?: true,
        suppressUnstableWarning = bool("suppress_unstable_features_warning") ?: false,
        configuredMcpNames = mcpObj?.keys.orEmpty(),
        configuredMcpServers = mcpObj?.entries?.mapNotNull { (name, elem) ->
            val entryObj = elem as? JsonObject ?: return@mapNotNull null
            name to parseMcpServerConfigEntry(name, entryObj)
        }?.toMap().orEmpty(),
    )
}

internal fun parseMcpServerConfigEntry(name: String, obj: JsonObject): McpServerConfigEntry {
    fun s(k: String): String = runCatching { obj[k]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()
    fun b(k: String, default: Boolean): Boolean = runCatching { obj[k]?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: default
    fun d(k: String): Double? = runCatching { obj[k]?.jsonPrimitive?.doubleOrNull }.getOrNull()
    fun strList(k: String): List<String> = runCatching {
        obj[k]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
    }.getOrNull().orEmpty()
    fun strMap(k: String): Map<String, String> = runCatching {
        (obj[k] as? JsonObject)?.entries?.mapNotNull { (ek, ev) ->
            val v = ev.jsonPrimitive.contentOrNull ?: return@mapNotNull null
            ek to v
        }?.toMap()
    }.getOrNull().orEmpty()

    val url = s("url")
    val command = s("command")
    val isRemote = url.isNotBlank() && command.isBlank()
    return McpServerConfigEntry(
        name = name,
        enabled = b("enabled", true),
        isRemoteHttp = isRemote,
        url = url,
        command = command,
        args = strList("args"),
        cwd = s("cwd"),
        env = strMap("env"),
        httpHeaders = strMap("http_headers"),
        bearerTokenEnvVar = s("bearer_token_env_var"),
        startupTimeoutSec = d("startup_timeout_sec"),
        toolTimeoutSec = d("tool_timeout_sec"),
        required = b("required", false),
        defaultToolsApprovalMode = s("default_tools_approval_mode"),
        enabledTools = strList("enabled_tools"),
        disabledTools = strList("disabled_tools"),
        startupReadiness = s("startup_readiness"),
    )
}

/**
 * Parses `KEY=VALUE` lines (or `Header: Value` when [allowColonSeparator] is true) into a LinkedHashMap.
 * Ignores blank lines and `#` comment lines; preserves `=` inside values.
 */
internal fun parseKeyValueLines(raw: String, allowColonSeparator: Boolean = false): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    for (line in raw.lineSequence()) {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
        val eqIdx = trimmed.indexOf('=')
        val colonIdx = if (allowColonSeparator) trimmed.indexOf(':') else -1
        val splitIdx = when {
            eqIdx > 0 && (colonIdx < 0 || eqIdx < colonIdx) -> eqIdx
            colonIdx > 0 -> colonIdx
            else -> -1
        }
        if (splitIdx <= 0) continue
        val key = trimmed.substring(0, splitIdx).trim()
        val value = trimmed.substring(splitIdx + 1).trim()
        if (key.isNotEmpty()) result[key] = value
    }
    return result
}

internal fun formatKeyValueLines(map: Map<String, String>): String =
    map.entries.joinToString("\n") { (k, v) -> "$k=$v" }

/**
 * Splits a shell argument line honoring single/double quotes and backslash escapes.
 */
internal fun splitShellArgs(raw: String): List<String> {
    val result = mutableListOf<String>()
    val cur = StringBuilder()
    var quote: Char? = null
    var escaping = false
    var hasToken = false
    for (ch in raw) {
        if (escaping) {
            cur.append(ch)
            escaping = false
            hasToken = true
            continue
        }
        if (ch == '\\' && quote != '\'') {
            escaping = true
            continue
        }
        if (quote != null) {
            if (ch == quote) {
                quote = null
            } else {
                cur.append(ch)
                hasToken = true
            }
            continue
        }
        when {
            ch == '\'' || ch == '"' -> {
                quote = ch
                hasToken = true
            }
            ch.isWhitespace() -> {
                if (hasToken) {
                    result.add(cur.toString())
                    cur.setLength(0)
                    hasToken = false
                }
            }
            else -> {
                cur.append(ch)
                hasToken = true
            }
        }
    }
    if (escaping) cur.append('\\')
    if (hasToken || cur.isNotEmpty()) {
        result.add(cur.toString())
    }
    return result
}

internal fun parseCsvList(raw: String): List<String> =
    raw.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/**
 * Atomically writes a single Codex config key via `config/batchWrite(reloadUserConfig = true)`
 * and refreshes the live structured config snapshot.
 */
fun CodexEcosystemController.writeConfigSettingsBatch(
    context: Context,
    edits: List<ConfigEdit>,
    successLabel: String,
) {
    if (edits.isEmpty()) return
    val client = CodexAppServerHost.shared.client
    if (client == null) {
        _state.update {
            it.copy(errorMessage = tr("Codex 引擎尚未连接，请稍后重试", "Codex server not connected yet"))
        }
        return
    }
    val app = context.applicationContext
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.config.batchWrite(edits = edits, reloadUserConfig = true)
        }.onSuccess {
            edits.forEach { syncChatControllerFromConfig(it.keyPath, it.value) }
            val refreshedConfig = runCatching { client.config.read().config }.getOrNull()
            val refreshedText = withContext(Dispatchers.IO) {
                runCatching { CodexConfigBootstrapper.ensureReady(activeCodexHome(app)).readText() }.getOrDefault("")
            }
            _state.update { cur ->
                cur.copy(
                    loading = false,
                    config = refreshedConfig?.let(::parseCodexConfigSnapshot) ?: cur.config,
                    configTomlContent = refreshedText.ifBlank { cur.configTomlContent },
                    statusMessage = successLabel,
                )
            }
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

fun CodexEcosystemController.writeConfigSetting(
    context: Context,
    keyPath: String,
    value: JsonElement,
    successLabel: String,
    mergeStrategy: MergeStrategy = MergeStrategy.Replace,
) {
    val client = CodexAppServerHost.shared.client
    if (client == null) {
        _state.update {
            it.copy(errorMessage = tr("Codex 引擎尚未连接，请稍后重试", "Codex server not connected yet"))
        }
        return
    }
    val app = context.applicationContext
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.config.batchWrite(
                edits = listOf(ConfigEdit(keyPath = keyPath, value = value, mergeStrategy = mergeStrategy)),
                reloadUserConfig = true,
            )
        }.onSuccess {
            syncChatControllerFromConfig(keyPath, value)
            val refreshedConfig = runCatching { client.config.read().config }.getOrNull()
            val refreshedText = withContext(Dispatchers.IO) {
                runCatching { CodexConfigBootstrapper.ensureReady(activeCodexHome(app)).readText() }.getOrDefault("")
            }
            _state.update { cur ->
                cur.copy(
                    loading = false,
                    config = refreshedConfig?.let(::parseCodexConfigSnapshot) ?: cur.config,
                    configTomlContent = refreshedText.ifBlank { cur.configTomlContent },
                    statusMessage = successLabel,
                )
            }
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

/**
 * Atomically toggles Code Mode (`features.code_mode` + `features.code_mode_host`) via
 * `config/batchWrite(reloadUserConfig = true)` so V8 `exec`/`wait` orchestration takes effect immediately.
 */
fun CodexEcosystemController.setCodeModeEnabled(
    context: Context,
    enabled: Boolean,
) {
    val client = CodexAppServerHost.shared.client
    if (client == null) {
        _state.update {
            it.copy(errorMessage = tr("Codex 引擎尚未连接，请稍后重试", "Codex server not connected yet"))
        }
        return
    }
    val app = context.applicationContext
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        val edits = buildList {
            add(ConfigEdit(keyPath = "features.code_mode", value = JsonPrimitive(enabled), mergeStrategy = MergeStrategy.Replace))
            if (enabled) {
                add(ConfigEdit(keyPath = "features.code_mode_host", value = JsonPrimitive(true), mergeStrategy = MergeStrategy.Replace))
            }
        }
        runCatching {
            client.config.batchWrite(
                edits = edits,
                reloadUserConfig = true,
            )
        }.onSuccess {
            val refreshedConfig = runCatching { client.config.read().config }.getOrNull()
            val refreshedText = withContext(Dispatchers.IO) {
                runCatching { CodexConfigBootstrapper.ensureReady(activeCodexHome(app)).readText() }.getOrDefault("")
            }
            _state.update { cur ->
                cur.copy(
                    loading = false,
                    config = refreshedConfig?.let(::parseCodexConfigSnapshot) ?: cur.config,
                    configTomlContent = refreshedText.ifBlank { cur.configTomlContent },
                    statusMessage = if (enabled) {
                        tr("已开启 Code Mode (V8 exec/wait 编排)", "Code Mode enabled (V8 exec/wait)")
                    } else {
                        tr("已关闭 Code Mode（恢复标准直连工具）", "Code Mode disabled (direct tools)")
                    },
                )
            }
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

private fun syncChatControllerFromConfig(keyPath: String, value: JsonElement) {
    val strVal = (value as? JsonPrimitive)?.contentOrNull ?: return
    when (keyPath) {
        "model_reasoning_effort" -> {
            val mapped = when (strVal.lowercase(Locale.US)) {
                "none" -> ReasoningEffort.None
                "minimal" -> ReasoningEffort.Minimal
                "low" -> ReasoningEffort.Low
                "medium" -> ReasoningEffort.Medium
                "high" -> ReasoningEffort.High
                "xhigh" -> ReasoningEffort.XHigh
                else -> null
            }
            if (mapped != null) CodexChatController.shared.setEffort(mapped)
        }
        "service_tier" -> {
            val mapped = when (strVal.lowercase(Locale.US)) {
                "priority", "fast" -> ServiceTier.Fast
                "flex" -> ServiceTier.Flex
                else -> null
            }
            CodexChatController.shared.setServiceTier(mapped)
        }
    }
}

/**
 * Saves or updates a complete upstream `RawMcpServerConfig` entry into `[mcp_servers.<name>]`
 * via `config/batchWrite(Replace, reloadUserConfig = true)` and immediately reloads MCP servers.
 */
fun CodexEcosystemController.saveMcpServerConfig(
    context: Context,
    entry: McpServerConfigEntry,
    isEdit: Boolean = false,
) {
    val cleanName = entry.name.trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
    val target = if (entry.isRemoteHttp) entry.url.trim() else entry.command.trim()
    if (cleanName.isEmpty() || target.isEmpty()) {
        _state.update {
            it.copy(errorMessage = tr("请填写服务器名称与地址/命令", "Server name and URL/command are required"))
        }
        return
    }
    val client = CodexAppServerHost.shared.client
    if (client == null) {
        _state.update { it.copy(errorMessage = tr("Codex 引擎尚未连接", "Codex server not connected")) }
        return
    }
    val payload = buildJsonObject {
        put("enabled", JsonPrimitive(entry.enabled))
        if (entry.isRemoteHttp) {
            put("url", JsonPrimitive(target))
            if (entry.bearerTokenEnvVar.isNotBlank()) {
                put("bearer_token_env_var", JsonPrimitive(entry.bearerTokenEnvVar.trim()))
            }
            if (entry.httpHeaders.isNotEmpty()) {
                put(
                    "http_headers",
                    buildJsonObject {
                        entry.httpHeaders.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                    },
                )
            }
        } else {
            put("command", JsonPrimitive(target))
            if (entry.args.isNotEmpty()) {
                put("args", JsonArray(entry.args.map { JsonPrimitive(it) }))
            }
            if (entry.cwd.isNotBlank()) {
                put("cwd", JsonPrimitive(entry.cwd.trim()))
            }
            if (entry.env.isNotEmpty()) {
                put(
                    "env",
                    buildJsonObject {
                        entry.env.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                    },
                )
            }
        }
        entry.startupTimeoutSec?.takeIf { it > 0.0 }?.let {
            put("startup_timeout_sec", JsonPrimitive(it))
        }
        entry.toolTimeoutSec?.takeIf { it > 0.0 }?.let {
            put("tool_timeout_sec", JsonPrimitive(it))
        }
        if (entry.required) {
            put("required", JsonPrimitive(true))
        }
        if (entry.defaultToolsApprovalMode.isNotBlank()) {
            put("default_tools_approval_mode", JsonPrimitive(entry.defaultToolsApprovalMode))
        }
        if (entry.enabledTools.isNotEmpty()) {
            put("enabled_tools", JsonArray(entry.enabledTools.map { JsonPrimitive(it) }))
        }
        if (entry.disabledTools.isNotEmpty()) {
            put("disabled_tools", JsonArray(entry.disabledTools.map { JsonPrimitive(it) }))
        }
        if (entry.startupReadiness.isNotBlank()) {
            put("startup_readiness", JsonPrimitive(entry.startupReadiness))
        }
    }
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.config.batchWrite(
                edits = listOf(
                    ConfigEdit(
                        keyPath = "mcp_servers.$cleanName",
                        value = payload,
                        mergeStrategy = MergeStrategy.Replace,
                    ),
                ),
                reloadUserConfig = true,
            )
            runCatching { client.ecosystem.mcpReload() }
        }.onSuccess {
            _state.update {
                it.copy(
                    statusMessage = if (isEdit) {
                        tr("已更新并重载 MCP 服务器：$cleanName", "Updated & reloaded MCP server: $cleanName")
                    } else {
                        tr("已添加并重载 MCP 服务器：$cleanName", "Added & reloaded MCP server: $cleanName")
                    },
                )
            }
            refresh(context)
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

fun CodexEcosystemController.addCustomMcpServer(
    context: Context,
    name: String,
    isRemoteHttp: Boolean,
    urlOrCommand: String,
    argsLine: String = "",
    bearerEnvVar: String = "",
) {
    saveMcpServerConfig(
        context = context,
        entry = McpServerConfigEntry(
            name = name,
            enabled = true,
            isRemoteHttp = isRemoteHttp,
            url = if (isRemoteHttp) urlOrCommand else "",
            command = if (isRemoteHttp) "" else urlOrCommand,
            args = if (isRemoteHttp) emptyList() else splitShellArgs(argsLine),
            bearerTokenEnvVar = bearerEnvVar,
        ),
        isEdit = false,
    )
}

fun CodexEcosystemController.installMcpPreset(context: Context, preset: McpServerPreset) {
    val client = CodexAppServerHost.shared.client
    if (client == null) {
        _state.update { it.copy(errorMessage = tr("Codex 引擎尚未连接", "Codex server not connected")) }
        return
    }
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        val payload = buildJsonObject {
            put("command", JsonPrimitive(preset.command))
            put("args", JsonArray(preset.args.map { JsonPrimitive(it) }))
            put("enabled", JsonPrimitive(true))
        }
        runCatching {
            client.config.batchWrite(
                edits = listOf(ConfigEdit(keyPath = "mcp_servers.${preset.id}", value = payload, mergeStrategy = MergeStrategy.Upsert)),
                reloadUserConfig = true,
            )
            runCatching { client.ecosystem.mcpReload() }
        }.onSuccess {
            _state.update {
                it.copy(
                    statusMessage = tr(
                        "已一键接入 MCP：${preset.id}",
                        "Added & reloaded MCP: ${preset.id}",
                    ),
                )
            }
            refresh(context)
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

/**
 * Enables or disables an existing MCP server entry via `config/batchWrite` + `mcpReload()`.
 */
fun CodexEcosystemController.toggleMcpServerEnabled(context: Context, serverName: String, enabled: Boolean) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.config.batchWrite(
                edits = listOf(ConfigEdit(keyPath = "mcp_servers.$serverName.enabled", value = JsonPrimitive(enabled))),
                reloadUserConfig = true,
            )
            runCatching { client.ecosystem.mcpReload() }
        }.onSuccess {
            _state.update {
                it.copy(
                    statusMessage = if (enabled) {
                        tr("已启用 MCP：$serverName", "Enabled MCP: $serverName")
                    } else {
                        tr("已停用 MCP：$serverName", "Disabled MCP: $serverName")
                    },
                )
            }
            refresh(context)
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

/**
 * Removes an MCP server entry from `config.toml` via `config/batchWrite(null)` + `mcpReload()`.
 */
fun CodexEcosystemController.removeMcpServer(context: Context, serverName: String) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.config.batchWrite(
                edits = listOf(ConfigEdit(keyPath = "mcp_servers.$serverName", value = JsonNull)),
                reloadUserConfig = true,
            )
            runCatching { client.ecosystem.mcpReload() }
        }.onSuccess {
            _state.update {
                it.copy(statusMessage = tr("已移除 MCP：$serverName", "Removed MCP: $serverName"))
            }
            refresh(context)
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

internal fun computeStorageBreakdown(context: Context): StorageBreakdown {
    val app = context.applicationContext
    val paths = RuntimePaths(
        filesDir = app.filesDir,
        nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
        systemOverride = RuntimePreferences.get(app).selectedSystem,
    )
    val layout = paths.layout()
    val codexHome = layout.hostCodexHome
    val projectsDir = layout.hostProjectsRoot
    val codexTmp = File(codexHome, "tmp")
    val codexLog = File(codexHome, "log")

    val codexHomeBytes = dirSizeBytes(codexHome, maxDepth = 5)
    val projectsBytes = dirSizeBytes(projectsDir, maxDepth = 5)
    val cacheBytes = dirSizeBytes(app.cacheDir, maxDepth = 4) +
        dirSizeBytes(codexTmp, maxDepth = 3) +
        dirSizeBytes(codexLog, maxDepth = 3)
    val totalFilesDirBytes = dirSizeBytes(app.filesDir, maxDepth = 4)
    val runtimeBytes = (totalFilesDirBytes - codexHomeBytes - projectsBytes).coerceAtLeast(0L)

    return StorageBreakdown(
        runtimeBytes = runtimeBytes,
        codexHomeBytes = codexHomeBytes,
        projectsBytes = projectsBytes,
        cacheBytes = cacheBytes,
    )
}

/**
 * Safely clears Android app cache + `~/.codex/tmp` + rotated log files without touching
 * user code, credentials, sessions, or config.
 */
fun CodexEcosystemController.clearSafeCaches(context: Context) {
    val app = context.applicationContext
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        val (freed, updated) = withContext(Dispatchers.IO) {
            val before = computeStorageBreakdown(app)
            val codexHome = activeCodexHome(app)
            deleteChildrenSafely(app.cacheDir)
            deleteChildrenSafely(File(codexHome, "tmp"))
            File(codexHome, "log").listFiles()?.forEach { f ->
                if (f.isFile && (f.name.endsWith(".log") || f.name.endsWith(".old"))) {
                    runCatching { f.delete() }
                }
            }
            val after = computeStorageBreakdown(app)
            val delta = (before.cacheBytes - after.cacheBytes).coerceAtLeast(0L)
            delta to after
        }
        _state.update {
            it.copy(
                loading = false,
                storage = updated,
                statusMessage = tr(
                    "安全缓存清理完成，释放 ${formatByteSize(freed)}",
                    "Cleared safe caches, freed ${formatByteSize(freed)}",
                ),
            )
        }
    }
}

private fun deleteChildrenSafely(dir: File) {
    if (!dir.exists() || !dir.isDirectory) return
    dir.listFiles()?.forEach { child ->
        runCatching { child.deleteRecursively() }
    }
}

private fun dirSizeBytes(root: File, maxDepth: Int): Long {
    if (!root.exists()) return 0L
    if (root.isFile) return root.length()
    var total = 0L
    val stack = ArrayDeque<Pair<File, Int>>()
    stack.add(root to 0)
    var visited = 0
    while (stack.isNotEmpty() && visited < 15_000) {
        val (dir, depth) = stack.removeLast()
        val children = dir.listFiles() ?: continue
        for (child in children) {
            visited++
            if (child.isFile) {
                total += child.length()
            } else if (child.isDirectory && depth < maxDepth) {
                // Skip symlinks to prevent cycles inside Linux rootfs
                val isSymlink = runCatching { child.canonicalPath != child.absolutePath }.getOrDefault(false)
                if (!isSymlink) stack.add(child to depth + 1)
            }
        }
    }
    return total
}

internal fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
