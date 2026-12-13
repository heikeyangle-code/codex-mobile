package app.codex.ui.cards

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.CodexWireCodec
import app.codex.protocol.CommandExecutionApprovalDecision
import app.codex.protocol.FileChangeApprovalDecision
import app.codex.protocol.McpElicitationAction
import app.codex.protocol.PendingServerRequest
import app.codex.protocol.PermissionGrantScope
import app.codex.protocol.ServerRequestKind
import app.codex.protocol.ToolUserInputParams
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSpecularRim
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Terminal
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * High-elevation interactive approval & elicitation callout card rendered cleanly above the Thumb Dock.
 *
 * Features:
 * - Anti-misclick two-step confirm guard for destructive shell commands (`rm -rf`, `sudo`, `git reset --hard`, etc.).
 * - One-step "Decline & Steer" inline input so users can reject AND guide the agent in a single tap.
 * - Full coverage of Command, FileChange, ToolUserInput, MCP Elicitation, and Permissions approvals.
 * - Wideband haptics feedback (`approveConfirm` / `declineReject`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodexApprovalCalloutCard(
    request: PendingServerRequest,
    pendingCount: Int,
    capabilities: CodexVisualCapabilities,
    haptics: CodexHaptics,
    onCommandDecision: (CommandExecutionApprovalDecision) -> Unit,
    onFileChangeDecision: (FileChangeApprovalDecision) -> Unit,
    onDeclineAndSteer: (isFileChange: Boolean, instruction: String) -> Unit,
    onToolUserInput: (Map<String, List<String>>) -> Unit,
    onMcpElicitation: (McpElicitationAction) -> Unit,
    onPermissionsDecision: (JsonObject, PermissionGrantScope?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val paramsObj = request.params as? JsonObject ?: JsonObject(emptyMap())
    val shape = codexSquircle(CodexRadii.Card)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surfaceElevated.copy(alpha = 0.96f), shape)
            .codexSpecularRim(shape = shape, isDark = p.isDark, useAgsl = capabilities.agslEnabled)
            .padding(14.dp),
    ) {
        when (request.kind) {
            ServerRequestKind.CommandExecutionApproval,
            ServerRequestKind.LegacyExecCommandApproval -> {
                val command = paramsObj["command"]?.jsonPrimitive?.contentOrNull
                    ?: (paramsObj["command"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.joinToString(" ")
                    ?: ""
                val cwd = paramsObj["cwd"]?.jsonPrimitive?.contentOrNull
                val reason = paramsObj["reason"]?.jsonPrimitive?.contentOrNull
                val isHighRisk = remember(command) { isDestructiveCommand(command) }
                var armedHighRisk by remember(request.id) { mutableStateOf(false) }
                var showSteerBox by remember(request.id) { mutableStateOf(false) }
                var steerText by remember(request.id) { mutableStateOf("") }

                ApprovalHeader(
                    icon = if (isHighRisk) Lucide.ShieldAlert else Lucide.Terminal,
                    title = if (isHighRisk) {
                        tr("高危命令审批", "High-Risk Command Approval")
                    } else {
                        tr("命令执行审批", "Command Execution Approval")
                    },
                    pendingCount = pendingCount,
                    tint = if (isHighRisk) p.danger else p.warning,
                )
                if (!reason.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = reason, style = MaterialTheme.typography.bodyMedium, color = p.inkSecondary)
                }
                if (command.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Code))
                            .background(p.codeBg)
                            .border(0.75.dp, p.border, codexSquircle(CodexRadii.Code))
                            .padding(10.dp),
                    ) {
                        Text(text = "$ $command", style = CodexTabularMonoStyle, color = p.ink)
                        if (!cwd.isNullOrBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(text = cwd, style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.inkMuted)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            if (isHighRisk && !armedHighRisk) {
                                armedHighRisk = true
                                haptics.swipeDetent(true)
                            } else {
                                haptics.approveConfirm()
                                onCommandDecision(CommandExecutionApprovalDecision.Accept)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isHighRisk && armedHighRisk) p.danger else p.ctaBg,
                            contentColor = if (isHighRisk && armedHighRisk) androidx.compose.ui.graphics.Color.White else p.ctaInk,
                        ),
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (isHighRisk && !armedHighRisk) {
                                tr("再次确认放行", "Tap Again to Allow")
                            } else {
                                tr("允许一次", "Allow Once")
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                    if (!isHighRisk) {
                        OutlinedButton(
                            onClick = {
                                haptics.approveConfirm()
                                onCommandDecision(CommandExecutionApprovalDecision.AcceptForSession)
                            },
                            shape = codexSquircle(CodexRadii.Button),
                        ) {
                            Text(tr("本会话允许", "Session"), color = p.ink, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            haptics.declineReject()
                            onCommandDecision(CommandExecutionApprovalDecision.Decline)
                        },
                    ) {
                        Text(tr("拒绝", "Decline"), color = p.danger)
                    }
                    TextButton(onClick = { showSteerBox = !showSteerBox }) {
                        Text(tr("拒绝并附替代指令", "Decline & Steer"), color = p.accent)
                    }
                }
                AnimatedVisibility(visible = showSteerBox) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = steerText,
                            onValueChange = { steerText = it },
                            placeholder = { Text(tr("告诉 Codex 改用什么方案…", "Tell Codex what to do instead…"), color = p.inkMuted) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = p.ink,
                                unfocusedTextColor = p.ink,
                                focusedBorderColor = p.accent,
                                unfocusedBorderColor = p.border,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                haptics.declineReject()
                                onDeclineAndSteer(false, steerText)
                            },
                            enabled = steerText.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                            shape = codexSquircle(CodexRadii.Button),
                        ) {
                            Text(tr("发送", "Send"))
                        }
                    }
                }
            }

            ServerRequestKind.FileChangeApproval,
            ServerRequestKind.LegacyApplyPatchApproval -> {
                val reason = paramsObj["reason"]?.jsonPrimitive?.contentOrNull
                val grantRoot = paramsObj["grantRoot"]?.jsonPrimitive?.contentOrNull
                var showSteerBox by remember(request.id) { mutableStateOf(false) }
                var steerText by remember(request.id) { mutableStateOf("") }

                ApprovalHeader(
                    icon = Lucide.FileCode2,
                    title = tr("文件写入审批", "File Change Approval"),
                    pendingCount = pendingCount,
                    tint = p.accent,
                )
                if (!reason.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = reason, style = MaterialTheme.typography.bodyMedium, color = p.inkSecondary)
                }
                if (!grantRoot.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = grantRoot, style = CodexTabularMonoStyle, color = p.ink)
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.approveConfirm()
                            onFileChangeDecision(FileChangeApprovalDecision.Accept)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("允许修改", "Approve"))
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.approveConfirm()
                            onFileChangeDecision(FileChangeApprovalDecision.AcceptForSession)
                        },
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Text(tr("本会话允许", "Session"), color = p.ink)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = {
                            haptics.declineReject()
                            onFileChangeDecision(FileChangeApprovalDecision.Decline)
                        },
                    ) {
                        Text(tr("拒绝", "Decline"), color = p.danger)
                    }
                    TextButton(onClick = { showSteerBox = !showSteerBox }) {
                        Text(tr("拒绝并纠偏", "Decline & Steer"), color = p.accent)
                    }
                }
                AnimatedVisibility(visible = showSteerBox) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = steerText,
                            onValueChange = { steerText = it },
                            placeholder = { Text(tr("说明修改要求…", "Describe desired change…"), color = p.inkMuted) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = p.ink,
                                unfocusedTextColor = p.ink,
                                focusedBorderColor = p.accent,
                                unfocusedBorderColor = p.border,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                haptics.declineReject()
                                onDeclineAndSteer(true, steerText)
                            },
                            enabled = steerText.isNotBlank(),
                            shape = codexSquircle(CodexRadii.Button),
                        ) {
                            Text(tr("发送", "Send"))
                        }
                    }
                }
            }

            ServerRequestKind.ToolUserInput -> {
                val parsed = remember(request.params) {
                    runCatching {
                        CodexWireCodec.json.decodeFromJsonElement(ToolUserInputParams.serializer(), paramsObj)
                    }.getOrDefault(ToolUserInputParams())
                }
                val answers = remember(request.id) { mutableStateMapOf<String, String>() }

                ApprovalHeader(
                    icon = Lucide.MessageSquare,
                    title = tr("Codex 需要你的决策", "Codex Needs Your Input"),
                    pendingCount = pendingCount,
                    tint = p.accent,
                )
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    parsed.questions.forEach { q ->
                        val opts = q.options.orEmpty()
                        Column {
                            if (q.header.isNotBlank()) {
                                Text(q.header, style = MaterialTheme.typography.labelMedium, color = p.accent)
                            }
                            Text(q.question, style = MaterialTheme.typography.bodyMedium, color = p.ink)
                            Spacer(Modifier.height(6.dp))
                            if (opts.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    opts.forEach { opt ->
                                        val selected = answers[q.id] == opt.label
                                        Box(
                                            modifier = Modifier
                                                .clip(codexSquircle(CodexRadii.Button))
                                                .background(if (selected) p.accentSoft else p.surface)
                                                .border(
                                                    width = if (selected) 1.dp else 0.75.dp,
                                                    color = if (selected) p.accent else p.border,
                                                    shape = codexSquircle(CodexRadii.Button),
                                                )
                                                .clickable {
                                                    haptics.sliderTick(2)
                                                    answers[q.id] = opt.label
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                        ) {
                                            Text(
                                                text = opt.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) p.accent else p.ink,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                            if (q.isOther || opts.isEmpty()) {
                                OutlinedTextField(
                                    value = answers[q.id].orEmpty(),
                                    onValueChange = { answers[q.id] = it },
                                    placeholder = { Text(tr("输入自定义回复…", "Enter response…"), color = p.inkMuted) },
                                    singleLine = true,
                                    visualTransformation = if (q.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = p.ink,
                                        unfocusedTextColor = p.ink,
                                        focusedBorderColor = p.accent,
                                        unfocusedBorderColor = p.border,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        haptics.approveConfirm()
                        val mapped = parsed.questions.associate { q ->
                            q.id to listOf(answers[q.id].orEmpty())
                        }
                        onToolUserInput(mapped)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                    shape = codexSquircle(CodexRadii.Button),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(tr("提交回复", "Submit Answer"))
                }
            }

            ServerRequestKind.McpServerElicitation -> {
                val server = paramsObj["serverName"]?.jsonPrimitive?.contentOrNull
                    ?: paramsObj["server"]?.jsonPrimitive?.contentOrNull
                    ?: "MCP"
                val message = paramsObj["message"]?.jsonPrimitive?.contentOrNull ?: ""
                ApprovalHeader(
                    icon = Lucide.Plug,
                    title = tr("MCP 交互请求 ($server)", "MCP Request ($server)"),
                    pendingCount = pendingCount,
                    tint = p.accent,
                )
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = message, style = MaterialTheme.typography.bodyMedium, color = p.inkSecondary)
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.approveConfirm()
                            onMcpElicitation(McpElicitationAction.Accept)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("同意", "Accept"))
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.declineReject()
                            onMcpElicitation(McpElicitationAction.Decline)
                        },
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Text(tr("拒绝", "Decline"), color = p.danger)
                    }
                }
            }

            else -> {
                val perms = paramsObj["permissions"] as? JsonObject ?: JsonObject(emptyMap())
                val reason = paramsObj["reason"]?.jsonPrimitive?.contentOrNull ?: request.method
                ApprovalHeader(
                    icon = Lucide.ShieldAlert,
                    title = tr("权限授予请求", "Permissions Approval"),
                    pendingCount = pendingCount,
                    tint = p.warning,
                )
                Spacer(Modifier.height(6.dp))
                Text(text = reason, style = MaterialTheme.typography.bodyMedium, color = p.inkSecondary)
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.approveConfirm()
                            onPermissionsDecision(perms, PermissionGrantScope.Turn)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("本轮允许", "Grant Turn"))
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.approveConfirm()
                            onPermissionsDecision(perms, PermissionGrantScope.Session)
                        },
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Text(tr("本会话", "Session"), color = p.ink)
                    }
                    TextButton(
                        onClick = {
                            haptics.declineReject()
                            onPermissionsDecision(JsonObject(emptyMap()), null)
                        },
                    ) {
                        Text(tr("拒绝", "Decline"), color = p.danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    pendingCount: Int,
    tint: androidx.compose.ui.graphics.Color,
) {
    val p = LocalCodexPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = p.ink,
            modifier = Modifier.weight(1f),
        )
        if (pendingCount > 1) {
            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Pill))
                    .background(p.warningSoft)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text("1/$pendingCount", style = CodexTabularMonoStyle, color = p.warning)
            }
        }
    }
}

internal fun isDestructiveCommand(cmd: String): Boolean {
    val lower = cmd.lowercase()
    return listOf(
        "rm -rf", "rm -fr", "mkfs", "dd if=", "git reset --hard", "git push --force",
        "git push -f", "chmod -r 777", "sudo ", "shutdown", "reboot", ":(){",
    ).any { lower.contains(it) }
}
