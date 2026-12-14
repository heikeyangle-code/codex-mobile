package app.codex.ui.models

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.models.ChannelBProviderForm
import app.codex.models.ChannelBRepository
import app.codex.protocol.ReasoningEffort
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.chat.CodexChatController
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Extension methods on [CodexModelsController] for full `@earendil-works/pi-ai@1.10.0`
 * Channel B catalog, OAuth subscription/web login, API key management, race-free activation,
 * scoped/cycling models, per-model thinking levels, and cache retention.
 *
 * Kept separate from [CodexModelsController] to honor the <= 650-line controller boundary guard.
 */

fun CodexModelsController.loadPiCatalog(context: Context, forceStartGateway: Boolean = true) {
    val app = context.applicationContext
    if (_state.value.piCatalogLoading) return
    scope.launch {
        updateState { it.copy(piCatalogLoading = true, piCatalogError = null) }
        if (!forceStartGateway && !ChannelBRepository.gatewayState.value.running) {
            val cached = ChannelBRepository.catalog.value
            updateState {
                it.copy(
                    piCatalogLoading = false,
                    piCatalog = cached ?: it.piCatalog,
                    piPrefs = cached?.prefs ?: it.piPrefs,
                )
            }
            return@launch
        }
        ChannelBRepository.ensureGatewayAndCatalog(app)
            .onSuccess { snap ->
                updateState {
                    it.copy(
                        piCatalogLoading = false,
                        piCatalog = snap,
                        piPrefs = snap.prefs,
                        piCatalogError = snap.configError,
                        channelBProviders = ChannelBRepository.providers.value,
                    )
                }
            }
            .onFailure { err ->
                updateState {
                    it.copy(
                        piCatalogLoading = false,
                        piCatalogError = err.message ?: err::class.java.simpleName,
                    )
                }
            }
    }
}

fun CodexModelsController.savePiApiKey(
    context: Context,
    providerId: String,
    apiKey: String,
    onDone: (Boolean, String) -> Unit = { _, _ -> },
) {
    val app = context.applicationContext
    val cleanKey = apiKey.trim()
    if (cleanKey.isEmpty()) return
    scope.launch {
        updateState { it.copy(loading = true, errorMessage = null) }
        ChannelBRepository.saveApiKey(app, providerId, cleanKey)
            .onSuccess { snap ->
                val msg = tr("API Key 已保存到 auth.json 并热重载。", "API Key saved to auth.json and reloaded.")
                updateState {
                    it.copy(
                        loading = false,
                        piCatalog = snap,
                        piPrefs = snap.prefs,
                        statusBanner = msg,
                    )
                }
                onDone(true, msg)
            }
            .onFailure { err ->
                val msg = err.message ?: tr("保存失败", "Failed to save")
                updateState { it.copy(loading = false, errorMessage = msg) }
                onDone(false, msg)
            }
    }
}

fun CodexModelsController.logoutPiProvider(
    context: Context,
    providerId: String,
    onDone: (Boolean, String) -> Unit = { _, _ -> },
) {
    val app = context.applicationContext
    scope.launch {
        updateState { it.copy(loading = true, errorMessage = null) }
        ChannelBRepository.logoutProvider(app, providerId)
            .onSuccess { snap ->
                val msg = tr("已清除 $providerId 的登录凭据。", "Cleared saved credentials for $providerId.")
                updateState {
                    it.copy(
                        loading = false,
                        piCatalog = snap,
                        piPrefs = snap.prefs,
                        statusBanner = msg,
                    )
                }
                onDone(true, msg)
            }
            .onFailure { err ->
                val msg = err.message ?: tr("清除凭据失败", "Failed to clear credentials")
                updateState { it.copy(loading = false, errorMessage = msg) }
                onDone(false, msg)
            }
    }
}

