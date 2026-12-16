package app.codex.ui.settings

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.core.runtime.CodexConfigBootstrapper
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.protocol.AppInfo
import app.codex.protocol.ConnectorMetadata
import app.codex.protocol.ExperimentalFeature
import app.codex.protocol.ExternalAgentConfigItem
import app.codex.protocol.ExternalAgentImportHistory
import app.codex.protocol.HookSummary
import app.codex.protocol.InstalledApp
import app.codex.protocol.McpServerStatus
import app.codex.protocol.MemoryStatusInfo
import app.codex.protocol.PluginAppInfo
import app.codex.protocol.PluginDetailInfo
import app.codex.protocol.PluginMarketplaceEntry
import app.codex.protocol.PluginSummary
import app.codex.protocol.RemoteClientInfo
import app.codex.protocol.RemoteControlStatus
import app.codex.protocol.RemotePairingInfo
import app.codex.protocol.ServerDiagnosticsInfo
import app.codex.protocol.SkillMetadata
import app.codex.protocol.VoiceSettings
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.models.CodexModelsController
import app.codex.ui.theme.CodexThemePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * Domain-scoped controller for Codex Ecosystem features (Skills, MCP Servers, Plugins,
 * Marketplaces, Hooks, Apps, Experimental Features, Remote Control Pairing, Voice Settings,
 * Memory, Diagnostics, Feedback, External Configs) and atomic `~/.codex/config.toml` editing.
 */
class CodexEcosystemController {

    data class EcosystemUiState(
        val loading: Boolean = false,
        val skills: List<SkillMetadata> = emptyList(),
        val mcpServers: List<McpServerStatus> = emptyList(),
        val mcpInspectionTitle: String? = null,
        val mcpInspectionOutput: String? = null,
        val plugins: List<PluginSummary> = emptyList(),
        val marketplaces: List<PluginMarketplaceEntry> = emptyList(),
        val pluginSearchQuery: String = "",
        val pluginSearching: Boolean = false,
        val pluginSearchResults: List<PluginSummary> = emptyList(),
        val selectedPluginDetail: PluginDetailInfo? = null,
        val selectedPluginLoading: Boolean = false,
        val pendingPluginAuthApps: List<PluginAppInfo> = emptyList(),
        val hooks: List<HookSummary> = emptyList(),
        val apps: List<AppInfo> = emptyList(),
        val installedApps: List<InstalledApp> = emptyList(),
        val selectedAppDetail: ConnectorMetadata? = null,
        val selectedAppLoading: Boolean = false,
        val experimentalFeatures: List<ExperimentalFeature> = emptyList(),
        val remoteControl: RemoteControlStatus? = null,
        val remotePairing: RemotePairingInfo? = null,
        val remoteClients: List<RemoteClientInfo> = emptyList(),
        val externalConfigs: List<ExternalAgentConfigItem> = emptyList(),
        val importHistories: List<ExternalAgentImportHistory> = emptyList(),
        val voiceSettings: VoiceSettings? = null,
        val memoryStatus: MemoryStatusInfo? = null,
        val diagnostics: ServerDiagnosticsInfo? = null,
        val config: CodexConfigSnapshot = CodexConfigSnapshot(),
        val configRequirements: JsonObject? = null,
        val storage: StorageBreakdown = StorageBreakdown(),
        val configTomlPath: String = "",
        val configTomlContent: String = "",
        val statusMessage: String? = null,
        val errorMessage: String? = null,
    )

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    internal val _state = MutableStateFlow(EcosystemUiState())
    val state: StateFlow<EcosystemUiState> = _state.asStateFlow()

