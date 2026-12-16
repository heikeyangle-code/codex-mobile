package app.codex.ui.models

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.CodexWireCodec
import app.codex.protocol.RequestId
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveSheet
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Cloud
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ShieldCheck
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Expressive sheet wiring all enterprise cloud auth, native provider config, and
 * user-verification upstream RPCs:
 * - `getAuthStatus`
 * - `account/gatewayOAuth/read`, `account/gatewayOAuth/login`, `account/gatewayOAuth/cancel`
 * - `account/bedrock/discover`, `account/bedrock/setup`, `account/bedrock/checkGovCloudRequirements`
 * - `account/gcp/setup`
 * - `modelProvider/config/write`
 * - `userVerification/status`, `userVerification/enroll`, `userVerification/verify`,
 *   `userVerification/cancel`, `userVerification/delete`
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodexCloudAuthVerificationSheet(
    controller: CodexModelsController,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var outputTitle by remember { mutableStateOf("") }
    var outputBody by remember { mutableStateOf("") }

    var gatewayProvider by remember { mutableStateOf("") }
    var bedrockRegion by remember { mutableStateOf("us-east-1") }
    var bedrockProfile by remember { mutableStateOf("") }
    var gcpProject by remember { mutableStateOf("") }
    var gcpLocation by remember { mutableStateOf("us-central1") }
    var providerConfigId by remember { mutableStateOf("") }
    var providerConfigJson by remember { mutableStateOf("{}") }
    var verifyChallenge by remember { mutableStateOf("") }
    var activeVerifyReqId by remember { mutableStateOf<RequestId?>(null) }

    fun runRpc(title: String, block: suspend () -> String) {
        val client = CodexAppServerHost.shared.client
        if (client == null) {
            outputTitle = title
            outputBody = tr("Codex App Server 尚未连接。", "Codex App Server is not connected.")
            return
        }
        scope.launch {
            busy = true
            outputTitle = title
            runCatching { block() }
                .onSuccess { res -> outputBody = res.ifBlank { "OK" } }
                .onFailure { err -> outputBody = err.message ?: err::class.java.simpleName }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        val client = CodexAppServerHost.shared.client ?: return@LaunchedEffect
        runCatching { client.account.getAuthStatus(includeToken = false, refreshToken = false) }
            .onSuccess { status ->
                outputTitle = tr("认证状态 (getAuthStatus)", "Auth Status (getAuthStatus)")
                outputBody = "method=${status.authMethod ?: "none"} · requiresOpenaiAuth=${status.requiresOpenaiAuth}"
            }
    }

    CodexExpressiveSheet(
        title = tr("企业云认证、网关与身份校验", "Cloud Auth, Gateway & Verification"),
        subtitle = tr(
            "直连 Gateway OAuth · AWS Bedrock · GCP Vertex · 供应商配置与生物/身份验证",
            "Gateway OAuth · AWS Bedrock · GCP Vertex · Provider Config & User Verification",
        ),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CodexExpressiveSegmentBar(
                labels = listOf(
                    tr("网关 OAuth", "Gateway"),
                    tr("云平台 / 供应商", "Cloud / Provider"),
                    tr("身份验证", "Verification"),
                ),
                selectedIndex = tab,
                onSelect = { tab = it },
            )

            when (tab) {
                0 -> {
                    CodexExpressiveCard {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CodexSectionTitle(tr("账号认证状态与 Gateway OAuth", "Auth Status & Gateway OAuth"))
                            CodexInsetField(
                                value = gatewayProvider,
                                onValueChange = { gatewayProvider = it },
                                placeholder = tr("模型供应商 ID（可选，如 openai）", "Model provider ID (optional)"),
                                singleLine = true,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FormActionChip(
                                    label = tr("检查认证状态", "Auth Status"),
                                    icon = Lucide.RefreshCw,
                                    onClick = {
                                        runRpc("getAuthStatus") {
                                            val s = CodexAppServerHost.shared.client!!.account.getAuthStatus(
                                                includeToken = false,
                                                refreshToken = true,
                                            )
                                            "authMethod=${s.authMethod ?: "none"}, requiresOpenaiAuth=${s.requiresOpenaiAuth}"
                                        }
                                    },
                                )
                                FormActionChip(
                                    label = tr("读取 Gateway 状态", "Read Gateway"),
                                    icon = Lucide.KeyRound,
                                    onClick = {
                                        runRpc("account/gatewayOAuth/read") {
                                            val resp = CodexAppServerHost.shared.client!!.account.gatewayOAuthRead(
                                                gatewayProvider.trim().ifBlank { null },
                                            )
                                            resp.toString()
                                        }
                                    },
                                )
                                FormActionChip(
                                    label = tr("Gateway 登录", "Gateway Login"),
                                    icon = Lucide.Cloud,
                                    accent = true,
                                    onClick = {
                                        runRpc("account/gatewayOAuth/login") {
                                            val resp = CodexAppServerHost.shared.client!!.account.gatewayOAuthLogin(
                                                modelProvider = gatewayProvider.trim().ifBlank { null },
                                                deviceAuth = false,
                                            )
                                            val url = resp["authUrl"]?.jsonPrimitive?.contentOrNull
                                                ?: resp["verificationUrl"]?.jsonPrimitive?.contentOrNull
                                            if (!url.isNullOrBlank() && url.startsWith("http")) {
                                                controller.openUrlInCustomTab(ctx, url)
                                            }
                                            resp.toString()
                                        }
                                    },
                                )
                                FormActionChip(
                                    label = tr("取消登录", "Cancel Login"),
                                    onClick = {
                                        runRpc("account/gatewayOAuth/cancel") {
                                            CodexAppServerHost.shared.client!!.account.gatewayOAuthCancel()
                                            tr("已取消 Gateway OAuth 登录", "Cancelled Gateway OAuth login")
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                1 -> {
                    CodexExpressiveCard {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CodexSectionTitle("AWS Bedrock & GCP Vertex")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CodexInsetField(
                                    value = bedrockRegion,
                                    onValueChange = { bedrockRegion = it },
                                    placeholder = "us-east-1",
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                CodexInsetField(
                                    value = bedrockProfile,
                                    onValueChange = { bedrockProfile = it },
                                    placeholder = tr("AWS Profile（可选）", "AWS Profile"),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FormActionChip(
                                    label = tr("发现 Bedrock", "Discover Bedrock"),
                                    onClick = {
                                        runRpc("account/bedrock/discover") {
                                            CodexAppServerHost.shared.client!!.account.bedrockDiscover(
                                                buildJsonObject {
                                                    if (bedrockRegion.isNotBlank()) put("region", bedrockRegion.trim())
                                                    if (bedrockProfile.isNotBlank()) put("profile", bedrockProfile.trim())
                                                },
                                            ).toString()
                                        }
                                    },
                                )
                                FormActionChip(
                                    label = tr("配置 Bedrock", "Setup Bedrock"),
                                    accent = true,
                                    onClick = {
                                        runRpc("account/bedrock/setup") {
                                            CodexAppServerHost.shared.client!!.account.bedrockSetup(
                                                buildJsonObject {
                                                    if (bedrockRegion.isNotBlank()) put("region", bedrockRegion.trim())
                                                    if (bedrockProfile.isNotBlank()) put("profile", bedrockProfile.trim())
                                                },
                                            ).toString()
                                        }
                                    },
                                )
                                FormActionChip(
                                    label = tr("检查 GovCloud 合规", "GovCloud Check"),
                                    onClick = {
                                        runRpc("account/bedrock/checkGovCloudRequirements") {
                                            CodexAppServerHost.shared.client!!.account.bedrockCheckGovCloudRequirements(
                                                buildJsonObject {
                                                    if (bedrockRegion.isNotBlank()) put("region", bedrockRegion.trim())
                                                },
                                            ).toString()
                                        }
                                    },
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CodexInsetField(
                                    value = gcpProject,
                                    onValueChange = { gcpProject = it },
                                    placeholder = tr("GCP Project ID", "GCP Project ID"),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                CodexInsetField(
                                    value = gcpLocation,
                                    onValueChange = { gcpLocation = it },
                                    placeholder = "us-central1",
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            FormActionChip(
                                label = tr("配置 GCP Vertex", "Setup GCP Vertex"),
                                accent = true,
                                onClick = {
                                    runRpc("account/gcp/setup") {
                                        CodexAppServerHost.shared.client!!.account.gcpSetup(
                                            buildJsonObject {
                                                if (gcpProject.isNotBlank()) put("projectId", gcpProject.trim())
                                                if (gcpLocation.isNotBlank()) put("location", gcpLocation.trim())
                                            },
                                        ).toString()
                                    }
                                },
                            )
                        }
                    }

                    CodexExpressiveCard {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CodexSectionTitle(tr("写入原生供应商配置 (modelProvider/config/write)", "Write Native Provider Config"))
                            CodexInsetField(
                                value = providerConfigId,
                                onValueChange = { providerConfigId = it },
                                placeholder = tr("供应商 ID（例如 bedrock / vertex / custom）", "Provider ID (e.g. bedrock / vertex)"),
                                singleLine = true,
                            )
                            CodexInsetField(
                                value = providerConfigJson,
                                onValueChange = { providerConfigJson = it },
                                placeholder = "{\"baseUrl\":\"https://...\"}",
                                singleLine = false,
                                minHeight = 70.dp,
                            )
                            FormActionChip(
                                label = tr("写入供应商配置", "Write Provider Config"),
                                accent = true,
                                onClick = {
                                    runRpc("modelProvider/config/write") {
                                        val parsed = runCatching {
                                            CodexWireCodec.json.parseToJsonElement(providerConfigJson.trim()) as? JsonObject
                                        }.getOrNull() ?: JsonObject(emptyMap())
                                        val payload = buildJsonObject {
                                            if (providerConfigId.isNotBlank()) put("providerId", providerConfigId.trim())
                                            parsed.forEach { (k, v) -> put(k, v) }
                                        }
                                        val res = CodexAppServerHost.shared.client!!.models.writeProviderConfig(payload)
                                        controller.refresh(ctx)
                                        res.toString()
                                    }
                                },
                            )
                        }
                    }
                }

                else -> {
                    CodexExpressiveCard {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CodexSectionTitle(tr("用户身份核验 (userVerification/*)", "User Verification"))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FormActionChip(
                                    label = tr("查询状态", "Status"),
                                    icon = Lucide.ShieldCheck,
                                    onClick = {
                                        runRpc("userVerification/status") {
                                            CodexAppServerHost.shared.client!!.remote.userVerificationStatus().toString()
                                        }
                                    },
                                )
                                FormActionChip(
                                    label = tr("注册凭据", "Enroll"),
                                    accent = true,
                                    onClick = {
                                        runRpc("userVerification/enroll") {
                                            CodexAppServerHost.shared.client!!.remote.userVerificationEnroll().toString()
                                        }
                                    },
                                )
                                FormActionChip(
                                    label = tr("注销凭据", "Delete"),
                                    onClick = {
                                        runRpc("userVerification/delete") {
                                            CodexAppServerHost.shared.client!!.remote.userVerificationDelete()
                                            tr("已移除本地身份核验凭据", "Verification enrollment deleted")
                                        }
                                    },
                                )
                            }
                            CodexInsetField(
                                value = verifyChallenge,
                                onValueChange = { verifyChallenge = it },
                                placeholder = tr("校验挑战串（可选，留空自动生成）", "Verification challenge (auto if empty)"),
                                singleLine = true,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FormActionChip(
                                    label = tr("发起核验", "Verify"),
                                    accent = true,
                                    onClick = {
                                        val reqId = RequestId.Str("uv-${UUID.randomUUID().toString().take(8)}")
                                        activeVerifyReqId = reqId
                                        runRpc("userVerification/verify") {
                                            CodexAppServerHost.shared.client!!.remote.userVerificationVerify(
                                                challenge = verifyChallenge.trim().ifBlank { UUID.randomUUID().toString() },
                                                title = tr("Codex 身份核验", "Codex Verification"),
                                                description = tr("确认当前敏感操作授权", "Confirm sensitive action authorization"),
                                                requestId = reqId,
                                            ).toString()
                                        }
                                    },
                                )
                                FormActionChip(
                                    label = tr("取消核验", "Cancel"),
                                    onClick = {
                                        val reqId = activeVerifyReqId ?: return@FormActionChip
                                        runRpc("userVerification/cancel") {
                                            CodexAppServerHost.shared.client!!.remote.userVerificationCancel(reqId)
                                            activeVerifyReqId = null
                                            tr("已取消身份核验请求", "Verification cancelled")
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (outputBody.isNotBlank() || busy) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(codexSquircle(14.dp))
                        .background(p.surfaceWell)
                        .border(0.75.dp, p.border, codexSquircle(14.dp))
                        .padding(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = outputTitle.ifBlank { tr("RPC 返回结果", "RPC Result") },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                            )
                            if (busy) {
                                Text(
                                    text = tr("执行中…", "Running…"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.inkMuted,
                                )
                            }
                        }
                        Text(
                            text = outputBody.take(3000),
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.ink,
                        )
                    }
                }
            }
        }
    }
}
