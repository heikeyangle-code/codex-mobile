package app.codex.core.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.codex.core.i18n.tr
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.GuestTreeReaper
import app.codex.core.runtime.ProrootLaunchHandle
import app.codex.core.runtime.PtyLauncher
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.termux.GuestSystem
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-wide persistent multi-tab native PTY terminal manager (`libtermux.so` `forkpty` +
 * live `TIOCSWINSZ` / `SIGWINCH`).
 *
 * Disk preparation runs on `Dispatchers.IO`; `TerminalSession` is constructed on the Main thread
 * so `tawcroot`'s `PR_SET_PDEATHSIG` binds to the immortal main thread instead of a transient IO worker.
 */
object CodexTerminalManager {

    private const val TAG = "CodexTerminal"
    const val MAX_TABS = 6
    private const val TRANSCRIPT_ROWS = TerminalEmulator.DEFAULT_TERMINAL_TRANSCRIPT_ROWS

    data class Tab(
        val id: Int,
        val initialGuestCwd: String,
        val engine: GuestEngine,
        val session: TerminalSession,
        val prorootTmp: File? = null,
        val launchToken: String? = null,
        val prorootHandle: ProrootLaunchHandle? = null,
        val system: GuestSystem = GuestSystem.Ubuntu,
    ) {
        var title by mutableStateOf(shortDirLabel(initialGuestCwd))
        var running by mutableStateOf(true)
        var exitCode by mutableStateOf<Int?>(null)
    }

    private val nextId = AtomicInteger(1)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val tabs = mutableStateListOf<Tab>()
    var activeTabId by mutableStateOf<Int?>(null)
        private set
    var spawning by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set
    var fontSizeSp by mutableFloatStateOf(TerminalPreferences.DEFAULT_FONT_SP)
        private set
    var keepScreenOn by mutableStateOf(false)
    var toastMessage by mutableStateOf<String?>(null)
    var toastEpoch by mutableIntStateOf(0)
        private set

    val runningCount: Int get() = tabs.count { it.running }
    val activeTab: Tab? get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.lastOrNull()

    private var attachedViewRef: WeakReference<TerminalView>? = null
    private var lastAttachedSessionRef: WeakReference<TerminalSession>? = null
    private var lastStyle: TerminalStyle? = null
    private var appContext: Context? = null
    private var fontLoaded = false

    fun attachView(view: TerminalView?, style: TerminalStyle) {
        if (view == null) {
            attachedViewRef = null
            lastAttachedSessionRef = null
            return
        }
        val currentSession = activeTab?.session
        val sameView = attachedViewRef?.get() === view
        val sameSession = lastAttachedSessionRef?.get() === currentSession
        val sameStyle = lastStyle == style
        if (sameView && sameSession && sameStyle) return
        attachedViewRef = WeakReference(view)
        lastAttachedSessionRef = currentSession?.let { WeakReference(it) }
        lastStyle = style
        if (!sameStyle || !sameSession) {
            style.applyTo(currentSession?.emulator)
        }
        safeUpdateAttachedView(view)
    }

    private fun safeUpdateAttachedView(target: TerminalView? = attachedViewRef?.get()) {
        val v = target ?: return
        if (!v.isAttachedToWindow) return
        val session = v.currentSession ?: return
        if (session.emulator == null) return
        runCatching { v.onScreenUpdated() }
    }

    fun applyStyle(style: TerminalStyle) {
        val changed = lastStyle != style
        lastStyle = style
        var applied = false
        for (tab in tabs) {
            val emu = tab.session.emulator ?: continue
            style.applyTo(emu)
            applied = true
        }
        if (changed || applied) {
            safeUpdateAttachedView()
        }
    }

    fun ensureFontLoaded(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        if (fontLoaded) return
        fontLoaded = true
        fontSizeSp = TerminalPreferences.readFontSize(app)
    }

    fun setFontSize(context: Context, nextSp: Float, showToast: Boolean = false) {
        val clamped = nextSp.coerceIn(TerminalPreferences.MIN_FONT_SP, TerminalPreferences.MAX_FONT_SP)
        fontSizeSp = clamped
        if (showToast) showToast("${clamped.toInt()}sp")
        val app = context.applicationContext ?: context
        scope.launch(Dispatchers.IO) {
            runCatching { TerminalPreferences.saveFontSize(app, clamped) }
        }
    }

