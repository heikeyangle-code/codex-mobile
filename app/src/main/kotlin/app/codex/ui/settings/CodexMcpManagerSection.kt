package app.codex.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codex.core.i18n.CodexLocale
import app.codex.core.i18n.tr
import app.codex.protocol.McpServerStatus
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.chat.CodexDesktopDialog
import app.codex.ui.chat.CodexDesktopSheet
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSearchField
import app.codex.ui.models.CodexSegmentedTrack
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.ModelsCard
import app.codex.ui.models.ModelsCardPadding
import app.codex.ui.models.ModelsDivider
import app.codex.ui.models.ModelsPageHorizontal
import app.codex.ui.models.ModelsSectionLabel
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.models.TagPill
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Wrench
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

internal data class MergedMcpServer(
    val name: String,
    val live: McpServerStatus?,
    val config: McpServerConfigEntry?,
) {
    val enabled: Boolean get() = config?.enabled ?: (live != null)
    val isRemoteHttp: Boolean
        get() = config?.isRemoteHttp ?: !live?.httpUrl.isNullOrBlank()
    val endpoint: String
        get() = config?.endpointSummary?.takeIf { it.isNotBlank() }
            ?: live?.httpUrl.orEmpty()
    val needsOAuth: Boolean
        get() {
            val auth = live?.authStatus?.lowercase(Locale.US).orEmpty()
            return auth.contains("not_logged") || auth.contains("unauth") || auth.contains("required")
        }
    val hasError: Boolean
        get() = !live?.toolsError.isNullOrBlank() ||
            live?.runtimeStatus.equals("error", ignoreCase = true) ||
            live?.runtimeStatus.equals("failed", ignoreCase = true)
    val isConnected: Boolean
        get() = enabled && live != null && !hasError && !needsOAuth

    fun toEditableEntry(): McpServerConfigEntry = config ?: McpServerConfigEntry(
        name = name,
        enabled = enabled,
        isRemoteHttp = !live?.httpUrl.isNullOrBlank(),
        url = live?.httpUrl.orEmpty(),
    )
}

internal fun mergeMcpServers(
    liveList: List<McpServerStatus>,
    configuredMap: Map<String, McpServerConfigEntry>,
): List<MergedMcpServer> {
    val liveByName = liveList.associateBy { it.name }
    val allNames = (liveByName.keys + configuredMap.keys).distinct()
    return allNames.map { name ->
        MergedMcpServer(
            name = name,
            live = liveByName[name],
            config = configuredMap[name],
        )
    }.sortedWith(
        compareByDescending<MergedMcpServer> { it.enabled }
            .thenByDescending { it.isConnected }
            .thenBy { it.name.lowercase(Locale.US) },
    )
}

