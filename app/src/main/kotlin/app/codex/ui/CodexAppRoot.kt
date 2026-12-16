package app.codex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.codex.core.i18n.tr
import app.codex.core.terminal.CodexNotificationPolicy
import app.codex.core.terminal.CodexTerminalManager
import app.codex.runtime.CodexAppServerHost
import app.codex.runtime.CodexForegroundTracker
import app.codex.ui.chat.CodexChatController
import app.codex.ui.chat.CodexCommandPaletteOverlay
import app.codex.ui.chat.CodexDeck0Sidebar
import app.codex.ui.chat.CodexDeck1Canvas
import app.codex.ui.chat.CodexSidebarController
import app.codex.ui.chat.archiveThread
import app.codex.ui.chat.compactActiveThread
import app.codex.ui.chat.deleteThread
import app.codex.ui.chat.forkThread
import app.codex.ui.chat.renameThread
import app.codex.ui.chat.startUncommittedCodeReview
import app.codex.ui.effects.rememberCodexHaptics
import app.codex.ui.effects.rememberCodexVisualCapabilities
import app.codex.ui.models.CodexModelsScreen
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.runtime.CodexRuntimeSetupOverlay
import app.codex.ui.settings.CodexSettingsPage
import app.codex.ui.settings.CodexSettingsScreen
import app.codex.ui.theme.LocalCodexPalette
import app.codex.ui.workspace.CodexDeck2Workbench
import app.codex.ui.workspace.CodexWorkspaceController
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * Navigation 3 declarative routes for Codex for Android's adaptive Three-Deck shell.
 */
@Serializable
sealed interface CodexRoute : NavKey {
    @Serializable
    data object Stage : CodexRoute

    @Serializable
    data object Workbench : CodexRoute

    @Serializable
    data object Models : CodexRoute

    @Serializable
    data object Settings : CodexRoute

    @Serializable
    data object Ecosystem : CodexRoute

    @Serializable
    data object RuntimeSettings : CodexRoute
}

/**
 * Adaptive Three-Deck spatial shell built on Navigation 3:
 * - Phone (`sw < 600dp`): Single-viewport Three-Deck (Deck 0 86% Liquid Glass Drawer <-> Deck 1 Canvas <-> Deck 2 Fullscreen Workbench via button or right-edge swipe-left)
 * - Foldable (`600dp <= sw < 840dp`): Dual-pane Split (Deck 1 + Deck 2 side-by-side + Deck 0 Glass Drawer)
 * - Tablet / Desktop (`sw >= 840dp`): Persistent 3-pane desktop topology (275dp Deck 0 + Deck 1 + Deck 2)
 */
