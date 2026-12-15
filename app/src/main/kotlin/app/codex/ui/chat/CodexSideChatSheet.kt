package app.codex.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import app.codex.ui.effects.CodexMorphStatusOrb
import app.codex.ui.effects.CodexOrbStatus
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.codexTextShimmer
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.FormActionChip
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareDashed
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.X
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

internal data class SideChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val completed: Boolean = true,
)

/**
 * Hoisted Side Chat state (keyed by parent main threadId) so closing and reopening Side Chat
 * preserves the conversation and in-flight streaming output — 1:1 with Codex Desktop 0.177+.
 */
@Stable
internal class SideChatSessionHolder {
    val messages = mutableStateListOf<SideChatMessage>()
    var sideThreadId by mutableStateOf<String?>(null)
    var activeTurnId by mutableStateOf<String?>(null)
    var forkedFromParent by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var reasoningHint by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)

    fun reset() {
        messages.clear()
        sideThreadId = null
        activeTurnId = null
        forkedFromParent = false
        busy = false
        reasoningHint = null
        error = null
    }
}

/**
 * Detached non-polluting Side Chat sheet aligned 1:1 with Codex Desktop & `codex-cli` (`/side` / `/btw`):
 * - Uses `thread/fork(parentThreadId, ephemeral = true, excludeTurns = true)` when a main thread is active
 *   so Codex inherits 100% of the main conversation context without polluting or interrupting it.
 * - Falls back cleanly to `thread/start(ephemeral = true)` if no main thread exists yet.
 * - Subscribes to `rpc.notifications` before launching the turn (eliminating first-turn race conditions).
 * - Preserves history and streaming state across dismissals via [SideChatSessionHolder].
 */

/**
 * Persistent notification collector mounted in [CodexDeck1Canvas] above the Side Chat sheet
 * so closing Side Chat mid-stream never drops deltas or leaves [SideChatSessionHolder.busy] stuck.
 */
