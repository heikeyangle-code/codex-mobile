package app.codex.ui.workspace

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.core.render.DiffHunk
import app.codex.core.render.DiffPatchBuilder
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.protocol.FuzzyFileSearchResult
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

/**
 * Domain-scoped controller for Deck 2 (Immersive Engineering Workbench):
 * - Code Review Diff (Unstaged / Staged / Last Turn, Unified/Split, wrap, collapse tests,
 *   file & hunk Stage/Revert, Git branch & commit bar, and editable Inline Annotations sent to Codex)
 * - Files & Artifact Previewer (dual-system tree + ripgrep search + CRUD + syntax viewer/editor +
 *   Markdown preview + image viewer + ZIP stream inspector)
 * - Native Multi-Tab 60fps PTY Terminal
 * - Lazy On-Demand In-App Browser & Visual Annotate / Adjust Tool
 */
class CodexWorkspaceController {

    enum class WorkspaceTab { Diff, Files, Terminal, Browser }

    enum class DiffScope { Unstaged, Staged, LastTurn, Remote }

    data class DiffInlineAnnotation(
        val id: String,
        val filePath: String,
        val lineNumber: Int?,
        val lineSnippet: String,
        val comment: String,
    )

    data class FileEntry(
        val name: String,
        val hostFile: File,
        val guestPath: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val isRemote: Boolean = false,
    )

    data class WorkspaceUiState(
        val selectedTab: WorkspaceTab = WorkspaceTab.Diff,
        // Diff state
        val diffScope: DiffScope = DiffScope.Unstaged,
        val wrapDiffLines: Boolean = false,
        val collapseTestFiles: Boolean = true,
        val preferRichPreview: Boolean = true,
        val splitDiffMode: Boolean = false,
        val gitBranchName: String = "",
        val gitStatusSummary: String = "",
        val gitDiffText: String = "",
        val inlineAnnotations: List<DiffInlineAnnotation> = emptyList(),
        // Files & Artifact Previewer state
        val currentGuestDir: String = "",
        val entries: List<FileEntry> = emptyList(),
        val ripgrepQuery: String = "",
        val ripgrepResults: List<FuzzyFileSearchResult> = emptyList(),
        val selectedFile: FileEntry? = null,
        val selectedFileContent: String = "",
        val selectedFileIsImage: Boolean = false,
        val zipEntries: List<String> = emptyList(),
        val highlightLineNumber: Int? = null,
        // Browser state
        val browserUrl: String = "http://127.0.0.1:3000",
        val browserAnnotateEnabled: Boolean = false,
        val browserDesktopMode: Boolean = false,
        // Shared status
        val loading: Boolean = false,
        val statusMessage: String? = null,
        val errorMessage: String? = null,
    )

    internal val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(WorkspaceUiState())
    val state: StateFlow<WorkspaceUiState> = _state.asStateFlow()

    internal fun updateState(transform: (WorkspaceUiState) -> WorkspaceUiState) {
        _state.value = transform(_state.value)
    }

    private fun isRemoteHost(): Boolean =
        (CodexAppServerHost.shared.status.value as? CodexAppServerHost.HostStatus.Connected)?.isRemote == true

    fun clearBanner() {
        _state.value = _state.value.copy(statusMessage = null, errorMessage = null)
    }

    fun setPreferRichPreview(prefer: Boolean) {
        _state.value = _state.value.copy(preferRichPreview = prefer)
    }

    fun selectTab(context: Context, tab: WorkspaceTab) {
        _state.value = _state.value.copy(selectedTab = tab, errorMessage = null)
        when (tab) {
            WorkspaceTab.Files -> if (_state.value.currentGuestDir.isEmpty()) browseDefault(context)
            WorkspaceTab.Diff -> refreshGitDiff(context)
            WorkspaceTab.Terminal, WorkspaceTab.Browser -> Unit
        }
    }

    // --- Diff Controls & Inline Annotations ---

    fun setDiffScope(context: Context, scopeMode: DiffScope) {
        _state.value = _state.value.copy(diffScope = scopeMode)
        refreshGitDiff(context)
    }

