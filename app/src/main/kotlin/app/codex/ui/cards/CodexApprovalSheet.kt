package app.codex.ui.cards

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.DiffLineKind
import app.codex.core.render.DiffParser
import app.codex.protocol.CodexWireCodec
import app.codex.protocol.CommandExecutionApprovalDecision
import app.codex.protocol.FileChangeApprovalDecision
import app.codex.protocol.McpElicitationAction
import app.codex.protocol.PendingServerRequest
import app.codex.protocol.PermissionGrantScope
import app.codex.protocol.ServerRequestKind
import app.codex.protocol.ToolUserInputParams
import app.codex.protocol.TranscriptItem
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSpecularRim
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ChevronsRight
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Wrench
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/**
 * High-elevation Codex Desktop approval, elicitation & dynamic tool callout card
 * rendered cleanly above the Thumb Command Dock. Zero stock boxy `OutlinedTextField` chrome.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodexApprovalCalloutCard(
    request: PendingServerRequest,
    items: List<TranscriptItem> = emptyList(),
    pendingCount: Int,
    capabilities: CodexVisualCapabilities,
    haptics: CodexHaptics,
    onCommandDecision: (CommandExecutionApprovalDecision) -> Unit,
    onFileChangeDecision: (FileChangeApprovalDecision) -> Unit,
    onDeclineAndSteer: (isFileChange: Boolean, instruction: String) -> Unit,
    onToolUserInput: (Map<String, List<String>>) -> Unit,
    onMcpElicitation: (McpElicitationAction, JsonElement?) -> Unit,
    onPermissionsDecision: (JsonObject, PermissionGrantScope?) -> Unit,
    onDynamicToolResponse: (success: Boolean, outputText: String) -> Unit = { _, _ -> },
    onUserVerification: ((serverName: String, challenge: JsonObject?) -> Unit)? = null,
    onRejectUnknown: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val paramsObj = request.params as? JsonObject ?: JsonObject(emptyMap())
    val shape = codexSquircle(CodexRadii.Card)
    // Anti-double-submit lock per request.id: prevents duplicate RPC responses on rapid taps.
    var submitted by remember(request.id) { mutableStateOf(false) }
    fun guardSubmit(action: () -> Unit) {
        if (submitted) return
        submitted = true
        action()
    }
    val safeCommandDecision: (CommandExecutionApprovalDecision) -> Unit = { d -> guardSubmit { onCommandDecision(d) } }
    val safeFileChangeDecision: (FileChangeApprovalDecision) -> Unit = { d -> guardSubmit { onFileChangeDecision(d) } }
    val safeDeclineAndSteer: (Boolean, String) -> Unit = { isFile, inst -> guardSubmit { onDeclineAndSteer(isFile, inst) } }
    val safeToolUserInput: (Map<String, List<String>>) -> Unit = { ans -> guardSubmit { onToolUserInput(ans) } }
    val safeMcpElicitation: (McpElicitationAction, JsonElement?) -> Unit = { act, el -> guardSubmit { onMcpElicitation(act, el) } }
    val safePermissionsDecision: (JsonObject, PermissionGrantScope?) -> Unit = { perm, sc -> guardSubmit { onPermissionsDecision(perm, sc) } }
    val safeDynamicToolResponse: (Boolean, String) -> Unit = { ok, out -> guardSubmit { onDynamicToolResponse(ok, out) } }
    val safeUserVerification: ((String, JsonObject?) -> Unit)? = onUserVerification?.let { cb ->
        { srv, ch -> guardSubmit { cb(srv, ch) } }
    }
    val safeRejectUnknown: () -> Unit = { guardSubmit { onRejectUnknown?.invoke() } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surfaceElevated.copy(alpha = 0.97f), shape)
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
                val approvalKind = paramsObj["kind"]?.jsonPrimitive?.contentOrNull ?: "command"
                val isHumanOnly = approvalKind.equals("humanCommand", ignoreCase = true)
                val networkCtx = paramsObj["networkApprovalContext"] as? JsonObject
                val networkHost = networkCtx?.get("host")?.jsonPrimitive?.contentOrNull
                val networkProto = networkCtx?.get("protocol")?.jsonPrimitive?.contentOrNull

                val execpolicyAmendment = remember(paramsObj) {
                    (paramsObj["proposedExecpolicyAmendment"] as? JsonArray)
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        ?.takeIf { it.isNotEmpty() }
                }
                val networkAmendments = remember(paramsObj) {
                    (paramsObj["proposedNetworkPolicyAmendments"] as? JsonArray)
                        ?.mapNotNull { el ->
                            val obj = el as? JsonObject ?: return@mapNotNull null
                            val host = obj["host"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                            val act = obj["action"]?.jsonPrimitive?.contentOrNull ?: "allow"
                            host to act
                        }.orEmpty()
                }
                val availableDecisions = remember(paramsObj) {
                    (paramsObj["availableDecisions"] as? JsonArray)
                        ?.mapNotNull { el ->
                            (el as? JsonPrimitive)?.contentOrNull
                                ?: (el as? JsonObject)?.keys?.firstOrNull()
                        }?.toSet()
                }
                val allowSession = !isHumanOnly && (availableDecisions == null || "acceptForSession" in availableDecisions)
                val isHighRisk = remember(command) { isDestructiveCommand(command) }

                var showSteerBox by remember(request.id) { mutableStateOf(false) }
                var steerText by remember(request.id) { mutableStateOf("") }

                ApprovalHeader(
                    icon = when {
                        isHighRisk -> Lucide.ShieldAlert
                        !networkHost.isNullOrBlank() -> Lucide.Globe
                        else -> Lucide.Terminal
                    },
                    title = when {
                        isHighRisk -> tr("高危命令审批", "High-Risk Command Approval")
                        isHumanOnly -> tr("人工二次确认命令", "Human Confirmation Required")
                        approvalKind == "writeStdin" -> tr("终端输入审批", "Terminal Input Approval")
                        !networkHost.isNullOrBlank() -> tr("网络访问审批", "Network Access Approval")
                        else -> tr("命令执行审批", "Command Execution Approval")
                    },
                    pendingCount = pendingCount,
                    tint = if (isHighRisk) p.danger else p.warning,
                )

                if (!reason.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = reason, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                }

                if (!networkHost.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.infoSoft)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Lucide.Globe, null, tint = p.info, modifier = Modifier.size(12.dp))
                        Text(
                            text = listOfNotNull(networkProto?.uppercase(), networkHost).joinToString(" · "),
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.info,
                        )
                    }
                }

                if (command.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Code))
                            .background(p.codeBg)
                            .border(
                                0.5.dp,
                                if (isHighRisk) p.danger.copy(alpha = 0.45f) else p.border,
                                codexSquircle(CodexRadii.Code),
                            )
                            .padding(10.dp),
                    ) {
                        Text(text = "$ $command", style = CodexTabularMonoStyle, color = p.ink)
                        if (!cwd.isNullOrBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = cwd,
                                style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                color = p.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Proposed execpolicy / network policy amendment chips (1:1 upstream)
                if (execpolicyAmendment != null || networkAmendments.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (execpolicyAmendment != null && !isHighRisk) {
                            val prefixText = execpolicyAmendment.joinToString(" ").take(36)
                            Row(
                                modifier = Modifier
                                    .clip(codexSquircle(CodexRadii.Button))
                                    .background(p.accentSoft)
                                    .border(0.5.dp, p.accent.copy(alpha = 0.45f), codexSquircle(CodexRadii.Button))
                                    .clickable {
                                        haptics.approveConfirm()
                                        safeCommandDecision(
                                            CommandExecutionApprovalDecision.AcceptWithExecpolicyAmendment(execpolicyAmendment),
                                        )
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Lucide.ShieldCheck, null, tint = p.accent, modifier = Modifier.size(12.dp))
                                Text(
                                    text = tr("总是允许 `$prefixText`", "Always allow `$prefixText`"),
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                    color = p.accent,
                                )
                            }
                        }
                        networkAmendments.take(3).forEach { (host, action) ->
                            val isAllow = action.equals("allow", ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .clip(codexSquircle(CodexRadii.Button))
                                    .background(if (isAllow) p.successSoft else p.dangerSoft)
                                    .clickable {
                                        if (isAllow) haptics.approveConfirm() else haptics.declineReject()
                                        safeCommandDecision(
                                            CommandExecutionApprovalDecision.ApplyNetworkPolicyAmendment(host, action),
                                        )
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (isAllow) tr("允许域名 $host", "Allow $host") else tr("拒绝域名 $host", "Deny $host"),
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                    color = if (isAllow) p.success else p.danger,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                if (isHighRisk) {
                    SlideToAllowBar(
                        label = tr("右滑放行高危命令", "Slide to Allow Destructive Command"),
                        haptics = haptics,
                        onUnlocked = {
                            haptics.approveConfirm()
                            safeCommandDecision(CommandExecutionApprovalDecision.Accept)
                        },
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                haptics.approveConfirm()
                                safeCommandDecision(CommandExecutionApprovalDecision.Accept)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                            shape = codexSquircle(CodexRadii.Button),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = tr("允许一次", "Allow Once"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                        if (allowSession) {
                            OutlinedButton(
                                onClick = {
                                    haptics.approveConfirm()
                                    safeCommandDecision(CommandExecutionApprovalDecision.AcceptForSession)
                                },
                                shape = codexSquircle(CodexRadii.Button),
                            ) {
                                Text(tr("本会话允许", "Session"), color = p.ink, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            haptics.declineReject()
                            safeCommandDecision(CommandExecutionApprovalDecision.Decline)
                        },
                    ) {
                        Text(tr("拒绝", "Decline"), color = p.danger)
                    }
                    TextButton(onClick = { showSteerBox = !showSteerBox }) {
                        Text(tr("拒绝并改派指令", "Decline & Steer"), color = p.accent)
                    }
                }
                AnimatedVisibility(visible = showSteerBox) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CodexInsetField(
                            value = steerText,
                            onValueChange = { steerText = it },
                            placeholder = tr("告诉 Codex 改用什么方案…", "Tell Codex what to do instead…"),
                            monospace = false,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                haptics.declineReject()
                                safeDeclineAndSteer(false, steerText)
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
                val itemId = paramsObj["itemId"]?.jsonPrimitive?.contentOrNull
                val linkedItem = remember(itemId, items) {
                    itemId?.let { id -> items.lastOrNull { it.id == id } }
                }
                val proposedDiff = remember(paramsObj, linkedItem) {
                    extractPatchDiff(paramsObj).ifBlank {
                        linkedItem?.let { it.text.ifBlank { extractPatchDiff(it.rawPayload) } }.orEmpty()
                    }
                }
                val proposedHunks = remember(proposedDiff) { DiffParser.parse(proposedDiff) }
                val affectedFiles = remember(linkedItem, paramsObj) {
                    val fromItem = linkedItem?.filePaths.orEmpty()
                    if (fromItem.isNotEmpty()) fromItem
                    else (paramsObj["changes"] as? JsonArray)?.mapNotNull {
                        (it as? JsonObject)?.get("path")?.jsonPrimitive?.contentOrNull
                    }.orEmpty()
                }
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
                    Text(text = reason, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                }
                if (!grantRoot.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(text = grantRoot, style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.inkMuted)
                }
                if (affectedFiles.isNotEmpty() || proposedHunks.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(codexSquircle(CodexRadii.Code))
                            .background(p.codeBg)
                            .border(0.5.dp, p.border, codexSquircle(CodexRadii.Code))
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                    ) {
                        affectedFiles.take(6).forEach { path ->
                            Text(path, style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium), color = p.accent)
                        }
                        if (proposedHunks.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                proposedHunks.take(3).forEach { hunk ->
                                    Text(hunk.header, style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.inkMuted)
                                    hunk.lines.take(24).forEach { line ->
                                        val bg = when (line.kind) {
                                            DiffLineKind.Added -> p.diffAddedBg
                                            DiffLineKind.Removed -> p.diffRemovedBg
                                            else -> Color.Transparent
                                        }
                                        val fg = when (line.kind) {
                                            DiffLineKind.Added -> p.diffAddedFg
                                            DiffLineKind.Removed -> p.diffRemovedFg
                                            else -> p.inkSecondary
                                        }
                                        val prefix = when (line.kind) {
                                            DiffLineKind.Added -> "+"
                                            DiffLineKind.Removed -> "-"
                                            else -> " "
                                        }
                                        Text(
                                            text = "$prefix${line.text}",
                                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                            color = fg,
                                            modifier = Modifier.background(bg).padding(horizontal = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.approveConfirm()
                            safeFileChangeDecision(FileChangeApprovalDecision.Accept)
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
                            safeFileChangeDecision(FileChangeApprovalDecision.AcceptForSession)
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
                            safeFileChangeDecision(FileChangeApprovalDecision.Decline)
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CodexInsetField(
                            value = steerText,
                            onValueChange = { steerText = it },
                            placeholder = tr("说明修改要求…", "Describe desired change…"),
                            monospace = false,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                haptics.declineReject()
                                safeDeclineAndSteer(true, steerText)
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
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    parsed.questions.forEach { q ->
                        val opts = q.options.orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (q.header.isNotBlank()) {
                                Text(q.header, style = MaterialTheme.typography.labelMedium, color = p.accent)
                            }
                            Text(q.question, style = MaterialTheme.typography.bodyMedium, color = p.ink)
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
                                                    width = if (selected) 1.dp else 0.5.dp,
                                                    color = if (selected) p.accent else p.border,
                                                    shape = codexSquircle(CodexRadii.Button),
                                                )
                                                .clickable {
                                                    haptics.sliderTick(2)
                                                    answers[q.id] = opt.label
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                        ) {
                                            Column {
                                                Text(
                                                    text = opt.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (selected) p.accent else p.ink,
                                                )
                                                if (opt.description.isNotBlank()) {
                                                    Text(
                                                        text = opt.description,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = p.inkMuted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (q.isOther || opts.isEmpty()) {
                                CodexInsetField(
                                    value = answers[q.id].orEmpty(),
                                    onValueChange = { answers[q.id] = it },
                                    placeholder = tr("输入回复内容…", "Enter response…"),
                                    monospace = false,
                                    secret = q.isSecret,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                val canSubmitInput = parsed.questions.isEmpty() || parsed.questions.all { q ->
                    !answers[q.id].isNullOrBlank()
                }
                Button(
                    onClick = {
                        haptics.approveConfirm()
                        val mapped = parsed.questions.associate { q ->
                            q.id to listOf(answers[q.id].orEmpty().trim())
                        }
                        safeToolUserInput(mapped)
                    },
                    enabled = canSubmitInput,
                    colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                    shape = codexSquircle(CodexRadii.Button),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(tr("提交回复", "Submit Answer"))
                }
            }

            ServerRequestKind.DynamicToolCall -> {
                val toolName = paramsObj["tool"]?.jsonPrimitive?.contentOrNull
                    ?: paramsObj["name"]?.jsonPrimitive?.contentOrNull
                    ?: tr("客户端动态工具", "Dynamic Tool")
                val argsText = remember(paramsObj) {
                    paramsObj["arguments"]?.toString()?.take(1800).orEmpty()
                }
                var outputDraft by remember(request.id) { mutableStateOf("") }

                ApprovalHeader(
                    icon = Lucide.Wrench,
                    title = tr("动态工具调用: $toolName", "Dynamic Tool: $toolName"),
                    pendingCount = pendingCount,
                    tint = p.info,
                )
                if (argsText.isNotBlank() && argsText != "{}") {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 120.dp)
                            .clip(codexSquircle(CodexRadii.Code))
                            .background(p.codeBg)
                            .border(0.5.dp, p.border, codexSquircle(CodexRadii.Code))
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                    ) {
                        Text(argsText, style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.inkSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                CodexInsetField(
                    value = outputDraft,
                    onValueChange = { outputDraft = it },
                    placeholder = tr("输入返回给模型的工具结果（文本或 JSON）…", "Tool output to return to Codex (text or JSON)…"),
                    singleLine = false,
                    minHeight = 68.dp,
                )
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.approveConfirm()
                            safeDynamicToolResponse(true, outputDraft.ifBlank { "{}" })
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("返回结果", "Return Result"))
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.declineReject()
                            safeDynamicToolResponse(false, tr("用户拒绝了动态工具调用", "Dynamic tool declined by user"))
                        },
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Text(tr("拒绝", "Decline"), color = p.danger)
                    }
                }
            }

            ServerRequestKind.McpServerElicitation -> {
                val server = paramsObj["serverName"]?.jsonPrimitive?.contentOrNull
                    ?: paramsObj["server"]?.jsonPrimitive?.contentOrNull
                    ?: "MCP"
                val message = paramsObj["message"]?.jsonPrimitive?.contentOrNull ?: ""
                val url = paramsObj["url"]?.jsonPrimitive?.contentOrNull
                val metaObj = paramsObj["_meta"] as? JsonObject
                val userVerificationChallenge = metaObj?.get("openai/userVerification") as? JsonObject

                val schemaProps = remember(paramsObj) {
                    ((paramsObj["requestedSchema"] as? JsonObject)?.get("properties") as? JsonObject)
                        ?.entries
                        ?.mapNotNull { (key, elem) -> (elem as? JsonObject)?.let { key to it } }
                        .orEmpty()
                }
                val formTextValues = remember(request.id) { mutableStateMapOf<String, String>() }
                val formBoolValues = remember(request.id) { mutableStateMapOf<String, Boolean>() }
                val formMultiValues = remember(request.id) { mutableStateMapOf<String, Set<String>>() }

                ApprovalHeader(
                    icon = Lucide.Plug,
                    title = tr("MCP 交互请求 ($server)", "MCP Request ($server)"),
                    pendingCount = pendingCount,
                    tint = p.accent,
                )
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = message, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                }
                if (userVerificationChallenge != null && onUserVerification != null) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onUserVerification(server, userVerificationChallenge) },
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Lucide.ShieldCheck, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("执行身份校验", "Verify Identity"))
                    }
                }
                if (!url.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                CustomTabsIntent.Builder().build().launchUrl(ctx, Uri.parse(url))
                            }
                        },
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Lucide.ExternalLink, null, tint = p.accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("在浏览器中打开验证链接", "Open Verification URL"), color = p.accent)
                    }
                }
                if (schemaProps.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        schemaProps.forEach { (key, spec) ->
                            val propType = spec["type"]?.jsonPrimitive?.contentOrNull ?: "string"
                            val title = spec["title"]?.jsonPrimitive?.contentOrNull ?: key
                            val desc = spec["description"]?.jsonPrimitive?.contentOrNull
                            val format = spec["format"]?.jsonPrimitive?.contentOrNull
                            val titledOneOf = remember(spec) {
                                (spec["oneOf"] as? JsonArray)?.mapNotNull { el ->
                                    val o = el as? JsonObject ?: return@mapNotNull null
                                    val value = o["const"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                                    val label = o["title"]?.jsonPrimitive?.contentOrNull ?: value
                                    value to label
                                }.orEmpty()
                            }
                            val enumVals = remember(spec) {
                                (spec["enum"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                            }
                            val arrayChoices = remember(spec) {
                                val itemsObj = spec["items"] as? JsonObject
                                val fromAnyOf = (itemsObj?.get("anyOf") as? JsonArray)?.mapNotNull { el ->
                                    val o = el as? JsonObject ?: return@mapNotNull null
                                    val v = o["const"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                                    val l = o["title"]?.jsonPrimitive?.contentOrNull ?: v
                                    v to l
                                }.orEmpty()
                                if (fromAnyOf.isNotEmpty()) fromAnyOf
                                else (itemsObj?.get("enum") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
                                    ?.map { it to it }.orEmpty()
                            }

                            when {
                                propType == "boolean" -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(title, style = MaterialTheme.typography.labelMedium, color = p.ink)
                                            if (!desc.isNullOrBlank()) {
                                                Text(desc, style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                                            }
                                        }
                                        Switch(
                                            checked = formBoolValues[key] == true,
                                            onCheckedChange = { formBoolValues[key] = it },
                                        )
                                    }
                                }
                                propType == "array" && arrayChoices.isNotEmpty() -> {
                                    val chosen = formMultiValues[key].orEmpty()
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, style = MaterialTheme.typography.labelMedium, color = p.ink)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            arrayChoices.forEach { (value, label) ->
                                                val sel = value in chosen
                                                Box(
                                                    modifier = Modifier
                                                        .clip(codexSquircle(CodexRadii.Button))
                                                        .background(if (sel) p.accentSoft else p.surface)
                                                        .border(0.5.dp, if (sel) p.accent else p.border, codexSquircle(CodexRadii.Button))
                                                        .clickable {
                                                            formMultiValues[key] = if (sel) chosen - value else chosen + value
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                                ) {
                                                    Text(label, style = MaterialTheme.typography.labelMedium, color = if (sel) p.accent else p.ink)
                                                }
                                            }
                                        }
                                    }
                                }
                                titledOneOf.isNotEmpty() || enumVals.isNotEmpty() -> {
                                    val choices = if (titledOneOf.isNotEmpty()) titledOneOf else enumVals.map { it to it }
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, style = MaterialTheme.typography.labelMedium, color = p.ink)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            choices.forEach { (value, label) ->
                                                val sel = formTextValues[key] == value
                                                Box(
                                                    modifier = Modifier
                                                        .clip(codexSquircle(CodexRadii.Button))
                                                        .background(if (sel) p.accentSoft else p.surface)
                                                        .border(0.5.dp, if (sel) p.accent else p.border, codexSquircle(CodexRadii.Button))
                                                        .clickable { formTextValues[key] = value }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                                ) {
                                                    Text(label, style = MaterialTheme.typography.labelMedium, color = if (sel) p.accent else p.ink)
                                                }
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                                        CodexInsetField(
                                            value = formTextValues[key].orEmpty(),
                                            onValueChange = { formTextValues[key] = it },
                                            placeholder = desc ?: title,
                                            monospace = propType == "integer" || propType == "number" || format == "uri",
                                            secret = format == "password",
                                            keyboardType = when (propType) {
                                                "integer", "number" -> KeyboardType.Decimal
                                                else -> if (format == "password") KeyboardType.Password else KeyboardType.Text
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.approveConfirm()
                            val payload = if (schemaProps.isEmpty()) null else buildJsonObject {
                                schemaProps.forEach { (key, spec) ->
                                    when (spec["type"]?.jsonPrimitive?.contentOrNull ?: "string") {
                                        "boolean" -> put(key, JsonPrimitive(formBoolValues[key] == true))
                                        "integer" -> formTextValues[key]?.toLongOrNull()?.let { put(key, JsonPrimitive(it)) }
                                        "number" -> formTextValues[key]?.toDoubleOrNull()?.let { put(key, JsonPrimitive(it)) }
                                        "array" -> put(key, buildJsonArray {
                                            formMultiValues[key].orEmpty().forEach { add(JsonPrimitive(it)) }
                                        })
                                        else -> put(key, JsonPrimitive(formTextValues[key].orEmpty()))
                                    }
                                }
                            }
                            safeMcpElicitation(McpElicitationAction.Accept, payload)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("提交并同意", "Accept"))
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.declineReject()
                            safeMcpElicitation(McpElicitationAction.Decline, null)
                        },
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Text(tr("拒绝", "Decline"), color = p.danger)
                    }
                    TextButton(
                        onClick = {
                            haptics.declineReject()
                            safeMcpElicitation(McpElicitationAction.Cancel, null)
                        },
                    ) {
                        Text(tr("取消", "Cancel"), color = p.inkMuted)
                    }
                }
            }

            ServerRequestKind.PermissionsApproval -> {
                val perms = paramsObj["permissions"] as? JsonObject ?: JsonObject(emptyMap())
                val reason = paramsObj["reason"]?.jsonPrimitive?.contentOrNull ?: request.method
                val permSummary = remember(perms) { summarizePermissions(perms) }

                ApprovalHeader(
                    icon = Lucide.ShieldAlert,
                    title = tr("权限授予请求", "Permissions Approval"),
                    pendingCount = pendingCount,
                    tint = p.warning,
                )
                Spacer(Modifier.height(6.dp))
                Text(text = reason, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                if (permSummary.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        permSummary.forEach { badge ->
                            Text(
                                text = badge,
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.ink,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(p.surfaceWell)
                                    .border(0.5.dp, p.border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.approveConfirm()
                            safePermissionsDecision(perms, PermissionGrantScope.Turn)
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
                            safePermissionsDecision(perms, PermissionGrantScope.Session)
                        },
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Text(tr("本会话", "Session"), color = p.ink)
                    }
                    TextButton(
                        onClick = {
                            haptics.declineReject()
                            safePermissionsDecision(JsonObject(emptyMap()), null)
                        },
                    ) {
                        Text(tr("拒绝", "Decline"), color = p.danger)
                    }
                }
            }

            ServerRequestKind.ChatgptAuthTokensRefresh,
            ServerRequestKind.AttestationGenerate,
            ServerRequestKind.Unknown -> {
                ApprovalHeader(
                    icon = Lucide.ShieldAlert,
                    title = tr("服务端协议请求", "Server Protocol Request"),
                    pendingCount = pendingCount,
                    tint = p.warning,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = request.method,
                    style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                    color = p.inkSecondary,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        haptics.declineReject()
                        safeRejectUnknown()
                    },
                    shape = codexSquircle(CodexRadii.Button),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(tr("安全拒绝此请求", "Reject Request Safely"), color = p.danger)
                }
            }
        }
    }
}

private fun summarizePermissions(perms: JsonObject): List<String> {
    val out = mutableListOf<String>()
    perms["network"]?.let { net ->
        val obj = net as? JsonObject
        val enabled = obj?.get("enabled")?.jsonPrimitive?.contentOrNull == "true"
        if (enabled) out += "network: enabled"
    }
    (perms["fileSystem"] as? JsonObject)?.let { fs ->
        (fs["write"] as? JsonArray)?.forEach { p ->
            p.jsonPrimitive.contentOrNull?.let { out += "write: $it" }
        }
        (fs["read"] as? JsonArray)?.forEach { p ->
            p.jsonPrimitive.contentOrNull?.let { out += "read: $it" }
        }
    }
    if (out.isEmpty() && perms.isNotEmpty()) {
        perms.keys.take(4).forEach { out += it }
    }
    return out.take(6)
}

@Composable
private fun SlideToAllowBar(
    label: String,
    haptics: CodexHaptics,
    onUnlocked: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var trackWidthPx by remember { mutableIntStateOf(1) }
    var thumbWidthPx by remember { mutableIntStateOf(1) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var halfTicked by remember { mutableStateOf(false) }

    val maxDragPx = (trackWidthPx - thumbWidthPx).coerceAtLeast(1).toFloat()
    val progress = (dragOffsetPx / maxDragPx).coerceIn(0f, 1f)
    val railShape = codexSquircle(CodexRadii.Pill)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(railShape)
            .background(p.dangerSoft)
            .border(1.dp, p.danger.copy(alpha = 0.45f), railShape)
            .onSizeChanged { trackWidthPx = it.width }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = p.danger.copy(alpha = (1f - progress * 0.7f).coerceIn(0.25f, 1f)),
            modifier = Modifier.align(Alignment.Center),
        )
        Box(
            modifier = Modifier
                .offset { IntOffset(dragOffsetPx.roundToInt(), 0) }
                .size(38.dp)
                .onSizeChanged { thumbWidthPx = it.width }
                .clip(CircleShape)
                .background(p.danger)
                .pointerInput(maxDragPx) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (dragOffsetPx >= maxDragPx * 0.86f) {
                                onUnlocked()
                            }
                            dragOffsetPx = 0f
                            halfTicked = false
                        },
                        onDragCancel = {
                            dragOffsetPx = 0f
                            halfTicked = false
                        },
                        onHorizontalDrag = { _, delta ->
                            dragOffsetPx = (dragOffsetPx + delta).coerceIn(0f, maxDragPx)
                            if (!halfTicked && dragOffsetPx >= maxDragPx * 0.5f) {
                                halfTicked = true
                                haptics.swipeDetent(true)
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.ChevronsRight, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ApprovalHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    pendingCount: Int,
    tint: Color,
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