    fun showToast(message: String) {
        toastMessage = message
        toastEpoch++
    }

    fun clearToast() {
        toastMessage = null
    }

    fun openOrFocus(
        context: Context,
        guestCwd: String? = null,
        forceNewTab: Boolean = false,
    ) {
        val app = context.applicationContext ?: context
        appContext = app
        ensureFontLoaded(app)
        val activeSystem = RuntimePreferences.get(app).selectedSystem
        if (tabs.isNotEmpty() && tabs.any { it.system != activeSystem }) {
            closeAll()
        }
        if (!forceNewTab && guestCwd == null && tabs.isNotEmpty()) {
            if (activeTabId == null || tabs.none { it.id == activeTabId }) {
                activeTabId = tabs.last().id
            }
            return
        }
        if (!forceNewTab && guestCwd != null) {
            val existing = tabs.firstOrNull { it.running && it.initialGuestCwd == guestCwd }
            if (existing != null) {
                activeTabId = existing.id
                return
            }
        }
        createTab(app, guestCwd)
    }

    fun selectTab(tabId: Int) {
        if (tabs.any { it.id == tabId }) {
            activeTabId = tabId
        }
    }

    fun createTab(context: Context, guestCwd: String? = null, command: String = "bash -i") {
        val app = context.applicationContext ?: context
        appContext = app
        if (tabs.size >= MAX_TABS) {
            showToast(tr("最多同时打开 $MAX_TABS 个终端标签", "Up to $MAX_TABS terminal tabs open"))
            return
        }
        if (spawning) return
        spawning = true
        lastError = null
        scope.launch {
            try {
                val plan = withContext(Dispatchers.IO) {
                    PtyLauncher.prepareDirectPty(context = app, guestCwdOverride = guestCwd, command = command)
                }
                val id = nextId.getAndIncrement()
                val client = TabSessionClient(app, id)
                val tmpDir = plan.prorootTmp
                val prorootHandle = if (plan.engine == GuestEngine.Proroot && tmpDir != null) {
                    runCatching { ProrootLaunchHandle.arm(tmpDir, plan.launchToken) }.getOrNull()
                } else {
                    null
                }
                val session = TerminalSession(
                    plan.executablePath,
                    plan.hostCwd,
                    plan.argv,
                    plan.env,
                    TRANSCRIPT_ROWS,
                    client,
                )
                session.mSessionName = shortDirLabel(plan.guestCwd)
                val tab = Tab(
                    id = id,
                    initialGuestCwd = plan.guestCwd,
                    engine = plan.engine,
                    session = session,
                    prorootTmp = plan.prorootTmp,
                    launchToken = plan.launchToken,
                    prorootHandle = prorootHandle,
                    system = plan.system,
                )
                tabs.add(tab)
                activeTabId = id
                lastStyle?.applyTo(session.emulator)
                syncTerminalCountToEngine(app)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to create terminal tab", t)
                lastError = t.message ?: t::class.java.simpleName
            } finally {
                spawning = false
            }
        }
    }

    fun sendText(text: String) {
        val tab = activeTab ?: return
        if (!tab.running) return
        runCatching { tab.session.write(text) }
    }

