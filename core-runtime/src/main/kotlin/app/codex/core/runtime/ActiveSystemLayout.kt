package app.codex.core.runtime

import android.content.Context
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxEnvironment
import app.codex.core.runtime.termux.TermuxPaths
import app.codex.core.runtime.termux.TermuxProvisioner
import java.io.File

/**
 * Polymorphic layout and execution strategy for the active guest system:
 * [UbuntuSystemLayout] (`<files>/ubuntu`) or [TermuxSystemLayout] (`<files>/tx`).
 */
sealed interface ActiveSystemLayout {
    val system: GuestSystem
    val paths: RuntimePaths

    val hostHome: File
    val hostCodexHome: File
    val hostLeaseDir: File get() = File(hostCodexHome, ".runtime-leases")
    val hostAgentDir: File get() = hostCodexHome
    val hostProjectsRoot: File
    val hostCodexBinary: File
    val hostFdFile: File

    /** Root directory exposed in the workspace file browser (`rootfs` vs `<files>/tx`). */
    val fileBrowserRoot: File

    val guestHome: String
    val guestCodexHome: String
    val guestAgentDir: String get() = guestCodexHome
    val guestProjectsRoot: String
    val guestCodexBinary: String
    val guestNode: String
    val guestFd: String
    val guestGatewayDir: String

    fun hostToGuest(hostFile: File): String
    fun guestToHost(guestPath: String): File?
    fun needsBindForWorkspace(hostWorkspace: File, guestWorkspace: String): Boolean

    fun isRuntimeReady(): Boolean
    fun isCodexInstalled(): Boolean
    fun isStampCurrent(revision: String): Boolean

    fun quickJumpLocations(): List<QuickJumpLocation>

    fun prepareDirectPty(
        context: Context,
        guestCwdOverride: String?,
        command: String,
        allowProroot: Boolean,
    ): PtyLauncher.DirectPtyPlan

    fun nativeCommandPlan(
        guestCommand: String,
        cwd: String,
        extraEnv: Map<String, String>,
        fallbackWorkDir: File? = null,
    ): NativeCommandPlan?

    data class NativeCommandPlan(
        val argv: List<String>,
        val builder: ProcessBuilder,
    )

    enum class QuickJumpKind { Root, Home, CodexConfig, Temp }

    data class QuickJumpLocation(
        val kind: QuickJumpKind,
        val browserPath: String,
        val subtitle: String,
    )
}

internal class UbuntuSystemLayout(
    override val paths: RuntimePaths,
) : ActiveSystemLayout {
    override val system: GuestSystem = GuestSystem.Ubuntu

    override val hostHome: File get() = File(paths.rootfs, "root")
    override val hostCodexHome: File get() = paths.ubuntuCodexHome
    override val hostProjectsRoot: File get() = paths.ubuntuProjectsRoot
    override val hostCodexBinary: File get() = File(paths.rootfs, "usr/local/bin/codex")
    override val hostFdFile: File get() = File(paths.rootfs, "usr/local/bin/fd")
    override val fileBrowserRoot: File get() = paths.rootfs

    override val guestHome: String = "/root"
    override val guestCodexHome: String = "/root/.codex"
    override val guestProjectsRoot: String = GuestWorkspacePath.PROJECTS_ROOT_GUEST
    override val guestCodexBinary: String = "/usr/local/bin/codex"
    override val guestNode: String = "/opt/node/bin/node"
    override val guestFd: String = "/usr/local/bin/fd"
    override val guestGatewayDir: String = "/opt/codex/gateway"

    override fun hostToGuest(hostFile: File): String =
        GuestWorkspacePath.hostToGuest(paths.rootfs, hostFile)

    override fun guestToHost(guestPath: String): File? {
        val clean = guestPath.trim()
        if (clean.isEmpty()) return null
        if (clean == "~") return hostHome
        if (clean.startsWith("~/")) {
            val target = File(hostHome, clean.removePrefix("~/"))
            return target.takeIf {
                GuestIsolation.isPathContained(paths.rootfs, it) &&
                    !GuestIsolation.isCrossSystemPath(GuestSystem.Ubuntu, paths, it)
            }
        }
        if (clean.startsWith("/storage/emulated/0/") || clean == "/storage/emulated/0") {
            val target = File(clean)
            return target.takeIf { GuestIsolation.isPathContained(File("/storage/emulated/0"), it) }
        }
        if (clean == "/sdcard" || clean.startsWith("/sdcard/")) {
            val target = File(clean)
            return target.takeIf { GuestIsolation.isPathContained(File("/sdcard"), it) }
        }
        if (clean.startsWith("/")) {
            val target = File(paths.rootfs, clean.removePrefix("/"))
            return target.takeIf {
                GuestIsolation.isPathContained(paths.rootfs, it) &&
                    !GuestIsolation.isCrossSystemPath(GuestSystem.Ubuntu, paths, it)
            }
        }
        return null
    }

    override fun needsBindForWorkspace(hostWorkspace: File, guestWorkspace: String): Boolean =
        GuestWorkspacePath.needsBind(paths.rootfs, hostWorkspace, guestWorkspace)

    override fun isRuntimeReady(): Boolean =
        paths.rootfs.isDirectory && paths.prootBinary().isFile && paths.prootLoader().isFile

    override fun isCodexInstalled(): Boolean = hostCodexBinary.isFile

    override fun isStampCurrent(revision: String): Boolean =
        paths.rootfs.isDirectory && paths.stampRevision() == revision

    override fun quickJumpLocations(): List<ActiveSystemLayout.QuickJumpLocation> = listOf(
        ActiveSystemLayout.QuickJumpLocation(ActiveSystemLayout.QuickJumpKind.Root, "/", "/"),
        ActiveSystemLayout.QuickJumpLocation(ActiveSystemLayout.QuickJumpKind.Home, "/root", "/root"),
        ActiveSystemLayout.QuickJumpLocation(ActiveSystemLayout.QuickJumpKind.CodexConfig, "/root/.codex", "~/.codex"),
        ActiveSystemLayout.QuickJumpLocation(ActiveSystemLayout.QuickJumpKind.Temp, "/tmp", "/tmp"),
    )

    override fun prepareDirectPty(
        context: Context,
        guestCwdOverride: String?,
        command: String,
        allowProroot: Boolean,
    ): PtyLauncher.DirectPtyPlan = PtyLauncher.prepareUbuntuDirectPty(
        context = context,
        paths = paths,
        guestCwdOverride = guestCwdOverride,
        command = command,
        allowProroot = allowProroot,
    )

    override fun nativeCommandPlan(
        guestCommand: String,
        cwd: String,
        extraEnv: Map<String, String>,
        fallbackWorkDir: File?,
    ): ActiveSystemLayout.NativeCommandPlan? = null
}

