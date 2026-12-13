package app.codex.core.runtime

import android.content.Context
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxEnvironment
import app.codex.core.runtime.termux.TermuxPaths
import java.io.File

/**
 * Builds direct kernel-PTY launch plans for Codex for Android's built-in terminal
 * (`com.termux.terminal.TerminalSession` / `libtermux.so` `forkpty` + live
 * `TIOCSWINSZ` / `SIGWINCH` resizing) across both Ubuntu 24.04 and native Termux.
 */
object PtyLauncher {

    class DirectPtyPlan(
        val executablePath: String,
        val hostCwd: String,
        val argv: Array<String>,
        val env: Array<String>,
        val guestCwd: String,
        val engine: GuestEngine,
        val prorootTmp: File?,
        val launchToken: String?,
        val system: GuestSystem = GuestSystem.Ubuntu,
    )

    fun prepareDirectPty(
        context: Context,
        guestCwdOverride: String? = null,
        command: String = DEFAULT_COMMAND,
        allowProroot: Boolean = true,
    ): DirectPtyPlan = pathsFor(context).layout().prepareDirectPty(
        context = context,
        guestCwdOverride = guestCwdOverride,
        command = command,
        allowProroot = allowProroot,
    )

    internal fun prepareUbuntuDirectPty(
        context: Context,
        paths: RuntimePaths,
        guestCwdOverride: String?,
        command: String,
        allowProroot: Boolean,
    ): DirectPtyPlan {
        val storage = android.os.Environment.getExternalStorageDirectory()
        val workspace = workspaceHost(context)
        val projectGuestPath = GuestWorkspacePath.hostToGuest(paths.rootfs, workspace)
        val targetGuestCwd = guestCwdOverride
            ?.trim()
            ?.takeIf { it.startsWith("/") }
            ?: projectGuestPath

        workspace.mkdirs()
        paths.agentDir.mkdirs()
        val externalEntries = runCatching { WorkspaceStore.list(context.applicationContext ?: context) }
            .getOrDefault(emptyList())
            .filter { it.external && it.available && it.host.isDirectory }
        val extraBinds = buildList {
            if (GuestWorkspacePath.needsBind(paths.rootfs, workspace, projectGuestPath)) {
                add(workspace.absolutePath to projectGuestPath)
            }
            for (entry in externalEntries) {
                if (!GuestWorkspacePath.needsBind(paths.rootfs, entry.host, entry.guestPath)) continue
                val pair = entry.host.absolutePath to entry.guestPath
                if (pair !in this) add(pair)
            }
            forEach { pair -> File(paths.rootfs, pair.second.removePrefix("/")).mkdirs() }
        }

        val inner = command.ifBlank { DEFAULT_COMMAND }
        val guestCmd = "cd ${Shell.quote(targetGuestCwd)} 2>/dev/null || cd ${Shell.quote(projectGuestPath)} 2>/dev/null || cd /root; exec $inner"
        val directEnv = mapOf(
            "TERM" to "xterm-256color",
            "COLORTERM" to "truecolor",
            "LANG" to "C.UTF-8",
            "LC_ALL" to "C.UTF-8",
            "CODEX_HOME" to UBUNTU_CODEX_HOME,
            "CODEX_SQLITE_HOME" to UBUNTU_CODEX_HOME,
        )

        val selection = RuntimeSelection.of(context, paths)
        val plan = selection.plan(
            guestCommand = guestCmd,
            cwd = "/root",
            storage = storage,
            extraBinds = extraBinds,
            extraEnv = directEnv,
            allowProroot = allowProroot,
        )

        // Strip `-s` from tawcroot's argv because libtermux.so's createSubprocess already runs
        // setsid() + TIOCSCTTY on /dev/pts/N before execvp.
        val finalArgv = if (plan.engine == GuestEngine.Tawcroot) {
            val sep = plan.argv.indexOf("--")
            plan.argv.filterIndexed { idx, arg -> !(arg == "-s" && (sep < 0 || idx < sep)) }
        } else {
            plan.argv
        }

        val hostCwdDir = GuestCommandLine.hostCwd(paths, plan.engine).also { it.mkdirs() }
        val envArray = plan.environment.entries.map { (k, v) -> "$k=$v" }.toTypedArray()

        return DirectPtyPlan(
            executablePath = finalArgv.first(),
            hostCwd = hostCwdDir.absolutePath,
            argv = finalArgv.toTypedArray(),
            env = envArray,
            guestCwd = targetGuestCwd,
            engine = plan.engine,
            prorootTmp = if (plan.engine == GuestEngine.Proroot) paths.prorootTmp else null,
            launchToken = plan.launchToken,
        )
    }

    internal fun prepareTermuxDirectPty(
        context: Context,
        paths: RuntimePaths,
        guestCwdOverride: String?,
        command: String,
    ): DirectPtyPlan {
        val termux = paths.termux
        termux.prepareSkeleton()
        val workspace = workspaceHost(context).apply { mkdirs() }
        val targetDir = guestCwdOverride
            ?.trim()
            ?.takeIf { it.startsWith("/") }
            ?.let { File(it) }
            ?.takeIf { it.isDirectory }
            ?: workspace
        val targetGuestCwd = TermuxPaths.normalizeAndroidDataPath(targetDir.absolutePath)

        val bash = File(termux.bin, "bash")
        val shell = if (bash.exists()) bash else File(termux.bin, "sh")
        val inner = command.trim()
        val argv = if (inner.isEmpty() || inner == DEFAULT_COMMAND) {
            if (bash.exists()) arrayOf(shell.path, "-i") else arrayOf(shell.path)
        } else {
            arrayOf(shell.path, "-c", "exec $inner")
        }

        val codexHome = termux.canonicalCodexHomePath()
        val envMap = TermuxEnvironment.environment(
            termux,
            extra = mapOf(
                "CODEX_HOME" to codexHome,
                "CODEX_SQLITE_HOME" to codexHome,
            ),
        )
        return DirectPtyPlan(
            executablePath = shell.path,
            hostCwd = targetDir.absolutePath,
            argv = argv,
            env = envMap.entries.map { (k, v) -> "$k=$v" }.toTypedArray(),
            guestCwd = targetGuestCwd,
            engine = GuestEngine.Proot,
            prorootTmp = null,
            launchToken = null,
            system = GuestSystem.Termux,
        )
    }

    fun workspaceHost(context: Context): File =
        WorkspaceStore.currentHost(context.applicationContext ?: context)

    private fun pathsFor(context: Context): RuntimePaths = RuntimePaths(
        filesDir = context.filesDir,
        nativeLibDir = File(context.applicationInfo.nativeLibraryDir),
    )

    const val UBUNTU_CODEX_HOME: String = "/root/.codex"
    private const val DEFAULT_COMMAND = "bash -i"

    internal object Shell {
        fun quote(value: String): String = ShellQuote.quote(value)
    }
}