@Composable
fun CodexAppRoot(
    runtimeController: CodexRuntimeController = CodexRuntimeController.shared,
) {
    val palette = LocalCodexPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val capabilities = rememberCodexVisualCapabilities()
    val haptics = rememberCodexHaptics()

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val isDesktopThreePane = screenWidthDp >= 840
    val isSplitTwoPane = screenWidthDp in 600..839

    val backStack = rememberNavBackStack(CodexRoute.Stage)
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val rootHazeState = rememberHazeState()
    var showCommandPalette by remember { mutableStateOf(false) }

    val chatController = CodexChatController.shared
    val session by chatController.session.collectAsState()
    val chatUi by chatController.ui.collectAsState()
    val sidebarUi by CodexSidebarController.shared.state.collectAsState()
    val runtimeUi by runtimeController.state.collectAsState()
    val hostStatus by CodexAppServerHost.shared.status.collectAsState()

    val pendingDeepLink by CodexForegroundTracker.pendingDeepLink.collectAsState()
    val currentTopRoute = backStack.lastOrNull()

    fun navigateTo(route: CodexRoute) {
        if (backStack.lastOrNull() == route) return
        if (route == CodexRoute.Stage) {
            backStack.clear()
            backStack.add(CodexRoute.Stage)
        } else {
            backStack.add(route)
        }
    }

    fun openWorkbenchTab(tab: CodexWorkspaceController.WorkspaceTab) {
        CodexWorkspaceController.shared.selectTab(ctx, tab)
        if (!isDesktopThreePane && !isSplitTwoPane) {
            navigateTo(CodexRoute.Workbench)
        } else if (backStack.lastOrNull() != CodexRoute.Stage) {
            navigateTo(CodexRoute.Stage)
        }
    }

    LaunchedEffect(currentTopRoute, session.activeThreadId) {
        CodexForegroundTracker.updateActiveSurface(
            viewingChatStage = currentTopRoute == CodexRoute.Stage,
            visibleThreadId = session.activeThreadId,
        )
    }

    LaunchedEffect(pendingDeepLink) {
        val link = CodexForegroundTracker.consumeDeepLink() ?: return@LaunchedEffect
        runCatching { drawerState.close() }
        when (link.route) {
            CodexNotificationPolicy.TargetRoute.Chat -> {
                navigateTo(CodexRoute.Stage)
                val targetTid = link.threadId
                if (!targetTid.isNullOrBlank() && targetTid != session.activeThreadId) {
                    chatController.openThread(targetTid)
                }
            }

            CodexNotificationPolicy.TargetRoute.Terminal -> {
                link.terminalTabId?.let { CodexTerminalManager.selectTab(it) }
                openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Terminal)
            }

            CodexNotificationPolicy.TargetRoute.Runtime -> {
                navigateTo(CodexRoute.RuntimeSettings)
            }
        }
    }

    fun openFileAtLine(guestPath: String, lineNumber: Int?) {
        CodexWorkspaceController.shared.selectTab(ctx, CodexWorkspaceController.WorkspaceTab.Files)
        CodexWorkspaceController.shared.openGuestPath(ctx, guestPath, lineNumber)
        if (!isDesktopThreePane && !isSplitTwoPane) {
            navigateTo(CodexRoute.Workbench)
        }
    }

    fun openBrowserUrl(url: String) {
        CodexWorkspaceController.shared.updateBrowserUrl(url)
        openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Browser)
    }

    val sidebarContent: @Composable (Modifier, Boolean) -> Unit = { mod, useGlass ->
        CodexDeck0Sidebar(
            session = session,
            chatUi = chatUi,
            sidebarUi = sidebarUi,
            hazeState = if (useGlass) rootHazeState else null,
            capabilities = capabilities,
            onNewThread = { cwdOverride, projectIdOverride ->
                scope.launch { drawerState.close() }
                navigateTo(CodexRoute.Stage)
                chatController.startNewThread(ctx, cwdOverride = cwdOverride, projectIdOverride = projectIdOverride)
            },
            onSelectThread = { id ->
                scope.launch { drawerState.close() }
                navigateTo(CodexRoute.Stage)
                chatController.openThread(id)
            },
            onRenameThread = { id, name -> chatController.renameThread(id, name) },
            onForkThread = { id ->
                scope.launch { drawerState.close() }
                chatController.forkThread(id)
            },
            onArchiveThread = { id, arch -> chatController.archiveThread(id, arch) },
            onDeleteThread = { id -> chatController.deleteThread(id) },
            onToggleArchivedFilter = { arch -> chatController.refreshThreads(archived = arch) },
            onOpenCommandPalette = {
                scope.launch { drawerState.close() }
                showCommandPalette = true
            },
            onOpenWorkbench = {
                scope.launch { drawerState.close() }
                openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Diff)
            },
            onOpenEcosystem = {
                scope.launch { drawerState.close() }
                navigateTo(CodexRoute.Ecosystem)
            },
            onOpenSettings = {
                scope.launch { drawerState.close() }
                navigateTo(CodexRoute.Settings)
            },
            modifier = mod,
        )
    }

    val navContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(rootHazeState),
        ) {
            NavDisplay(
                backStack = backStack,
                onBack = {
                    if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider {
                    entry<CodexRoute.Stage> {
                        if (isDesktopThreePane || isSplitTwoPane) {
                            Row(modifier = Modifier.fillMaxSize().background(palette.bg)) {
                                if (isDesktopThreePane) {
                                    sidebarContent(Modifier.width(275.dp).fillMaxHeight(), false)
                                    VerticalDivider(color = palette.borderLight)
                                }
                                CodexDeck1Canvas(
                                    capabilities = capabilities,
                                    showDrawerButton = !isDesktopThreePane,
                                    showWorkbenchButton = false,
                                    onOpenDrawer = { scope.launch { drawerState.open() } },
                                    onOpenCommandPalette = { showCommandPalette = true },
                                    onOpenDiffWorkbench = { openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Diff) },
                                    onOpenTerminalWorkbench = { openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Terminal) },
                                    onOpenFileAtLine = ::openFileAtLine,
                                    onOpenBrowserUrl = ::openBrowserUrl,
                                    onOpenModelsScreen = { navigateTo(CodexRoute.Models) },
                                    onOpenSettings = { navigateTo(CodexRoute.Settings) },
                                    modifier = Modifier.weight(0.54f).fillMaxHeight(),
                                )
                                VerticalDivider(color = palette.borderLight)
                                CodexDeck2Workbench(
                                    showBackToChat = false,
                                    onBackToChat = {},
                                    onAttachFileToChat = { n, p -> chatController.addMentionedFile(n, p) },
                                    onAttachImageToChat = { p -> chatController.addAttachedImage(p) },
                                    onSendPromptToChat = { prompt -> chatController.injectIntoDraft(prompt) },
                                    modifier = Modifier.weight(0.46f).fillMaxHeight(),
                                )
                            }
                        } else {
                            CodexDeck1Canvas(
                                capabilities = capabilities,
                                showDrawerButton = true,
                                showWorkbenchButton = true,
                                onOpenDrawer = { scope.launch { drawerState.open() } },
                                onOpenCommandPalette = { showCommandPalette = true },
                                onOpenDiffWorkbench = { openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Diff) },
                                onOpenTerminalWorkbench = { openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Terminal) },
                                onOpenFileAtLine = ::openFileAtLine,
                                onOpenBrowserUrl = ::openBrowserUrl,
                                onOpenModelsScreen = { navigateTo(CodexRoute.Models) },
                                onOpenSettings = { navigateTo(CodexRoute.Settings) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    entry<CodexRoute.Workbench> {
                        CodexDeck2Workbench(
                            showBackToChat = true,
                            onBackToChat = {
                                if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                            },
                            onAttachFileToChat = { n, p -> chatController.addMentionedFile(n, p) },
                            onAttachImageToChat = { p -> chatController.addAttachedImage(p) },
                            onSendPromptToChat = { prompt -> chatController.injectIntoDraft(prompt) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    entry<CodexRoute.Models> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.bg)
                                .statusBarsPadding()
                                .navigationBarsPadding(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.bg)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Lucide.ArrowLeft, null, tint = palette.ink, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = tr("模型与账户", "Models & Account"),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.ink,
                                )
                            }
                            HorizontalDivider(color = palette.borderLight)
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                CodexModelsScreen()
                            }
                        }
                    }

                    entry<CodexRoute.Settings> {
                        CodexSettingsScreen(
                            capabilities = capabilities,
                            onOpenModels = { navigateTo(CodexRoute.Models) },
                            onBack = {
                                if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                            },
                        )
                    }

                    entry<CodexRoute.Ecosystem> {
                        CodexSettingsScreen(
                            capabilities = capabilities,
                            onOpenModels = { navigateTo(CodexRoute.Models) },
                            onBack = {
                                if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                            },
                            initialPage = CodexSettingsPage.Ecosystem,
                        )
                    }

                    entry<CodexRoute.RuntimeSettings> {
                        CodexSettingsScreen(
                            capabilities = capabilities,
                            onOpenModels = { navigateTo(CodexRoute.Models) },
                            onBack = {
                                if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                            },
                            initialPage = CodexSettingsPage.RuntimeRemote,
                        )
                    }
                },
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(palette.bg)) {
        if (isDesktopThreePane) {
            navContent()
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = backStack.lastOrNull() == CodexRoute.Stage,
                scrimColor = palette.scrim,
                drawerContent = {
                    val drawerWidthDp = (screenWidthDp * 0.86f).coerceIn(260f, 340f).dp
                    ModalDrawerSheet(
                        drawerContainerColor = Color.Transparent,
                        modifier = Modifier.width(drawerWidthDp),
                    ) {
                        sidebarContent(Modifier.fillMaxSize(), true)
                    }
                },
                content = navContent,
            )
        }

        if (showCommandPalette) {
            CodexCommandPaletteOverlay(
                threads = chatUi.threads,
                fileSuggestions = chatUi.fileSuggestions,
                hazeState = rootHazeState,
                capabilities = capabilities,
                onSelectThread = { id ->
                    navigateTo(CodexRoute.Stage)
                    chatController.openThread(id)
                },
                onAttachFile = { n, p -> chatController.addMentionedFile(n, p) },
                onNewThread = {
                    navigateTo(CodexRoute.Stage)
                    chatController.startNewThread(ctx)
                },
                onStartReview = { chatController.startUncommittedCodeReview() },
                onCompact = { chatController.compactActiveThread() },
                onOpenDiff = { openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Diff) },
                onOpenFiles = { openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Files) },
                onOpenTerminal = { openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Terminal) },
                onOpenBrowser = { openWorkbenchTab(CodexWorkspaceController.WorkspaceTab.Browser) },
                onOpenSettings = { navigateTo(CodexRoute.Settings) },
                onDismiss = { showCommandPalette = false },
            )
        }

        CodexRuntimeSetupOverlay(
            state = runtimeUi,
            hostStatus = hostStatus,
            hazeState = rootHazeState,
            capabilities = capabilities,
            onSelectInitialSystem = { target -> runtimeController.selectInitialSystem(ctx, target) },
            onRetry = { runtimeController.retryCurrentSystem(ctx) },
            onRepair = { runtimeController.boot(ctx, repair = true, presentOverlay = true) },
            onFallbackToSystem = { target -> runtimeController.fallbackToSystem(ctx, target) },
            onReconnectEngine = { runtimeController.restartAppServer(ctx) },
            onMinimize = { runtimeController.minimizeSetupOverlay() },
            onExpand = { runtimeController.expandSetupOverlay() },
            onDismiss = { runtimeController.dismissSetupOverlay() },
        )
    }
}
