package app.codex.ui.models

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import app.codex.core.i18n.tr
import app.codex.models.ChannelBCatalog
import app.codex.models.ChannelBEndpointProber
import app.codex.models.ChannelBProviderForm
import app.codex.models.ChannelBRepository
import app.codex.protocol.Account
import app.codex.protocol.LoginAccountParams
import app.codex.protocol.LoginAccountResponse
import app.codex.protocol.ModelInfo
import app.codex.protocol.ModelProviderSummary
import app.codex.protocol.RateLimitSnapshot
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

/**
 * Domain-scoped controller managing Dual-Channel Models:
 *  - Channel A (Codex Native, zero Node.js): official account/OAuth/DeviceCode/APIKey,
 *    rate limits, native model/list, and config/value/write.
 *  - Channel B (Extended Providers, lazy on-demand): lossless provider form, live /models
 *    endpoint probe, 4-tier silent catalog auto-enrichment, isolated storage, and
 *    automatic ~/.codex/config.toml + loopback SSE gateway hot-sync.
 */
class CodexModelsController {

    enum class ChannelTab { NativeA, ExtendedB }

    data class DeviceCodePrompt(
        val loginId: String,
        val verificationUrl: String,
        val userCode: String,
    )

    data class ModelsUiState(
        val selectedTab: ChannelTab = ChannelTab.NativeA,
        val loading: Boolean = false,
        val account: Account? = null,
        val requiresOpenaiAuth: Boolean = false,
        val rateLimits: RateLimitSnapshot? = null,
        val nativeModels: List<ModelInfo> = emptyList(),
        val nativeProviders: List<ModelProviderSummary> = emptyList(),
        val activeModelId: String = "",
        val activeProviderId: String = "openai",
        val deviceCode: DeviceCodePrompt? = null,
        val channelBProviders: List<ChannelBProviderForm> = emptyList(),
        val probing: Boolean = false,
        val probeResults: List<ChannelBCatalog.ProbedModel>? = null,
        val probeEndpoint: String? = null,
        val statusBanner: String? = null,
        val errorMessage: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(ModelsUiState())
    val state: StateFlow<ModelsUiState> = _state.asStateFlow()

    fun selectTab(tab: ChannelTab) {
        _state.value = _state.value.copy(selectedTab = tab, errorMessage = null)
    }

    fun clearBanner() {
        _state.value = _state.value.copy(statusBanner = null, errorMessage = null)
    }

    fun clearProbeResults() {
        _state.value = _state.value.copy(probeResults = null, probeEndpoint = null)
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        _state.value = _state.value.copy(loading = true, errorMessage = null)
        scope.launch {
            val cbList = runCatching { ChannelBRepository.load(app) }.getOrDefault(emptyList())
            val client = CodexAppServerHost.shared.client
            if (client == null) {
                _state.value = _state.value.copy(
                    loading = false,
                    channelBProviders = cbList,
                )
                return@launch
            }
            val acctResp = runCatching { client.account.read(refreshToken = false) }.getOrNull()
            val limitsResp = runCatching { client.account.rateLimitsRead() }.getOrNull()
            val modelsResp = runCatching { client.models.list(includeHidden = false) }.getOrNull()
            val provResp = runCatching { client.models.providersList() }.getOrNull()
            val cfgResp = runCatching { client.config.read() }.getOrNull()

            val cfgModel = (cfgResp?.config?.get("model") as? JsonPrimitive)?.content
                ?: modelsResp?.data?.firstOrNull { it.isDefault }?.model
                ?: _state.value.activeModelId
            val cfgProvider = (cfgResp?.config?.get("model_provider") as? JsonPrimitive)?.content
                ?: provResp?.defaultProviderId
                ?: _state.value.activeProviderId

            _state.value = _state.value.copy(
                loading = false,
                account = acctResp?.account,
                requiresOpenaiAuth = acctResp?.requiresOpenaiAuth ?: false,
                rateLimits = limitsResp?.rateLimits,
                nativeModels = modelsResp?.data.orEmpty(),
                nativeProviders = provResp?.data.orEmpty(),
                activeModelId = cfgModel,
                activeProviderId = cfgProvider,
                channelBProviders = cbList,
            )
        }
    }

    fun startChatGptOAuth(context: Context) {
        val client = CodexAppServerHost.shared.client ?: run {
            _state.value = _state.value.copy(
                errorMessage = tr("Codex App Server 尚未连接。", "Codex App Server is not connected yet."),
            )
            return
        }
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null, deviceCode = null)
            runCatching {
                client.account.loginStart(LoginAccountParams.Chatgpt())
            }.onSuccess { resp ->
                when (resp) {
                    is LoginAccountResponse.Chatgpt -> {
                        openUrlInCustomTab(context, resp.authUrl)
                        _state.value = _state.value.copy(
                            loading = false,
                            statusBanner = tr(
                                "已在浏览器打开 ChatGPT 登录页，完成后自动回传至本地 Codex。",
                                "Opened ChatGPT sign-in in browser; credentials return automatically to Codex.",
                            ),
                        )
                    }

                    else -> refresh(context)
                }
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    loading = false,
                    errorMessage = err.message ?: err::class.java.simpleName,
                )
            }
        }
    }

    fun startDeviceCodeLogin() {
        val client = CodexAppServerHost.shared.client ?: run {
            _state.value = _state.value.copy(
                errorMessage = tr("Codex App Server 尚未连接。", "Codex App Server is not connected yet."),
            )
            return
        }
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null)
            runCatching {
                client.account.loginStart(LoginAccountParams.ChatgptDeviceCode)
            }.onSuccess { resp ->
                if (resp is LoginAccountResponse.ChatgptDeviceCode) {
                    _state.value = _state.value.copy(
                        loading = false,
                        deviceCode = DeviceCodePrompt(
                            loginId = resp.loginId,
                            verificationUrl = resp.verificationUrl,
                            userCode = resp.userCode,
                        ),
                    )
                } else {
                    _state.value = _state.value.copy(loading = false)
                }
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    loading = false,
                    errorMessage = err.message ?: err::class.java.simpleName,
                )
            }
        }
    }

    fun cancelDeviceCodeLogin() {
        val prompt = _state.value.deviceCode ?: return
        _state.value = _state.value.copy(deviceCode = null)
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.account.loginCancel(prompt.loginId) }
        }
    }

    fun loginWithApiKey(context: Context, apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return
        val client = CodexAppServerHost.shared.client ?: run {
            _state.value = _state.value.copy(
                errorMessage = tr("Codex App Server 尚未连接。", "Codex App Server is not connected yet."),
            )
            return
        }
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null)
            runCatching {
                client.account.loginStart(LoginAccountParams.ApiKey(clean))
            }.onSuccess {
                _state.value = _state.value.copy(
                    statusBanner = tr("OpenAI API Key 已保存。", "OpenAI API Key saved."),
                )
                refresh(context)
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    loading = false,
                    errorMessage = err.message ?: err::class.java.simpleName,
                )
            }
        }
    }

    fun logout(context: Context) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.account.logout() }
            refresh(context)
        }
    }

    fun selectNativeModel(context: Context, modelId: String, providerId: String = "openai") {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching {
                client.config.writeValue("model_provider", JsonPrimitive(providerId))
                client.config.writeValue("model", JsonPrimitive(modelId))
            }.onSuccess {
                _state.value = _state.value.copy(
                    activeModelId = modelId,
                    activeProviderId = providerId,
                    statusBanner = tr("已切换至原生模型 $modelId", "Switched to native model $modelId"),
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(errorMessage = err.message)
            }
        }
    }

    fun saveChannelBProvider(
        context: Context,
        form: ChannelBProviderForm,
        originalId: String? = null,
        onSaved: () -> Unit = {},
    ) {
        val app = context.applicationContext
        scope.launch {
            ChannelBRepository.saveProvider(app, form, originalId).onSuccess { saved ->
                val list = ChannelBRepository.providers.value
                _state.value = _state.value.copy(
                    channelBProviders = list,
                    statusBanner = tr(
                        "供应商「${saved.name.ifBlank { saved.id }}」已保存并同步至 config.toml。",
                        "Provider \"${saved.name.ifBlank { saved.id }}\" saved and synced to config.toml.",
                    ),
                    errorMessage = null,
                )
                onSaved()
            }.onFailure { err ->
                _state.value = _state.value.copy(errorMessage = err.message)
            }
        }
    }

    fun deleteChannelBProvider(context: Context, providerId: String) {
        val app = context.applicationContext
        scope.launch {
            ChannelBRepository.deleteProvider(app, providerId)
            _state.value = _state.value.copy(
                channelBProviders = ChannelBRepository.providers.value,
                statusBanner = tr("已删除扩展供应商 $providerId。", "Removed extended provider $providerId."),
            )
        }
    }

    fun probeChannelBEndpoint(form: ChannelBProviderForm) {
        scope.launch {
            _state.value = _state.value.copy(probing = true, errorMessage = null, probeResults = null)
            ChannelBEndpointProber.probe(
                providerId = form.id,
                baseUrl = form.baseUrl,
                api = form.api,
                apiKey = form.apiKey,
                authHeader = form.authHeader,
                headersText = form.headersText,
            ).onSuccess { result ->
                _state.value = _state.value.copy(
                    probing = false,
                    probeEndpoint = result.endpoint,
                    probeResults = result.models,
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    probing = false,
                    errorMessage = err.message ?: err::class.java.simpleName,
                )
            }
        }
    }

    fun activateChannelBModel(
        context: Context,
        provider: ChannelBProviderForm,
        modelId: String,
    ) {
        val app = context.applicationContext
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null)
            ChannelBRepository.activateModel(app, provider, modelId).onSuccess { codexProvId ->
                val client = CodexAppServerHost.shared.client
                if (client != null) {
                    runCatching {
                        client.config.writeValue("model_provider", JsonPrimitive(codexProvId))
                        client.config.writeValue("model", JsonPrimitive(modelId))
                    }
                }
                _state.value = _state.value.copy(
                    loading = false,
                    activeModelId = modelId,
                    activeProviderId = codexProvId,
                    statusBanner = tr(
                        "已激活扩展模型 $modelId（${provider.name.ifBlank { provider.id }}）",
                        "Activated extended model $modelId (${provider.name.ifBlank { provider.id }})",
                    ),
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    loading = false,
                    errorMessage = err.message ?: err::class.java.simpleName,
                )
            }
        }
    }

    fun openUrlInCustomTab(context: Context, url: String) {
        val uri = Uri.parse(url)
        runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(context, uri)
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    companion object {
        val shared: CodexModelsController = CodexModelsController()
    }
}
