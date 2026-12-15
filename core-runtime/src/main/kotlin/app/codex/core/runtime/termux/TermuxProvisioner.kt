package app.codex.core.runtime.termux

import android.content.Context
import android.os.Build
import android.util.Log
import app.codex.core.i18n.tr
import app.codex.core.runtime.RuntimeProvisioner
import app.codex.core.runtime.RuntimeSpaceBudget
import app.codex.core.runtime.ShellQuote
import app.codex.core.runtime.TarExtractor
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Staged, idempotent, dual-channel provisioner for the built-in native Termux system (`<files>/tx/`).
 *
 * Installs the relocated Termux Bionic bootstrap (`app.cdx/files/tx` & `app.cdx/cache/tx`),
 * native packages (`ca-certificates`, `libc++`, `ripgrep`, `git`, `nodejs-lts`), and official
 * `wallentx/codex-termux` (`rust-v0.177.4-termux`) native Android aarch64 Codex binary.
 * NEVER touches `<files>/ubuntu/`.
 */
class TermuxProvisioner(
    private val appContext: Context,
    private val paths: TermuxPaths,
) {
    enum class ProvisionStage(val phaseKey: String) {
        Preflight("termux.preflight"),
        PrebuiltBundle("termux.prebuilt"),
        Bootstrap("termux.bootstrap"),
        Toolchain("termux.toolchain"),
        CodexBinary("termux.codex"),
        Workspace("termux.workspace"),
        Verify("termux.verify"),
    }

    enum class FailureReason {
        UnsupportedDevice,
        InsufficientStorage,
        NetworkMirror,
        ToolchainRelocation,
        EnginePayload,
        VerificationFailed,
    }

    class TermuxProvisionException(
        val stage: ProvisionStage,
        val reason: FailureReason,
        message: String,
        cause: Throwable? = null,
    ) : RuntimeProvisioner.ProvisioningException(message, cause)

    data class MirrorSpec(
        val name: String,
        val url: String,
    )

    private data class CommandResult(
        val exitCode: Int,
        val output: String,
        val timedOut: Boolean = false,
    )

    fun ensureReady(
        revision: String,
        apkStamp: String,
        rebuild: Boolean = false,
        repair: Boolean = false,
        onStep: (RuntimeProvisioner.Step) -> Unit = {},
    ) {
        val mode = when {
            rebuild -> RuntimeProvisioner.InstallMode.Rebuild
            repair || isReady(paths) -> RuntimeProvisioner.InstallMode.Update
            else -> RuntimeProvisioner.InstallMode.FirstInstall
        }
        val expectedStamp = expectedReadyStamp(revision, apkStamp)

        if (!rebuild && !repair && isReady(paths)) {
            val currentStamp = runCatching { paths.readyStampFile.readText().trim() }.getOrNull()
            if (currentStamp == expectedStamp) {
                paths.prepareSkeleton()
                if (!paths.aptConfFile.isFile) {
                    TermuxRelocation.installAptRelocationHook(paths)
                }
                if (hasBundledCodeModeHostAsset() && !isCodeModeHostInstalled(paths)) {
                    installCodeModeHostAssetIfPresent()
                }
                File(paths.projectsRoot, "default").mkdirs()
                return
            }
        }

        val totalSteps = 6
        fun emit(index: Int, label: String, detail: String? = null, sub: Float? = null, key: String? = null) {
            onStep(
                RuntimeProvisioner.Step(
                    label = label,
                    index = index,
                    total = totalSteps,
                    detail = detail,
                    subProgress = sub,
                    mode = mode,
                    phaseKey = key,
                ),
            )
        }

        emit(0, tr("检查 Termux 运行条件", "Checking Termux prerequisites"), tr("验证 ABI、存储空间与 16 字节双重定位约束", "Verifying ABI, storage & 16-byte ELF relocation"), 0.15f, ProvisionStage.Preflight.phaseKey)
        val targetSdk = appContext.applicationInfo.targetSdkVersion
        val cap = TermuxCapability.check(targetSdk, Build.SUPPORTED_ABIS)
        if (!cap.supported) {
            throw TermuxProvisionException(
                stage = ProvisionStage.Preflight,
                reason = FailureReason.UnsupportedDevice,
                message = cap.reason ?: tr("当前设备或构建不支持原生 Termux 系统", "This device or build does not support native Termux"),
            )
        }
        paths.verifyRelocationInvariant()

        // Reclaim leftover temporary download / staging artifacts before measuring free space.
        cleanupStaleScratchFiles()

        val needsFreshRuntime = rebuild || !TermuxBootstrapInstaller.isInstalled(paths) || !hasNativeToolchain(paths)
        checkStorageBudget(freshRuntime = needsFreshRuntime)

        if (rebuild) {
            wipeVolatileTermuxTree()
        } else if (repair) {
            // Non-destructive repair: re-install Codex Termux binary, Code Mode host, missing
            // optional toolchain binaries (node / fd), and APT relocation hook while preserving
            // bootstrap, installed pkg packages, and $HOME user data.
            runCatching { paths.codexStampFile.delete() }
            runCatching { paths.readyStampFile.delete() }
            if (!hasNodeRuntime(paths) || !File(paths.bin, "fd").isFile) {
                runCatching { paths.toolchainStampFile.delete() }
            }
        }
        paths.prepareSkeleton()
        if (TermuxBootstrapInstaller.isInstalled(paths) && (repair || !hasNativeToolchain(paths))) {
            // Self-heal broken 0600/0711 permissions (e.g. from older prebuilt unpacks) BEFORE
            // checking toolchain readiness so Retry immediately repairs without a full reinstall.
            runCatching { TermuxRelocation.normalizePrefixPermissions(paths.prefix) }
            if (repair) {
                runCatching { TermuxRelocation.installAptRelocationHook(paths) }
            }
        }

        // Fast-path: if neither bootstrap nor toolchain is complete, try CI prebuilt single-bundle first.
        var installedFromPrebuilt = false
        if (!TermuxBootstrapInstaller.isInstalled(paths) || !isToolchainReady(paths)) {
            if (!TermuxBootstrapInstaller.isInstalled(paths)) {
                emit(1, tr("检测 Termux 预构建运行包", "Checking prebuilt Termux bundle"), tr("优先尝试预构建通道（失败自动回退镜像源）", "Trying prebuilt channel first (falls back to mirrors)"), 0.05f, ProvisionStage.PrebuiltBundle.phaseKey)
                installedFromPrebuilt = tryInstallPrebuiltBundle { sub, detail ->
                    emit(1, tr("下载并部署 Termux 预构建包", "Downloading prebuilt Termux bundle"), detail, sub, ProvisionStage.PrebuiltBundle.phaseKey)
                }
            }
        }

        if (!installedFromPrebuilt) {
            // Stage 1: Bootstrap (idempotent; auto-upgrades legacy v1 stamps in-place).
            if (!TermuxBootstrapInstaller.isInstalled(paths)) {
                emit(1, tr("下载并安装 Termux 基础系统", "Installing Termux bootstrap"), tr("选择可用镜像下载 bootstrap-aarch64.zip", "Fetching bootstrap-aarch64.zip from mirror"), 0.02f, ProvisionStage.Bootstrap.phaseKey)
                installBootstrapMultiMirror { sub, detail ->
                    emit(1, tr("下载并安装 Termux 基础系统", "Installing Termux bootstrap"), detail, sub, ProvisionStage.Bootstrap.phaseKey)
                }
            } else {
                upgradeBootstrapRelocationIfNeeded { detail ->
                    emit(1, tr("校验并修复 Termux 基础系统", "Verifying Termux bootstrap"), detail, 0.75f, ProvisionStage.Bootstrap.phaseKey)
                }
                emit(1, tr("Termux 基础系统已就绪", "Termux bootstrap ready"), tr("跳过重复下载，继续下一步", "Skipping download, continuing"), 0.99f, ProvisionStage.Bootstrap.phaseKey)
            }

            // Stage 2: Native Node.js + git + ripgrep + fd toolchain (resumable).
            if (!isToolchainReady(paths)) {
                emit(2, tr("安装 Termux 原生工具链", "Installing native Termux toolchain"), tr("安装 ca-certificates、libc++、ripgrep、git 与 Node.js", "Installing ca-certificates, libc++, ripgrep, git & Node.js"), 0.05f, ProvisionStage.Toolchain.phaseKey)
                installNativeToolchain { sub, detail ->
                    emit(2, tr("安装 Termux 原生工具链", "Installing native Termux toolchain"), detail, sub, ProvisionStage.Toolchain.phaseKey)
                }
            } else {
                TermuxRelocation.installAptRelocationHook(paths)
                emit(2, tr("Termux 原生工具链已就绪", "Native toolchain ready"), tr("基础库、git、ripgrep 与 Node.js 已就绪", "Core libs, git, ripgrep & Node.js installed"), 0.99f, ProvisionStage.Toolchain.phaseKey)
            }
        } else {
            emit(2, tr("Termux 原生工具链已就绪", "Native toolchain ready"), tr("已通过预构建包一键部署完成", "Deployed via prebuilt bundle"), 0.99f, ProvisionStage.Toolchain.phaseKey)
        }

        // Stage 3: Native Android Bionic Codex binary (wallentx/codex-termux).
        val codexNeedsInstall = rebuild ||
            !paths.codexBinary.isFile ||
            !paths.codexBinary.canExecute() ||
            readStampValue(paths.codexStampFile) != CODEX_TERMUX_TAG
        if (codexNeedsInstall) {
            emit(
                3,
                tr("部署 Codex Termux 原生引擎", "Installing native Codex binary"),
                tr("下载并校验 wallentx/codex-termux ($CODEX_TERMUX_TAG)", "Downloading & verifying wallentx/codex-termux ($CODEX_TERMUX_TAG)"),
                0.1f,
                ProvisionStage.CodexBinary.phaseKey,
            )
            installCodexTermuxBinary { sub, detail ->
                emit(3, tr("部署 Codex Termux 原生引擎", "Installing native Codex binary"), detail, sub, ProvisionStage.CodexBinary.phaseKey)
            }
        } else {
            if (hasBundledCodeModeHostAsset() && !isCodeModeHostInstalled(paths)) {
                emit(
                    3,
                    tr("补装 Code Mode 运行时", "Deploying Code Mode host"),
                    tr("解压 codex-code-mode-host 静态组件", "Extracting codex-code-mode-host binary"),
                    0.5f,
                    ProvisionStage.CodexBinary.phaseKey,
                )
                installCodeModeHostAssetIfPresent()
            }
            emit(
                3,
                tr("Codex 原生引擎已就绪", "Native Codex binary ready"),
                tr("已锁定 $CODEX_TERMUX_TAG", "Pinned at $CODEX_TERMUX_TAG"),
                0.99f,
                ProvisionStage.CodexBinary.phaseKey,
            )
        }

        // Stage 4: Isolated Termux CODEX_HOME & default project skeleton.
        emit(
            4,
            tr("初始化 Termux Codex 配置与工作区", "Preparing Termux CODEX_HOME & workspace"),
            tr("准备独立 ~/.codex 与默认项目目录", "Setting up isolated ~/.codex and default workspace"),
            0.4f,
            ProvisionStage.Workspace.phaseKey,
        )
        paths.codexHomeDir.mkdirs()
        val configFile = File(paths.codexHomeDir, "config.toml")
        if (!configFile.isFile) {
            configFile.writeText(
                "# Managed by Codex for Android — compatible with upstream openai/codex\n" +
                    "cli_auth_credentials_store = \"file\"\n",
            )
        }
        File(paths.projectsRoot, "default").mkdirs()

        // Stage 5: Real end-to-end execution verification.
        emit(
            5,
            tr("验证 Termux 原生运行环境", "Verifying native Termux runtime"),
            tr("检查 Shell 与 Codex 原生执行能力", "Checking native shell and Codex execution"),
            0.5f,
            ProvisionStage.Verify.phaseKey,
        )
        verifyReady()

        if (!writeStampAtomically(paths.readyStampFile, expectedStamp)) {
            throw TermuxProvisionException(
                stage = ProvisionStage.Verify,
                reason = FailureReason.VerificationFailed,
                message = tr("无法写入 Termux 就绪标记：${paths.readyStampFile.path}", "Failed to write Termux ready stamp: ${paths.readyStampFile.path}"),
            )
        }
        emit(
            5,
            tr("Termux 原生系统已就绪", "Native Termux system ready"),
            tr("原生 Bionic 环境与 Codex 验证通过", "Native Bionic runtime & Codex verified"),
            0.99f,
            ProvisionStage.Verify.phaseKey,
        )
    }

    /**
     * Wipe ONLY volatile Termux system files (`usr/`, `<cache>/tx/`, and stage stamps).
     * Never touches `$HOME/.codex`, `$HOME/projects`, or Ubuntu `<files>/ubuntu/`.
     */
    private fun wipeVolatileTermuxTree() {
        paths.readyStampFile.delete()
        paths.codexStampFile.delete()
        paths.toolchainStampFile.delete()
        paths.stampFile.delete()
        if (paths.prefix.exists()) {
            paths.prefix.deleteRecursively()
        }
        if (paths.cacheRoot.exists()) {
            paths.cacheRoot.deleteRecursively()
        }
    }

    private fun cleanupStaleScratchFiles() {
        paths.root.listFiles { f ->
            f.name.startsWith(".bootstrap-download") ||
                f.name.startsWith(".prebuilt-bundle") ||
                f.name.startsWith(".prefix-stage")
        }?.forEach { runCatching { it.deleteRecursively() } }

        paths.aptArchivesPartialDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        paths.tmp.listFiles { f -> f.name.startsWith("codex-deb-reloc-") }?.forEach {
            runCatching { it.deleteRecursively() }
        }
    }

    private fun checkStorageBudget(freshRuntime: Boolean) {
        val probeDir = paths.filesDir.takeIf { it.exists() } ?: paths.filesDir.parentFile ?: return
        val available = probeDir.usableSpace
        if (available <= 0L) return
        val required = if (freshRuntime) MIN_FRESH_STORAGE_BYTES else MIN_INCREMENTAL_STORAGE_BYTES
        if (available < required) {
            val missing = (required - available).coerceAtLeast(0L)
            throw TermuxProvisionException(
                stage = ProvisionStage.Preflight,
                reason = FailureReason.InsufficientStorage,
                message = tr("存储空间不足：至少需要 ${RuntimeSpaceBudget.megabytes(required)} MB，当前剩余 ${RuntimeSpaceBudget.megabytes(available)} MB，还差 ${RuntimeSpaceBudget.megabytes(missing)} MB。", "Insufficient storage: need ${RuntimeSpaceBudget.megabytes(required)} MB, have ${RuntimeSpaceBudget.megabytes(available)} MB (${RuntimeSpaceBudget.megabytes(missing)} MB short)."),
            )
        }
    }

    /**
     * Ensure an existing bootstrap tree has BOTH `files` and `cache` 16-byte relocations and
     * a valid `$PREFIX/etc/apt/apt.conf`. Self-heals older `v1` installs in-place without
     * re-downloading `bootstrap-aarch64.zip`.
     */
    private fun upgradeBootstrapRelocationIfNeeded(onDetail: (String) -> Unit) {
        val stamp = runCatching { paths.stampFile.readText().trim() }.getOrNull().orEmpty()
        val needsCacheReloc = !stamp.startsWith("v2:") || !paths.aptConfFile.isFile
        if (!needsCacheReloc) {
            paths.prepareSkeleton()
            return
        }
        onDetail(tr("补齐缓存路径 16 字节重定位与 apt.conf…", "Completing 16-byte cache relocation & apt.conf…"))
        paths.prepareSkeleton()
        TermuxRelocation.relocateTree(
            rootDir = paths.prefix,
            pairs = TermuxRelocation.pairsFor(paths),
        )
        TermuxRelocation.installAptRelocationHook(paths)
        val newStamp = "v2:upgraded:${paths.targetMarker()}:${paths.targetCacheMarker()}"
        writeStampAtomically(paths.stampFile, newStamp)
    }

    /**
     * Try the CI prebuilt single-bundle fast path (`termux-pi-aarch64.tar.gz` + `.sha256`).
     *
     * Returns `true` if installed and verified completely, or `false` to fall back seamlessly
     * to the staged online `apt` path (e.g. if the release asset is not published yet or unreachable).
     */
    private fun tryInstallPrebuiltBundle(onProgress: (Float, String) -> Unit): Boolean {
        val mirrors = orderedPrebuiltBundleMirrors()
        val tempTar = File(paths.root, ".prebuilt-bundle.tar.gz.part")
        val stageRoot = File(paths.root, ".prefix-stage")

        try {
            for ((idx, mirror) in mirrors.withIndex()) {
                val shaUrl = "${mirror.url}.sha256"
                onProgress(0.06f + idx * 0.02f, tr("探测预构建包（${mirror.name}）…", "Probing prebuilt bundle (${mirror.name})…"))
                val expectedSha = fetchSmallText(shaUrl, connectTimeoutMs = PROBE_CONNECT_TIMEOUT_MS, readTimeoutMs = PROBE_READ_TIMEOUT_MS)
                    ?.trim()
                    ?.split(Regex("\\s+"))
                    ?.firstOrNull()
                    ?.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' } }
                    ?: continue

                Log.i(TAG, "Found prebuilt Termux bundle via ${mirror.name}, sha256=${expectedSha.take(12)}")
                try {
                    downloadWithRedirects(mirror.url, tempTar) { bytesRead, contentLength ->
                        if (contentLength > 0L) {
                            val dlFrac = (bytesRead.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                            val mbDone = bytesRead / (1024f * 1024f)
                            val mbTotal = contentLength / (1024f * 1024f)
                            onProgress(
                                0.12f + dlFrac * 0.55f,
                                tr(String.format(Locale.US, "下载预构建包（%s）：%.1f / %.1f MB", mirror.name, mbDone, mbTotal), String.format(Locale.US, "Downloading bundle (%s): %.1f / %.1f MB", mirror.name, mbDone, mbTotal)),
                            )
                        } else {
                            val mbDone = bytesRead / (1024f * 1024f)
                            onProgress(
                                0.35f,
                                tr(String.format(Locale.US, "下载预构建包（%s）：已接收 %.1f MB", mirror.name, mbDone), String.format(Locale.US, "Downloading bundle (%s): %.1f MB", mirror.name, mbDone)),
                            )
                        }
                    }

                    onProgress(0.70f, tr("校验预构建包 SHA-256…", "Verifying bundle SHA-256…"))
                    val actualSha = sha256OfFile(tempTar)
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        Log.w(TAG, "Prebuilt bundle SHA-256 mismatch from ${mirror.name}: expected $expectedSha got $actualSha")
                        tempTar.delete()
                        continue
                    }

                    onProgress(0.78f, tr("解压预构建运行包到暂存区…", "Extracting prebuilt bundle…"))
                    if (stageRoot.exists()) stageRoot.deleteRecursively()
                    stageRoot.mkdirs()
                    FileInputStream(tempTar).buffered(64 * 1024).use { stream ->
                        TarExtractor(stageRoot).extractGzip(stream)
                    }

                    val stagedUsr = File(stageRoot, "usr").takeIf { it.isDirectory } ?: stageRoot
                    val stagedBash = File(stagedUsr, "bin/bash")
                    val stagedNode = File(stagedUsr, "bin/node")
                    if (!stagedBash.exists() || !stagedNode.exists()) {
                        Log.w(TAG, "Prebuilt bundle missing bin/bash or bin/node; falling back to online apt")
                        stageRoot.deleteRecursively()
                        return false
                    }

                    onProgress(0.90f, tr("切换并配置 Termux 前缀…", "Activating Termux prefix…"))
                    if (paths.prefix.exists() && !paths.prefix.deleteRecursively()) {
                        throw IOException(tr("无法清理旧的 Termux 前缀目录：${paths.prefix.path}", "Failed to clear old Termux prefix: ${paths.prefix.path}"))
                    }
                    moveOrCopyTreePreservingLinks(stagedUsr, paths.prefix)
                    paths.prepareSkeleton()
                    // Normalize all directory/binary/shared-lib modes (heals 0700/0600/0711 quirks).
                    TermuxRelocation.normalizePrefixPermissions(paths.prefix)
                    if (!hasNativeToolchain(paths)) {
                        Log.w(TAG, "Prebuilt bundle bin/node is still not executable after permission normalization")
                        return false
                    }
                    // Write explicit apt.conf & auto-relocation hook for the current package paths.
                    TermuxRelocation.installAptRelocationHook(paths)

                    writeStampAtomically(paths.stampFile, "v2:prebuilt:$actualSha")
                    writeStampAtomically(paths.toolchainStampFile, "v2:prebuilt:$actualSha")
                    onProgress(0.99f, tr("预构建 Termux 运行包部署完成", "Prebuilt Termux bundle ready"))
                    return true
                } catch (e: Throwable) {
                    Log.w(TAG, "Prebuilt bundle attempt failed on ${mirror.name}: ${e.message}")
                    tempTar.delete()
                    stageRoot.deleteRecursively()
                }
            }
        } finally {
            runCatching { tempTar.delete() }
            runCatching { if (stageRoot.exists()) stageRoot.deleteRecursively() }
        }
        return false
    }

    private fun installBootstrapMultiMirror(onProgress: (Float, String) -> Unit) {
        val mirrors = orderedBootstrapMirrors()
        val tempZip = File(paths.root, ".bootstrap-download.zip.part")
        val errors = mutableListOf<String>()
        var downloaded = false

        try {
            for ((idx, mirror) in mirrors.withIndex()) {
                val mirrorLabel = "${mirror.name} (${idx + 1}/${mirrors.size})"
                onProgress(0.05f, tr("正在连接 $mirrorLabel…", "Connecting to $mirrorLabel…"))
                try {
                    downloadWithRedirects(mirror.url, tempZip) { bytesRead, contentLength ->
                        if (contentLength > 0L) {
                            val dlFrac = (bytesRead.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                            val mbDone = bytesRead / (1024f * 1024f)
                            val mbTotal = contentLength / (1024f * 1024f)
                            onProgress(
                                0.05f + dlFrac * 0.55f,
                                tr(String.format(Locale.US, "下载 %s：%.1f / %.1f MB", mirror.name, mbDone, mbTotal), String.format(Locale.US, "Downloading %s: %.1f / %.1f MB", mirror.name, mbDone, mbTotal)),
                            )
                        } else {
                            val mbDone = bytesRead / (1024f * 1024f)
                            onProgress(
                                0.25f,
                                tr(String.format(Locale.US, "下载 %s：已接收 %.1f MB", mirror.name, mbDone), String.format(Locale.US, "Downloading %s: %.1f MB", mirror.name, mbDone)),
                            )
                        }
                    }
                    if (tempZip.length() < MIN_BOOTSTRAP_BYTES) {
                        throw IOException(tr("下载文件过小（${tempZip.length()} 字节）", "Downloaded archive too small (${tempZip.length()} B)"))
                    }
                    if (!hasZipMagic(tempZip)) {
                        throw IOException(tr("下载内容不是有效的 ZIP 归档", "Downloaded file is not a valid ZIP archive"))
                    }
                    downloaded = true
                    break
                } catch (e: Throwable) {
                    val msg = "${mirror.name}: ${e.message ?: e::class.java.simpleName}"
                    Log.w(TAG, "Termux bootstrap mirror failed: $msg")
                    errors += msg
                    tempZip.delete()
                }
            }

            if (!downloaded) {
                throw TermuxProvisionException(
                    stage = ProvisionStage.Bootstrap,
                    reason = FailureReason.NetworkMirror,
                    message = tr("所有 Termux 引导包镜像均下载失败：\n", "All Termux bootstrap mirrors failed:\n") + errors.joinToString("\n"),
                )
            }

            try {
                FileInputStream(tempZip).buffered(64 * 1024).use { stream ->
                    TermuxBootstrapInstaller.installFromZipStream(
                        paths = paths,
                        zipStream = stream,
                        onProgress = { progress ->
                            val mapped = 0.60f + progress.fraction.coerceIn(0f, 1f) * 0.38f
                            onProgress(mapped, progress.detail)
                        },
                    )
                }
            } catch (e: Throwable) {
                throw TermuxProvisionException(
                    stage = ProvisionStage.Bootstrap,
                    reason = FailureReason.ToolchainRelocation,
                    message = tr("解压或重定位 Termux 基础系统失败：${e.message ?: e::class.java.simpleName}", "Failed to extract/relocate Termux bootstrap: ${e.message ?: e::class.java.simpleName}"),
                    cause = e,
                )
            }
        } finally {
            runCatching { tempZip.delete() }
        }
    }

    private fun installNativeToolchain(onProgress: (Float, String) -> Unit) {
        paths.prepareSkeleton()
        // Always write explicit apt.conf (pointing Dir::Cache to app.pi/cache/tmx/apt) BEFORE
        // invoking apt-get, and temporarily remove pre-install hook while we batch-relocate debs.
        TermuxRelocation.writeAptConf(paths)
        paths.aptHookConf.delete()
        // Clean stale partial downloads so a retry never chokes on truncated .deb files.
        paths.aptArchivesPartialDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }

        val mirrors = orderedAptMirrors()
        val mirrorErrors = mutableListOf<String>()
        var activeMirror: MirrorSpec? = null

        for ((idx, mirror) in mirrors.withIndex()) {
            onProgress(0.08f + idx * 0.03f, tr("同步软件源索引：${mirror.name}…", "Updating apt index: ${mirror.name}…"))
            writeSourcesList(mirror.url)
            val upd = runTermuxShell(
                "apt-get update -o Acquire::Retries=2 -o Acquire::http::Timeout=25 -o Acquire::https::Timeout=25",
                timeoutMs = 120_000L,
            )
            if (upd.exitCode == 0) {
                activeMirror = mirror
                break
            }
            val detail = "${mirror.name}: exit ${upd.exitCode} ${upd.output.takeLast(240).trim()}"
            Log.w(TAG, "Termux apt mirror failed: $detail")
            mirrorErrors += detail
        }

        if (activeMirror == null) {
            throw TermuxProvisionException(
                stage = ProvisionStage.Toolchain,
                reason = FailureReason.NetworkMirror,
                message = tr("所有 Termux 软件源镜像同步失败：\n", "All Termux apt mirrors failed:\n") + mirrorErrors.joinToString("\n"),
            )
        }

        onProgress(0.25f, tr("正在从 ${activeMirror.name} 下载原生工具链…", "Downloading native toolchain from ${activeMirror.name}…"))
        val chosenPackages = downloadToolchainPackages()

        val debs = paths.aptArchivesDir
            .listFiles { file -> file.isFile && file.name.endsWith(".deb") }
            ?.sortedBy { it.name }
            .orEmpty()
        if (debs.isEmpty()) {
            if (paths.nodeBinary.isFile) {
                TermuxRelocation.normalizePrefixPermissions(paths.prefix)
                if (hasNativeToolchain(paths)) {
                    onProgress(0.96f, tr("配置 apt 自动重定位钩子…", "Installing apt relocation hook…"))
                    TermuxRelocation.installAptRelocationHook(paths)
                    writeStampAtomically(paths.toolchainStampFile, "v2:apt:${chosenPackages.joinToString(",")}")
                    return
                }
            }
            throw TermuxProvisionException(
                stage = ProvisionStage.Toolchain,
                reason = FailureReason.NetworkMirror,
                message = tr("apt 未下载到任何 .deb 安装包（${paths.aptArchivesDir.path}）", "apt downloaded zero .deb archives into ${paths.aptArchivesDir.path}"),
            )
        }

        val pairs = TermuxRelocation.pairsFor(paths)
        val workRoot = File(paths.tmp, "codex-deb-reloc-${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            for ((index, deb) in debs.withIndex()) {
                val frac = 0.50f + (index.toFloat() / debs.size.toFloat()) * 0.30f
                onProgress(frac, tr("重定位安装包 (${index + 1}/${debs.size})：${deb.nameWithoutExtension.take(36)}", "Relocating package (${index + 1}/${debs.size}): ${deb.nameWithoutExtension.take(36)}"))
                relocateSingleDeb(deb, workRoot, pairs)
            }
        } finally {
            runCatching { workRoot.deleteRecursively() }
        }

        onProgress(0.84f, tr("正在安装已重定位的原生工具链…", "Installing relocated native packages…"))
        // Repacking with `dpkg-deb -Znone -b` changes every .deb's file size and SHA256 relative
        // to the upstream `Packages` index, so `apt-get install --no-download` always rejects the
        // relocated archives with "Unable to fetch some archives". Install the relocated .deb
        // files directly via `dpkg -i` (which unpacks all archives together, then configures in
        // dependency order without validating remote index hashes).
        val installCmd = buildOfflineDebInstallCommand(debs)
        val installRes = runTermuxShell(installCmd, timeoutMs = 240_000L)
        if (installRes.exitCode != 0) {
            throw TermuxProvisionException(
                stage = ProvisionStage.Toolchain,
                reason = FailureReason.ToolchainRelocation,
                message = tr("安装 Termux 工具链失败（exit ${installRes.exitCode}）：${installRes.output.takeLast(600).trim()}", "Failed to install Termux toolchain (exit ${installRes.exitCode}): ${installRes.output.takeLast(600).trim()}"),
            )
        }

        paths.aptArchivesDir.listFiles { f -> f.isFile && f.name.endsWith(".deb") }?.forEach {
            runCatching { it.delete() }
        }

        onProgress(0.94f, tr("校验并规范工具链执行权限…", "Normalizing toolchain permissions…"))
        TermuxRelocation.normalizePrefixPermissions(paths.prefix)

        onProgress(0.96f, tr("配置 apt 自动重定位钩子…", "Installing apt relocation hook…"))
        TermuxRelocation.installAptRelocationHook(paths)
        writeStampAtomically(paths.toolchainStampFile, "v2:apt:${chosenPackages.joinToString(",")}")
    }

    private fun downloadToolchainPackages(): List<String> {
        val candidates = listOf(
            listOf("ca-certificates", "libc++", "ripgrep", "git", "fd", "nodejs-lts"),
            listOf("ca-certificates", "libc++", "ripgrep", "git", "nodejs-lts"),
            listOf("ca-certificates", "libc++", "ripgrep", "git", "nodejs"),
            listOf("ca-certificates", "libc++", "ripgrep", "git"),
        )
        var lastError = ""
        for (pkgs in candidates) {
            clearCachedDebArchives()
            val cmd = "DEBIAN_FRONTEND=noninteractive apt-get install -y -d " +
                "-o Acquire::Retries=2 -o Acquire::http::Timeout=30 -o Acquire::https::Timeout=30 " +
                pkgs.joinToString(" ")
            val res = runTermuxShell(cmd, timeoutMs = 300_000L)
            if (res.exitCode == 0) {
                return pkgs
            }
            lastError = "pkgs=${pkgs.joinToString(",")}: exit=${res.exitCode} ${res.output.takeLast(320).trim()}"
            Log.w(TAG, "Termux apt download candidate failed: $lastError")
        }
        val reason = if (lastError.contains("Permission denied", ignoreCase = true) ||
            lastError.contains("dpkg", ignoreCase = true)
        ) {
            FailureReason.ToolchainRelocation
        } else {
            FailureReason.NetworkMirror
        }
        throw TermuxProvisionException(
            stage = ProvisionStage.Toolchain,
            reason = reason,
            message = tr("下载 Termux 工具链失败：$lastError", "Failed to download Termux toolchain: $lastError"),
        )
    }

    private fun clearCachedDebArchives() {
        paths.aptArchivesDir.listFiles { f -> f.isFile && f.name.endsWith(".deb") }?.forEach {
            runCatching { it.delete() }
        }
        paths.aptArchivesPartialDir.listFiles()?.forEach {
            runCatching { it.deleteRecursively() }
        }
    }

    private fun relocateSingleDeb(
        deb: File,
        workRoot: File,
        pairs: List<TermuxRelocation.ReplacementPair>,
    ) {
        val pkgDir = File(workRoot, "pkg")
        val outDeb = File(workRoot, "out.deb")
        if (pkgDir.exists()) pkgDir.deleteRecursively()
        if (outDeb.exists()) outDeb.delete()

        val debPath = TermuxPaths.normalizeAndroidDataPath(deb.path)
        val pkgPath = TermuxPaths.normalizeAndroidDataPath(pkgDir.path)
        val outPath = TermuxPaths.normalizeAndroidDataPath(outDeb.path)

        val unpackRes = runTermuxShell(
            "dpkg-deb -R ${ShellQuote.quote(debPath)} ${ShellQuote.quote(pkgPath)}",
            timeoutMs = 90_000L,
        )
        if (unpackRes.exitCode != 0) {
            // Delete corrupt .deb so the next retry downloads a fresh copy instead of repeating the failure.
            runCatching { deb.delete() }
            throw TermuxProvisionException(
                stage = ProvisionStage.Toolchain,
                reason = FailureReason.ToolchainRelocation,
                message = tr("解包 ${deb.name} 失败（exit ${unpackRes.exitCode}）：${unpackRes.output.takeLast(300).trim()}", "Failed to unpack ${deb.name} (exit ${unpackRes.exitCode}): ${unpackRes.output.takeLast(300).trim()}"),
            )
        }

        TermuxRelocation.relocateDebTree(pkgDir, pairs)

        val repackRes = runTermuxShell(
            "dpkg-deb -Znone -b ${ShellQuote.quote(pkgPath)} ${ShellQuote.quote(outPath)}",
            timeoutMs = 90_000L,
        )
        if (repackRes.exitCode != 0) {
            throw TermuxProvisionException(
                stage = ProvisionStage.Toolchain,
                reason = FailureReason.ToolchainRelocation,
                message = tr("重打包 ${deb.name} 失败（exit ${repackRes.exitCode}）：${repackRes.output.takeLast(300).trim()}", "Failed to repack ${deb.name} (exit ${repackRes.exitCode}): ${repackRes.output.takeLast(300).trim()}"),
            )
        }

        if (!outDeb.renameTo(deb)) {
            outDeb.copyTo(deb, overwrite = true)
            outDeb.delete()
        }
        pkgDir.deleteRecursively()
    }

    private fun installCodexTermuxBinary(onProgress: (Float, String) -> Unit) {
        val tempTar = File(paths.root, ".codex-termux-download.tar.gz")
        val staging = File(paths.root, ".codex-termux-stage")
        val mirrors = orderedCodexTermuxMirrors()
        val errors = mutableListOf<String>()
        var downloaded = false

        try {
            for ((idx, mirror) in mirrors.withIndex()) {
                tempTar.delete()
                onProgress(
                    0.05f + idx * 0.04f,
                    tr("连接 ${mirror.name} 下载 Codex…", "Connecting to ${mirror.name} for Codex…"),
                )
                try {
                    downloadWithRedirects(
                        startUrl = mirror.url,
                        targetFile = tempTar,
                    ) { read, total ->
                        val frac = if (total > 0L) (0.10f + 0.65f * (read.toFloat() / total.toFloat())).coerceIn(0.10f, 0.75f) else 0.40f
                        val mbDone = read / (1024.0 * 1024.0)
                        val detail = if (total > 0L) {
                            val mbTotal = total / (1024.0 * 1024.0)
                            tr(
                                String.format(Locale.US, "下载 Codex（%s）：%.1f / %.1f MB", mirror.name, mbDone, mbTotal),
                                String.format(Locale.US, "Downloading Codex (%s): %.1f / %.1f MB", mirror.name, mbDone, mbTotal),
                            )
                        } else {
                            tr(
                                String.format(Locale.US, "下载 Codex（%s）：已接收 %.1f MB", mirror.name, mbDone),
                                String.format(Locale.US, "Downloading Codex (%s): %.1f MB received", mirror.name, mbDone),
                            )
                        }
                        onProgress(frac, detail)
                    }
                    onProgress(0.78f, tr("校验 Codex SHA-256 完整性…", "Verifying Codex SHA-256 checksum…"))
                    val actualSha = sha256OfFile(tempTar)
                    if (!actualSha.equals(CODEX_TERMUX_SHA256, ignoreCase = true)) {
                        throw IOException("SHA-256 mismatch: expected=$CODEX_TERMUX_SHA256 actual=$actualSha")
                    }
                    downloaded = true
                    break
                } catch (e: Exception) {
                    val msg = "${mirror.name}: ${e.message ?: e::class.java.simpleName}"
                    Log.w(TAG, "Codex Termux download mirror failed: $msg")
                    errors += msg
                }
            }

            if (!downloaded) {
                throw TermuxProvisionException(
                    stage = ProvisionStage.CodexBinary,
                    reason = FailureReason.NetworkMirror,
                    message = tr(
                        "所有 Codex Termux 镜像均下载失败：\n${errors.joinToString("\n")}",
                        "All Codex Termux download mirrors failed:\n${errors.joinToString("\n")}",
                    ),
                )
            }

            onProgress(0.85f, tr("解压原生 Codex 二进制…", "Extracting native Codex binary…"))
            if (staging.exists()) staging.deleteRecursively()
            staging.mkdirs()
            FileInputStream(tempTar).use { raw ->
                BufferedInputStream(raw, 64 * 1024).use { stream ->
                    TarExtractor(staging).extractGzip(stream)
                }
            }
            val binary = staging.walkTopDown()
                .filter { it.isFile && (it.name == "codex" || it.name.startsWith("codex-")) }
                .maxByOrNull { it.length() }
                ?: throw TermuxProvisionException(
                    stage = ProvisionStage.CodexBinary,
                    reason = FailureReason.EnginePayload,
                    message = tr("归档中未找到 codex 可执行文件", "codex executable not found in archive"),
                )

            paths.bin.mkdirs()
            val tmpDest = File(paths.bin, ".codex.new")
            binary.copyTo(tmpDest, overwrite = true)
            TermuxRelocation.setPosixMode(tmpDest, "rwxr-xr-x", executable = true)
            if (!tmpDest.renameTo(paths.codexBinary)) {
                tmpDest.copyTo(paths.codexBinary, overwrite = true)
                tmpDest.delete()
                TermuxRelocation.setPosixMode(paths.codexBinary, "rwxr-xr-x", executable = true)
            }
            installCodeModeHostAssetIfPresent()
            writeStampAtomically(paths.codexStampFile, CODEX_TERMUX_TAG)
            onProgress(0.99f, tr("Codex 原生引擎部署完成", "Native Codex binary installed"))
        } finally {
            runCatching { tempTar.delete() }
            runCatching { staging.deleteRecursively() }
        }
    }

    /**
     * Move [sourceDir] into [targetDir], falling back to a symlink- and POSIX-mode-preserving
     * recursive copy (never Kotlin `copyRecursively`, which dereferences symlinks and drops modes).
     */

    private fun hasBundledCodeModeHostAsset(): Boolean = runCatching {
        appContext.assets.open("runtime/codex-code-mode-host.tgz").close()
        true
    }.getOrDefault(false)

    private fun installCodeModeHostAssetIfPresent() {
        val assetPath = "runtime/codex-code-mode-host.tgz"
        if (!hasBundledCodeModeHostAsset()) return
        val hostStage = File(paths.root, ".code-mode-host-stage")
        try {
            if (hostStage.exists()) hostStage.deleteRecursively()
            hostStage.mkdirs()
            appContext.assets.open(assetPath).use { raw ->
                BufferedInputStream(raw, 64 * 1024).use { stream ->
                    TarExtractor(hostStage).extractGzip(stream)
                }
            }
            val bin = hostStage.walkTopDown()
                .filter { it.isFile && (it.name == "codex-code-mode-host" || it.name.startsWith("codex-code-mode-host-")) }
                .maxByOrNull { it.length() } ?: return
            val dest = File(paths.bin, "codex-code-mode-host")
            val tmp = File(paths.bin, ".codex-code-mode-host.new")
            bin.copyTo(tmp, overwrite = true)
            TermuxRelocation.setPosixMode(tmp, "rwxr-xr-x", executable = true)
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
                TermuxRelocation.setPosixMode(dest, "rwxr-xr-x", executable = true)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Optional codex-code-mode-host deploy skipped: ${e.message}")
        } finally {
            runCatching { hostStage.deleteRecursively() }
        }
    }

    private fun moveOrCopyTreePreservingLinks(sourceDir: File, targetDir: File) {
        if (sourceDir.renameTo(targetDir)) return
        val moved = runCatching {
            Files.move(sourceDir.toPath(), targetDir.toPath(), StandardCopyOption.REPLACE_EXISTING)
            true
        }.getOrDefault(false)
        if (moved) return

        copyTreePreservingLinks(sourceDir, targetDir)
    }

    private fun copyTreePreservingLinks(sourceDir: File, targetDir: File) {
        targetDir.mkdirs()
        TermuxRelocation.setPosixMode(targetDir, "rwxr-xr-x", executable = true)
        val children = sourceDir.listFiles() ?: return
        for (child in children) {
            val srcPath = child.toPath()
            val dstFile = File(targetDir, child.name)
            val dstPath = dstFile.toPath()
            if (Files.isSymbolicLink(srcPath)) {
                val linkTarget = Files.readSymbolicLink(srcPath)
                if (Files.exists(dstPath, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(dstPath)) {
                    Files.delete(dstPath)
                }
                Files.createSymbolicLink(dstPath, linkTarget)
            } else if (Files.isDirectory(srcPath, LinkOption.NOFOLLOW_LINKS)) {
                copyTreePreservingLinks(child, dstFile)
            } else if (Files.isRegularFile(srcPath, LinkOption.NOFOLLOW_LINKS)) {
                Files.copy(
                    srcPath,
                    dstPath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.COPY_ATTRIBUTES,
                )
            }
        }
    }

    private fun verifyReady() {
        val shellCheck = TermuxBootstrapInstaller.verify(paths)
        if (!shellCheck.ok) {
            throw TermuxProvisionException(
                stage = ProvisionStage.Verify,
                reason = FailureReason.VerificationFailed,
                message = shellCheck.detail,
            )
        }
        val codexCheck = runTermuxShell("codex --version", timeoutMs = 20_000L)
        if (codexCheck.exitCode != 0 || codexCheck.output.isBlank()) {
            throw TermuxProvisionException(
                stage = ProvisionStage.Verify,
                reason = FailureReason.VerificationFailed,
                message = tr(
                    "Termux 原生 Codex 自检失败（exit ${codexCheck.exitCode}）：${codexCheck.output.take(240)}",
                    "Termux native Codex self-check failed (exit ${codexCheck.exitCode}): ${codexCheck.output.take(240)}",
                ),
            )
        }
    }

    private fun writeSourcesList(mirrorUrl: String) {
        paths.aptSourcesList.parentFile?.mkdirs()
        paths.aptSourcesList.writeText("deb $mirrorUrl stable main\n")
        val listDir = paths.aptSourcesListDir
        if (listDir.isDirectory) {
            listDir.listFiles { f -> f.isFile && f.name.endsWith(".list") }?.forEach {
                runCatching { it.delete() }
            }
        }
    }

    private fun writeStampAtomically(target: File, content: String): Boolean {
        return runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content + "\n")
            if (!tmp.renameTo(target)) {
                target.writeText(content + "\n")
                tmp.delete()
            }
            true
        }.getOrDefault(false)
    }

    private fun runTermuxShell(command: String, timeoutMs: Long): CommandResult {
        val argv = TermuxEnvironment.buildShellCommand(paths, "umask 0022\n$command")
        val builder = TermuxEnvironment.configureProcessBuilder(
            ProcessBuilder(argv).redirectErrorStream(true),
            paths,
            cwd = paths.home,
        )
        val proc = builder.start()
        val outBuf = StringBuilder()
        val readerThread = Thread {
            runCatching {
                proc.inputStream.bufferedReader().use { reader ->
                    val buf = CharArray(4096)
                    while (true) {
                        val n = reader.read(buf)
                        if (n < 0) break
                        if (outBuf.length < MAX_CAPTURED_OUTPUT) {
                            outBuf.append(buf, 0, n)
                        }
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            proc.destroyForcibly()
            runCatching { proc.inputStream.close() }
            runCatching { proc.outputStream.close() }
            readerThread.join(1000L)
            return CommandResult(exitCode = -1, output = outBuf.toString(), timedOut = true)
        }
        runCatching { proc.outputStream.close() }
        readerThread.join(2000L)
        return CommandResult(exitCode = proc.exitValue(), output = outBuf.toString())
    }

    private fun fetchSmallText(
        startUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): String? {
        return runCatching {
            var currentUrl = startUrl
            var redirects = 0
            while (redirects < MAX_REDIRECTS) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "CodexAndroid-TermuxProvisioner/1.0")
                    setRequestProperty("Accept", "text/plain, */*")
                }
                try {
                    val code = conn.responseCode
                    if (code in 301..308 && code != 304) {
                        val location = conn.getHeaderField("Location") ?: return null
                        currentUrl = URL(URL(currentUrl), location).toString()
                        redirects++
                        continue
                    }
                    if (code !in 200..299) return null
                    return conn.inputStream.bufferedReader().use { it.readText().take(4096) }
                } finally {
                    conn.disconnect()
                }
            }
            null
        }.getOrNull()
    }

    private fun downloadWithRedirects(
        startUrl: String,
        targetFile: File,
        onBytes: (read: Long, total: Long) -> Unit,
    ) {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "CodexAndroid-TermuxProvisioner/1.0")
                setRequestProperty("Accept", "*/*")
            }
            try {
                val code = conn.responseCode
                if (code in 301..308 && code != 304) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IOException("HTTP $code without Location header")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IOException("HTTP $code")
                }
                val contentLength = conn.contentLengthLong
                targetFile.parentFile?.mkdirs()
                var totalRead = 0L
                var lastReportMs = 0L
                val buf = ByteArray(32 * 1024)
                conn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            totalRead += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 200L) {
                                lastReportMs = now
                                onBytes(totalRead, contentLength)
                            }
                        }
                        output.flush()
                    }
                }
                onBytes(totalRead, contentLength)
                return
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many HTTP redirects (> $MAX_REDIRECTS)")
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hasZipMagic(file: File): Boolean {
        if (file.length() < 4L) return false
        val header = ByteArray(4)
        FileInputStream(file).use { input ->
            if (input.read(header) < 4) return false
        }
        return header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
    }

    companion object {
        /**
         * Build the offline install command for relocated `.deb` archives.
         *
         * Must invoke `dpkg -i` directly rather than `apt-get install --no-download`: repacking
         * relocated `.deb` files alters their byte size and SHA256, which causes `apt-get` to
         * reject them against the remote `Packages` index.
         */
        internal fun buildOfflineDebInstallCommand(debFiles: List<File>): String {
            require(debFiles.isNotEmpty()) { "debFiles must not be empty" }
            val quotedPaths = debFiles.joinToString(" ") { deb ->
                ShellQuote.quote(TermuxPaths.normalizeAndroidDataPath(deb.path))
            }
            return "DEBIAN_FRONTEND=noninteractive dpkg --force-confdef --force-confnew -i $quotedPaths && " +
                "DEBIAN_FRONTEND=noninteractive dpkg --configure -a"
        }

        private const val TAG = "TermuxProvisioner"
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 90_000
        private const val PROBE_CONNECT_TIMEOUT_MS = 6_000
        private const val PROBE_READ_TIMEOUT_MS = 8_000
        private const val MAX_REDIRECTS = 6
        private const val MIN_BOOTSTRAP_BYTES = 5L * 1024 * 1024
        private const val MIN_FRESH_STORAGE_BYTES = 320L * 1024 * 1024
        private const val MIN_INCREMENTAL_STORAGE_BYTES = 96L * 1024 * 1024
        private const val MAX_CAPTURED_OUTPUT = 64 * 1024

        private const val GITHUB_BOOTSTRAP_URL =
            TermuxBootstrapInstaller.DEFAULT_BOOTSTRAP_URL

        const val CODEX_TERMUX_TAG: String = "rust-v0.177.4-termux"
        const val CODEX_TERMUX_URL: String =
            "https://github.com/wallentx/codex-termux/releases/download/$CODEX_TERMUX_TAG/codex-aarch64-linux-android.tar.gz"
        const val CODEX_TERMUX_SHA256: String =
            "0c83e621c0851ce5c09fbc2e5bebf905467fc6e1dc9a812677439c0a9d3b6a76"

        /** CI prebuilt single-bundle release asset (pre-relocated for `app.cdx`). */
        const val PREBUILT_BUNDLE_URL: String =
            "https://github.com/heikeyangle-code/codex-mobile/releases/download/termux-runtime-latest/termux-codex-aarch64.tar.gz"

        val CODEX_TERMUX_MIRRORS_GLOBAL: List<MirrorSpec> = listOf(
            MirrorSpec("GitHub Release", CODEX_TERMUX_URL),
            MirrorSpec("GHFast Mirror", "https://ghfast.top/$CODEX_TERMUX_URL"),
            MirrorSpec("GH-Proxy Mirror", "https://gh-proxy.com/$CODEX_TERMUX_URL"),
        )

        val CODEX_TERMUX_MIRRORS_CN: List<MirrorSpec> = listOf(
            MirrorSpec("GHFast", "https://ghfast.top/$CODEX_TERMUX_URL"),
            MirrorSpec("GH-Proxy", "https://gh-proxy.com/$CODEX_TERMUX_URL"),
            MirrorSpec("GitHub", CODEX_TERMUX_URL),
        )

        val PREBUILT_MIRRORS_GLOBAL: List<MirrorSpec> = listOf(
            MirrorSpec("GitHub Release", PREBUILT_BUNDLE_URL),
            MirrorSpec("GHFast Mirror", "https://ghfast.top/$PREBUILT_BUNDLE_URL"),
            MirrorSpec("GH-Proxy Mirror", "https://gh-proxy.com/$PREBUILT_BUNDLE_URL"),
        )

        val PREBUILT_MIRRORS_CN: List<MirrorSpec> = listOf(
            MirrorSpec("GHFast", "https://ghfast.top/$PREBUILT_BUNDLE_URL"),
            MirrorSpec("GH-Proxy", "https://gh-proxy.com/$PREBUILT_BUNDLE_URL"),
            MirrorSpec("GitHub", PREBUILT_BUNDLE_URL),
        )

        val BOOTSTRAP_MIRRORS_GLOBAL: List<MirrorSpec> = listOf(
            MirrorSpec("GitHub Official", GITHUB_BOOTSTRAP_URL),
            MirrorSpec("GHFast Mirror", "https://ghfast.top/$GITHUB_BOOTSTRAP_URL"),
            MirrorSpec("GH-Proxy Mirror", "https://gh-proxy.com/$GITHUB_BOOTSTRAP_URL"),
            MirrorSpec("GHProxy Mirror", "https://mirror.ghproxy.com/$GITHUB_BOOTSTRAP_URL"),
        )

        val BOOTSTRAP_MIRRORS_CN: List<MirrorSpec> = listOf(
            MirrorSpec("GHFast", "https://ghfast.top/$GITHUB_BOOTSTRAP_URL"),
            MirrorSpec("GH-Proxy", "https://gh-proxy.com/$GITHUB_BOOTSTRAP_URL"),
            MirrorSpec("GHProxy", "https://mirror.ghproxy.com/$GITHUB_BOOTSTRAP_URL"),
            MirrorSpec("GitHub", GITHUB_BOOTSTRAP_URL),
        )

        val APT_MIRRORS_GLOBAL: List<MirrorSpec> = listOf(
            MirrorSpec("Termux Official CDN", "https://packages-cf.termux.dev/apt/termux-main"),
            MirrorSpec("Tsinghua TUNA", "https://mirrors.tuna.tsinghua.edu.cn/termux/apt/termux-main"),
            MirrorSpec("USTC Mirror", "https://mirrors.ustc.edu.cn/termux/apt/termux-main"),
            MirrorSpec("BFSU Mirror", "https://mirrors.bfsu.edu.cn/termux/apt/termux-main"),
        )

        val APT_MIRRORS_CN: List<MirrorSpec> = listOf(
            MirrorSpec("TUNA", "https://mirrors.tuna.tsinghua.edu.cn/termux/apt/termux-main"),
            MirrorSpec("USTC", "https://mirrors.ustc.edu.cn/termux/apt/termux-main"),
            MirrorSpec("BFSU", "https://mirrors.bfsu.edu.cn/termux/apt/termux-main"),
            MirrorSpec("Termux CDN", "https://packages-cf.termux.dev/apt/termux-main"),
        )

        fun orderedCodexTermuxMirrors(locale: Locale = Locale.getDefault()): List<MirrorSpec> =
            if (locale.language.equals("zh", ignoreCase = true)) CODEX_TERMUX_MIRRORS_CN else CODEX_TERMUX_MIRRORS_GLOBAL

        fun orderedPrebuiltBundleMirrors(locale: Locale = Locale.getDefault()): List<MirrorSpec> =
            if (locale.language.equals("zh", ignoreCase = true)) PREBUILT_MIRRORS_CN else PREBUILT_MIRRORS_GLOBAL

        fun orderedBootstrapMirrors(locale: Locale = Locale.getDefault()): List<MirrorSpec> =
            if (locale.language.equals("zh", ignoreCase = true)) BOOTSTRAP_MIRRORS_CN else BOOTSTRAP_MIRRORS_GLOBAL

        fun orderedAptMirrors(locale: Locale = Locale.getDefault()): List<MirrorSpec> =
            if (locale.language.equals("zh", ignoreCase = true)) APT_MIRRORS_CN else APT_MIRRORS_GLOBAL

        fun hasNativeToolchain(paths: TermuxPaths): Boolean =
            File(paths.bin, "rg").isFile && File(paths.bin, "git").isFile

        fun hasNodeRuntime(paths: TermuxPaths): Boolean =
            paths.nodeBinary.isFile && paths.nodeBinary.canExecute()

        fun isCodeModeHostInstalled(paths: TermuxPaths): Boolean =
            File(paths.bin, "codex-code-mode-host").let { it.isFile && it.canExecute() }

        fun isToolchainReady(paths: TermuxPaths): Boolean =
            hasNativeToolchain(paths) && paths.toolchainStampFile.isFile

        fun isReady(paths: TermuxPaths): Boolean =
            paths.readyStampFile.isFile &&
                TermuxBootstrapInstaller.isInstalled(paths) &&
                paths.codexBinary.isFile &&
                paths.codexBinary.canExecute()

        internal fun expectedReadyStamp(revision: String, apkStamp: String): String =
            "tx|$CODEX_TERMUX_TAG|$revision|$apkStamp"

        private fun readStampValue(stampFile: File): String? {
            if (!stampFile.isFile) return null
            return runCatching { stampFile.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
        }
    }
}