    fun toggleWrapDiff() {
        _state.value = _state.value.copy(wrapDiffLines = !_state.value.wrapDiffLines)
    }

    fun toggleCollapseTests() {
        _state.value = _state.value.copy(collapseTestFiles = !_state.value.collapseTestFiles)
    }

    fun toggleSplitDiff() {
        _state.value = _state.value.copy(splitDiffMode = !_state.value.splitDiffMode)
    }

    fun setSplitDiffMode(enabled: Boolean) {
        if (_state.value.splitDiffMode != enabled) {
            _state.value = _state.value.copy(splitDiffMode = enabled)
        }
    }

    fun addInlineAnnotation(filePath: String, lineNumber: Int?, lineSnippet: String, comment: String) {
        val clean = comment.trim()
        if (clean.isEmpty()) return
        val item = DiffInlineAnnotation(
            id = "ann_${System.currentTimeMillis()}_${_state.value.inlineAnnotations.size}",
            filePath = filePath,
            lineNumber = lineNumber,
            lineSnippet = lineSnippet.take(120),
            comment = clean,
        )
        _state.value = _state.value.copy(
            inlineAnnotations = _state.value.inlineAnnotations + item,
            statusMessage = tr("已添加行内批注（待发 ${_state.value.inlineAnnotations.size + 1} 条）", "Added inline annotation (${_state.value.inlineAnnotations.size + 1} queued)"),
        )
    }

    fun removeInlineAnnotation(id: String) {
        _state.value = _state.value.copy(
            inlineAnnotations = _state.value.inlineAnnotations.filterNot { it.id == id },
        )
    }

    fun consumeAnnotationsPrompt(): String? {
        val list = _state.value.inlineAnnotations
        if (list.isEmpty()) return null
        _state.value = _state.value.copy(inlineAnnotations = emptyList())
        return buildString {
            appendLine("Please address these inline code review annotations:")
            list.forEachIndexed { idx, ann ->
                val loc = if (ann.lineNumber != null) "${ann.filePath}:${ann.lineNumber}" else ann.filePath
                appendLine("${idx + 1}. [$loc] ${ann.comment}")
                if (ann.lineSnippet.isNotBlank()) {
                    appendLine("   > ${ann.lineSnippet}")
                }
            }
        }.trim()
    }

    fun stageAll(context: Context) = runGitAction(context, listOf("git", "add", "-A"), tr("已暂存全部变更", "Staged all changes"))

    fun revertAll(context: Context) = runGitAction(context, listOf("git", "checkout", "--", "."), tr("已还原未暂存改动", "Reverted unstaged changes"))

    fun stageFile(context: Context, relPath: String) =
        runGitAction(context, listOf("git", "add", "--", relPath), tr("已暂存 $relPath", "Staged $relPath"))

    fun revertFile(context: Context, relPath: String) =
        runGitAction(context, listOf("git", "checkout", "--", relPath), tr("已回滚 $relPath", "Reverted $relPath"))

    fun stageHunk(context: Context, filePath: String, hunk: DiffHunk) =
        applyHunkPatch(context, filePath, hunk, reverse = false)

    fun revertHunk(context: Context, filePath: String, hunk: DiffHunk) =
        applyHunkPatch(context, filePath, hunk, reverse = true)

    fun commitStaged(context: Context, commitMessage: String) {
        val clean = commitMessage.trim()
        if (clean.isEmpty()) return
        runGitAction(context, listOf("git", "commit", "-m", clean), tr("已提交：$clean", "Committed: $clean"))
    }

