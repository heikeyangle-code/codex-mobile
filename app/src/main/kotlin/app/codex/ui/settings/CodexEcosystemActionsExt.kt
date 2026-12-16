package app.codex.ui.settings

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.protocol.CodexWireCodec
import app.codex.protocol.ExternalAgentConfigItem
import app.codex.protocol.PluginAppInfo
import app.codex.protocol.PluginSummary
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Extended ecosystem, marketplace, MCP inspection, external migration, diagnostics,
 * rollout compression, and feedback RPC actions split out from [CodexEcosystemController]
 * to keep each file concise and well below the controller line limit.
 */

fun CodexEcosystemController.searchPlugins(query: String) {
    _state.update { it.copy(pluginSearchQuery = query) }
    val trimmed = query.trim()
    if (trimmed.isEmpty()) {
        _state.update { it.copy(pluginSearching = false, pluginSearchResults = emptyList()) }
        return
    }
    val client = CodexAppServerHost.shared.client ?: return
    _state.update { it.copy(pluginSearching = true) }
    scope.launch {
        runCatching { client.remote.pluginSearch(searchTerm = trimmed, limit = 25) }
            .onSuccess { hits ->
                if (_state.value.pluginSearchQuery.trim() == trimmed) {
                    _state.update { it.copy(pluginSearching = false, pluginSearchResults = hits) }
                }
            }
            .onFailure { err ->
                _state.update { it.copy(pluginSearching = false, errorMessage = err.message) }
            }
    }
}

fun CodexEcosystemController.inspectPlugin(plugin: PluginSummary) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching {
            client.ecosystem.pluginRead(
                pluginName = plugin.name.ifBlank { plugin.id },
                marketplacePath = plugin.marketplacePath,
                remoteMarketplaceName = plugin.marketplaceName.takeIf { it.isNotBlank() && plugin.marketplacePath.isNullOrBlank() },
            )
        }.onSuccess { detail ->
            _state.update { it.copy(selectedPluginDetail = detail) }
        }.onFailure { err ->
            _state.update { it.copy(errorMessage = err.message) }
        }
    }
}

fun CodexEcosystemController.clearPluginDetail() {
    _state.update { it.copy(selectedPluginDetail = null) }
}

fun CodexEcosystemController.clearPendingPluginAuth() {
    _state.update { it.copy(pendingPluginAuthApps = emptyList()) }
}