    fun clearBanner() {
        _state.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        _state.update { it.copy(loading = true, errorMessage = null) }
        scope.launch {
            val (cfgPath, cfgText, storageStats) = withContext(Dispatchers.IO) {
                val codexHome = activeCodexHome(app)
                val file = CodexConfigBootstrapper.ensureReady(codexHome)
                val text = runCatching { file.readText() }.getOrDefault("")
                val storage = runCatching { computeStorageBreakdown(app) }.getOrDefault(StorageBreakdown())
                Triple(file.absolutePath, text, storage)
            }
            val client = CodexAppServerHost.shared.client
            if (client == null) {
                _state.update {
                    it.copy(
                        loading = false,
                        storage = storageStats,
                        configTomlPath = cfgPath,
                        configTomlContent = cfgText,
                    )
                }
                return@launch
            }
            coroutineScope {
                val skillsDef = async { runCatching { client.ecosystem.skillsList() }.getOrDefault(emptyList()) }
                val mcpsDef = async { runCatching { client.ecosystem.mcpStatusList() }.getOrDefault(emptyList()) }
                val pluginsDef = async { runCatching { client.ecosystem.pluginsListFull() }.getOrNull() }
                val hooksDef = async { runCatching { client.remote.hooksList() }.getOrDefault(emptyList()) }
                val appsDef = async { runCatching { client.ecosystem.appsList() }.getOrDefault(emptyList()) }
                val installedAppsDef = async { runCatching { client.ecosystem.appsInstalled() }.getOrDefault(emptyList()) }
                val expDef = async { runCatching { client.models.experimentalFeaturesList().data }.getOrDefault(emptyList()) }
                val rcDef = async { runCatching { client.ecosystem.remoteControlStatus() }.getOrNull() }
                val clientsDef = async { runCatching { client.remote.remoteControlClientsList() }.getOrDefault(emptyList()) }
                val externalDef = async { runCatching { client.remote.detectExternalAgentConfigs() }.getOrDefault(emptyList()) }
                val histDef = async { runCatching { client.remote.readExternalAgentImportHistories() }.getOrDefault(emptyList()) }
                val voiceDef = async { runCatching { client.remote.readVoiceSettings() }.getOrNull() }
                val memDef = async { runCatching { client.threads.memoryStatusTyped() }.getOrNull() }
                val diagDef = async { runCatching { client.remote.diagnosticsTyped() }.getOrNull() }
                val cfgDef = async { runCatching { client.config.read().config }.getOrNull() }
                val reqDef = async { runCatching { client.config.requirementsRead() as? JsonObject }.getOrNull() }

                val pluginResult = pluginsDef.await()
                val cfgObj = cfgDef.await()
                _state.update { cur ->
                    cur.copy(
                        loading = false,
                        config = cfgObj?.let(::parseCodexConfigSnapshot) ?: cur.config,
                        configRequirements = reqDef.await(),
                        storage = storageStats,
                        skills = skillsDef.await(),
                        mcpServers = mcpsDef.await(),
                        plugins = pluginResult?.allPlugins.orEmpty(),
                        marketplaces = pluginResult?.marketplaces.orEmpty(),
                        hooks = hooksDef.await(),
                        apps = appsDef.await(),
                        installedApps = installedAppsDef.await(),
                        experimentalFeatures = expDef.await(),
                        remoteControl = rcDef.await(),
                        remoteClients = clientsDef.await(),
                        externalConfigs = externalDef.await(),
                        importHistories = histDef.await(),
                        voiceSettings = voiceDef.await(),
                        memoryStatus = memDef.await(),
                        diagnostics = diagDef.await(),
                        configTomlPath = cfgPath,
                        configTomlContent = cfgText,
                    )
                }
            }
        }
    }