@Composable
internal fun SideChatNotificationObserver(holder: SideChatSessionHolder) {
    LaunchedEffect(holder) {
        val rpc = CodexAppServerHost.shared.client?.rpc ?: return@LaunchedEffect
        rpc.notifications.collect { notif ->
            val tid = holder.sideThreadId ?: return@collect
            val obj = notif.params as? JsonObject ?: return@collect
            val nTid = obj["threadId"]?.jsonPrimitive?.contentOrNull
                ?: (obj["thread"] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
            if (nTid != tid) return@collect

            when (notif.method) {
                CodexMethods.NOTIFY_TURN_STARTED -> {
                    val turnObj = obj["turn"] as? JsonObject
                    holder.activeTurnId = turnObj?.get("id")?.jsonPrimitive?.contentOrNull
                        ?: obj["turnId"]?.jsonPrimitive?.contentOrNull
                    holder.busy = true
                }
                CodexMethods.NOTIFY_REASONING_SUMMARY_DELTA -> {
                    val delta = obj["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (delta.isNotBlank()) {
                        holder.reasoningHint = (holder.reasoningHint.orEmpty() + delta).takeLast(96)
                    }
                }
                CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA -> {
                    val delta = obj["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: "side_resp"
                    if (delta.isNotEmpty()) {
                        holder.reasoningHint = null
                        val idx = holder.messages.indexOfFirst { it.id == itemId }
                        if (idx >= 0) {
                            holder.messages[idx] = holder.messages[idx].copy(
                                text = holder.messages[idx].text + delta,
                                completed = false,
                            )
                        } else {
                            holder.messages.add(
                                SideChatMessage(id = itemId, isUser = false, text = delta, completed = false),
                            )
                        }
                    }
                }
                CodexMethods.NOTIFY_ITEM_COMPLETED -> {
                    val itemObj = obj["item"] as? JsonObject ?: return@collect
                    val type = itemObj["type"]?.jsonPrimitive?.contentOrNull
                    if (type == "agentMessage") {
                        val itemId = itemObj["id"]?.jsonPrimitive?.contentOrNull ?: "side_resp"
                        val fullText = itemObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val idx = holder.messages.indexOfFirst { it.id == itemId }
                        if (idx >= 0) {
                            holder.messages[idx] = holder.messages[idx].copy(
                                text = fullText.ifBlank { holder.messages[idx].text },
                                completed = true,
                            )
                        } else if (fullText.isNotEmpty()) {
                            holder.messages.add(
                                SideChatMessage(id = itemId, isUser = false, text = fullText, completed = true),
                            )
                        }
                    }
                }
                CodexMethods.NOTIFY_TURN_COMPLETED -> {
                    val turnObj = obj["turn"] as? JsonObject
                    val errMsg = (turnObj?.get("error") as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                    if (!errMsg.isNullOrBlank()) holder.error = errMsg
                    for (i in holder.messages.indices) {
                        if (!holder.messages[i].completed) {
                            holder.messages[i] = holder.messages[i].copy(completed = true)
                        }
                    }
                    holder.reasoningHint = null
                    holder.activeTurnId = null
                    holder.busy = false
                }
                CodexMethods.NOTIFY_ERROR -> {
                    val willRetry = obj["willRetry"]?.jsonPrimitive?.contentOrNull == "true"
                    if (!willRetry) {
                        holder.error = (obj["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                            ?: obj["message"]?.jsonPrimitive?.contentOrNull
                        holder.reasoningHint = null
                        holder.activeTurnId = null
                        holder.busy = false
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CodexSideChatSheet(
    parentThreadId: String?,
    activeCwd: String?,
    holder: SideChatSessionHolder,
    capabilities: CodexVisualCapabilities,
    initialPrompt: String? = null,
    onInjectIntoMainComposer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }

    // Notification streaming is collected persistently by SideChatNotificationObserver in CodexDeck1Canvas.

    val contentRev = (holder.messages.size.toLong() shl 20) xor (holder.messages.lastOrNull()?.text?.length ?: 0).toLong()
    val tailFollow = rememberCodexTailFollow(
        listState = listState,
        transcriptRows = holder.messages.size + if (holder.busy) 1 else 0,
        contentRevision = contentRev,
        threadKey = holder.sideThreadId,
    )

    fun sendSidePrompt(rawText: String = input) {
        val clean = rawText.trim()
        if (clean.isEmpty() || holder.busy) return
        val client = CodexAppServerHost.shared.client
        if (client == null) {
            holder.error = tr("Codex 引擎尚未连接。", "Codex engine is not connected yet.")
            return
        }
        if (rawText == input) input = ""
        holder.error = null
        holder.busy = true
        holder.messages.add(
            SideChatMessage(id = "u_${System.nanoTime()}", isUser = true, text = clean, completed = true),
        )
        tailFollow.reArmAndJumpToBottom(holder.messages.size + 1)

        scope.launch {
            runCatching {
                val session = CodexAppServerHost.shared.session.value
                val tid = holder.sideThreadId ?: run {
                    // 1:1 upstream codex-cli: fork parent thread with ephemeral=true so Side Chat
                    // has full main-thread context without polluting or interrupting the main thread.
                    val forked = if (!parentThreadId.isNullOrBlank()) {
                        runCatching {
                            client.threads.fork(
                                threadId = parentThreadId,
                                ephemeral = true,
                                excludeTurns = true,
                            ).thread.id
                        }.getOrNull()
                    } else {
                        null
                    }
                    if (!forked.isNullOrBlank()) {
                        holder.forkedFromParent = true
                        holder.sideThreadId = forked
                        forked
                    } else {
                        holder.forkedFromParent = false
                        client.threads.start(
                            ThreadStartParams(
                                model = session.activeModel,
                                modelProvider = session.activeModelProvider,
                                cwd = activeCwd,
                                ephemeral = true,
                            ),
                        ).thread.id.also { holder.sideThreadId = it }
                    }
                }

                val turnResp = client.turns.start(
                    TurnStartParams(
                        threadId = tid,
                        input = listOf(UserInput.Text(clean)),
                        cwd = activeCwd,
                        sandboxPolicy = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled),
                        model = session.activeModel,
                    ),
                )
                holder.activeTurnId = turnResp.turn.id
            }.onFailure { err ->
                holder.error = err.message ?: err::class.java.simpleName
                holder.busy = false
            }
        }
    }

    fun interruptSideTurn() {
        val tid = holder.sideThreadId ?: return
        val turnId = holder.activeTurnId ?: return
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.turns.interrupt(tid, turnId) }
        }
    }

    // Auto-dispatch `/side <question>` or `/btw <question>` initial prompt on sheet open.
    LaunchedEffect(initialPrompt) {
        if (!initialPrompt.isNullOrBlank()) {
            sendSidePrompt(initialPrompt)
        }
    }

    CodexDesktopSheet(
        onDismiss = onDismiss,
        maxHeightFraction = 0.90f,
        showHeader = false,
        contentPaddingHorizontal = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.80f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.MessageSquareDashed, null, tint = p.accent, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = tr("Side Chat 旁路对话", "Side Chat"),
                            style = MaterialTheme.typography.titleMedium,
                            color = p.ink,
                        )
                        if (holder.forkedFromParent || !parentThreadId.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(codexSquircle(6.dp))
                                    .background(p.accentSoft)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = tr("继承主上下文", "Context Linked"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                                    color = p.accent,
                                )
                            }
                        }
                    }
                    Text(
                        text = tr("独立临时分叉 · 不打断也不写入主对话", "Ephemeral fork · never interrupts main conversation"),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (holder.messages.isNotEmpty() && !holder.busy) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(p.surfaceWell)
                            .clickable { holder.reset() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.Plus, tr("新建旁路对话", "New Side Chat"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                    }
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

            val shortWorkspace = activeCwd?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            if (shortWorkspace != null) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(7.dp))
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.borderLight, codexSquircle(7.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Lucide.Folder, null, tint = p.inkMuted, modifier = Modifier.size(11.dp))
                        Text(
                            text = shortWorkspace,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                            color = p.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (holder.messages.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = tr(
                                    "旁路提问已自动关联主对话上下文，适合在不打断主线程任务的情况下追问原理、解释报错或确认方案细节。",
                                    "Side Chat inherits your main thread context so you can ask why, inspect errors, or verify details without interrupting work.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(
                                    tr("解释一下现在正在做什么？", "Explain what you are doing right now"),
                                    tr("为什么选择这个方案？", "Why did you choose this approach?"),
                                    tr("这个报错的根本原因是什么？", "What is the root cause of this error?"),
                                ).forEach { suggestion ->
                                    Box(
                                        modifier = Modifier
                                            .clip(codexSquircle(10.dp))
                                            .background(p.surfaceWell)
                                            .border(0.75.dp, p.borderLight, codexSquircle(10.dp))
                                            .clickable { sendSidePrompt(suggestion) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = suggestion,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                items(holder.messages, key = { it.id }) { msg ->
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
                if (holder.busy) {
                    item(key = "thinking") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CodexMorphStatusOrb(
                                status = CodexOrbStatus.Thinking,
                                capabilities = capabilities,
                                size = 7.dp,
                            )
                            Text(
                                text = holder.reasoningHint?.takeIf { it.isNotBlank() }
                                    ?: tr("思考中…", "Thinking…"),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.codexTextShimmer(
                                    active = true,
                                    capabilities = capabilities,
                                    isDark = p.isDark,
                                ),
                            )
                        }
                    }
                }
            }

            holder.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.danger,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CodexInsetField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = tr("输入旁路提问…", "Ask a side question…"),
                    singleLine = false,
                    modifier = Modifier.weight(1f),
                )
                if (holder.busy) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(p.danger.copy(alpha = 0.16f))
                            .clickable { interruptSideTurn() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Lucide.Square,
                            contentDescription = tr("停止", "Stop"),
                            tint = p.danger,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                } else {
                    val canSend = input.isNotBlank()
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (canSend) p.ctaBg else p.surfaceWell)
                            .clickable(enabled = canSend) { sendSidePrompt() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Lucide.ArrowUp,
                            contentDescription = tr("发送", "Send"),
                            tint = if (canSend) p.ctaInk else p.inkMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}