fun CodexEcosystemController.inspectApp(appId: String) {
    val client = CodexAppServerHost.shared.client ?: return
    val threadId = CodexAppServerHost.shared.session.value.activeThreadId
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.ecosystem.appsRead(
                appIds = listOf(appId),
                threadId = threadId,
                includeTools = true,
            )
        }.onSuccess { items ->
            val found = items.firstOrNull()
            _state.update {
                it.copy(
                    loading = false,
                    selectedAppDetail = found,
                    errorMessage = if (found == null) tr("未找到该连接器详情", "Connector metadata not found") else null,
                )
            }
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

fun CodexEcosystemController.clearAppDetail() {
    _state.update { it.copy(selectedAppDetail = null) }
}

fun CodexEcosystemController.installPlugin(context: Context, plugin: PluginSummary) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.remote.pluginInstall(
                pluginName = plugin.name.ifBlank { plugin.id },
                marketplacePath = plugin.marketplacePath,
                remoteMarketplaceName = plugin.marketplaceName.takeIf { it.isNotBlank() && plugin.marketplacePath.isNullOrBlank() },
            )
        }.onSuccess { rawResp ->
            val needingAuth = ((rawResp as? JsonObject)?.get("appsNeedingAuth") as? JsonArray)?.mapNotNull { el ->
                val aObj = el as? JsonObject ?: return@mapNotNull null
                val aName = aObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PluginAppInfo(
                    id = aObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    name = aName,
                    description = aObj["description"]?.jsonPrimitive?.contentOrNull,
                    installUrl = aObj["installUrl"]?.jsonPrimitive?.contentOrNull,
                    category = aObj["category"]?.jsonPrimitive?.contentOrNull,
                )
            }.orEmpty()
            _state.update {
                it.copy(
                    statusMessage = tr("已安装插件 ${plugin.displayTitle}", "Installed plugin ${plugin.displayTitle}"),
                    pendingPluginAuthApps = needingAuth,
                )
            }
            refresh(context)
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

fun CodexEcosystemController.uninstallPlugin(context: Context, pluginId: String) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.remote.pluginUninstall(pluginId) }
            .onSuccess {
                _state.update { it.copy(selectedPluginDetail = null, statusMessage = tr("已卸载插件", "Plugin uninstalled")) }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.reconcilePlugins(context: Context) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching { client.ecosystem.pluginReconcile(reason = "user_manual") }
            .onSuccess { res ->
                _state.update {
                    it.copy(
                        statusMessage = tr(
                            "插件同步完成（变更 ${res.changedPluginIds.size} 项）",
                            "Plugins reconciled (${res.changedPluginIds.size} updated)",
                        ),
                    )
                }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(loading = false, errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.addMarketplace(context: Context, source: String, refName: String? = null) {
    val clean = source.trim()
    if (clean.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching { client.ecosystem.marketplaceAdd(source = clean, refName = refName?.takeIf { it.isNotBlank() }) }
            .onSuccess { res ->
                _state.update {
                    it.copy(
                        statusMessage = tr(
                            "已添加插件市场：${res.marketplaceName.ifBlank { clean }}",
                            "Added marketplace: ${res.marketplaceName.ifBlank { clean }}",
                        ),
                    )
                }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(loading = false, errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.removeMarketplace(context: Context, name: String) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.ecosystem.marketplaceRemove(name) }
            .onSuccess {
                _state.update { it.copy(statusMessage = tr("已移除插件市场：$name", "Removed marketplace: $name")) }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.upgradeMarketplaces(context: Context, name: String? = null) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching { client.ecosystem.marketplaceUpgrade(name) }
            .onSuccess { res ->
                _state.update {
                    it.copy(
                        statusMessage = tr(
                            "已升级 ${res.upgradedRoots.size} 个插件市场",
                            "Upgraded ${res.upgradedRoots.size} marketplace(s)",
                        ),
                    )
                }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(loading = false, errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.readMcpResource(server: String, uri: String) {
    val client = CodexAppServerHost.shared.client ?: return
    val threadId = CodexAppServerHost.shared.session.value.activeThreadId
    scope.launch {
        runCatching { client.ecosystem.mcpResourceRead(server = server, uri = uri, threadId = threadId) }
            .onSuccess { obj ->
                _state.update {
                    it.copy(
                        mcpInspectionTitle = "$server · $uri",
                        mcpInspectionOutput = obj.toString().take(4000),
                    )
                }
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.callMcpTool(server: String, tool: String, argsJsonText: String) {
    val client = CodexAppServerHost.shared.client ?: return
    val threadId = CodexAppServerHost.shared.session.value.activeThreadId
    if (threadId.isNullOrBlank()) {
        _state.update {
            it.copy(errorMessage = tr("请先打开或新建一个会话再直接调用 MCP 工具", "Open or start a thread before calling an MCP tool"))
        }
        return
    }
    scope.launch {
        val parsedArgs: JsonElement? = argsJsonText.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { CodexWireCodec.json.parseToJsonElement(raw) }.getOrNull()
        } ?: JsonObject(emptyMap())
        runCatching { client.ecosystem.mcpToolCall(threadId = threadId, server = server, tool = tool, arguments = parsedArgs) }
            .onSuccess { resp ->
                val text = buildString {
                    resp.structuredContent?.let { appendLine(it.toString()) }
                    resp.content.forEach { appendLine(it.toString()) }
                }.trim().ifEmpty { if (resp.isError == true) "Error" else "OK" }
                _state.update {
                    it.copy(
                        mcpInspectionTitle = "$server / $tool",
                        mcpInspectionOutput = text.take(4000),
                    )
                }
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.clearMcpInspection() {
    _state.update { it.copy(mcpInspectionTitle = null, mcpInspectionOutput = null) }
}

fun CodexEcosystemController.importExternalConfigs(context: Context, items: List<ExternalAgentConfigItem>) {
    if (items.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching { client.remote.importExternalAgentConfigs(items) }
            .onSuccess { importId ->
                if (importId.isNotBlank()) {
                    recordExternalImportHistory(importId)
                }
                _state.update {
                    it.copy(
                        statusMessage = tr(
                            "已导入 ${items.size} 项外部代理配置${if (importId.isNotBlank()) "（$importId）" else ""}",
                            "Imported ${items.size} external config item(s)",
                        ),
                    )
                }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(loading = false, errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.refreshDiagnostics() {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.remote.diagnosticsTyped() }
            .onSuccess { diag -> _state.update { it.copy(diagnostics = diag) } }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.compressRollout(context: Context) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching { client.threads.rolloutCompress() }
            .onSuccess {
                _state.update {
                    it.copy(loading = false, statusMessage = tr("已压缩历史会话日志存储", "Compressed rollout storage"))
                }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(loading = false, errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.resetMemory(context: Context) {
    val client = CodexAppServerHost.shared.client ?: return
    scope.launch {
        runCatching { client.threads.memoryReset() }
            .onSuccess {
                _state.update { it.copy(statusMessage = tr("已重置 Codex 记忆库", "Codex memory store reset")) }
                refresh(context)
            }
            .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
    }
}

fun CodexEcosystemController.uploadFeedback(
    classification: String,
    reason: String,
    includeLogs: Boolean,
) {
    val client = CodexAppServerHost.shared.client ?: return
    val threadId = CodexAppServerHost.shared.session.value.activeThreadId
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.remote.feedbackUpload(
                classification = classification,
                reason = reason.trim().takeIf { it.isNotEmpty() },
                threadId = threadId,
                includeLogs = includeLogs,
            )
        }.onSuccess { res ->
            _state.update {
                it.copy(
                    loading = false,
                    statusMessage = tr(
                        "反馈已上传${if (res.threadId.isNotBlank()) "（ID: ${res.threadId.take(10)}）" else ""}",
                        "Feedback uploaded${if (res.threadId.isNotBlank()) " (${res.threadId.take(10)})" else ""}",
                    ),
                )
            }
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}

fun CodexEcosystemController.saveFeedbackLocally(
    context: Context,
    classification: String,
    reason: String,
    includeLogs: Boolean,
) {
    val client = CodexAppServerHost.shared.client ?: return
    val threadId = CodexAppServerHost.shared.session.value.activeThreadId
    val saveDir = File(activeCodexHome(context.applicationContext), "feedback").apply { mkdirs() }
    val savePath = File(saveDir, "feedback-${System.currentTimeMillis()}.json").absolutePath
    scope.launch {
        _state.update { it.copy(loading = true, errorMessage = null) }
        runCatching {
            client.remote.feedbackSave(
                classification = classification,
                savePath = savePath,
                reason = reason.trim().takeIf { it.isNotEmpty() },
                threadId = threadId,
                includeLogs = includeLogs,
            )
        }.onSuccess { res ->
            _state.update {
                it.copy(
                    loading = false,
                    statusMessage = tr(
                        "反馈包已保存至 ${res.savedPath.ifBlank { savePath }}",
                        "Feedback saved to ${res.savedPath.ifBlank { savePath }}",
                    ),
                )
            }
        }.onFailure { err ->
            _state.update { it.copy(loading = false, errorMessage = err.message) }
        }
    }
}