internal class TermuxSystemLayout(
    override val paths: RuntimePaths,
) : ActiveSystemLayout {
    val termux: TermuxPaths get() = paths.termux

    override val system: GuestSystem = GuestSystem.Termux

    override val hostHome: File get() = termux.home
    override val hostCodexHome: File get() = termux.codexHomeDir
    override val hostProjectsRoot: File get() = termux.projectsRoot
    override val hostCodexBinary: File get() = termux.codexBinary
    override val hostFdFile: File get() = File(termux.bin, "fd")
    override val fileBrowserRoot: File get() = termux.root

    override val guestHome: String get() = termux.canonicalHomePath()
    override val guestCodexHome: String get() = termux.canonicalCodexHomePath()
    override val guestProjectsRoot: String get() = termux.canonicalProjectsRootPath()
    override val guestCodexBinary: String get() = termux.canonicalCodexBinaryPath()
    override val guestNode: String get() = termux.canonicalNodePath()
    override val guestFd: String get() = "${termux.canonicalPrefixPath()}/bin/fd"
    override val guestGatewayDir: String get() = termux.canonicalGatewayDirPath()

    override fun hostToGuest(hostFile: File): String =
        TermuxPaths.normalizeAndroidDataPath(hostFile.absolutePath)

    override fun guestToHost(guestPath: String): File? {
        val clean = guestPath.trim()
        if (clean.isEmpty()) return null
        if (clean == "~") return hostHome
        if (clean.startsWith("~/")) {
            val target = File(hostHome, clean.removePrefix("~/"))
            return target.takeIf {
                GuestIsolation.isPathContained(termux.root, it) &&
                    !GuestIsolation.isCrossSystemPath(GuestSystem.Termux, paths, it)
            }
        }
        if (clean.startsWith("/")) {
            val target = File(clean)
            return target.takeIf { !GuestIsolation.isCrossSystemPath(GuestSystem.Termux, paths, it) }
        }
        return null
    }

    override fun needsBindForWorkspace(hostWorkspace: File, guestWorkspace: String): Boolean = false

    override fun isRuntimeReady(): Boolean = TermuxProvisioner.isReady(termux)

    override fun isCodexInstalled(): Boolean = termux.codexBinary.isFile && termux.codexBinary.canExecute()

    override fun isStampCurrent(revision: String): Boolean = TermuxProvisioner.isReady(termux)

    override fun quickJumpLocations(): List<ActiveSystemLayout.QuickJumpLocation> = listOf(
        ActiveSystemLayout.QuickJumpLocation(ActiveSystemLayout.QuickJumpKind.Root, "/usr", "\$PREFIX"),
        ActiveSystemLayout.QuickJumpLocation(ActiveSystemLayout.QuickJumpKind.Home, "/home", "~/ (tx/home)"),
        ActiveSystemLayout.QuickJumpLocation(ActiveSystemLayout.QuickJumpKind.CodexConfig, "/home/.codex", "~/.codex"),
        ActiveSystemLayout.QuickJumpLocation(ActiveSystemLayout.QuickJumpKind.Temp, "/usr/tmp", "\$PREFIX/tmp"),
    )

    override fun prepareDirectPty(
        context: Context,
        guestCwdOverride: String?,
        command: String,
        allowProroot: Boolean,
    ): PtyLauncher.DirectPtyPlan = PtyLauncher.prepareTermuxDirectPty(
        context = context,
        paths = paths,
        guestCwdOverride = guestCwdOverride,
        command = command,
    )

    override fun nativeCommandPlan(
        guestCommand: String,
        cwd: String,
        extraEnv: Map<String, String>,
        fallbackWorkDir: File?,
    ): ActiveSystemLayout.NativeCommandPlan {
        val argv = TermuxEnvironment.buildShellCommand(termux, guestCommand)
        val workDir = File(cwd).takeIf { it.isDirectory }
            ?: fallbackWorkDir?.apply { mkdirs() }
            ?: termux.home.apply { mkdirs() }
        val builder = TermuxEnvironment.configureProcessBuilder(
            ProcessBuilder(argv),
            paths = termux,
            cwd = workDir,
            extraEnv = extraEnv,
        )
        return ActiveSystemLayout.NativeCommandPlan(argv = argv, builder = builder)
    }
}
