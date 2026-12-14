package app.codex.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.CodexMarkdownText
import app.codex.core.render.rememberCodexTailFollow
import app.codex.protocol.CodexMethods
import app.codex.protocol.NetworkAccess
import app.codex.protocol.SandboxPolicy
import app.codex.protocol.ThreadStartParams
import app.codex.protocol.TurnStartParams
import app.codex.protocol.UserInput
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.FormActionChip
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareDashed
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.X
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private data class SideChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val completed: Boolean = true,
)

/**
 * Detached non-polluting Side Chat sheet powered by a genuine ephemeral Codex thread
 * (`thread/start(ephemeral = true)`), with live streaming cursor & true TailFollow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexSideChatSheet(
    activeCwd: String?,
    onInjectIntoMainComposer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    val messages = remember { mutableStateListOf<SideChatMessage>() }
    var sideThreadId by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reasoningHint by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sideThreadId) {
        val tid = sideThreadId ?: return@LaunchedEffect
        val rpc = CodexAppServerHost.shared.client?.rpc ?: return@LaunchedEffect
        rpc.notifications.collect { notif ->
            val obj = notif.params as? JsonObject ?: return@collect
            val nTid = obj["threadId"]?.jsonPrimitive?.contentOrNull
                ?: (obj["thread"] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
            if (nTid != tid) return@collect

            when (notif.method) {
                CodexMethods.NOTIFY_REASONING_SUMMARY_DELTA -> {
                    val delta = obj["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (delta.isNotBlank()) reasoningHint = (reasoningHint.orEmpty() + delta).takeLast(96)
                }
                CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA -> {
                    val delta = obj["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: "side_resp"
                    if (delta.isNotEmpty()) {
                        reasoningHint = null
                        val idx = messages.indexOfFirst { it.id == itemId }
                        if (idx >= 0) {
                            messages[idx] = messages[idx].copy(text = messages[idx].text + delta, completed = false)
                        } else {
                            messages.add(SideChatMessage(id = itemId, isUser = false, text = delta, completed = false))
                        }
                    }
                }
                CodexMethods.NOTIFY_ITEM_COMPLETED -> {
                    val itemObj = obj["item"] as? JsonObject ?: return@collect
                    val type = itemObj["type"]?.jsonPrimitive?.contentOrNull
                    if (type == "agentMessage") {
                        val itemId = itemObj["id"]?.jsonPrimitive?.contentOrNull ?: "side_resp"
                        val fullText = itemObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val idx = messages.indexOfFirst { it.id == itemId }
                        if (idx >= 0) {
                            messages[idx] = messages[idx].copy(
                                text = fullText.ifBlank { messages[idx].text },
                                completed = true,
                            )
                        } else if (fullText.isNotEmpty()) {
                            messages.add(SideChatMessage(id = itemId, isUser = false, text = fullText, completed = true))
                        }
                    }
                }
                CodexMethods.NOTIFY_TURN_COMPLETED -> {
                    val turnObj = obj["turn"] as? JsonObject
                    val errMsg = (turnObj?.get("error") as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                    if (!errMsg.isNullOrBlank()) error = errMsg
                    for (i in messages.indices) {
                        if (!messages[i].completed) messages[i] = messages[i].copy(completed = true)
                    }
                    reasoningHint = null
                    busy = false
                }
                CodexMethods.NOTIFY_ERROR -> {
                    val willRetry = obj["willRetry"]?.jsonPrimitive?.contentOrNull == "true"
                    if (!willRetry) {
                        error = (obj["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                            ?: obj["message"]?.jsonPrimitive?.contentOrNull
                        reasoningHint = null
                        busy = false
                    }
                }
            }
        }
    }

    val contentRev = (messages.size.toLong() shl 20) xor (messages.lastOrNull()?.text?.length ?: 0).toLong()
    val tailFollow = rememberCodexTailFollow(
        listState = listState,
        transcriptRows = messages.size + if (busy) 1 else 0,
        contentRevision = contentRev,
        threadKey = sideThreadId,
    )

    fun sendSidePrompt() {
        val clean = input.trim()
        if (clean.isEmpty() || busy) return
        val client = CodexAppServerHost.shared.client
        if (client == null) {
            error = tr("Codex 引擎尚未连接。", "Codex engine is not connected yet.")
            return
        }
        input = ""
        error = null
        busy = true
        messages.add(SideChatMessage(id = "u_${System.nanoTime()}", isUser = true, text = clean, completed = true))
        tailFollow.reArmAndJumpToBottom(messages.size + 1)

        scope.launch {
            runCatching {
                val session = CodexAppServerHost.shared.session.value
                val tid = sideThreadId ?: client.threads.start(
                    ThreadStartParams(
                        model = session.activeModel,
                        modelProvider = session.activeModelProvider,
                        cwd = activeCwd,
                        ephemeral = true,
                    ),
                ).thread.id.also { sideThreadId = it }

                client.turns.start(
                    TurnStartParams(
                        threadId = tid,
                        input = listOf(UserInput.Text(clean)),
                        cwd = activeCwd,
                        sandboxPolicy = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled),
                        model = session.activeModel,
                    ),
                )
            }.onFailure { err ->
                error = err.message ?: err::class.java.simpleName
                busy = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.bg,
        contentColor = p.ink,
        shape = codexSquircle(CodexRadii.Sheet),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Lucide.MessageSquareDashed, null, tint = p.accent, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = tr("Side Chat 旁路对话", "Side Chat"),
                        style = MaterialTheme.typography.titleMedium,
                        color = p.ink,
                    )
                    Text(
                        text = tr("独立临时线程 · 不打断也不写入主对话", "Ephemeral thread · never interrupts main conversation"),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(p.surfaceWell)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.X, tr("关闭", "Close"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                }
            }

            if (!activeCwd.isNullOrBlank()) {
                Text(
                    text = activeCwd,
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (messages.isEmpty()) {
                    item(key = "empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr(
                                    "直接向 Codex 发起旁路提问（如解释报错、查命令参数），回复不会写入主线程。",
                                    "Ask Codex a quick side question (explain an error, check a flag) without touching the main thread.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                }
                items(messages, key = { it.id }) { msg ->
                    if (msg.isUser) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = p.surfaceRaised,
                                border = BorderStroke(0.5.dp, p.border),
                            ) {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = p.ink,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CodexMarkdownText(markdown = msg.text, streaming = !msg.completed)
                            if (msg.completed && msg.text.isNotBlank()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FormActionChip(
                                        label = tr("送入主输入框", "Send to Main Composer"),
                                        icon = Lucide.Send,
                                        onClick = { onInjectIntoMainComposer(msg.text) },
                                    )
                                }
                            }
                        }
                    }
                }
                if (busy) {
                    item(key = "thinking") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 1.6.dp,
                                color = p.accent,
                            )
                            Text(
                                text = reasoningHint?.takeIf { it.isNotBlank() }
                                    ?: tr("思考中…", "Thinking…"),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.danger,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = p.surface,
                border = BorderStroke(0.5.dp, p.border),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CodexInsetField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = tr("输入旁路问题…", "Ask a side question…"),
                        monospace = false,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (input.isNotBlank() && !busy) p.ctaBg else p.surfaceWell)
                            .clickable(enabled = input.isNotBlank() && !busy) { sendSidePrompt() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Lucide.ArrowUp,
                            contentDescription = tr("发送", "Send"),
                            tint = if (input.isNotBlank() && !busy) p.ctaInk else p.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