/**
 * Full-featured, 100% upstream-wired MCP Server Manager.
 * Merges live `mcpServerStatus/list` with `[mcp_servers]` from `config/read` so disabled servers
 * never vanish, and exposes Add, Edit (full RawMcpServerConfig fields), Enable/Disable, OAuth,
 * Tool Call, Resource Read, Reload, Delete (with confirmation), and One-Tap Presets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun McpServersManagerView(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val session by CodexAppServerHost.shared.session.collectAsStateWithLifecycle()

    val mergedServers = remember(eco.mcpServers, eco.config.configuredMcpServers) {
        mergeMcpServers(eco.mcpServers, eco.config.configuredMcpServers)
    }

    var searchQuery by remember { mutableStateOf("") }
    var expandedNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editorTarget by remember { mutableStateOf<Pair<McpServerConfigEntry, Boolean>?>(null) } // entry to isEdit
    var pendingDeleteName by remember { mutableStateOf<String?>(null) }
    var mcpToolTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var mcpToolArgsDraft by remember { mutableStateOf("{}") }

    val filteredServers = remember(mergedServers, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) mergedServers
        else mergedServers.filter { srv ->
            srv.name.contains(q, ignoreCase = true) ||
                srv.endpoint.contains(q, ignoreCase = true) ||
                srv.live?.toolNames?.any { it.contains(q, ignoreCase = true) } == true
        }
    }

    val connectedCount = remember(mergedServers) { mergedServers.count { it.isConnected } }
    val totalTools = remember(mergedServers) { mergedServers.sumOf { it.live?.toolCount ?: 0 } }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Primary Action Bar + Live Summary
        item(key = "mcp_header_actions") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = tr("MCP 工具服务器", "MCP Tool Servers"),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = p.ink,
                            )
                            Text(
                                text = tr(
                                    "$connectedCount/${mergedServers.size} 已连接 · 共 $totalTools 个可用工具",
                                    "$connectedCount/${mergedServers.size} connected · $totalTools tools available",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                        if (mergedServers.isNotEmpty()) {
                            TagPill(
                                text = "$connectedCount/${mergedServers.size}",
                                tone = if (connectedCount > 0) p.success else null,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrimaryAction(
                            text = tr("+ 添加 MCP 服务器", "+ Add MCP Server"),
                            modifier = Modifier.weight(1.3f),
                            onClick = {
                                editorTarget = McpServerConfigEntry(name = "", enabled = true) to false
                            },
                        )
                        SecondaryAction(
                            text = tr("全部重载", "Reload All"),
                            modifier = Modifier.weight(0.9f),
                            onClick = { ecoController.reloadMcpServers(ctx) },
                        )
                    }
                }
            }
        }

        // 1.5 Global Upstream MCP OAuth & Startup Policy
        item(key = "mcp_global_policy_hdr") {
            ModelsSectionLabel(tr("全局 MCP OAuth 与启动策略", "Global MCP OAuth & Startup Policy"))
        }
        item(key = "mcp_global_policy_card") {
            val cfg = eco.config
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = tr("OAuth 凭据存储方式 (mcp_oauth_credentials_store)", "OAuth Credentials Store"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "auto" to tr("自动 (auto)", "Auto"),
                            "file" to tr("本地文件 (file)", "File"),
                            "keyring" to tr("钥匙串 (keyring)", "Keyring"),
                            "disabled" to tr("禁用 (disabled)", "Disabled"),
                        ).forEach { (mode, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.mcpOAuthCredentialsStore == mode,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx, "mcp_oauth_credentials_store", JsonPrimitive(mode),
                                        tr("MCP OAuth 存储已设为 $mode", "MCP OAuth store set to $mode"),
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        text = tr("可选服务器启动宽限期 (mcp_optional_startup_grace_ms)", "Optional Startup Grace"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    val graceOpts: List<Pair<Long?, String>> = listOf(
                        null to tr("默认 (1s)", "Default (1s)"),
                        0L to tr("不等待 (0ms)", "0 ms"),
                        1_000L to "1s",
                        3_000L to "3s",
                        5_000L to "5s",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        graceOpts.forEach { (ms, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.mcpOptionalStartupGraceMs == ms,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "mcp_optional_startup_grace_ms",
                                        if (ms == null) JsonNull else JsonPrimitive(ms),
                                        tr("MCP 启动宽限期已设为 $label", "MCP startup grace set to $label"),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        if (mergedServers.size > 4) {
            item(key = "mcp_search") {
                CodexSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = tr("搜索服务器名称、URL、命令或工具…", "Search servers, URLs, commands, or tools…"),
                    modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                )
            }
        }

        // 2. Configured & Live MCP Server List
        item(key = "mcp_list_hdr") {
            ModelsSectionLabel(
                text = tr("已配置服务器（${filteredServers.size}）", "Configured Servers (${filteredServers.size})"),
            )
        }

        if (filteredServers.isEmpty()) {
            item(key = "mcp_empty") {
                ModelsCard {
                    Column(
                        modifier = Modifier.padding(ModelsCardPadding),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (mergedServers.isEmpty()) {
                                tr("尚未接入 MCP 服务器", "No MCP servers configured yet")
                            } else {
                                tr("没有匹配的 MCP 服务器", "No matching MCP servers")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = p.ink,
                        )
                        Text(
                            text = tr(
                                "点击上方「+ 添加 MCP 服务器」接入任意 Stdio 命令或远程 HTTP/SSE 服务，或直接从下方一键接入常用预设。",
                                "Tap '+ Add MCP Server' for any local Stdio command or remote HTTP/SSE endpoint, or install a preset below.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                        )
                    }
                }
            }
        } else {
            items(filteredServers, key = { "mcp_srv_${it.name}" }) { srv ->
                val isExpanded = srv.name in expandedNames
                McpServerCard(
                    server = srv,
                    expanded = isExpanded,
                    onToggleExpand = {
                        expandedNames = if (isExpanded) expandedNames - srv.name else expandedNames + srv.name
                    },
                    onToggleEnabled = { enabled ->
                        ecoController.toggleMcpServerEnabled(ctx, srv.name, enabled)
                    },
                    onEdit = {
                        editorTarget = srv.toEditableEntry() to true
                    },
                    onOAuth = {
                        ecoController.startMcpOAuth(ctx, srv.name)
                    },
                    onRequestDelete = {
                        pendingDeleteName = srv.name
                    },
                    onCallTool = { toolName ->
                        mcpToolArgsDraft = "{}"
                        mcpToolTarget = srv.name to toolName
                    },
                    onReadResource = { uri ->
                        ecoController.readMcpResource(srv.name, uri)
                    },
                    onStartEventStream = {
                        ecoController.startMcpEventStream(srv.name)
                    },
                    onStopEventStream = {
                        ecoController.stopMcpEventStream(srv.name)
                    },
                )
            }
        }

        if (session.mcpEventLog.isNotEmpty()) {
            item(key = "mcp_event_log_hdr") {
                ModelsSectionLabel(
                    text = tr("实时 MCP 事件流（${session.mcpEventLog.size}）", "Live MCP Event Stream (${session.mcpEventLog.size})"),
                )
            }
            item(key = "mcp_event_log_card") {
                ModelsCard {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        session.mcpEventLog.takeLast(8).reversed().forEach { ev ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.surfaceWell)
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TagPill(ev.serverName.ifBlank { "mcp" })
                                Text(
                                    text = ev.summary.ifBlank { ev.eventType },
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                    color = p.inkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Curated One-Tap MCP Presets
        item(key = "mcp_presets_hdr") {
            ModelsSectionLabel(tr("常用 MCP 一键接入", "Curated One-Tap MCP Presets"))
        }
        item(key = "mcp_presets_card") {
            val installedSet = remember(mergedServers) { mergedServers.map { it.name }.toSet() }
            val isZh = CodexLocale.isChinese()
            ModelsCard {
                Column {
                    CURATED_MCP_PRESETS.forEachIndexed { idx, preset ->
                        if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                        val alreadyAdded = preset.id in installedSet
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (isZh) preset.titleZh else preset.titleEn,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isZh) preset.descZh else preset.descEn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${preset.command} ${preset.args.joinToString(" ")}",
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                    color = p.inkMuted.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (alreadyAdded) {
                                TagPill(tr("已接入", "Added"), tone = p.success)
                            } else {
                                FormActionChip(
                                    label = tr("接入", "Add"),
                                    icon = Lucide.Plus,
                                    accent = true,
                                    onClick = { ecoController.installMcpPreset(ctx, preset) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Add / Edit MCP Server Sheet (Full RawMcpServerConfig)
    editorTarget?.let { (initialEntry, isEdit) ->
        McpServerEditorSheet(
            initialEntry = initialEntry,
            isEdit = isEdit,
            onDismiss = { editorTarget = null },
            onSave = { updated ->
                ecoController.saveMcpServerConfig(ctx, updated, isEdit = isEdit)
                editorTarget = null
            },
        )
    }

    // Delete Confirmation Dialog
    pendingDeleteName?.let { targetName ->
        CodexDesktopDialog(
            title = tr("移除 MCP 服务器？", "Remove MCP Server?"),
            subtitle = tr(
                "将从 ~/.codex/config.toml 中删除 [mcp_servers.$targetName] 并立即重载 MCP 服务。",
                "This removes [mcp_servers.$targetName] from ~/.codex/config.toml and reloads MCP servers.",
            ),
            icon = Lucide.Trash2,
            onDismiss = { pendingDeleteName = null },
            confirmLabel = tr("确认删除", "Delete"),
            confirmDestructive = true,
            onConfirm = {
                ecoController.removeMcpServer(ctx, targetName)
                pendingDeleteName = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            Text(
                text = targetName,
                style = CodexTabularMonoStyle.copy(fontWeight = FontWeight.SemiBold),
                color = p.danger,
            )
        }
    }

    // MCP Tool Call Dialog
    mcpToolTarget?.let { (server, tool) ->
        CodexDesktopDialog(
            title = "$server / $tool",
            subtitle = tr("输入 JSON 参数对象后直接调用 MCP 工具", "JSON arguments object for direct MCP tool call"),
            icon = Lucide.Wrench,
            onDismiss = { mcpToolTarget = null },
            confirmLabel = tr("执行", "Run"),
            onConfirm = {
                ecoController.callMcpTool(server, tool, mcpToolArgsDraft)
                mcpToolTarget = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = mcpToolArgsDraft,
                onValueChange = { mcpToolArgsDraft = it },
                placeholder = "{}",
                singleLine = false,
                minHeight = 90.dp,
            )
        }
    }

    // MCP Inspection Output Viewer Dialog
    if (!eco.mcpInspectionOutput.isNullOrBlank()) {
        val output = eco.mcpInspectionOutput.orEmpty()
        CodexDesktopDialog(
            title = eco.mcpInspectionTitle.orEmpty(),
            icon = Lucide.Plug,
            onDismiss = { ecoController.clearMcpInspection() },
            confirmLabel = tr("复制结果", "Copy Output"),
            onConfirm = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("MCP Output", output))
                ecoController.clearMcpInspection()
            },
            cancelLabel = tr("关闭", "Close"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.surfaceWell)
                    .padding(10.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = output,
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                    color = p.ink,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun McpServerCard(
    server: MergedMcpServer,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onOAuth: () -> Unit,
    onRequestDelete: () -> Unit,
    onCallTool: (String) -> Unit,
    onReadResource: (String) -> Unit,
    onStartEventStream: () -> Unit,
    onStopEventStream: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val statusDotColor: Color = when {
        !server.enabled -> p.inkMuted
        server.hasError -> p.danger
        server.needsOAuth -> p.warning
        server.live != null -> p.success
        else -> p.warning
    }
    val statusLabel = when {
        !server.enabled -> tr("已停用", "Disabled")
        server.hasError -> tr("启动异常", "Error")
        server.needsOAuth -> tr("需 OAuth 授权", "Auth Needed")
        server.live != null -> tr("${server.live.toolCount} 工具", "${server.live.toolCount} tools")
        else -> tr("等待连接", "Pending")
    }

    ModelsCard {
        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(statusDotColor),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = server.name,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (server.enabled) p.ink else p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        TagPill(
                            text = if (server.isRemoteHttp) "HTTP" else "Stdio",
                        )
                        TagPill(
                            text = statusLabel,
                            tone = when {
                                !server.enabled -> null
                                server.hasError -> p.danger
                                server.needsOAuth -> p.warning
                                server.live != null -> p.success
                                else -> null
                            },
                        )
                    }
                    if (server.endpoint.isNotBlank()) {
                        Text(
                            text = server.endpoint,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Switch(
                    checked = server.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = p.bg,
                        checkedTrackColor = p.accent,
                        uncheckedThumbColor = p.inkMuted,
                        uncheckedTrackColor = p.surfaceWell,
                        uncheckedBorderColor = p.border,
                    ),
                )
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = p.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }

            // Show live error directly without requiring expansion
            server.live?.toolsError?.takeIf { it.isNotBlank() }?.let { err ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.danger.copy(alpha = 0.10f))
                        .border(0.5.dp, p.danger.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = err,
                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                        color = p.danger,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ModelsDivider()

                    // Structured config metadata badges
                    server.config?.let { cfg ->
                        val metaBadges = buildList {
                            if (cfg.env.isNotEmpty()) add("env: ${cfg.env.size}")
                            if (cfg.httpHeaders.isNotEmpty()) add("headers: ${cfg.httpHeaders.size}")
                            if (cfg.bearerTokenEnvVar.isNotBlank()) add("bearer: ${cfg.bearerTokenEnvVar}")
                            if (cfg.cwd.isNotBlank()) add("cwd: ${cfg.cwd}")
                            cfg.startupTimeoutSec?.let { add("start: ${it.toInt()}s") }
                            cfg.toolTimeoutSec?.let { add("tool: ${it.toInt()}s") }
                            if (cfg.defaultToolsApprovalMode.isNotBlank()) add("approval: ${cfg.defaultToolsApprovalMode}")
                            if (cfg.enabledTools.isNotEmpty()) add("allow: ${cfg.enabledTools.size}")
                            if (cfg.disabledTools.isNotEmpty()) add("deny: ${cfg.disabledTools.size}")
                            if (cfg.required) add(tr("必需", "required"))
                        }
                        if (metaBadges.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                metaBadges.forEach { TagPill(it) }
                            }
                        }
                    }

                    // Server Action Strip
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FormActionChip(
                            label = tr("编辑配置", "Edit Config"),
                            icon = Lucide.Pencil,
                            accent = true,
                            onClick = onEdit,
                        )
                        if (server.needsOAuth || server.isRemoteHttp) {
                            FormActionChip(
                                label = tr("OAuth 授权", "OAuth Login"),
                                icon = Lucide.KeyRound,
                                accent = server.needsOAuth,
                                onClick = onOAuth,
                            )
                        }
                        if (server.config != null) {
                            FormActionChip(
                                label = tr("删除", "Remove"),
                                icon = Lucide.Trash2,
                                onClick = onRequestDelete,
                            )
                        }
                        if (server.enabled) {
                            FormActionChip(
                                label = tr("订阅事件", "Stream Events"),
                                icon = Lucide.Plug,
                                onClick = onStartEventStream,
                            )
                            FormActionChip(
                                label = tr("停止订阅", "Stop Stream"),
                                onClick = onStopEventStream,
                            )
                        }
                    }

                    // Interactive Tools
                    val tools = server.live?.toolNames.orEmpty()
                    if (tools.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = tr("可用工具（点按直接测试调用）", "Tools (tap to invoke)"),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.inkMuted,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                tools.forEach { toolName ->
                                    CodexChip(
                                        text = toolName,
                                        selected = false,
                                        onClick = { onCallTool(toolName) },
                                    )
                                }
                            }
                        }
                    }

                    // Interactive Resources
                    val resources = server.live?.resources.orEmpty()
                    if (resources.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = tr("可用资源（${resources.size}）", "Resources (${resources.size})"),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.inkMuted,
                            )
                            resources.forEach { res ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.surfaceWell)
                                        .clickable { onReadResource(res.uri) }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = res.name.ifBlank { res.uri },
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = p.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = res.uri,
                                            style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                            color = p.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = tr("读取", "Read"),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = p.accent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun McpServerEditorSheet(
    initialEntry: McpServerConfigEntry,
    isEdit: Boolean,
    onDismiss: () -> Unit,
    onSave: (McpServerConfigEntry) -> Unit,
) {
    val p = LocalCodexPalette.current

    var name by remember(initialEntry) { mutableStateOf(initialEntry.name) }
    var enabled by remember(initialEntry) { mutableStateOf(initialEntry.enabled) }
    var isRemoteHttp by remember(initialEntry) { mutableStateOf(initialEntry.isRemoteHttp) }
    var url by remember(initialEntry) { mutableStateOf(initialEntry.url) }
    var command by remember(initialEntry) { mutableStateOf(initialEntry.command) }
    var argsDraft by remember(initialEntry) { mutableStateOf(initialEntry.args.joinToString(" ")) }
    var cwd by remember(initialEntry) { mutableStateOf(initialEntry.cwd) }
    var bearerEnvVar by remember(initialEntry) { mutableStateOf(initialEntry.bearerTokenEnvVar) }
    var envDraft by remember(initialEntry) { mutableStateOf(formatKeyValueLines(initialEntry.env)) }
    var headersDraft by remember(initialEntry) { mutableStateOf(formatKeyValueLines(initialEntry.httpHeaders)) }
    var startupTimeoutDraft by remember(initialEntry) {
        mutableStateOf(initialEntry.startupTimeoutSec?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty())
    }
    var toolTimeoutDraft by remember(initialEntry) {
        mutableStateOf(initialEntry.toolTimeoutSec?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty())
    }
    var approvalMode by remember(initialEntry) { mutableStateOf(initialEntry.defaultToolsApprovalMode) }
    var startupReadiness by remember(initialEntry) { mutableStateOf(initialEntry.startupReadiness) }
    var enabledToolsDraft by remember(initialEntry) { mutableStateOf(initialEntry.enabledTools.joinToString(", ")) }
    var disabledToolsDraft by remember(initialEntry) { mutableStateOf(initialEntry.disabledTools.joinToString(", ")) }
    var required by remember(initialEntry) { mutableStateOf(initialEntry.required) }
    var showAdvanced by remember(initialEntry) {
        mutableStateOf(
            initialEntry.env.isNotEmpty() ||
                initialEntry.httpHeaders.isNotEmpty() ||
                initialEntry.cwd.isNotBlank() ||
                initialEntry.startupTimeoutSec != null ||
                initialEntry.toolTimeoutSec != null ||
                initialEntry.defaultToolsApprovalMode.isNotBlank() ||
                initialEntry.enabledTools.isNotEmpty() ||
                initialEntry.disabledTools.isNotEmpty() ||
                initialEntry.required,
        )
    }

    val canSave = name.trim().isNotEmpty() && (if (isRemoteHttp) url.trim().isNotEmpty() else command.trim().isNotEmpty())

    CodexDesktopSheet(
        title = if (isEdit) tr("编辑 MCP 服务器", "Edit MCP Server") else tr("添加 MCP 服务器", "Add MCP Server"),
        subtitle = tr("同步写入 ~/.codex/config.toml [mcp_servers] 并热重载", "Writes ~/.codex/config.toml [mcp_servers] & hot-reloads"),
        icon = Lucide.Server,
        onDismiss = onDismiss,
        maxHeightFraction = 0.90f,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Transport selector
            CodexSegmentedTrack(
                options = listOf(
                    tr("本地 Stdio 命令", "Local Stdio"),
                    tr("远程 HTTP / SSE", "Remote HTTP / SSE"),
                ),
                selectedIndex = if (isRemoteHttp) 1 else 0,
                onSelect = { idx -> isRemoteHttp = (idx == 1) },
            )

            // Server Name
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = tr("服务器标识（英文/数字/短横线）", "Server Name (ID)"),
                    style = MaterialTheme.typography.labelMedium,
                    color = p.ink,
                )
                if (isEdit) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = name,
                            style = CodexTabularMonoStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = p.inkSecondary,
                        )
                    }
                } else {
                    CodexInsetField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = "github / postgres / linear",
                        singleLine = true,
                    )
                }
            }

            if (isRemoteHttp) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("服务器 URL", "Endpoint URL"), style = MaterialTheme.typography.labelMedium, color = p.ink)
                    CodexInsetField(
                        value = url,
                        onValueChange = { url = it },
                        placeholder = "https://mcp.example.com/sse",
                        singleLine = true,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = tr("Bearer Token 环境变量（可选）", "Bearer Token Env Var (optional)"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    CodexInsetField(
                        value = bearerEnvVar,
                        onValueChange = { bearerEnvVar = it },
                        placeholder = "GITHUB_PERSONAL_ACCESS_TOKEN",
                        singleLine = true,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("启动命令 (command)", "Command"), style = MaterialTheme.typography.labelMedium, color = p.ink)
                    CodexInsetField(
                        value = command,
                        onValueChange = { command = it },
                        placeholder = "npx / uvx / node / python3",
                        singleLine = true,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = tr("命令行参数 (args，支持引号)", "Arguments (quotes supported)"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    CodexInsetField(
                        value = argsDraft,
                        onValueChange = { argsDraft = it },
                        placeholder = "-y @modelcontextprotocol/server-github",
                        singleLine = false,
                        minHeight = 64.dp,
                    )
                }
            }

            // Collapsible Advanced Upstream Fields
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.surfaceWell)
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr("高级配置（环境变量 / Headers / 超时 / 工具权限）", "Advanced (Env / Headers / Timeouts / Tool Permissions)"),
                    style = MaterialTheme.typography.labelMedium,
                    color = p.inkSecondary,
                )
                Icon(
                    imageVector = if (showAdvanced) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = p.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (isRemoteHttp) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = tr("自定义 HTTP Headers（每行 Header=Value）", "HTTP Headers (Header=Value per line)"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                            CodexInsetField(
                                value = headersDraft,
                                onValueChange = { headersDraft = it },
                                placeholder = "X-API-Key=...",
                                singleLine = false,
                                minHeight = 72.dp,
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = tr("环境变量 env（每行 KEY=VALUE）", "Environment Variables (KEY=VALUE per line)"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                            CodexInsetField(
                                value = envDraft,
                                onValueChange = { envDraft = it },
                                placeholder = "API_KEY=sk-...",
                                singleLine = false,
                                minHeight = 72.dp,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = tr("工作目录 cwd（可选）", "Working Directory cwd (optional)"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                            CodexInsetField(
                                value = cwd,
                                onValueChange = { cwd = it },
                                placeholder = "/root/projects",
                                singleLine = true,
                            )
                        }
                    }

                    // Approval Mode (exact upstream AppToolApproval enum: auto | prompt | writes | approve)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = tr("工具调用默认审批模式 (default_tools_approval_mode)", "Default Tool Approval Mode"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        val approvalModes = listOf(
                            "" to tr("跟随全局", "Default"),
                            "auto" to tr("自动放行", "auto"),
                            "writes" to tr("写入时询问", "writes"),
                            "prompt" to tr("每次询问", "prompt"),
                            "approve" to tr("严格审批", "approve"),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            approvalModes.forEach { (value, label) ->
                                CodexChip(
                                    text = label,
                                    selected = approvalMode == value,
                                    onClick = { approvalMode = value },
                                )
                            }
                        }
                    }

                    // Startup Readiness (exact upstream McpStartupReadiness enum: connection | catalog)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = tr("启动就绪策略 (startup_readiness)", "Startup Readiness"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        val readinessOpts = listOf(
                            "" to tr("默认", "Default"),
                            "connection" to tr("实时连接 (connection)", "Live Connection"),
                            "catalog" to tr("缓存目录优先 (catalog)", "Cached Catalog"),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            readinessOpts.forEach { (value, label) ->
                                CodexChip(
                                    text = label,
                                    selected = startupReadiness == value,
                                    onClick = { startupReadiness = value },
                                )
                            }
                        }
                    }

                    // Timeouts
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tr("启动超时 (秒)", "Startup Timeout (s)"), style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                            CodexInsetField(
                                value = startupTimeoutDraft,
                                onValueChange = { startupTimeoutDraft = it },
                                placeholder = "10",
                                singleLine = true,
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tr("工具超时 (秒)", "Tool Timeout (s)"), style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                            CodexInsetField(
                                value = toolTimeoutDraft,
                                onValueChange = { toolTimeoutDraft = it },
                                placeholder = "60",
                                singleLine = true,
                            )
                        }
                    }

                    // Tool allow/deny filters
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = tr("仅启用工具白名单（逗号分隔，留空不限）", "Enabled Tools Allowlist (comma-separated)"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        CodexInsetField(
                            value = enabledToolsDraft,
                            onValueChange = { enabledToolsDraft = it },
                            placeholder = "read_file, search_code",
                            singleLine = true,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = tr("禁用工具黑名单（逗号分隔）", "Disabled Tools Denylist (comma-separated)"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        CodexInsetField(
                            value = disabledToolsDraft,
                            onValueChange = { disabledToolsDraft = it },
                            placeholder = "delete_file",
                            singleLine = true,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.surfaceWell),
                    ) {
                        Column {
                            ModelsToggleRow(
                                title = tr("保存后立即启用", "Enable Server"),
                                supporting = tr("关闭后保留配置但暂停拉起进程", "Keep config saved without starting process"),
                                checked = enabled,
                                onCheckedChange = { enabled = it },
                            )
                            ModelsDivider(startIndent = ModelsCardPadding)
                            ModelsToggleRow(
                                title = tr("标记为必需服务器 (required)", "Required Server"),
                                supporting = tr("启动失败时向会话报告阻塞错误", "Fail startup if this server cannot connect"),
                                checked = required,
                                onCheckedChange = { required = it },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryAction(
                    text = tr("取消", "Cancel"),
                    modifier = Modifier.weight(0.8f),
                    onClick = onDismiss,
                )
                PrimaryAction(
                    text = tr("保存并热重载", "Save & Reload"),
                    enabled = canSave,
                    modifier = Modifier.weight(1.3f),
                    onClick = {
                        val updated = McpServerConfigEntry(
                            name = name.trim(),
                            enabled = enabled,
                            isRemoteHttp = isRemoteHttp,
                            url = if (isRemoteHttp) url.trim() else "",
                            command = if (isRemoteHttp) "" else command.trim(),
                            args = if (isRemoteHttp) emptyList() else splitShellArgs(argsDraft),
                            cwd = if (isRemoteHttp) "" else cwd.trim(),
                            env = if (isRemoteHttp) emptyMap() else parseKeyValueLines(envDraft, allowColonSeparator = false),
                            httpHeaders = if (isRemoteHttp) parseKeyValueLines(headersDraft, allowColonSeparator = true) else emptyMap(),
                            bearerTokenEnvVar = if (isRemoteHttp) bearerEnvVar.trim() else "",
                            startupTimeoutSec = startupTimeoutDraft.trim().toDoubleOrNull(),
                            toolTimeoutSec = toolTimeoutDraft.trim().toDoubleOrNull(),
                            required = required,
                            defaultToolsApprovalMode = approvalMode,
                            enabledTools = parseCsvList(enabledToolsDraft),
                            disabledTools = parseCsvList(disabledToolsDraft),
                            startupReadiness = startupReadiness,
                        )
                        onSave(updated)
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