fun CodexModelsController.startPiOAuth(context: Context, providerId: String) {
    val app = context.applicationContext
    oauthPollJob?.cancel()
    oauthPollJob = scope.launch {
        updateState { it.copy(errorMessage = null, piOAuthSession = null) }
        val startRes = ChannelBRepository.startOAuth(app, providerId)
        val initial = startRes.getOrElse { err ->
            updateState { it.copy(errorMessage = err.message ?: tr("无法启动 OAuth 登录", "Failed to start OAuth login")) }
            return@launch
        }
        updateState { it.copy(piOAuthSession = initial) }
        var lastAutoOpenedUrl: String? = null
        initial.url?.takeIf { it.isNotBlank() }?.let { url ->
            lastAutoOpenedUrl = url
            openUrlInCustomTab(context, url)
        }

        val loginId = initial.loginId
        while (isActive) {
            delay(1_100L)
            val polled = ChannelBRepository.pollOAuth(loginId).getOrNull() ?: continue
            updateState { it.copy(piOAuthSession = polled) }
            val nextUrl = polled.url?.takeIf { it.isNotBlank() }
            if (nextUrl != null && nextUrl != lastAutoOpenedUrl) {
                lastAutoOpenedUrl = nextUrl
                openUrlInCustomTab(context, nextUrl)
            }
            when (polled.status) {
                "completed" -> {
                    val refreshed = ChannelBRepository.ensureGatewayAndCatalog(app).getOrNull()
                    updateState {
                        it.copy(
                            piOAuthSession = null,
                            piCatalog = refreshed ?: it.piCatalog,
                            piPrefs = refreshed?.prefs ?: it.piPrefs,
                            statusBanner = tr(
                                "${polled.providerName.ifBlank { providerId }} 账号授权成功，令牌已保存。",
                                "Signed in to ${polled.providerName.ifBlank { providerId }}. Token saved.",
                            ),
                        )
                    }
                    return@launch
                }

                "failed", "cancelled" -> {
                    return@launch
                }
            }
        }
    }
}

fun CodexModelsController.submitPiOAuthPrompt(value: String) {
    val loginId = _state.value.piOAuthSession?.loginId ?: return
    scope.launch {
        ChannelBRepository.submitOAuthPrompt(loginId, value)
            .onSuccess { updated ->
                updateState { it.copy(piOAuthSession = updated) }
            }
            .onFailure { err ->
                updateState { it.copy(errorMessage = err.message) }
            }
    }
}

fun CodexModelsController.cancelPiOAuth() {
    val active = _state.value.piOAuthSession
    oauthPollJob?.cancel()
    oauthPollJob = null
    updateState { it.copy(piOAuthSession = null) }
    if (active != null && active.status !in setOf("completed", "failed", "cancelled")) {
        scope.launch {
            ChannelBRepository.cancelOAuth(active.loginId)
        }
    }
}

/**
 * Activate ANY `@earendil-works/pi-ai@1.10.0` provider + model (built-in OAuth/API-key or custom `models.json`).
 * Routes through the authenticated loopback Pi-AI `/v1/responses` gateway, updates `config.toml` +
 * `config/batchWrite(reloadUserConfig = true)`, resets thread on provider change, and applies any
 * per-model thinking level override stored in `prefs.json`.
 */
fun CodexModelsController.activatePiModel(
    context: Context,
    providerId: String,
    providerDisplayName: String,
    modelId: String,
    onDone: () -> Unit = {},
) {
    val app = context.applicationContext
    scope.launch {
        updateState { it.copy(loading = true, errorMessage = null) }
        ChannelBRepository.activatePiModel(app, providerId, providerDisplayName, modelId)
            .onSuccess { result ->
                syncActivationToCodexServer(app, result)
                applyPerModelThinkingOverride("$providerId/$modelId")
                updateState {
                    it.copy(
                        loading = false,
                        activeModelId = result.modelId,
                        activeProviderId = result.codexProviderId,
                        statusBanner = tr(
                            "已激活 ${result.modelId}（${providerDisplayName.ifBlank { providerId }}）",
                            "Activated ${result.modelId} (${providerDisplayName.ifBlank { providerId }})",
                        ),
                    )
                }
                onDone()
            }
            .onFailure { err ->
                updateState {
                    it.copy(
                        loading = false,
                        errorMessage = err.message ?: err::class.java.simpleName,
                    )
                }
            }
    }
}

/**
 * Race-free save + activate sequence for custom Channel B provider forms.
 * Awaits `ChannelBRepository.saveProvider` strictly BEFORE activating the model.
 */
fun CodexModelsController.saveAndActivateChannelBModel(
    context: Context,
    form: ChannelBProviderForm,
    originalId: String?,
    modelId: String,
    onDone: () -> Unit = {},
) {
    val app = context.applicationContext
    scope.launch {
        updateState { it.copy(loading = true, errorMessage = null) }
        val saved = ChannelBRepository.saveProvider(app, form, originalId).getOrElse { err ->
            updateState { it.copy(loading = false, errorMessage = err.message ?: err::class.java.simpleName) }
            return@launch
        }
        val actResult = ChannelBRepository.activatePiModel(
            context = app,
            providerId = saved.id,
            providerDisplayName = saved.name.ifBlank { saved.id },
            modelId = modelId,
        ).getOrElse { err ->
            updateState {
                it.copy(
                    loading = false,
                    channelBProviders = ChannelBRepository.providers.value,
                    piCatalog = ChannelBRepository.catalog.value ?: it.piCatalog,
                    errorMessage = err.message ?: err::class.java.simpleName,
                )
            }
            return@launch
        }
        syncActivationToCodexServer(app, actResult)
        applyPerModelThinkingOverride("${saved.id}/$modelId")
        updateState {
            it.copy(
                loading = false,
                channelBProviders = ChannelBRepository.providers.value,
                piCatalog = ChannelBRepository.catalog.value ?: it.piCatalog,
                activeModelId = actResult.modelId,
                activeProviderId = actResult.codexProviderId,
                statusBanner = tr(
                    "已保存并激活 ${actResult.modelId}（${saved.name.ifBlank { saved.id }}）",
                    "Saved and activated ${actResult.modelId} (${saved.name.ifBlank { saved.id }})",
                ),
            )
        }
        onDone()
    }
}

