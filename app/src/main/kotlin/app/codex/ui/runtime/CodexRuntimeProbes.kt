package app.codex.ui.runtime

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.codex.core.i18n.tr
import app.codex.core.runtime.ChrootCommand
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.WorkspaceStore
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxProvisioner
import app.codex.core.terminal.CodexTerminalManager
import app.codex.models.ChannelBRepository
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Disk probes, step skeletons, APK/revision metadata, and atomic system teardown helpers
 * extracted from [CodexRuntimeController] to keep controller responsibilities focused.
 */
internal object CodexRuntimeProbes {

    data class DiskProbe(
        val ubuntuReady: Boolean,
        val termuxReady: Boolean,
        val termuxNodeReady: Boolean,
    )

    fun probeDiskState(paths: RuntimePaths): DiskProbe {
        val ubuntuLayout = paths.layoutFor(GuestSystem.Ubuntu)
        val ubuntuReady = ubuntuLayout.isRuntimeReady() && ubuntuLayout.isCodexInstalled()
        val termuxReady = TermuxProvisioner.isReady(paths.termux)
        val termuxNodeReady = TermuxProvisioner.hasNodeRuntime(paths.termux)
        return DiskProbe(
            ubuntuReady = ubuntuReady,
            termuxReady = termuxReady,
            termuxNodeReady = termuxNodeReady,
        )
    }

    fun isCodeModeHostPresent(paths: RuntimePaths, system: GuestSystem): Boolean = when (system) {
        GuestSystem.Ubuntu -> File(paths.rootfs, "usr/local/bin/codex-code-mode-host").let { it.isFile && it.canExecute() }
        GuestSystem.Termux -> TermuxProvisioner.isCodeModeHostInstalled(paths.termux)
    }

    suspend fun teardownActiveSystem(app: Context, clearChannelBState: Boolean) {
        val prefs = RuntimePreferences.get(app)
        val leavingUbuntuChroot = prefs.selectedSystem == GuestSystem.Ubuntu &&
            prefs.selectedEngine == GuestEngine.Chroot
        CodexTerminalManager.closeAllAndWait()
        CodexAppServerHost.shared.resetForSystemSwitch()
        ChannelBRepository.stopGateway(clearState = clearChannelBState)
        if (leavingUbuntuChroot) {
            withContext(Dispatchers.IO) {
                val ubuntuPaths = RuntimePaths(
                    filesDir = app.filesDir,
                    nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
                    systemOverride = GuestSystem.Ubuntu,
                )
                runCatching { ChrootCommand.unmountAll(ubuntuPaths) }
            }
        }
        WorkspaceStore.invalidateCache()
    }

    fun defaultSkeletonSteps(
        system: GuestSystem,
        isSwitching: Boolean,
        repair: Boolean,
    ): List<CodexRuntimeController.SetupStepRecord> = when (system) {
        GuestSystem.Termux -> listOf(
            CodexRuntimeController.SetupStepRecord(
                "termux.preflight",
                tr("检查运行条件与 16B 定位约束", "Checking prerequisites & 16B relocation"),
                status = CodexRuntimeController.StepStatus.Active,
            ),
            CodexRuntimeController.SetupStepRecord("termux.bootstrap", tr("部署 Termux 基础系统", "Installing Termux bootstrap")),
            CodexRuntimeController.SetupStepRecord("termux.toolchain", tr("安装原生工具链 (git / rg / fd / Node)", "Installing native toolchain")),
            CodexRuntimeController.SetupStepRecord("termux.codex", tr("部署 Codex 原生引擎与 Code Mode", "Deploying Codex & Code Mode host")),
            CodexRuntimeController.SetupStepRecord("termux.workspace", tr("初始化独立 ~/.codex 与项目目录", "Preparing isolated ~/.codex")),
            CodexRuntimeController.SetupStepRecord("termux.verify", tr("端到端原生执行自检", "Verifying native execution")),
        )

        GuestSystem.Ubuntu -> listOf(
            CodexRuntimeController.SetupStepRecord(
                "audit",
                tr("校验内置运行包完整性", "Verifying bundled packages"),
                status = CodexRuntimeController.StepStatus.Active,
            ),
            CodexRuntimeController.SetupStepRecord("ubuntu", tr("解压 Ubuntu 24.04 基础环境", "Unpacking Ubuntu 24.04 base")),
            CodexRuntimeController.SetupStepRecord("engine", tr("部署 Codex 引擎与 Code Mode", "Deploying Codex CLI & Code Mode")),
            CodexRuntimeController.SetupStepRecord("configure", tr("配置容器网络与用户工作区", "Configuring container & workspace")),
            CodexRuntimeController.SetupStepRecord(
                "finalize",
                when {
                    repair -> tr("校验并完成无损修复", "Finalizing non-destructive repair")
                    isSwitching -> tr("校验并切换至 Ubuntu 24.04", "Finalizing switch to Ubuntu 24.04")
                    else -> tr("校验运行环境完整性", "Finalizing runtime layout")
                },
            ),
        )
    }

    fun readRuntimeRevision(context: Context): String = runCatching {
        context.assets.open("runtime-revision.txt").bufferedReader().use { it.readText().trim() }
    }.getOrDefault("dev-local-000000")

    fun readApkStamp(context: Context): String = runCatching {
        val pi = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        "${pi.lastUpdateTime}-${pi.longVersionCode}"
    }.getOrDefault("0-0")
}
