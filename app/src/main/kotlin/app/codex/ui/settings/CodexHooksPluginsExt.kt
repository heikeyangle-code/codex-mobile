package app.codex.ui.settings

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.protocol.ConfigEdit
import app.codex.protocol.MergeStrategy
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * Exact 14 lifecycle events defined by upstream `openai/codex` `rust-v0.177.4` `HooksToml`.
 */
internal val UPSTREAM_HOOK_EVENTS: List<String> = listOf(
    "SessionStart",
    "SessionEnd",
    "UserPromptSubmit",
    "PreToolUse",
    "PostToolUse",
    "PermissionRequest",
    "PreModelRequest",
    "PostModelRequest",
    "PreCompact",
    "PostCompact",
    "SubagentStart",
    "SubagentStop",
    "Interrupt",
    "Stop",
)

internal fun serializeInlineHookGroups(groups: List<InlineHookMatcherGroup>): JsonArray =
    buildJsonArray {
        groups.forEach { group ->
            add(
                buildJsonObject {
                    if (!group.matcher.isNullOrBlank()) {
                        put("matcher", JsonPrimitive(group.matcher.trim()))
                    }
                    put(
                        "hooks",
                        buildJsonArray {
                            group.hooks.forEach { h ->
                                add(
                                    buildJsonObject {
                                        put("type", JsonPrimitive(h.type))
                                        when (h.type) {
                                            "command" -> {
                                                put("command", JsonPrimitive(h.command.trim()))
                                                if (h.isAsync) put("async", JsonPrimitive(true))
                                            }
                                            "mcp_tool" -> {
                                                put("server", JsonPrimitive(h.server.trim()))
                                                put("tool", JsonPrimitive(h.tool.trim()))
                                            }
                                        }
                                        if (h.type == "command" || h.type == "mcp_tool") {
                                            h.timeoutSec?.takeIf { it > 0L }?.let {
                                                put("timeout", JsonPrimitive(it))
                                            }
                                            if (h.onFailure == "block") {
                                                put("onFailure", JsonPrimitive("block"))
                                            }
                                            if (h.statusMessage.isNotBlank()) {
                                                put("statusMessage", JsonPrimitive(h.statusMessage.trim()))
                                            }
                                        }
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
    }

/**
 * Toggles any discovered hook (`hooks/list`) on or off via upstream `[hooks.state.<key>].enabled`.
 * Uses `MergeStrategy.Upsert` on `hooks.state` with a JSON map so special characters (`.`, `:`, `/`, `@`)
 * in the hook key are preserved literally in TOML.
 */
fun CodexEcosystemController.toggleHookEnabled(
    context: Context,
    hookKey: String,
    enabled: Boolean,
) {
    val cleanKey = hookKey.trim()
    if (cleanKey.isEmpty()) return
    val client = CodexAppServerHost.shared.client
    if (client == null) {
        _state.update { it.copy(errorMessage = tr("Codex 引擎尚未连接", "Codex server not connected")) }
        return
    }
    val payload = buildJsonObject {
        put(
            cleanKey,
            buildJsonObject {
                put("enabled", JsonPrimitive(enabled))
            },
        )
    }
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.config.batchWrite(
                edits = listOf(
                    ConfigEdit(
                        keyPath = "hooks.state",
                        value = payload,
                        mergeStrategy = MergeStrategy.Upsert,
                    ),
                ),
                reloadUserConfig = true,
            )
        }.onSuccess {
            _state.update {
                it.copy(
                    statusMessage = if (enabled) {
                        tr("已启用 Hook：$cleanKey", "Enabled hook: $cleanKey")
                    } else {
                        tr("已停用 Hook：$cleanKey", "Disabled hook: $cleanKey")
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
 * Adds a new inline hook to `[hooks.<eventName>]` in `~/.codex/config.toml` and reloads `hooks/list`.
 */
fun CodexEcosystemController.addInlineHook(
    context: Context,
    eventName: String,
    matcher: String?,
    handler: InlineHookHandler,
) {
    if (eventName !in UPSTREAM_HOOK_EVENTS) {
        _state.update { it.copy(errorMessage = tr("无效的 Hook 生命周期事件", "Invalid hook lifecycle event")) }
        return
    }
    if (handler.type == "command" && handler.command.trim().isEmpty()) {
        _state.update { it.copy(errorMessage = tr("请填写要执行的 Shell 命令", "Command is required")) }
        return
    }
    if (handler.type == "mcp_tool" && (handler.server.trim().isEmpty() || handler.tool.trim().isEmpty())) {
        _state.update { it.copy(errorMessage = tr("请填写 MCP 服务器与工具名", "MCP server and tool are required")) }
        return
    }
    val existing = _state.value.config.inlineHooks[eventName].orEmpty()
    val updated = existing + InlineHookMatcherGroup(
        matcher = matcher?.trim()?.takeIf { it.isNotEmpty() },
        hooks = listOf(handler),
    )
    writeConfigSetting(
        context = context,
        keyPath = "hooks.$eventName",
        value = serializeInlineHookGroups(updated),
        successLabel = tr("已添加 Hook ($eventName)", "Added $eventName hook"),
        mergeStrategy = MergeStrategy.Replace,
        refreshEcosystem = true,
    )
}

/**
 * Deletes an inline hook handler from `[hooks.<eventName>]` in `~/.codex/config.toml`.
 */
fun CodexEcosystemController.deleteInlineHook(
    context: Context,
    eventName: String,
    groupIndex: Int,
    handlerIndex: Int,
) {
    val existing = _state.value.config.inlineHooks[eventName].orEmpty()
    if (groupIndex !in existing.indices) return
    val targetGroup = existing[groupIndex]
    if (handlerIndex !in targetGroup.hooks.indices) return

    val updated = existing.mapIndexedNotNull { gIdx, grp ->
        if (gIdx != groupIndex) grp
        else {
            val remaining = grp.hooks.filterIndexed { hIdx, _ -> hIdx != handlerIndex }
            if (remaining.isEmpty()) null else grp.copy(hooks = remaining)
        }
    }
    writeConfigSetting(
        context = context,
        keyPath = "hooks.$eventName",
        value = if (updated.isEmpty()) JsonNull else serializeInlineHookGroups(updated),
        successLabel = tr("已删除内联 Hook ($eventName)", "Removed inline $eventName hook"),
        mergeStrategy = MergeStrategy.Replace,
        refreshEcosystem = true,
    )
}

/**
 * Toggles global default activation for installed plugins (`plugins._default.enabled`).
 */
fun CodexEcosystemController.togglePluginsDefaultEnabled(context: Context, enabled: Boolean) {
    writeConfigSetting(
        context = context,
        keyPath = "plugins._default.enabled",
        value = JsonPrimitive(enabled),
        successLabel = if (enabled) {
            tr("已设为默认启用新安装插件", "Installed plugins default to enabled")
        } else {
            tr("已设为默认禁用新安装插件", "Installed plugins default to disabled")
        },
        refreshEcosystem = true,
    )
}

/**
 * Toggles a specific plugin (`plugins."<plugin>@<marketplace>".enabled`) safely via Upsert map.
 */
fun CodexEcosystemController.togglePluginEnabled(
    context: Context,
    pluginId: String,
    enabled: Boolean,
) {
    val cleanId = pluginId.trim()
    if (cleanId.isEmpty()) return
    val payload = buildJsonObject {
        put(
            cleanId,
            buildJsonObject {
                put("enabled", JsonPrimitive(enabled))
            },
        )
    }
    writeConfigSetting(
        context = context,
        keyPath = "plugins",
        value = payload,
        successLabel = if (enabled) {
            tr("已启用插件：$cleanId", "Enabled plugin: $cleanId")
        } else {
            tr("已停用插件：$cleanId", "Disabled plugin: $cleanId")
        },
        mergeStrategy = MergeStrategy.Upsert,
        refreshEcosystem = true,
    )
}

/**
 * Toggles automatic git updates for a marketplace (`marketplaces."<name>".auto_update`).
 */
fun CodexEcosystemController.toggleMarketplaceAutoUpdate(
    context: Context,
    marketplaceName: String,
    autoUpdate: Boolean,
) {
    val clean = marketplaceName.trim()
    if (clean.isEmpty()) return
    val payload = buildJsonObject {
        put(
            clean,
            buildJsonObject {
                put("auto_update", JsonPrimitive(autoUpdate))
            },
        )
    }
    writeConfigSetting(
        context = context,
        keyPath = "marketplaces",
        value = payload,
        successLabel = if (autoUpdate) {
            tr("已开启市场自动更新：$clean", "Enabled auto-update for $clean")
        } else {
            tr("已关闭市场自动更新：$clean", "Disabled auto-update for $clean")
        },
        mergeStrategy = MergeStrategy.Upsert,
        refreshEcosystem = true,
    )
}

private fun buildAppOverrideJson(override: AppConfigOverride, includeDefaultToolsEnabled: Boolean): JsonObject =
    buildJsonObject {
        put("enabled", JsonPrimitive(override.enabled))
        if (includeDefaultToolsEnabled) {
            put("default_tools_enabled", JsonPrimitive(override.defaultToolsEnabled))
        }
        if (override.defaultToolsApprovalMode.isNotBlank()) {
            put("default_tools_approval_mode", JsonPrimitive(override.defaultToolsApprovalMode))
        }
        override.destructiveEnabled?.let { put("destructive_enabled", JsonPrimitive(it)) }
        override.openWorldEnabled?.let { put("open_world_enabled", JsonPrimitive(it)) }
        if (override.approvalsReviewer.isNotBlank()) {
            put("approvals_reviewer", JsonPrimitive(override.approvalsReviewer))
        }
    }

/**
 * Updates `[apps._default]` global connector policy.
 */
fun CodexEcosystemController.updateAppsDefaultPolicy(
    context: Context,
    override: AppConfigOverride,
) {
    val payload = buildJsonObject {
        put("_default", buildAppOverrideJson(override, includeDefaultToolsEnabled = false))
    }
    writeConfigSetting(
        context = context,
        keyPath = "apps",
        value = payload,
        successLabel = tr("已更新连接器全局策略", "Updated global connector defaults"),
        mergeStrategy = MergeStrategy.Upsert,
        refreshEcosystem = true,
    )
}

/**
 * Updates `[apps."<appId>"]` per-connector policy safely via Upsert map.
 */
fun CodexEcosystemController.updateAppPolicy(
    context: Context,
    appId: String,
    override: AppConfigOverride,
) {
    val clean = appId.trim()
    if (clean.isEmpty()) return
    val payload = buildJsonObject {
        put(clean, buildAppOverrideJson(override, includeDefaultToolsEnabled = true))
    }
    writeConfigSetting(
        context = context,
        keyPath = "apps",
        value = payload,
        successLabel = tr("已更新连接器策略：$clean", "Updated connector policy: $clean"),
        mergeStrategy = MergeStrategy.Upsert,
        refreshEcosystem = true,
    )
}

/**
 * Writes upstream `AskForApproval::Granular` (`approval_policy = { granular = { ... } }`).
 */
fun CodexEcosystemController.writeGranularApprovalPolicy(
    context: Context,
    granular: GranularApprovalSnapshot,
) {
    val payload = buildJsonObject {
        put(
            "granular",
            buildJsonObject {
                put("sandbox_approval", JsonPrimitive(granular.sandboxApproval))
                put("rules", JsonPrimitive(granular.rules))
                put("mcp_elicitations", JsonPrimitive(granular.mcpElicitations))
                put("request_permissions", JsonPrimitive(granular.requestPermissions))
                put("skill_approval", JsonPrimitive(granular.skillApproval))
            },
        )
    }
    writeConfigSetting(
        context = context,
        keyPath = "approval_policy",
        value = payload,
        successLabel = tr("细粒度审批策略已保存", "Granular approval policy saved"),
        mergeStrategy = MergeStrategy.Replace,
    )
}

/**
 * Writes upstream `[shell_environment_policy]`.
 */
fun CodexEcosystemController.writeShellEnvPolicy(
    context: Context,
    policy: ShellEnvPolicySnapshot,
) {
    val payload = buildJsonObject {
        put("inherit", JsonPrimitive(policy.inherit))
        put("ignore_default_excludes", JsonPrimitive(policy.ignoreDefaultExcludes))
        put("experimental_use_profile", JsonPrimitive(policy.experimentalUseProfile))
        if (policy.setVars.isNotEmpty()) {
            put(
                "set",
                buildJsonObject {
                    policy.setVars.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                },
            )
        }
    }
    writeConfigSetting(
        context = context,
        keyPath = "shell_environment_policy",
        value = payload,
        successLabel = tr("Shell 环境变量策略已更新", "Shell environment policy updated"),
        mergeStrategy = MergeStrategy.Replace,
    )
}