fun CodexModelsController.updateScopedModels(
    context: Context,
    scopedModels: List<String>,
    onDone: (String) -> Unit = {},
) {
    val app = context.applicationContext
    scope.launch {
        ChannelBRepository.updatePrefs(app, scopedModels = scopedModels)
            .onSuccess { updated ->
                val msg = if (updated.scopedModels.isEmpty()) {
                    tr("已恢复循环全部可用模型。", "Reset to cycle through all available models.")
                } else {
                    tr("已保存 ${updated.scopedModels.size} 个常用循环模型。", "Saved ${updated.scopedModels.size} scoped cycling models.")
                }
                updateState {
                    it.copy(
                        piPrefs = updated,
                        piCatalog = it.piCatalog?.copy(prefs = updated),
                        statusBanner = msg,
                    )
                }
                onDone(msg)
            }
            .onFailure { err ->
                updateState { it.copy(errorMessage = err.message) }
            }
    }
}

fun CodexModelsController.setModelThinkingLevel(
    context: Context,
    modelKey: String,
    level: String?,
    onDone: (String) -> Unit = {},
) {
    val app = context.applicationContext
    scope.launch {
        val nextMap = _state.value.piPrefs.modelThinkingLevels.toMutableMap()
        if (level.isNullOrBlank()) nextMap.remove(modelKey) else nextMap[modelKey] = level
        ChannelBRepository.updatePrefs(app, modelThinkingLevels = nextMap)
            .onSuccess { updated ->
                val msg = if (level.isNullOrBlank()) {
                    tr("已恢复 $modelKey 跟随全局思考等级。", "Reset $modelKey to global thinking level.")
                } else {
                    tr("已将 $modelKey 默认思考等级设为 ${thinkingLevelLabel(level)}。", "Set $modelKey thinking level to ${thinkingLevelLabel(level)}.")
                }
                updateState {
                    it.copy(
                        piPrefs = updated,
                        piCatalog = it.piCatalog?.copy(prefs = updated),
                        statusBanner = msg,
                    )
                }
                onDone(msg)
            }
            .onFailure { err ->
                updateState { it.copy(errorMessage = err.message) }
            }
    }
}

fun CodexModelsController.setCacheRetention(context: Context, retention: String) {
    val app = context.applicationContext
    scope.launch {
        ChannelBRepository.updatePrefs(app, cacheRetention = retention)
            .onSuccess { updated ->
                updateState {
                    it.copy(
                        piPrefs = updated,
                        piCatalog = it.piCatalog?.copy(prefs = updated),
                        statusBanner = tr("提示词缓存策略已更新为 ${updated.cacheRetention}。", "Prompt cache retention updated to ${updated.cacheRetention}."),
                    )
                }
            }
            .onFailure { err ->
                updateState { it.copy(errorMessage = err.message) }
            }
    }
}

private suspend fun syncActivationToCodexServer(
    app: Context,
    result: ChannelBRepository.ActivationResult,
) {
    val client = CodexAppServerHost.shared.client
    if (client != null) {
        val synced = runCatching {
            client.config.batchWrite(
                edits = result.configEdits,
                reloadUserConfig = true,
            )
        }
        if (synced.isFailure) {
            runCatching { CodexAppServerHost.shared.restartLocal(app) }
        }
    }
    CodexAppServerHost.shared.applyActiveModelSelection(result.modelId, result.codexProviderId)
}

private fun CodexModelsController.applyPerModelThinkingOverride(modelKey: String) {
    val override = _state.value.piPrefs.modelThinkingLevels[modelKey] ?: return
    val mapped = when (override.trim().lowercase()) {
        "off", "none" -> ReasoningEffort.None
        "minimal" -> ReasoningEffort.Minimal
        "low" -> ReasoningEffort.Low
        "medium" -> ReasoningEffort.Medium
        "high" -> ReasoningEffort.High
        "xhigh" -> ReasoningEffort.XHigh
        "max" -> ReasoningEffort.Max
        else -> null
    } ?: return
    CodexChatController.shared.setEffort(mapped)
}