    private fun applyHunkPatch(context: Context, filePath: String, hunk: DiffHunk, reverse: Boolean) {
        val client = CodexAppServerHost.shared.client ?: return
        val cwd = activeCwd(context)
        val layout = activeLayout(context)
        controllerScope.launch {
            val patchText = DiffPatchBuilder.buildSingleHunkPatch(filePath, hunk)
            val tmpHost = withContext(Dispatchers.IO) {
                val dir = File(layout.hostCodexHome, "tmp").apply { mkdirs() }
                File(dir, "hunk-${System.currentTimeMillis()}.patch").apply {
                    writeText(patchText, Charsets.UTF_8)
                }
            }
            val tmpGuest = layout.hostToGuest(tmpHost)
            val cmd = if (reverse) {
                listOf("git", "apply", "-R", "--unidiff-zero", tmpGuest)
            } else {
                listOf("git", "apply", "--cached", "--unidiff-zero", tmpGuest)
            }
            runCatching { client.workspace.commandExec(cmd, cwd = cwd, timeoutMs = 10_000L) }
                .onSuccess { res ->
                    if (res.exitCode == 0) {
                        _state.value = _state.value.copy(
                            statusMessage = if (reverse) tr("已回滚该代码块", "Reverted hunk") else tr("已暂存该代码块", "Staged hunk"),
                        )
                        refreshGitDiff(context)
                    } else {
                        _state.value = _state.value.copy(errorMessage = res.stderr.ifBlank { "git apply exited ${res.exitCode}" })
                    }
                }
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
            withContext(Dispatchers.IO) { runCatching { tmpHost.delete() } }
        }
    }

