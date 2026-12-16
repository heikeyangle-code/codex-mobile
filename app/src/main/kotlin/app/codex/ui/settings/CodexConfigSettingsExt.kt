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
 * Upstream `GranularApprovalConfig` inside `approval_policy = { granular = { ... } }`.
 */
data class GranularApprovalSnapshot(
    val sandboxApproval: Boolean = true,
    val rules: Boolean = true,
    val mcpElicitations: Boolean = true,
    val requestPermissions: Boolean = false,
    val skillApproval: Boolean = false,
)

/**
 * Upstream `ShellEnvironmentPolicyToml` (`[shell_environment_policy]`).
 */
data class ShellEnvPolicySnapshot(
    val inherit: String = "core", // "core" | "all" | "none"
    val ignoreDefaultExcludes: Boolean = false,
    val experimentalUseProfile: Boolean = false,
    val setVars: Map<String, String> = emptyMap(),
)

/**
 * Upstream `HookHandlerConfig` inside `[hooks.<EventName>]` matcher groups.
 */
data class InlineHookHandler(
    val type: String = "command", // "command" | "mcp_tool" | "prompt" | "agent"
    val command: String = "",
    val server: String = "",
    val tool: String = "",
    val isAsync: Boolean = false,
    val timeoutSec: Long? = null,
    val onFailure: String = "continue", // "continue" | "block"
    val statusMessage: String = "",
)

/**
 * Upstream `MatcherGroup` inside `[hooks.<EventName>]`.
 */
data class InlineHookMatcherGroup(
    val matcher: String? = null,
    val hooks: List<InlineHookHandler> = emptyList(),
)

/**
 * Upstream `HookStateToml` (`[hooks.state.<key>]`).
 */
data class HookStateEntry(
    val enabled: Boolean? = null,
    val trustedHash: String? = null,
    val trustedContentHash: String? = null,
)

/**
 * Upstream `PluginConfig` (`[plugins."<plugin>@<marketplace>"]`).
 */
data class PluginConfigOverride(
    val enabled: Boolean? = null,
    val autoProvision: Boolean? = null,
    val remotePluginId: String? = null,
    val releaseId: String? = null,
)

/**
 * Upstream `AppConfig` / `AppsDefaultConfig` (`[apps.<id>]` or `[apps._default]`).
 */
data class AppConfigOverride(
    val enabled: Boolean = true,
    val defaultToolsEnabled: Boolean = true,
    val defaultToolsApprovalMode: String = "", // "" | "auto" | "prompt" | "writes" | "approve"
    val destructiveEnabled: Boolean? = null,
    val openWorldEnabled: Boolean? = null,
    val approvalsReviewer: String = "", // "" | "user" | "auto_review"
)

/**
 * Upstream `MarketplaceConfig` (`[marketplaces.<name>]`).
 */
data class MarketplaceConfigOverride(
    val name: String,
    val autoUpdate: Boolean = false,
    val source: String = "",
    val ref: String = "",
    val lastUpdated: String = "",
    val lastRevision: String = "",
)

/**
 * Upstream `ConfigProfile` summary (`[profiles.<name>]`).
 */
data class ConfigProfileSummary(
    val name: String,
    val model: String = "",
    val modelProvider: String = "",
    val approvalPolicy: String = "",
    val sandboxMode: String = "",
    val reasoningEffort: String = "",
)

/**
 * Complete structured snapshot of live Codex `config/read` values aligned 1:1 with
 * upstream `openai/codex` `rust-v0.177.4` `config-schema.json`.
 */
