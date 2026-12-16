package app.codex.ui.models

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import app.codex.core.i18n.tr
import app.codex.models.ChannelBCatalog
import app.codex.models.ChannelBEndpointProber
import app.codex.models.ChannelBGatewayClient
import app.codex.models.ChannelBProviderForm
import app.codex.models.ChannelBRepository
import app.codex.protocol.Account
import app.codex.protocol.AccountSecuritySetupNotice
import app.codex.protocol.AccountSession
import app.codex.protocol.AccountTokenUsageResponse
import app.codex.protocol.LoginAccountParams
import app.codex.protocol.LoginAccountResponse
import app.codex.protocol.ModelInfo
import app.codex.protocol.ModelProviderCapabilities
import app.codex.protocol.ModelProviderSummary
import app.codex.protocol.RateLimitResetCreditsSummary
import app.codex.protocol.RateLimitSnapshot
import app.codex.protocol.WorkspaceMessage
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Domain-scoped controller managing Dual-Channel Models & Official Account:
 *  - Channel A (Codex Native, zero Node.js): official account/OAuth/DeviceCode/APIKey,
 *    multi-session/workspace switching, rate limits & reset credits, lifetime token usage,
 *    security/workspace notices, native model/list & modelProvider/..., and config/value/write.
 *  - Channel B (`@earendil-works/pi-ai@1.10.0`, lazy on-demand): all 44 built-in providers &
 *    1,689 models, OAuth subscriptions & web logins, API keys, custom `models.json` forms,
 *    live `/models` probe, scoped models, per-model thinking levels, cache retention, and
 *    automatic `~/.codex/config.toml` + loopback `/v1/responses` gateway hot-sync.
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
        val resetCredits: RateLimitResetCreditsSummary? = null,
        val tokenUsageStats: AccountTokenUsageResponse? = null,
        val activeSessionId: String? = null,
        val accountSessions: List<AccountSession> = emptyList(),
        val securitySetupNotice: AccountSecuritySetupNotice? = null,
        val workspaceMessages: List<WorkspaceMessage> = emptyList(),
        val providerCapabilities: ModelProviderCapabilities? = null,
        val nativeModels: List<ModelInfo> = emptyList(),
        val nativeProviders: List<ModelProviderSummary> = emptyList(),
        val canChangeDefaultProvider: Boolean = false,
        val activeModelId: String = "",
        val activeProviderId: String = "openai",
        val activeNativeProviderId: String = "openai",
        val deviceCode: DeviceCodePrompt? = null,
        val channelBProviders: List<ChannelBProviderForm> = emptyList(),
        val piCatalog: ChannelBGatewayClient.PiCatalogSnapshot? = null,
        val piCatalogLoading: Boolean = false,
        val piCatalogError: String? = null,
        val piOAuthSession: ChannelBGatewayClient.PiOAuthSession? = null,
        val piPrefs: ChannelBGatewayClient.PiPrefsSnapshot = ChannelBGatewayClient.PiPrefsSnapshot(),
        val probing: Boolean = false,
        val probeResults: List<ChannelBCatalog.ProbedModel>? = null,
        val probeEndpoint: String? = null,
        val statusBanner: String? = null,
        val errorMessage: String? = null,
    )

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal var oauthPollJob: Job? = null

    internal val _state = MutableStateFlow(ModelsUiState())
    val state: StateFlow<ModelsUiState> = _state.asStateFlow()

    internal inline fun updateState(transform: (ModelsUiState) -> ModelsUiState) {
        _state.value = transform(_state.value)
    }

    fun selectTab(tab: ChannelTab) {
        _state.value = _state.value.copy(selectedTab = tab, errorMessage = null)
    }

    fun clearBanner() {
        _state.value = _state.value.copy(statusBanner = null, errorMessage = null, piCatalogError = null)
    }

    fun clearProbeResults() {
        _state.value = _state.value.copy(probeResults = null, probeEndpoint = null)
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        _state.value = _state.value.copy(loading = true, errorMessage = null)
        scope.launch {
            val cbList = runCatching { ChannelBRepository.load(app) }.getOrDefault(emptyList())
            val livePiCatalog = ChannelBRepository.refreshCatalogIfRunning(app)
            val client = CodexAppServerHost.shared.client
            if (client == null) {
                _state.value = _state.value.copy(
                    loading = false,
                    channelBProviders = cbList,
                    piCatalog = livePiCatalog ?: _state.value.piCatalog,
                    piPrefs = livePiCatalog?.prefs ?: _state.value.piPrefs,
                )
                return@launch
            }
            coroutineScope {
                val acctDef = async { runCatching { client.account.read(refreshToken = false) }.getOrNull() }
                val limitsDef = async { runCatching { client.account.rateLimitsRead() }.getOrNull() }
                val usageDef = async { runCatching { client.account.usageReadTyped() }.getOrNull() }
                val sessionsDef = async { runCatching { client.account.sessionsList() }.getOrNull() }
                val securityDef = async { runCatching { client.account.securitySetupRead() }.getOrNull() }
                val wsMsgDef = async { runCatching { client.account.workspaceMessagesRead() }.getOrNull() }
                val provDef = async { runCatching { client.models.providersList() }.getOrNull() }
                val capDef = async { runCatching { client.models.capabilitiesRead() }.getOrNull() }
                val cfgDef = async { runCatching { client.config.read() }.getOrNull() }

                val provResp = provDef.await()
                val cfgResp = cfgDef.await()

                val filteredNativeProviders = provResp?.data.orEmpty()
                    .filterNot { it.id.startsWith(ChannelBRepository.MANAGED_PREFIX, ignoreCase = true) }
                val cfgProvider = (cfgResp?.config?.get("model_provider") as? JsonPrimitive)?.content
                    ?: provResp?.defaultProviderId
                    ?: _state.value.activeProviderId
                val defaultProv = provResp?.defaultProviderId.orEmpty()
                val nativeProviderForList = when {
                    cfgProvider.isNotBlank() && !cfgProvider.startsWith(ChannelBRepository.MANAGED_PREFIX, ignoreCase = true) -> cfgProvider
                    defaultProv.isNotBlank() && !defaultProv.startsWith(ChannelBRepository.MANAGED_PREFIX, ignoreCase = true) -> defaultProv
                    filteredNativeProviders.any { it.id.equals("openai", ignoreCase = true) } -> "openai"
                    filteredNativeProviders.isNotEmpty() -> filteredNativeProviders.first().id
                    else -> _state.value.activeNativeProviderId.ifBlank { "openai" }
                }

                // Always query Channel A models against the explicit native provider so Channel B (cb_*) never contaminates model/list.
                val modelsDef = async {
                    runCatching {
                        client.models.list(includeHidden = false, modelProvider = nativeProviderForList)
                    }.getOrNull()
                }

                val acctResp = acctDef.await()
                val limitsResp = limitsDef.await()
                val usageResp = usageDef.await()
                val sessionsResp = sessionsDef.await()
                val securityResp = securityDef.await()
                val wsMsgResp = wsMsgDef.await()
                val modelsResp = modelsDef.await()
                val capResp = capDef.await()

                val cfgModel = (cfgResp?.config?.get("model") as? JsonPrimitive)?.content
                    ?: modelsResp?.data?.firstOrNull { it.isDefault }?.model
                    ?: _state.value.activeModelId

                _state.value = _state.value.copy(
                    loading = false,
                    account = acctResp?.account,
                    requiresOpenaiAuth = acctResp?.requiresOpenaiAuth ?: false,
                    rateLimits = limitsResp?.rateLimits,
                    resetCredits = limitsResp?.rateLimitResetCredits,
                    tokenUsageStats = usageResp,
                    activeSessionId = sessionsResp?.activeSessionId,
                    accountSessions = sessionsResp?.sessions.orEmpty(),
                    securitySetupNotice = securityResp,
                    workspaceMessages = wsMsgResp?.messages.orEmpty().filter { it.archivedAt == null },
                    providerCapabilities = capResp,
                    nativeModels = modelsResp?.data.orEmpty(),
                    nativeProviders = filteredNativeProviders,
                    canChangeDefaultProvider = provResp?.canChangeDefault ?: false,
                    activeModelId = cfgModel,
                    activeProviderId = cfgProvider,
                    activeNativeProviderId = nativeProviderForList,
                    channelBProviders = cbList,
                    piCatalog = livePiCatalog ?: _state.value.piCatalog,
                    piPrefs = livePiCatalog?.prefs ?: _state.value.piPrefs,
                )
            }
        }
    }

    fun switchAccountSession(context: Context, sessionId: String, accountId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null)
            runCatching { client.account.sessionsSwitch(sessionId = sessionId, accountId = accountId) }
                .onSuccess {
                    _state.value = _state.value.copy(
                        statusBanner = tr("已切换工作区会话", "Switched workspace session"),
                    )
                    refresh(context)
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, errorMessage = err.message)
                }
        }
    }

    fun addAccountSession(context: Context, switchToAdded: Boolean = true) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null)
            runCatching { client.account.sessionsAdd(switchToAddedAccount = switchToAdded) }
                .onSuccess { resp ->
                    val authUrl = when (resp) {
                        is LoginAccountResponse.Chatgpt -> resp.authUrl
                        is LoginAccountResponse.ChatgptDeviceCode -> resp.verificationUrl
                        else -> ""
                    }
                    if (authUrl.startsWith("http://") || authUrl.startsWith("https://")) {
                        openUrlInCustomTab(context, authUrl)
                    }
                    _state.value = _state.value.copy(
                        loading = false,
                        statusBanner = if (authUrl.isNotBlank()) {
                            tr("已在浏览器打开新增账号授权页，完成后将自动同步", "Opened browser to sign in to the new account session")
                        } else {
                            tr("已发起新增账号会话", "Started adding a new account session")
                        },
                    )
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, errorMessage = err.message)
                }
        }
    }

    fun sendAddCreditsNudgeEmail(context: Context, creditType: String = "credits") {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null)
            runCatching { client.account.sendAddCreditsNudgeEmail(creditType = creditType) }
                .onSuccess { status ->
                    _state.value = _state.value.copy(
                        loading = false,
                        statusBanner = tr(
                            "已发送加额申请提醒${if (status.isNotBlank()) "（$status）" else ""}",
                            "Sent credits request nudge${if (status.isNotBlank()) " ($status)" else ""}",
                        ),
                    )
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, errorMessage = err.message)
                }
        }
    }

    fun consumeResetCredit(context: Context, creditId: String? = null) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null)
            runCatching { client.account.consumeRateLimitResetCredit(creditId = creditId) }
                .onSuccess { outcome ->
                    _state.value = _state.value.copy(
                        statusBanner = tr(
                            "配额重置券已使用${if (outcome.isNotBlank()) "（$outcome）" else ""}",
                            "Rate-limit reset credit applied${if (outcome.isNotBlank()) " ($outcome)" else ""}",
                        ),
                    )
                    refresh(context)
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, errorMessage = err.message)
                }
        }
    }

    fun setDefaultNativeProvider(context: Context, providerId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        val wasChannelB = _state.value.activeProviderId.startsWith(ChannelBRepository.MANAGED_PREFIX, ignoreCase = true)
        scope.launch {
            _state.value = _state.value.copy(loading = true, errorMessage = null)
            runCatching {
                client.models.setDefaultProvider(providerId)
                if (wasChannelB) {
                    runCatching {
                        client.config.batchWrite(
                            edits = listOf(
                                app.codex.protocol.ConfigEdit("memories.extract_model", JsonNull),
                                app.codex.protocol.ConfigEdit("memories.consolidation_model", JsonNull),
                            ),
                            reloadUserConfig = true,
                        )
                    }
                }
            }
                .onSuccess {
                    _state.value = _state.value.copy(
                        activeProviderId = providerId,
                        statusBanner = tr("已切换默认原生供应商：$providerId", "Switched default provider to $providerId"),
                    )
                    refresh(context)
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, errorMessage = err.message)
                }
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

    fun selectNativeModel(context: Context, modelId: String, providerId: String = "") {
        val client = CodexAppServerHost.shared.client ?: return
        val targetProvider = providerId.ifBlank { _state.value.activeNativeProviderId.ifBlank { "openai" } }
        val wasChannelB = _state.value.activeProviderId.startsWith(ChannelBRepository.MANAGED_PREFIX, ignoreCase = true)
        scope.launch {
            runCatching {
                val nativeEdits = buildList {
                    add(app.codex.protocol.ConfigEdit("model_provider", JsonPrimitive(targetProvider)))
                    add(app.codex.protocol.ConfigEdit("model", JsonPrimitive(modelId)))
                    if (wasChannelB) {
                        add(app.codex.protocol.ConfigEdit("memories.extract_model", JsonNull))
                        add(app.codex.protocol.ConfigEdit("memories.consolidation_model", JsonNull))
                    }
                }
                client.config.batchWrite(
                    edits = nativeEdits,
                    reloadUserConfig = true,
                )
                // Also notify modelProvider/default/set (best-effort) so upstream app-server invalidates model_catalog.
                runCatching { client.models.setDefaultProvider(targetProvider) }
            }.onSuccess {
                CodexAppServerHost.shared.applyActiveModelSelection(modelId, targetProvider)
                val refreshedCaps = if (wasChannelB) runCatching { client.models.capabilitiesRead() }.getOrNull() else null
                val refreshedModels = if (wasChannelB) {
                    runCatching { client.models.list(includeHidden = false, modelProvider = targetProvider) }.getOrNull()
                } else null
                _state.value = _state.value.copy(
                    activeModelId = modelId,
                    activeProviderId = targetProvider,
                    activeNativeProviderId = targetProvider,
                    providerCapabilities = refreshedCaps ?: _state.value.providerCapabilities,
                    nativeModels = refreshedModels?.data ?: _state.value.nativeModels,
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
                val snap = ChannelBRepository.catalog.value
                _state.value = _state.value.copy(
                    channelBProviders = list,
                    piCatalog = snap ?: _state.value.piCatalog,
                    piPrefs = snap?.prefs ?: _state.value.piPrefs,
                    statusBanner = tr(
                        "供应商「${saved.name.ifBlank { saved.id }}」已保存并同步至 models.json。",
                        "Provider \"${saved.name.ifBlank { saved.id }}\" saved and synced to models.json.",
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
            val snap = ChannelBRepository.catalog.value
            _state.value = _state.value.copy(
                channelBProviders = ChannelBRepository.providers.value,
                piCatalog = snap ?: _state.value.piCatalog,
                piPrefs = snap?.prefs ?: _state.value.piPrefs,
                statusBanner = tr("已删除扩展供应商 $providerId。", "Removed extended provider $providerId."),
            )
        }
    }

    fun probeChannelBEndpoint(form: ChannelBProviderForm) {
        scope.launch {
            _state.value = _state.value.copy(probing = true, errorMessage = null, probeResults = null)
            val appCtx = CodexAppServerHost.shared.appContext
            val probeOutcome = if (appCtx != null) {
                ChannelBRepository.probeProviderModels(appCtx, form)
            } else {
                ChannelBEndpointProber.probe(
                    providerId = form.id,
                    baseUrl = form.baseUrl,
                    api = form.api,
                    apiKey = form.apiKey,
                    authHeader = form.authHeader,
                    headersText = form.headersText,
                )
            }
            probeOutcome.onSuccess { result ->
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
        activatePiModel(
            context = context,
            providerId = provider.id,
            providerDisplayName = provider.name.ifBlank { provider.id },
            modelId = modelId,
        )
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