    fun closeTab(tabId: Int) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val tab = tabs.removeAt(idx)
        terminateTab(tab)
        if (activeTabId == tabId) {
            activeTabId = tabs.getOrNull(idx.coerceAtMost(tabs.lastIndex))?.id
        }
        syncTerminalCountToEngine(appContext)
    }

    fun closeAll() {
        val copy = tabs.toList()
        tabs.clear()
        activeTabId = null
        copy.forEach { terminateTab(it) }
        syncTerminalCountToEngine(appContext)
    }

    /**
     * Atomically closes every open PTY terminal tab and awaits full process-tree teardown
     * before returning (used during dual-OS switches and container engine switches).
     */
    suspend fun closeAllAndWait() {
        val copy = withContext(Dispatchers.Main.immediate) {
            val snapshot = tabs.toList()
            tabs.clear()
            activeTabId = null
            snapshot
        }
        if (copy.isEmpty()) {
            syncTerminalCountToEngine(appContext)
            return
        }
        withContext(Dispatchers.IO) {
            copy.forEach { tab -> terminateTabBlocking(tab) }
        }
        syncTerminalCountToEngine(appContext)
    }

    private fun syncTerminalCountToEngine(context: Context?) {
        val count = runningCount
        CodexEngineController.updateStatus { cur ->
            cur.copy(activeTerminalCount = count)
        }
        if (count > 0 && context != null) {
            CodexEngineController.ensureRunningIfNeeded(context)
        }
    }

    private fun terminateTab(tab: Tab) {
        scope.launch(Dispatchers.IO) {
            terminateTabBlocking(tab)
        }
    }

    private fun terminateTabBlocking(tab: Tab) {
        val pid = runCatching { tab.session.pid }.getOrDefault(-1)
        // CRITICAL: capture descendants BEFORE killing the PTY launcher so child shells
        // are not reparented to init and leaked as orphans.
        val snapshot = if (pid > 0) runCatching { GuestTreeReaper.capture(pid) }.getOrNull() else null
        runCatching { tab.session.finishIfRunning() }
        if (snapshot != null) {
            runCatching { GuestTreeReaper.reap(snapshot, termTimeoutMs = 1_200L, killTimeoutMs = 800L) }
        }
        tab.prorootHandle?.let { handle ->
            runCatching { handle.deleteConfig() }
        }
    }

    private class TabSessionClient(
        private val context: Context,
        private val tabId: Int,
    ) : TerminalSessionClient {
        override fun onTextChanged(changedSession: TerminalSession) {
            mainHandler.post {
                if (activeTab?.id == tabId) {
                    safeUpdateAttachedView()
                }
            }
        }

        override fun onTitleChanged(changedSession: TerminalSession) {
            val next = changedSession.title?.trim().orEmpty()
            if (next.isEmpty()) return
            mainHandler.post {
                tabs.firstOrNull { it.id == tabId }?.title = next
            }
        }

        override fun onSessionFinished(finishedSession: TerminalSession) {
            val code = finishedSession.exitStatus
            mainHandler.post {
                val finishedTab = tabs.firstOrNull { it.id == tabId }
                finishedTab?.let { tab ->
                    tab.running = false
                    tab.exitCode = code
                }
                if (activeTab?.id == tabId) {
                    safeUpdateAttachedView()
                }
                syncTerminalCountToEngine(context)
                if (finishedTab != null) {
                    CodexEngineController.onTerminalExited?.invoke(tabId, finishedTab.title, code)
                }
            }
        }

        override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
            if (text.isNullOrEmpty()) return
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.setPrimaryClip(ClipData.newPlainText("terminal", text))
            mainHandler.post { showToast(tr("已复制到剪贴板", "Copied to clipboard")) }
        }

        override fun onPasteTextFromClipboard(session: TerminalSession?) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            if (!clip.isNullOrEmpty()) {
                session?.write(clip)
            }
        }

        override fun onBell(session: TerminalSession) = Unit
        override fun onColorsChanged(session: TerminalSession) {
            mainHandler.post {
                lastStyle?.applyTo(session.emulator)
                safeUpdateAttachedView()
            }
        }
        override fun onTerminalCursorStateChange(state: Boolean) = Unit
        override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE
        override fun logError(tag: String?, message: String?) { Log.e(tag ?: TAG, message.orEmpty()) }
        override fun logWarn(tag: String?, message: String?) { Log.w(tag ?: TAG, message.orEmpty()) }
        override fun logInfo(tag: String?, message: String?) { Log.i(tag ?: TAG, message.orEmpty()) }
        override fun logDebug(tag: String?, message: String?) { Log.d(tag ?: TAG, message.orEmpty()) }
        override fun logVerbose(tag: String?, message: String?) = Unit
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {
            Log.e(tag ?: TAG, message.orEmpty(), e)
        }
        override fun logStackTrace(tag: String?, e: Exception?) {
            Log.e(tag ?: TAG, "terminal exception", e)
        }
    }

    private fun shortDirLabel(path: String): String {
        val clean = path.trimEnd('/')
        if (clean.isEmpty()) return "/"
        return clean.substringAfterLast('/').ifBlank { clean }
    }
}
