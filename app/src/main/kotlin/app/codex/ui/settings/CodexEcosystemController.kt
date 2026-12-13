package app.codex.ui.settings

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.core.runtime.CodexConfigBootstrapper
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.protocol.AppInfo
import app.codex.protocol.ExperimentalFeature
import app.codex.protocol.ExternalAgentConfigItem
import app.codex.protocol.HookSummary
import app.codex.protocol.McpServerStatus
import app.codex.protocol.PluginSummary
import app.codex.protocol.RemoteClientInfo
import app.codex.protocol.RemoteControlStatus
import app.codex.protocol.RemotePairingInfo
import app.codex.protocol.SkillMetadata
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.models.CodexModelsController
import app.codex.ui.theme.CodexThemePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Domain-scoped controller for Codex Ecosystem features (Skills, MCP Servers, Plugins,
 * Hooks, Apps, Experimental Features, Remote Control Pairing, Memory, External Configs)
 * and direct atomic `~/.codex/config.toml` editing.
 */
class CodexEcosystemController {

    data class EcosystemUiState(
        val loading: Boolean = false,
        val skills: List<SkillMetadata> = emptyList(),
        val mcpServers: List<McpServerStatus> = emptyList(),
        val plugins: List<PluginSummary> = emptyList(),
        val hooks: List<HookSummary> = emptyList(),
        val apps: List<AppInfo> = emptyList(),
        val experimentalFeatures: List<ExperimentalFeature> = emptyList(),
        val remoteControl: RemoteControlStatus? = null,
        val remotePairing: RemotePairingInfo? = null,
        val remoteClients: List<RemoteClientInfo> = emptyList(),
        val externalConfigs: List<ExternalAgentConfigItem> = emptyList(),
        val configTomlPath: String = "",
        val configTomlContent: String = "",
        val statusMessage: String? = null,
        val errorMessage: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(EcosystemUiState())
    val state: StateFlow<EcosystemUiState> = _state.asStateFlow()

    fun clearBanner() {
        _state.value = _state.value.copy(statusMessage = null, errorMessage = null)
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        _state.value = _state.value.copy(loading = true, errorMessage = null)
        scope.launch {
            val (cfgPath, cfgText) = withContext(Dispatchers.IO) {
                val codexHome = activeCodexHome(app)
                val file = CodexConfigBootstrapper.ensureReady(codexHome)
                file.absolutePath to runCatching { file.readText() }.getOrDefault("")
            }
            val client = CodexAppServerHost.shared.client
            if (client == null) {
                _state.value = _state.value.copy(
                    loading = false,
                    configTomlPath = cfgPath,
                    configTomlContent = cfgText,
                )
                return@launch
            }
            val skills = runCatching { client.ecosystem.skillsList() }.getOrDefault(emptyList())
            val mcps = runCatching { client.ecosystem.mcpStatusList() }.getOrDefault(emptyList())
            val plugins = runCatching { client.ecosystem.pluginsList() }.getOrDefault(emptyList())
            val hooks = runCatching { client.remote.hooksList() }.getOrDefault(emptyList())
            val apps = runCatching { client.ecosystem.appsList() }.getOrDefault(emptyList())
            val exp = runCatching { client.models.experimentalFeaturesList().data }.getOrDefault(emptyList())
            val rc = runCatching { client.ecosystem.remoteControlStatus() }.getOrNull()
            val clients = runCatching { client.remote.remoteControlClientsList() }.getOrDefault(emptyList())
            val external = runCatching { client.remote.detectExternalAgentConfigs() }.getOrDefault(emptyList())

            _state.value = _state.value.copy(
                loading = false,
                skills = skills,
                mcpServers = mcps,
                plugins = plugins,
                hooks = hooks,
                apps = apps,
                experimentalFeatures = exp,
                remoteControl = rc,
                remoteClients = clients,
                externalConfigs = external,
                configTomlPath = cfgPath,
                configTomlContent = cfgText,
            )
        }
    }

    fun toggleSkill(context: Context, skill: SkillMetadata) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.ecosystem.setSkillEnabled(skill.path, !skill.enabled) }
                .onSuccess { refresh(context) }
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun reloadMcpServers(context: Context) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.ecosystem.mcpReload() }
                .onSuccess {
                    _state.value = _state.value.copy(statusMessage = tr("已重载全部 MCP 服务器", "Reloaded all MCP servers"))
                    refresh(context)
                }
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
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
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun toggleExperimentalFeature(context: Context, feature: ExperimentalFeature) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.models.setExperimentalFeature(feature.name, !feature.enabled) }
                .onSuccess { refresh(context) }
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun toggleRemoteControl(context: Context, enable: Boolean) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching {
                if (enable) client.remote.remoteControlEnable() else client.remote.remoteControlDisable()
            }.onSuccess {
                _state.value = _state.value.copy(
                    statusMessage = if (enable) tr("已开启远程控制服务", "Remote Control enabled")
                    else tr("已关闭远程控制服务", "Remote Control disabled"),
                )
                refresh(context)
            }.onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun startRemotePairing() {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.remote.remoteControlPairingStart(manualCode = true) }
                .onSuccess { info ->
                    _state.value = _state.value.copy(
                        remotePairing = info,
                        statusMessage = tr("已生成配对码", "Pairing code generated"),
                    )
                }
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun uninstallPlugin(context: Context, pluginId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.remote.pluginUninstall(pluginId) }
                .onSuccess { refresh(context) }
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun resetMemory() {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.threads.memoryReset() }
                .onSuccess { _state.value = _state.value.copy(statusMessage = tr("已重置 Codex 记忆库", "Codex memory store reset")) }
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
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
                _state.value = _state.value.copy(
                    configTomlContent = content,
                    statusMessage = tr("已保存 config.toml", "Saved config.toml"),
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(errorMessage = err.message)
            }
        }
    }

    private fun activeCodexHome(context: Context): File = RuntimePaths(
        filesDir = context.applicationContext.filesDir,
        nativeLibDir = File(context.applicationContext.applicationInfo.nativeLibraryDir),
        systemOverride = RuntimePreferences.get(context.applicationContext).selectedSystem,
    ).layout().hostCodexHome

    companion object {
        val shared: CodexEcosystemController = CodexEcosystemController()
    }
}