    fun toggleSkill(context: Context, skill: SkillMetadata) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.ecosystem.setSkillEnabled(skill.path, !skill.enabled) }
                .onSuccess { refresh(context) }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun forceReloadSkills(context: Context) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            _state.update { it.copy(loading = true, errorMessage = null) }
            runCatching { client.ecosystem.skillsList(forceReload = true) }
                .onSuccess { list ->
                    _state.update {
                        it.copy(
                            loading = false,
                            skills = list,
                            statusMessage = tr("已重新扫描全部 Skills（${list.size}）", "Reloaded all skills (${list.size})"),
                        )
                    }
                }
                .onFailure { err -> _state.update { it.copy(loading = false, errorMessage = err.message) } }
        }
    }

    fun setSkillExtraRoots(context: Context, rawPaths: String) {
        val client = CodexAppServerHost.shared.client ?: return
        val roots = rawPaths.lines().flatMap { it.split(",") }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        scope.launch {
            runCatching { client.ecosystem.skillsExtraRootsSet(roots) }
                .onSuccess {
                    _state.update { it.copy(statusMessage = tr("已更新 Skills 扫描目录", "Updated extra skill roots")) }
                    refresh(context)
                }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun reloadMcpServers(context: Context) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.ecosystem.mcpReload() }
                .onSuccess {
                    _state.update { it.copy(statusMessage = tr("已重载全部 MCP 服务器", "Reloaded all MCP servers")) }
                    refresh(context)
                }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun startMcpOAuth(context: Context, serverName: String) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.ecosystem.mcpOAuthLogin(serverName) }
                .onSuccess { url ->
                    if (!url.isNullOrBlank()) {
                        CodexModelsController.shared.openUrlInCustomTab(context, url)
                    } else {
                        refresh(context)
                    }
                }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun toggleExperimentalFeature(context: Context, feature: ExperimentalFeature) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.models.setExperimentalFeature(feature.name, !feature.enabled) }
                .onSuccess { refresh(context) }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun toggleRemoteControl(context: Context, enable: Boolean) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching {
                if (enable) client.remote.remoteControlEnable() else client.remote.remoteControlDisable()
            }.onSuccess {
                _state.update {
                    it.copy(
                        statusMessage = if (enable) tr("已开启远程控制服务", "Remote Control enabled")
                        else tr("已关闭远程控制服务", "Remote Control disabled"),
                    )
                }
                refresh(context)
            }.onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun startRemotePairing() {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.remote.remoteControlPairingStart(manualCode = true) }
                .onSuccess { info ->
                    _state.update {
                        it.copy(
                            remotePairing = info,
                            statusMessage = tr("已生成配对码", "Pairing code generated"),
                        )
                    }
                }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun checkRemotePairingStatus(context: Context) {
        val client = CodexAppServerHost.shared.client ?: return
        val pair = _state.value.remotePairing ?: return
        scope.launch {
            runCatching {
                client.remote.remoteControlPairingStatus(
                    pairingCode = pair.pairingCode,
                    manualPairingCode = pair.manualPairingCode,
                )
            }.onSuccess { claimed ->
                _state.update {
                    it.copy(
                        remotePairing = pair.copy(claimed = claimed),
                        statusMessage = if (claimed) {
                            tr("配对码已被远端设备认领", "Pairing code claimed by remote client")
                        } else {
                            tr("配对码等待认领中…", "Waiting for remote device to claim code…")
                        },
                    )
                }
                if (claimed) refresh(context)
            }.onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun revokeRemoteClient(context: Context, clientInfo: RemoteClientInfo) {
        val client = CodexAppServerHost.shared.client ?: return
        val envId = clientInfo.environmentId.ifBlank { _state.value.remoteControl?.environmentId.orEmpty() }
        if (envId.isBlank() || clientInfo.clientId.isBlank()) return
        scope.launch {
            runCatching { client.remote.remoteControlRevokeClient(envId, clientInfo.clientId) }
                .onSuccess {
                    _state.update { it.copy(statusMessage = tr("已撤销远端客户端访问权限", "Revoked remote client access")) }
                    refresh(context)
                }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun selectVoice(voiceId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.remote.writeVoiceSettings(voiceId) }
                .onSuccess {
                    _state.update { cur ->
                        cur.copy(
                            voiceSettings = cur.voiceSettings?.copy(selected = voiceId, voice = voiceId, enabled = true),
                            statusMessage = tr("已切换语音音色：$voiceId", "Switched voice to $voiceId"),
                        )
                    }
                }
                .onFailure { err -> _state.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun syncThemePresetToConfig(context: Context, preset: CodexThemePreset) {
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) {
            runCatching {
                CodexConfigBootstrapper.upsertTableString(activeCodexHome(app), "tui", "theme", preset.configName)
            }
        }
    }

    fun saveConfigToml(context: Context, content: String) {
        val app = context.applicationContext
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val file = CodexConfigBootstrapper.ensureReady(activeCodexHome(app))
                    val tmp = File(file.parentFile, ".config.toml.tmp")
                    tmp.writeText(content, Charsets.UTF_8)
                    if (!tmp.renameTo(file)) {
                        file.writeText(content, Charsets.UTF_8)
                        tmp.delete()
                    }
                }
            }.onSuccess {
                CodexAppServerHost.shared.client?.let { client ->
                    runCatching { client.ecosystem.mcpReload() }
                }
                _state.update {
                    it.copy(
                        configTomlContent = content,
                        statusMessage = tr("已原子保存并重载 config.toml", "Saved & reloaded config.toml"),
                    )
                }
                refresh(app)
            }.onFailure { err ->
                _state.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    internal fun activeCodexHome(context: Context): File = RuntimePaths(
        filesDir = context.applicationContext.filesDir,
        nativeLibDir = File(context.applicationContext.applicationInfo.nativeLibraryDir),
        systemOverride = RuntimePreferences.get(context.applicationContext).selectedSystem,
    ).layout().hostCodexHome

    companion object {
        val shared: CodexEcosystemController = CodexEcosystemController()
    }
}