data class CodexConfigSnapshot(
    val loaded: Boolean = false,
    // Profiles & Instructions
    val activeProfile: String = "",
    val profiles: Map<String, ConfigProfileSummary> = emptyMap(),
    val developerInstructions: String = "",
    val reviewModel: String = "",
    val projectDocFallbackFilenames: List<String> = emptyList(),
    val projectRootMarkers: List<String> = emptyList(),
    val notifyCommand: List<String> = emptyList(),
    val fileOpener: String = "none",
    // Tools, Approvals, Permissions & Sandbox
    val approvalPolicy: String = "on-request", // "on-request" | "never" | "granular"
    val granularApproval: GranularApprovalSnapshot = GranularApprovalSnapshot(),
    val approvalsReviewer: String = "user",
    val defaultPermissions: String = "",
    val permissionProfiles: List<String> = emptyList(),
    val sandboxMode: String = "workspace-write",
    val sandboxNetworkAccess: Boolean = false,
    val sandboxWritableRoots: List<String> = emptyList(),
    val sandboxExcludeSlashTmp: Boolean = false,
    val sandboxExcludeTmpdirEnvVar: Boolean = false,
    val shellEnvPolicy: ShellEnvPolicySnapshot = ShellEnvPolicySnapshot(),
    val webSearch: String = "cached",
    val allowLoginShell: Boolean = true,
    val backgroundTerminalMaxTimeoutMs: Long? = null,
    val codeModeEnabled: Boolean = false,
    val codeModeHostEnabled: Boolean = true,
    // Multi-Agent (AgentsToml — exact upstream rust-v0.177.4 keys)
    val agentsEnabled: Boolean = true,
    val agentMaxConcurrentThreads: Int? = null,
    val agentMaxDepth: Int? = null,
    val agentDefaultSubagentModel: String = "",
    val agentDefaultSubagentEffort: String = "",
    val agentInterruptMessage: Boolean = true,
    // Reasoning, Context, Responses, Goals & Memory
    val reasoningEffort: String = "medium",
    val planReasoningEffort: String? = null,
    val reasoningSummary: String = "auto",
    val modelVerbosity: String = "medium",
    val serviceTier: String = "default",
    val hideAgentReasoning: Boolean = false,
    val showRawAgentReasoning: Boolean = false,
    val modelContextWindow: Long? = null,
    val autoCompactTokenLimit: Long? = null,
    val autoCompactTokenLimitScope: String = "total", // "total" | "body_after_prefix"
    val postTurnCompactPercent: Int? = null,
    val toolOutputTokenLimit: Long? = null,
    val responsesProcessMode: String = "streaming", // "streaming" | "after_complete_response"
    val maxGoalTokenBudget: Long? = null,
    val includeEnvContext: Boolean = true,
    val includeEnvContextTime: Boolean = true,
    val includeAppsInstructions: Boolean = true,
    val includeCollabInstructions: Boolean = true,
    val includePermissionsInstructions: Boolean = true,
    val historyPersistence: String = "save-all",
    val historyMaxBytes: Long? = null,
    val memoriesUseMemories: Boolean = true,
    val memoriesGenerateMemories: Boolean = true,
    val memoriesDedicatedTools: Boolean = false,
    val memoriesDisableOnExternalContext: Boolean = false,
    val memoriesVersion: String = "v2",
    val memoriesExtractModel: String = "",
    val memoriesConsolidationModel: String = "",
    val memoriesConsolidationServiceTier: String = "default",
    val memoriesMaxRawForConsolidation: Int? = null,
    // Extensions Config Overlays (Skills, Hooks, Plugins, Marketplaces, Apps, MCP Global)
    val skillsIncludeInstructions: Boolean = true,
    val skillsBundledEnabled: Boolean = true,
    val skillsMaxContextTokens: Int? = null,
    val mcpOAuthCredentialsStore: String = "auto", // "auto" | "file" | "keyring" | "disabled"
    val mcpOptionalStartupGraceMs: Long? = null,
    val mcpOAuthCallbackPort: Int? = null,
    val inlineHooks: Map<String, List<InlineHookMatcherGroup>> = emptyMap(),
    val hookStates: Map<String, HookStateEntry> = emptyMap(),
    val pluginsDefaultEnabled: Boolean = true,
    val pluginOverrides: Map<String, PluginConfigOverride> = emptyMap(),
    val marketplaceOverrides: Map<String, MarketplaceConfigOverride> = emptyMap(),
    val appsDefaultOverride: AppConfigOverride = AppConfigOverride(),
    val appOverrides: Map<String, AppConfigOverride> = emptyMap(),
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
    fun strList(key: String): List<String> = runCatching {
        config[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
    }.getOrNull().orEmpty()

    fun oStr(o: JsonObject?, k: String): String? = runCatching { o?.get(k)?.jsonPrimitive?.contentOrNull }.getOrNull()
    fun oBool(o: JsonObject?, k: String): Boolean? = runCatching { o?.get(k)?.jsonPrimitive?.booleanOrNull }.getOrNull()
    fun oInt(o: JsonObject?, k: String): Int? = runCatching { o?.get(k)?.jsonPrimitive?.intOrNull }.getOrNull()
    fun oLong(o: JsonObject?, k: String): Long? = runCatching { o?.get(k)?.jsonPrimitive?.longOrNull }.getOrNull()
    fun oObj(o: JsonObject?, k: String): JsonObject? = runCatching { o?.get(k)?.jsonObject }.getOrNull()
    fun oStrList(o: JsonObject?, k: String): List<String> = runCatching {
        o?.get(k)?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
    }.getOrNull().orEmpty()
    fun oStrMap(o: JsonObject?, k: String): Map<String, String> = runCatching {
        (o?.get(k) as? JsonObject)?.entries?.mapNotNull { (ek, ev) ->
            val v = ev.jsonPrimitive.contentOrNull ?: return@mapNotNull null
            ek to v
        }?.toMap()
    }.getOrNull().orEmpty()

    val sandboxWs = obj("sandbox_workspace_write")
    val shellEnvObj = obj("shell_environment_policy")
    val agentsObj = obj("agents")
    val historyObj = obj("history")
    val memoriesObj = obj("memories")
    val goalsObj = obj("goals")
    val responsesObj = obj("responses")
    val analyticsObj = obj("analytics")
    val feedbackObj = obj("feedback")
    val featuresObj = obj("features")
    val mcpObj = obj("mcp_servers")
    val skillsObj = obj("skills")
    val hooksObj = obj("hooks")
    val pluginsObj = obj("plugins")
    val marketplacesObj = obj("marketplaces")
    val appsObj = obj("apps")
    val profilesObj = obj("profiles")
    val permissionsObj = obj("permissions")

    // Parse approval_policy (string or { granular = { ... } })
    var granularSnap = GranularApprovalSnapshot()
    val rawApproval = when (val ap = config["approval_policy"]) {
        is JsonPrimitive -> ap.contentOrNull ?: "on-request"
        is JsonObject -> {
            val g = oObj(ap, "granular") ?: ap
            granularSnap = GranularApprovalSnapshot(
                sandboxApproval = oBool(g, "sandbox_approval") ?: true,
                rules = oBool(g, "rules") ?: true,
                mcpElicitations = oBool(g, "mcp_elicitations") ?: true,
                requestPermissions = oBool(g, "request_permissions") ?: false,
                skillApproval = oBool(g, "skill_approval") ?: false,
            )
            "granular"
        }
        else -> "on-request"
    }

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

    // Parse profiles
    val parsedProfiles = profilesObj?.entries?.mapNotNull { (pName, elem) ->
        val po = elem as? JsonObject ?: return@mapNotNull null
        val pAp = when (val a = po["approval_policy"]) {
            is JsonPrimitive -> a.contentOrNull.orEmpty()
            is JsonObject -> "granular"
            else -> ""
        }
        pName to ConfigProfileSummary(
            name = pName,
            model = oStr(po, "model").orEmpty(),
            modelProvider = oStr(po, "model_provider").orEmpty(),
            approvalPolicy = pAp,
            sandboxMode = oStr(po, "sandbox_mode").orEmpty(),
            reasoningEffort = oStr(po, "model_reasoning_effort").orEmpty(),
        )
    }?.toMap().orEmpty()

    // Parse hooks (inline event groups + hooks.state.<key>)
    val parsedInlineHooks = LinkedHashMap<String, List<InlineHookMatcherGroup>>()
    if (hooksObj != null) {
        for (ev in UPSTREAM_HOOK_EVENTS) {
            val arr = runCatching { hooksObj[ev]?.jsonArray }.getOrNull() ?: continue
            val groups = arr.mapNotNull { gElem ->
                val gObj = gElem as? JsonObject ?: return@mapNotNull null
                val matcher = oStr(gObj, "matcher")?.takeIf { it.isNotBlank() }
                val handlers = (gObj["hooks"] as? JsonArray)?.mapNotNull { hElem ->
                    val hObj = hElem as? JsonObject ?: return@mapNotNull null
                    InlineHookHandler(
                        type = oStr(hObj, "type") ?: "command",
                        command = oStr(hObj, "command").orEmpty(),
                        server = oStr(hObj, "server").orEmpty(),
                        tool = oStr(hObj, "tool").orEmpty(),
                        isAsync = oBool(hObj, "async") ?: false,
                        timeoutSec = oLong(hObj, "timeout"),
                        onFailure = oStr(hObj, "onFailure") ?: "continue",
                        statusMessage = oStr(hObj, "statusMessage").orEmpty(),
                    )
                }.orEmpty()
                InlineHookMatcherGroup(matcher = matcher, hooks = handlers)
            }
            if (groups.isNotEmpty()) parsedInlineHooks[ev] = groups
        }
    }
    val parsedHookStates = (oObj(hooksObj, "state"))?.entries?.mapNotNull { (hKey, elem) ->
        val sObj = elem as? JsonObject ?: return@mapNotNull null
        hKey to HookStateEntry(
            enabled = oBool(sObj, "enabled"),
            trustedHash = oStr(sObj, "trusted_hash"),
            trustedContentHash = oStr(sObj, "trusted_content_hash"),
        )
    }?.toMap().orEmpty()

    // Parse plugins._default & plugins.<id>
    val pluginsDefaultEnabled = oBool(oObj(pluginsObj, "_default"), "enabled") ?: true
    val parsedPluginOverrides = pluginsObj?.entries?.mapNotNull { (pid, elem) ->
        if (pid == "_default") return@mapNotNull null
        val po = elem as? JsonObject ?: return@mapNotNull null
        pid to PluginConfigOverride(
            enabled = oBool(po, "enabled"),
            autoProvision = oBool(po, "auto_provision"),
            remotePluginId = oStr(po, "remote_plugin_id"),
            releaseId = oStr(po, "release_id"),
        )
    }?.toMap().orEmpty()

    // Parse marketplaces.<name>
    val parsedMarketplaces = marketplacesObj?.entries?.mapNotNull { (mName, elem) ->
        val mo = elem as? JsonObject ?: return@mapNotNull null
        mName to MarketplaceConfigOverride(
            name = mName,
            autoUpdate = oBool(mo, "auto_update") ?: false,
            source = oStr(mo, "source").orEmpty(),
            ref = oStr(mo, "ref").orEmpty(),
            lastUpdated = oStr(mo, "last_updated").orEmpty(),
            lastRevision = oStr(mo, "last_revision").orEmpty(),
        )
    }?.toMap().orEmpty()

    // Parse apps._default & apps.<id>
    fun parseAppOverride(ao: JsonObject?): AppConfigOverride = AppConfigOverride(
        enabled = oBool(ao, "enabled") ?: true,
        defaultToolsEnabled = oBool(ao, "default_tools_enabled") ?: true,
        defaultToolsApprovalMode = oStr(ao, "default_tools_approval_mode").orEmpty(),
        destructiveEnabled = oBool(ao, "destructive_enabled"),
        openWorldEnabled = oBool(ao, "open_world_enabled"),
        approvalsReviewer = oStr(ao, "approvals_reviewer")?.let {
            if (it == "guardian_subagent") "auto_review" else it
        }.orEmpty(),
    )
    val parsedAppsDefault = parseAppOverride(oObj(appsObj, "_default"))
    val parsedAppOverrides = appsObj?.entries?.mapNotNull { (aid, elem) ->
        if (aid == "_default") return@mapNotNull null
        val ao = elem as? JsonObject ?: return@mapNotNull null
        aid to parseAppOverride(ao)
    }?.toMap().orEmpty()

    return CodexConfigSnapshot(
        loaded = true,
        // Profiles & Instructions
        activeProfile = str("profile").orEmpty(),
        profiles = parsedProfiles,
        developerInstructions = str("developer_instructions").orEmpty(),
        reviewModel = str("review_model").orEmpty(),
        projectDocFallbackFilenames = strList("project_doc_fallback_filenames"),
        projectRootMarkers = strList("project_root_markers"),
        notifyCommand = strList("notify"),
        fileOpener = str("file_opener") ?: "none",
        // Tools, Approvals, Permissions & Sandbox
        approvalPolicy = rawApproval,
        granularApproval = granularSnap,
        approvalsReviewer = rawReviewer,
        defaultPermissions = str("default_permissions").orEmpty(),
        permissionProfiles = permissionsObj?.keys?.sorted().orEmpty(),
        sandboxMode = str("sandbox_mode") ?: "workspace-write",
        sandboxNetworkAccess = oBool(sandboxWs, "network_access") ?: false,
        sandboxWritableRoots = oStrList(sandboxWs, "writable_roots"),
        sandboxExcludeSlashTmp = oBool(sandboxWs, "exclude_slash_tmp") ?: false,
        sandboxExcludeTmpdirEnvVar = oBool(sandboxWs, "exclude_tmpdir_env_var") ?: false,
        shellEnvPolicy = ShellEnvPolicySnapshot(
            inherit = oStr(shellEnvObj, "inherit") ?: "core",
            ignoreDefaultExcludes = oBool(shellEnvObj, "ignore_default_excludes") ?: false,
            experimentalUseProfile = oBool(shellEnvObj, "experimental_use_profile") ?: false,
            setVars = oStrMap(shellEnvObj, "set"),
        ),
        webSearch = str("web_search") ?: "cached",
        allowLoginShell = bool("allow_login_shell") ?: true,
        backgroundTerminalMaxTimeoutMs = long("background_terminal_max_timeout"),
        codeModeEnabled = oBool(featuresObj, "code_mode") ?: false,
        codeModeHostEnabled = oBool(featuresObj, "code_mode_host") ?: true,
        // Multi-Agent (AgentsToml)
        agentsEnabled = oBool(agentsObj, "enabled") ?: true,
        agentMaxConcurrentThreads = oInt(agentsObj, "max_concurrent_threads_per_session"),
        agentMaxDepth = oInt(agentsObj, "max_depth"),
        agentDefaultSubagentModel = oStr(agentsObj, "default_subagent_model").orEmpty(),
        agentDefaultSubagentEffort = oStr(agentsObj, "default_subagent_reasoning_effort").orEmpty(),
        agentInterruptMessage = oBool(agentsObj, "interrupt_message") ?: true,
        // Reasoning, Context, Responses, Goals & Memory
        reasoningEffort = str("model_reasoning_effort") ?: "medium",
        planReasoningEffort = str("plan_mode_reasoning_effort"),
        reasoningSummary = str("model_reasoning_summary") ?: "auto",
        modelVerbosity = str("model_verbosity") ?: "medium",
        serviceTier = rawTier,
        hideAgentReasoning = bool("hide_agent_reasoning") ?: false,
        showRawAgentReasoning = bool("show_raw_agent_reasoning") ?: false,
        modelContextWindow = long("model_context_window"),
        autoCompactTokenLimit = long("model_auto_compact_token_limit"),
        autoCompactTokenLimitScope = str("model_auto_compact_token_limit_scope") ?: "total",
        postTurnCompactPercent = int("model_post_turn_compact_threshold_percent"),
        toolOutputTokenLimit = long("tool_output_token_limit"),
        responsesProcessMode = oStr(responsesObj, "process_mode") ?: "streaming",
        maxGoalTokenBudget = oLong(goalsObj, "max_goal_token_budget"),
        includeEnvContext = bool("include_environment_context") ?: true,
        includeEnvContextTime = bool("include_environment_context_time") ?: true,
        includeAppsInstructions = bool("include_apps_instructions") ?: true,
        includeCollabInstructions = bool("include_collaboration_mode_instructions") ?: true,
        includePermissionsInstructions = bool("include_permissions_instructions") ?: true,
        historyPersistence = oStr(historyObj, "persistence") ?: "save-all",
        historyMaxBytes = oLong(historyObj, "max_bytes"),
        memoriesUseMemories = oBool(memoriesObj, "use_memories") ?: true,
        memoriesGenerateMemories = oBool(memoriesObj, "generate_memories") ?: true,
        memoriesDedicatedTools = oBool(memoriesObj, "dedicated_tools") ?: false,
        memoriesDisableOnExternalContext = oBool(memoriesObj, "disable_on_external_context") ?: false,
        memoriesVersion = oStr(memoriesObj, "version") ?: "v2",
        memoriesExtractModel = oStr(memoriesObj, "extract_model").orEmpty(),
        memoriesConsolidationModel = oStr(memoriesObj, "consolidation_model").orEmpty(),
        memoriesConsolidationServiceTier = oStr(memoriesObj, "consolidation_service_tier") ?: "default",
        memoriesMaxRawForConsolidation = oInt(memoriesObj, "max_raw_memories_for_consolidation"),
        // Extensions Config Overlays
        skillsIncludeInstructions = oBool(skillsObj, "include_instructions") ?: true,
        skillsBundledEnabled = oBool(oObj(skillsObj, "bundled"), "enabled") ?: true,
        skillsMaxContextTokens = oInt(skillsObj, "max_context_tokens"),
        mcpOAuthCredentialsStore = str("mcp_oauth_credentials_store") ?: "auto",
        mcpOptionalStartupGraceMs = long("mcp_optional_startup_grace_ms"),
        mcpOAuthCallbackPort = int("mcp_oauth_callback_port"),
        inlineHooks = parsedInlineHooks,
        hookStates = parsedHookStates,
        pluginsDefaultEnabled = pluginsDefaultEnabled,
        pluginOverrides = parsedPluginOverrides,
        marketplaceOverrides = parsedMarketplaces,
        appsDefaultOverride = parsedAppsDefault,
        appOverrides = parsedAppOverrides,
        // Resources, Lifecycle & Privacy
        threadUnloadDelaySecs = long("thread_unload_delay_secs"),
        projectDocMaxBytes = long("project_doc_max_bytes"),
        analyticsEnabled = oBool(analyticsObj, "enabled") ?: true,
        feedbackEnabled = oBool(feedbackObj, "enabled") ?: true,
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

fun CodexEcosystemController.writeConfigSettingsBatch(
    context: Context,
    edits: List<ConfigEdit>,
    successLabel: String,
    refreshEcosystem: Boolean = false,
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
            if (refreshEcosystem) refresh(app)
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
    refreshEcosystem: Boolean = false,
) {
    writeConfigSettingsBatch(
        context = context,
        edits = listOf(ConfigEdit(keyPath = keyPath, value = value, mergeStrategy = mergeStrategy)),
        successLabel = successLabel,
        refreshEcosystem = refreshEcosystem,
    )
}

fun CodexEcosystemController.setCodeModeEnabled(
    context: Context,
    enabled: Boolean,
) {
    val edits = buildList {
        add(ConfigEdit(keyPath = "features.code_mode", value = JsonPrimitive(enabled), mergeStrategy = MergeStrategy.Replace))
        if (enabled) {
            add(ConfigEdit(keyPath = "features.code_mode_host", value = JsonPrimitive(true), mergeStrategy = MergeStrategy.Replace))
        }
    }
    writeConfigSettingsBatch(
        context = context,
        edits = edits,
        successLabel = if (enabled) {
            tr("已开启 Code Mode (V8 exec/wait 编排)", "Code Mode enabled (V8 exec/wait)")
        } else {
            tr("已关闭 Code Mode（恢复标准直连工具）", "Code Mode disabled (direct tools)")
        },
    )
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