    private fun runGitAction(context: Context, cmd: List<String>, okMessage: String) {
        val client = CodexAppServerHost.shared.client ?: return
        val cwd = activeCwd(context)
        controllerScope.launch {
            runCatching { client.workspace.commandExec(cmd, cwd = cwd, timeoutMs = 10_000L) }
                .onSuccess { res ->
                    if (res.exitCode == 0) {
                        _state.value = _state.value.copy(statusMessage = okMessage)
                        refreshGitDiff(context)
                    } else {
                        _state.value = _state.value.copy(errorMessage = res.stderr.ifBlank { "git exited ${res.exitCode}" })
                    }
                }
                .onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun refreshGitDiff(context: Context) {
        val client = CodexAppServerHost.shared.client
        val cwd = activeCwd(context)
        val turnDiff = CodexAppServerHost.shared.session.value.latestDiff.orEmpty()
        val scopeMode = _state.value.diffScope
        if (scopeMode == DiffScope.LastTurn || client == null) {
            _state.value = _state.value.copy(gitDiffText = turnDiff, loading = false)
            return
        }
        _state.value = _state.value.copy(loading = true, errorMessage = null)
        controllerScope.launch {
            if (scopeMode == DiffScope.Remote) {
                val remoteResp = runCatching { client.workspace.gitDiffToRemote(cwd) }.getOrNull()
                _state.value = _state.value.copy(
                    loading = false,
                    gitDiffText = remoteResp?.diff.orEmpty(),
                    statusMessage = remoteResp?.sha?.take(8)?.takeIf { it.isNotBlank() }?.let { "Remote HEAD $it" },
                )
                return@launch
            }
            val branchRes = runCatching {
                client.workspace.commandExec(listOf("git", "rev-parse", "--abbrev-ref", "HEAD"), cwd = cwd, timeoutMs = 5_000L)
            }.getOrNull()
            val statusRes = runCatching {
                client.workspace.commandExec(listOf("git", "status", "--short"), cwd = cwd, timeoutMs = 8_000L)
            }.getOrNull()
            val diffCmd = if (scopeMode == DiffScope.Staged) listOf("git", "diff", "--cached") else listOf("git", "diff")
            val diffRes = runCatching {
                client.workspace.commandExec(diffCmd, cwd = cwd, timeoutMs = 10_000L)
            }.getOrNull()
            val text = diffRes?.stdout?.takeIf { it.isNotBlank() } ?: if (scopeMode == DiffScope.Unstaged) turnDiff else ""
            _state.value = _state.value.copy(
                loading = false,
                gitBranchName = branchRes?.stdout?.trim().orEmpty(),
                gitStatusSummary = statusRes?.stdout?.trim().orEmpty(),
                gitDiffText = text,
            )
        }
    }

    // --- Files & Artifact Previewer (Local Fast-Path + Mode B/C Remote fs RPC) ---

    fun browseDefault(context: Context) {
        if (isRemoteHost()) {
            browseRemoteDir(activeCwd(context))
            return
        }
        val layout = activeLayout(context)
        val defaultDir = File(layout.hostProjectsRoot, "default").apply { mkdirs() }
        browseHostDir(context, defaultDir)
    }

    fun quickJump(context: Context, guestPath: String) {
        if (isRemoteHost()) {
            browseRemoteDir(guestPath)
            return
        }
        val layout = activeLayout(context)
        val host = layout.guestToHost(guestPath) ?: return
        browseHostDir(context, host)
    }

    fun navigateUp(context: Context) {
        if (isRemoteHost()) {
            val cur = _state.value.currentGuestDir.trimEnd('/')
            val parent = cur.substringBeforeLast('/', "").ifBlank { "/" }
            browseRemoteDir(parent)
            return
        }
        val layout = activeLayout(context)
        val currentHost = layout.guestToHost(_state.value.currentGuestDir) ?: return
        val parent = currentHost.parentFile ?: return
        browseHostDir(context, parent)
    }

    fun openDirEntry(context: Context, entry: FileEntry) {
        if (entry.isRemote || isRemoteHost()) {
            browseRemoteDir(entry.guestPath)
        } else {
            browseHostDir(context, entry.hostFile)
        }
    }

    fun createNewFile(context: Context, name: String) {
        val clean = name.trim().replace("/", "")
        if (clean.isEmpty()) return
        if (isRemoteHost()) {
            createRemoteEntry(clean, isDir = false)
            return
        }
        val layout = activeLayout(context)
        val currentDir = layout.guestToHost(_state.value.currentGuestDir) ?: return
        controllerScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val target = File(currentDir, clean)
                    if (!target.exists()) target.createNewFile()
                    target
                }
            }.onSuccess { target ->
                _state.value = _state.value.copy(statusMessage = tr("已创建文件 $clean", "Created file $clean"))
                browseHostDir(context, currentDir)
                openFile(
                    FileEntry(
                        name = target.name,
                        hostFile = target,
                        guestPath = layout.hostToGuest(target),
                        isDirectory = false,
                        sizeBytes = 0L,
                    ),
                )
            }.onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun createNewFolder(context: Context, name: String) {
        val clean = name.trim().replace("/", "")
        if (clean.isEmpty()) return
        if (isRemoteHost()) {
            createRemoteEntry(clean, isDir = true)
            return
        }
        val layout = activeLayout(context)
        val currentDir = layout.guestToHost(_state.value.currentGuestDir) ?: return
        controllerScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    File(currentDir, clean).mkdirs()
                }
            }.onSuccess {
                _state.value = _state.value.copy(statusMessage = tr("已创建目录 $clean", "Created folder $clean"))
                browseHostDir(context, currentDir)
            }.onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun deleteEntry(context: Context, entry: FileEntry) {
        if (entry.isRemote || isRemoteHost()) {
            deleteRemoteEntry(entry)
            return
        }
        val layout = activeLayout(context)
        val currentDir = layout.guestToHost(_state.value.currentGuestDir) ?: entry.hostFile.parentFile ?: return
        controllerScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    entry.hostFile.deleteRecursively()
                }
            }.onSuccess {
                _state.value = _state.value.copy(statusMessage = tr("已删除 ${entry.name}", "Deleted ${entry.name}"))
                browseHostDir(context, currentDir)
            }.onFailure { _state.value = _state.value.copy(errorMessage = it.message) }
        }
    }

    fun searchRipgrep(context: Context, query: String) {
        _state.value = _state.value.copy(ripgrepQuery = query)
        val clean = query.trim()
        if (clean.isEmpty()) {
            _state.value = _state.value.copy(ripgrepResults = emptyList())
            return
        }
        val client = CodexAppServerHost.shared.client ?: return
        val root = activeCwd(context)
        controllerScope.launch {
            val hits = runCatching { client.workspace.fuzzyFileSearch(clean, listOf(root)) }
                .getOrDefault(emptyList())
            _state.value = _state.value.copy(ripgrepResults = hits.take(25))
        }
    }

    fun openGuestPath(context: Context, guestPath: String, lineNumber: Int? = null) {
        if (isRemoteHost()) {
            openRemoteFile(
                FileEntry(
                    name = guestPath.substringAfterLast('/'),
                    hostFile = File(guestPath),
                    guestPath = guestPath,
                    isDirectory = false,
                    sizeBytes = 0L,
                    isRemote = true,
                ),
                lineNumber = lineNumber,
            )
            return
        }
        val layout = activeLayout(context)
        val host = layout.guestToHost(guestPath) ?: return
        if (host.isDirectory) {
            browseHostDir(context, host)
        } else if (host.isFile) {
            openFile(
                FileEntry(
                    name = host.name,
                    hostFile = host,
                    guestPath = guestPath,
                    isDirectory = false,
                    sizeBytes = host.length(),
                ),
                lineNumber = lineNumber,
            )
        }
    }

    fun browseHostDir(context: Context, dir: File) {
        val app = context.applicationContext
        _state.value = _state.value.copy(
            loading = true,
            selectedFile = null,
            selectedFileIsImage = false,
            zipEntries = emptyList(),
            errorMessage = null,
        )
        controllerScope.launch {
            val layout = activeLayout(app)
            val result = withContext(Dispatchers.IO) {
                val safeDir = if (dir.isDirectory) dir else layout.hostHome
                val list = safeDir.listFiles().orEmpty()
                    .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                    .map { f ->
                        FileEntry(
                            name = f.name,
                            hostFile = f,
                            guestPath = layout.hostToGuest(f),
                            isDirectory = f.isDirectory,
                            sizeBytes = if (f.isFile) f.length() else 0L,
                        )
                    }
                layout.hostToGuest(safeDir) to list
            }
            _state.value = _state.value.copy(
                currentGuestDir = result.first,
                entries = result.second,
                loading = false,
            )
        }
    }

    fun openFile(entry: FileEntry, lineNumber: Int? = null) {
        if (entry.isDirectory) return
        if (entry.isRemote || isRemoteHost()) {
            openRemoteFile(entry, lineNumber)
            return
        }
        openLocalFile(entry, lineNumber)
    }

    fun closeFile() {
        _state.value = _state.value.copy(
            selectedFile = null,
            selectedFileContent = "",
            selectedFileIsImage = false,
            zipEntries = emptyList(),
            highlightLineNumber = null,
        )
    }

    fun saveSelectedFile(newContent: String) {
        val entry = _state.value.selectedFile ?: return
        if (entry.isRemote || isRemoteHost()) {
            saveRemoteFile(entry, newContent)
            return
        }
        controllerScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { entry.hostFile.writeText(newContent, Charsets.UTF_8) }
            }.onSuccess {
                _state.value = _state.value.copy(
                    selectedFileContent = newContent,
                    statusMessage = tr("已保存 ${entry.name}", "Saved ${entry.name}"),
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(errorMessage = err.message)
            }
        }
    }

    // --- Browser & Annotate Controls ---

    fun updateBrowserUrl(url: String) {
        _state.value = _state.value.copy(browserUrl = url)
    }

    fun toggleBrowserAnnotate() {
        _state.value = _state.value.copy(browserAnnotateEnabled = !_state.value.browserAnnotateEnabled)
    }

    fun toggleBrowserDesktopMode() {
        _state.value = _state.value.copy(browserDesktopMode = !_state.value.browserDesktopMode)
    }

    private fun activeCwd(context: Context): String =
        CodexAppServerHost.shared.session.value.activeCwd
            ?: "${activeLayout(context).guestProjectsRoot}/default"

    private fun activeLayout(context: Context) = RuntimePaths(
        filesDir = context.applicationContext.filesDir,
        nativeLibDir = File(context.applicationContext.applicationInfo.nativeLibraryDir),
        systemOverride = RuntimePreferences.get(context.applicationContext).selectedSystem,
    ).layout()

    companion object {
        val shared: CodexWorkspaceController = CodexWorkspaceController()

        private fun isImageFileName(name: String): Boolean {
            val lower = name.lowercase()
            return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".bmp")
        }
    }
}
