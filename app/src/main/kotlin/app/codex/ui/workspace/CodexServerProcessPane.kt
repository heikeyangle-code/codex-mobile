package app.codex.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.CodexMethods
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.chat.CodexChatController
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexStatusDot
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Terminal
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Interactive Codex App-Server Process & Managed Exec Controller.
 *
 * Wires ALL upstream server-side process/exec RPCs cleanly:
 * - `process/spawn`, `process/writeStdin`, `process/resizePty`, `process/kill`
 * - `command/exec/write`, `command/exec/resize`, `command/exec/terminate`
 * - Live streaming stdout/stderr from `session.processOutputById` & exit codes from `session.processExitCodeById`.
 */
@Composable
internal fun CodexServerProcessPane(
    activeCwd: String,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val scope = rememberCoroutineScope()
    val session by CodexChatController.shared.session.collectAsState()

    var commandDraft by remember { mutableStateOf("") }
    var stdinDraft by remember { mutableStateOf("") }
    var activeProcessId by remember { mutableStateOf<String?>(null) }
    var useExecMode by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val knownProcessIds = remember(session.processOutputById, session.processExitCodeById, activeProcessId) {
        (session.processOutputById.keys + session.processExitCodeById.keys + listOfNotNull(activeProcessId)).distinct()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(p.bg),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "spawn_card") {
            CodexExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Lucide.Terminal, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = tr("服务端托管进程 (PTY / Exec)", "Managed Server Process"),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = p.ink,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(codexSquircle(8.dp))
                                .background(p.surfaceWell)
                                .clickable { useExecMode = !useExecMode }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (useExecMode) "command/exec/*" else "process/*",
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.accent,
                            )
                        }
                    }

                    CodexInsetField(
                        value = commandDraft,
                        onValueChange = { commandDraft = it },
                        placeholder = tr("输入要在工作区运行的命令（如 npm run dev）", "Command to spawn in workspace (e.g. npm run dev)"),
                        clearable = true,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrimaryAction(
                            text = tr("启动进程", "Spawn"),
                            enabled = commandDraft.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val cmd = commandDraft.trim()
                                val client = CodexAppServerHost.shared.client ?: return@PrimaryAction
                                scope.launch {
                                    runCatching {
                                        if (useExecMode) {
                                            val pid = "exec_${UUID.randomUUID().toString().take(8)}"
                                            client.workspace.commandExec(
                                                command = listOf("sh", "-lc", cmd),
                                                cwd = activeCwd.ifBlank { "/root/projects/default" },
                                                processId = pid,
                                                tty = true,
                                            )
                                            pid
                                        } else {
                                            val res = client.rpc.requestRaw(
                                                method = CodexMethods.PROCESS_SPAWN,
                                                params = buildJsonObject {
                                                    put("command", buildJsonArray {
                                                        add(JsonPrimitive("sh"))
                                                        add(JsonPrimitive("-lc"))
                                                        add(JsonPrimitive(cmd))
                                                    })
                                                    put("cwd", activeCwd.ifBlank { "/root/projects/default" })
                                                    put("tty", true)
                                                },
                                            ).jsonObject
                                            res["processId"]?.jsonPrimitive?.contentOrNull
                                                ?: res["id"]?.jsonPrimitive?.contentOrNull
                                                ?: "proc_${UUID.randomUUID().toString().take(8)}"
                                        }
                                    }.onSuccess { pid ->
                                        activeProcessId = pid
                                        commandDraft = ""
                                        notice = tr("已启动进程 $pid", "Spawned process $pid")
                                    }.onFailure { err ->
                                        notice = err.message ?: tr("启动失败", "Spawn failed")
                                    }
                                }
                            },
                        )
                        if (activeProcessId != null) {
                            SecondaryAction(
                                text = tr("重置 PTY 尺寸", "Resize 120×36"),
                                onClick = {
                                    val pid = activeProcessId ?: return@SecondaryAction
                                    val client = CodexAppServerHost.shared.client ?: return@SecondaryAction
                                    scope.launch {
                                        runCatching {
                                            val method = if (useExecMode) CodexMethods.COMMAND_EXEC_RESIZE else CodexMethods.PROCESS_RESIZE_PTY
                                            client.rpc.requestRaw(
                                                method = method,
                                                params = buildJsonObject {
                                                    put("processId", pid)
                                                    put("cols", 120)
                                                    put("rows", 36)
                                                },
                                            )
                                        }.onSuccess {
                                            notice = tr("已调整终端尺寸至 120×36", "Resized PTY to 120×36")
                                        }.onFailure { notice = it.message }
                                    }
                                },
                            )
                        }
                    }

                    notice?.let { msg ->
                        Text(
                            text = msg,
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.inkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (activeProcessId != null) {
            val pid = activeProcessId!!
            item(key = "stdin_card") {
                CodexExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("向进程 $pid 发送标准输入", "Send stdin to $pid"),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = p.ink,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CodexInsetField(
                                value = stdinDraft,
                                onValueChange = { stdinDraft = it },
                                placeholder = tr("输入 stdin 内容…", "Write stdin…"),
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(codexSquircle(12.dp))
                                    .background(p.ctaBg)
                                    .clickable {
                                        val client = CodexAppServerHost.shared.client ?: return@clickable
                                        val payload = stdinDraft + "\n"
                                        scope.launch {
                                            runCatching {
                                                val method = if (useExecMode) CodexMethods.COMMAND_EXEC_WRITE else CodexMethods.PROCESS_WRITE_STDIN
                                                client.rpc.requestRaw(
                                                    method = method,
                                                    params = buildJsonObject {
                                                        put("processId", pid)
                                                        put("data", payload)
                                                    },
                                                )
                                            }.onSuccess { stdinDraft = "" }
                                                .onFailure { notice = it.message }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Lucide.Send, tr("发送", "Send"), tint = p.ctaInk, modifier = Modifier.size(16.dp))
                            }
                        }
                        DestructiveAction(
                            text = tr("终止进程 ($pid)", "Terminate Process ($pid)"),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val client = CodexAppServerHost.shared.client ?: return@DestructiveAction
                                scope.launch {
                                    runCatching {
                                        val method = if (useExecMode) CodexMethods.COMMAND_EXEC_TERMINATE else CodexMethods.PROCESS_KILL
                                        client.rpc.requestRaw(
                                            method = method,
                                            params = buildJsonObject { put("processId", pid) },
                                        )
                                    }.onSuccess {
                                        notice = tr("已发送终止信号至 $pid", "Terminated $pid")
                                    }.onFailure { notice = it.message }
                                }
                            },
                        )
                    }
                }
            }
        }

        item(key = "hdr_procs") {
            CodexSectionTitle(tr("实时进程输出流 (${knownProcessIds.size})", "Live Process Streams (${knownProcessIds.size})"))
        }

        if (knownProcessIds.isEmpty()) {
            item(key = "empty_procs") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(codexSquircle(14.dp))
                        .background(p.surface)
                        .border(0.5.dp, p.borderLight, codexSquircle(14.dp))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr("暂无活跃的服务端托管进程", "No active server-managed processes yet"),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                    )
                }
            }
        } else {
            items(knownProcessIds, key = { "proc_$it" }) { pid ->
                val exitCode = session.processExitCodeById[pid]
                val outText = session.processOutputById[pid].orEmpty()
                val selected = activeProcessId == pid
                CodexExpressiveCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { activeProcessId = pid },
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CodexStatusDot(color = if (exitCode == null) p.success else if (exitCode == 0) p.info else p.danger)
                            Text(
                                text = pid,
                                style = CodexTabularMonoStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (selected) p.accent else p.ink,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = exitCode?.let { "exit $it" } ?: tr("运行中", "Running"),
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = if (exitCode == null) p.success else p.inkMuted,
                            )
                        }
                        if (outText.isNotBlank()) {
                            Text(
                                text = outText.takeLast(1200),
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                color = p.inkSecondary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(codexSquircle(10.dp))
                                    .background(p.surfaceWell)
                                    .padding(10.dp),
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
