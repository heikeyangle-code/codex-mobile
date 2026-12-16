package app.codex.ui.settings

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.protocol.MergeStrategy
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * Extended ecosystem RPC actions keeping [CodexEcosystemController] concise:
 * - MCP live event streams (`mcpServer/event/stream/start`, `mcpServer/event/stream/stop`)
 * - Installed plugins & plugin skill reader (`plugin/installed`, `plugin/skill/read`)
 * - Plugin share suite (`plugin/share/save`, `plugin/share/updateTargets`, `plugin/share/list`,
 *   `plugin/share/checkout`, `plugin/share/delete`)
 * - Single-key atomic config write (`config/value/write`)
 * - External agent import history recording (`externalAgentConfig/import/recordHistory`)
 */

fun CodexEcosystemController.startMcpEventStream(serverName: String) {
    val client = CodexAppServerHost.shared.client ?: return
    val threadId = CodexAppServerHost.shared.session.value.activeThreadId
    scope.launch {
        runCatching { client.ecosystem.mcpEventStreamStart(serverName, threadId) }
            .onSuccess {
                _state.update {
                    it.copy(
                        statusMessage = tr(
                            "已开启 MCP 事件流订阅：$serverName",
                            "Started MCP event stream: $serverName",
                        ),
                    )
                }
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.stopMcpEventStream(serverName: String) {
    val client = CodexAppServerHost.shared.client ?: return
    val threadId = CodexAppServerHost.shared.session.value.activeThreadId
    scope.launch {
        runCatching { client.ecosystem.mcpEventStreamStop(serverName, threadId) }
            .onSuccess {
                _state.update {
                    it.copy(
                        statusMessage = tr(
                            "已停止 MCP 事件流：$serverName",
                            "Stopped MCP event stream: $serverName",
                        ),
                    )
                }
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.refreshInstalledPlugins() {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.ecosystem.pluginsInstalled() }
            .onSuccess { res ->
                val list = res.allPlugins
                _state.update {
                    it.copy(
                        statusMessage = tr(
                            "已加载 ${list.size} 个已安装插件",
                            "Loaded ${list.size} installed plugin(s)",
                        ),
                    )
                }
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.readPluginSkillContent(
    pluginId: String,
    skillName: String,
    onResult: (String) -> Unit,
) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.ecosystem.pluginSkillRead(pluginId, skillName) }
            .onSuccess { obj -> onResult(obj.toString().take(4000)) }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.listPluginShares(onResult: (String) -> Unit) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.ecosystem.pluginShareList() }
            .onSuccess { obj -> onResult(obj.toString().take(4000)) }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.savePluginShare(
    pluginId: String,
    targets: List<String>,
    onResult: (String) -> Unit,
) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.ecosystem.pluginShareSave(pluginId, targets) }
            .onSuccess { obj ->
                _state.update { it.copy(statusMessage = tr("已创建插件分享包", "Plugin share saved")) }
                onResult(obj.toString().take(4000))
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.updatePluginShareTargets(
    shareId: String,
    targets: List<String>,
    onResult: (String) -> Unit,
) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.ecosystem.pluginShareUpdateTargets(shareId, targets) }
            .onSuccess { obj ->
                _state.update { it.copy(statusMessage = tr("已更新插件分享目标", "Updated share targets")) }
                onResult(obj.toString().take(4000))
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.checkoutPluginShare(context: Context, shareId: String) {
    val clean = shareId.trim()
    if (clean.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.ecosystem.pluginShareCheckout(clean) }
            .onSuccess {
                _state.update { it.copy(statusMessage = tr("已检出分享插件：$clean", "Checked out plugin share: $clean")) }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.deletePluginShare(shareId: String) {
    val clean = shareId.trim()
    if (clean.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.ecosystem.pluginShareDelete(clean) }
            .onSuccess {
                _state.update { it.copy(statusMessage = tr("已删除插件分享：$clean", "Deleted plugin share: $clean")) }
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.writeSingleConfigValue(
    context: Context,
    keyPath: String,
    value: JsonElement,
) {
    val cleanKey = keyPath.trim()
    if (cleanKey.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching {
            client.config.writeValue(
                keyPath = cleanKey,
                value = value,
                mergeStrategy = MergeStrategy.Replace,
            )
        }.onSuccess {
            _state.update { it.copy(statusMessage = tr("已写入配置项 $cleanKey", "Updated config $cleanKey")) }
            refresh(context)
        }.onFailure { err ->
            _state.update { it.copy(errorMessage = err.message) }
        }
    }
}

fun CodexEcosystemController.writeSingleConfigString(
    context: Context,
    keyPath: String,
    value: String,
) = writeSingleConfigValue(context, keyPath, JsonPrimitive(value))

fun CodexEcosystemController.recordExternalImportHistory(importId: String, providerId: String? = null) {
    if (importId.isBlank()) return
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.remote.recordExternalAgentImportHistory(importId, providerId) }
    }
}
