package app.codex.ui.runtime

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.codex.core.i18n.tr
import app.codex.core.runtime.DualSystemSwitchState
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.RuntimeProvisioner
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxCapability
import app.codex.core.runtime.termux.TermuxProvisioner
import app.codex.core.terminal.CodexEngineController
import app.codex.core.terminal.CodexTerminalManager
import app.codex.models.ChannelBRepository
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Domain-scoped controller owning atomic dual-system runtime provisioning
 * (Ubuntu 24.04 4-engine container + native Termux `app.cdx/files/tx`)
 * backed by [DualSystemSwitchState] so failed switches NEVER brick the persisted baseline.
 */
class CodexRuntimeController {

    enum class BootPhase { Idle, AwaitingSystemChoice, Booting, Ready, Error }

    enum class StepStatus { Pending, Active, Done, Failed }

    data class SetupStepRecord(
        val key: String,
        val label: String,
        val detail: String = "",
        val status: StepStatus = StepStatus.Pending,
    )

    data class RuntimeUiState(
        val phase: BootPhase = BootPhase.Idle,
        val activeSystem: GuestSystem = GuestSystem.Ubuntu,
        val committedSystem: GuestSystem = GuestSystem.Ubuntu,
        val activeEngine: GuestEngine = GuestEngine.Tawcroot,
        val isSwitching: Boolean = false,
        val installMode: RuntimeProvisioner.InstallMode? = null,
        val stepIndex: Int = 0,
        val stepTotal: Int = 0,
        val phaseKey: String = "",
        val stepLabel: String = "",
        val stepDetail: String = "",
        val progressFraction: Float = 0f,
        val steps: List<SetupStepRecord> = emptyList(),
        val codexBinaryPresent: Boolean = false,
        val codeModeHostPresent: Boolean = false,
        val termuxNodePresent: Boolean = false,
        val ubuntuInstalled: Boolean = false,
        val termuxInstalled: Boolean = false,
        val termuxCapability: TermuxCapability = TermuxCapability(supported = true),
        val codexHomePath: String = "",
        val errorMessage: String? = null,
        val fallbackOption: DualSystemSwitchState.FallbackOption? = null,
        val showSetupOverlay: Boolean = false,
        val overlayMinimized: Boolean = false,
        val justCompletedSetup: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bootInFlight = AtomicBoolean(false)
    private var autoDismissJob: Job? = null

    @Volatile
    private var switchState: DualSystemSwitchState = DualSystemSwitchState(
        committedSystem = GuestSystem.Ubuntu,
        pendingSystem = null,
        hasCommittedInitialChoice = true,
    )

    private val _state = MutableStateFlow(RuntimeUiState())
    val state: StateFlow<RuntimeUiState> = _state.asStateFlow()

    /**
     * Trigger idempotent runtime boot before first Compose frame.
     * Guarded by [bootInFlight] so repeated Activity launches never duplicate extraction.
     *
     * On a brand-new install (no committed choice AND neither system present on disk),
     * transitions cleanly into [BootPhase.AwaitingSystemChoice] to present the dedicated
     * Dual-System Setup overlay instead of silently unpacking Ubuntu in the background.
     */
    fun boot(
        context: Context,
        rebuild: Boolean = false,
        repair: Boolean = false,
        targetOverride: GuestSystem? = null,
        presentOverlay: Boolean = false,
    ) {
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        if (!bootInFlight.compareAndSet(false, true)) return

        autoDismissJob?.cancel()

        val termuxCap = TermuxCapability.check(
            targetSdkVersion = app.applicationInfo.targetSdkVersion,
            supportedAbis = Build.SUPPORTED_ABIS,
        )

        if (targetOverride == null && !rebuild && !repair) {
            switchState = DualSystemSwitchState(
                committedSystem = prefs.selectedSystem,
                pendingSystem = null,
                hasCommittedInitialChoice = prefs.hasChosenSystem,
            )
        }

        val engine = prefs.selectedEngine

        scope.launch {
            try {
                val basePaths = RuntimePaths(
                    filesDir = app.filesDir,
                    nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
                    systemOverride = switchState.targetSystem,
                )
                val probe = withContext(Dispatchers.IO) { probeDiskState(basePaths) }

                // First-ever launch with neither system installed: present explicit Dual-System chooser.
                if (targetOverride == null && !rebuild && !repair && !prefs.hasChosenSystem) {
                    if (probe.ubuntuReady || probe.termuxReady) {
                        val existing = if (probe.termuxReady && !probe.ubuntuReady) GuestSystem.Termux else GuestSystem.Ubuntu
                        prefs.setSelectedSystem(existing)
                        switchState = DualSystemSwitchState(
                            committedSystem = existing,
                            pendingSystem = null,
                            hasCommittedInitialChoice = true,
                        )
                    } else {
                        _state.value = _state.value.copy(
                            phase = BootPhase.AwaitingSystemChoice,
                            activeSystem = GuestSystem.Ubuntu,
                            committedSystem = GuestSystem.Ubuntu,
                            activeEngine = engine,
                            isSwitching = false,
                            ubuntuInstalled = false,
                            termuxInstalled = false,
                            termuxCapability = termuxCap,
                            showSetupOverlay = true,
                            overlayMinimized = false,
                            justCompletedSetup = false,
                            errorMessage = null,
                            fallbackOption = null,
                        )
                        return@launch
                    }
                }

                val system = targetOverride ?: switchState.targetSystem
                val isSwitching = switchState.isSwitching
                val targetAlreadyReady = when (system) {
                    GuestSystem.Ubuntu -> probe.ubuntuReady
                    GuestSystem.Termux -> probe.termuxReady
                }
                val shouldShowOverlay = presentOverlay || isSwitching || rebuild || repair || !targetAlreadyReady

                val initialSteps = defaultSkeletonSteps(system, isSwitching = isSwitching, repair = repair)
                _state.value = _state.value.copy(
                    phase = BootPhase.Booting,
                    activeSystem = system,
                    committedSystem = switchState.committedSystem,
                    activeEngine = engine,
                    isSwitching = isSwitching,
                    installMode = when {
                        rebuild -> RuntimeProvisioner.InstallMode.Rebuild
                        repair -> RuntimeProvisioner.InstallMode.Repair
                        !targetAlreadyReady -> RuntimeProvisioner.InstallMode.FirstInstall
                        else -> RuntimeProvisioner.InstallMode.Update
                    },
                    stepIndex = 0,
                    stepTotal = initialSteps.size,
                    phaseKey = initialSteps.firstOrNull()?.key.orEmpty(),
                    stepLabel = tr("正在检查 Codex 运行时…", "Checking Codex runtime…"),
                    stepDetail = if (system == GuestSystem.Ubuntu) "Ubuntu 24.04 · ${engine.name}" else "Native Termux · Bionic",
                    progressFraction = 0.04f,
                    steps = initialSteps,
                    ubuntuInstalled = probe.ubuntuReady,
                    termuxInstalled = probe.termuxReady,
                    termuxCapability = termuxCap,
                    errorMessage = null,
                    fallbackOption = null,
                    showSetupOverlay = shouldShowOverlay,
                    overlayMinimized = false,
                    justCompletedSetup = false,
                )
                CodexEngineController.updateStatus {
                    it.copy(
                        phase = CodexEngineController.Phase.Booting,
                        headline = tr("Codex 正在准备运行环境", "Preparing Codex runtime"),
                        detail = if (system == GuestSystem.Ubuntu) "Ubuntu 24.04" else "Termux",
                        progressPercent = 5,
                        indeterminate = true,
                    )
                }

                val paths = RuntimePaths(
                    filesDir = app.filesDir,
                    nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
                    systemOverride = system,
                )
                val revision = withContext(Dispatchers.IO) { readRuntimeRevision(app) }

                val onStep: (RuntimeProvisioner.Step) -> Unit = { step ->
                    val frac = stepFraction(step)
                    val cur = _state.value
                    val updatedSteps = mergeLiveSteps(cur.steps, step)
                    _state.value = cur.copy(
                        phase = BootPhase.Booting,
                        installMode = step.mode ?: cur.installMode,
                        stepIndex = step.index,
                        stepTotal = step.total,
                        phaseKey = step.phaseKey ?: cur.phaseKey,
                        stepLabel = step.label,
                        stepDetail = step.detail.orEmpty(),
                        progressFraction = frac,
                        steps = updatedSteps,
                        // If a fast-path check unexpectedly enters heavy extraction, surface the overlay automatically.
                        showSetupOverlay = cur.showSetupOverlay ||
                            step.mode == RuntimeProvisioner.InstallMode.FirstInstall ||
                            step.mode == RuntimeProvisioner.InstallMode.Rebuild,
                    )
                    CodexEngineController.updateStatus {
                        it.copy(
                            phase = CodexEngineController.Phase.Booting,
                            headline = step.label,
                            detail = step.detail.orEmpty(),
                            progressPercent = (frac * 100f).toInt().coerceIn(0, 100),
                            indeterminate = false,
                        )
                    }
                }

                when (system) {
                    GuestSystem.Ubuntu -> {
                        val provisioner = RuntimeProvisioner(paths = paths, assets = app.assets)
                        provisioner.ensureReady(
                            revision = revision,
                            rebuild = rebuild,
                            repair = repair,
                            onStep = onStep,
                        ).getOrThrow()
                    }

                    GuestSystem.Termux -> {
                        val apkStamp = withContext(Dispatchers.IO) { readApkStamp(app) }
                        withContext(Dispatchers.IO) {
                            TermuxProvisioner(appContext = app, paths = paths.termux).ensureReady(
                                revision = revision,
                                apkStamp = apkStamp,
                                rebuild = rebuild,
                                repair = repair,
                                onStep = onStep,
                            )
                        }
                    }
                }

                val layout = paths.layoutFor(system)
                val postProbe = withContext(Dispatchers.IO) {
                    layout.hostCodexHome.mkdirs()
                    File(layout.hostProjectsRoot, "default").mkdirs()
                    probeDiskState(paths)
                }

                // Atomic zero-bricking commit: ONLY persist selectedSystem after target reaches Ready.
                switchState = switchState.commitReady()
                prefs.setSelectedSystem(system)

                val finishedSteps = _state.value.steps.map { it.copy(status = StepStatus.Done) }
                val wasShowingOverlay = _state.value.showSetupOverlay
                val codeModePresent = when (system) {
                    GuestSystem.Ubuntu -> File(paths.rootfs, "usr/local/bin/codex-code-mode-host").let { it.isFile && it.canExecute() }
                    GuestSystem.Termux -> TermuxProvisioner.isCodeModeHostInstalled(paths.termux)
                }

                _state.value = RuntimeUiState(
                    phase = BootPhase.Ready,
                    activeSystem = system,
                    committedSystem = system,
                    activeEngine = engine,
                    isSwitching = false,
                    installMode = _state.value.installMode,
                    stepIndex = finishedSteps.size,
                    stepTotal = finishedSteps.size,
                    phaseKey = "ready",
                    stepLabel = tr("Codex 运行时已就绪", "Codex runtime ready"),
                    stepDetail = if (system == GuestSystem.Ubuntu) "Ubuntu 24.04 · ${engine.name}" else "Native Termux · Bionic",
                    progressFraction = 1f,
                    steps = finishedSteps,
                    codexBinaryPresent = layout.isCodexInstalled(),
                    codeModeHostPresent = codeModePresent,
                    termuxNodePresent = postProbe.termuxNodeReady,
                    ubuntuInstalled = postProbe.ubuntuReady,
                    termuxInstalled = postProbe.termuxReady,
                    termuxCapability = termuxCap,
                    codexHomePath = layout.guestCodexHome,
                    errorMessage = null,
                    fallbackOption = null,
                    showSetupOverlay = wasShowingOverlay,
                    overlayMinimized = false,
                    justCompletedSetup = wasShowingOverlay,
                )
                CodexEngineController.updateStatus {
                    it.copy(
                        phase = CodexEngineController.Phase.Idle,
                        headline = tr("Codex 运行时已就绪", "Codex runtime ready"),
                        detail = if (system == GuestSystem.Ubuntu) "Ubuntu 24.04 · ${engine.name}" else "Termux · Bionic",
                        progressPercent = 100,
                        indeterminate = false,
                    )
                }

                if (layout.isCodexInstalled()) {
                    scope.launch(Dispatchers.IO) {
                        CodexAppServerHost.shared.start(app, paths, system, engine)
                    }
                }

                if (wasShowingOverlay) {
                    autoDismissJob = scope.launch {
                        delay(1_150L)
                        _state.value = _state.value.copy(
                            showSetupOverlay = false,
                            overlayMinimized = false,
                            justCompletedSetup = false,
                        )
                    }
                }
            } catch (t: Throwable) {
                val msg = t.message ?: t::class.java.simpleName
                val failedSystem = targetOverride ?: switchState.targetSystem
                val probeAfterFail = withContext(Dispatchers.IO) {
                    probeDiskState(
                        RuntimePaths(
                            filesDir = app.filesDir,
                            nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
                            systemOverride = failedSystem,
                        ),
                    )
                }
                val fallback = switchState.fallbackCandidate(
                    failedSystem = failedSystem,
                    ubuntuReady = probeAfterFail.ubuntuReady,
                    termuxReady = probeAfterFail.termuxReady,
                    termuxSupported = termuxCap.supported,
                )
                val failedSteps = _state.value.steps.map { step ->
                    if (step.status == StepStatus.Active) step.copy(status = StepStatus.Failed, detail = msg) else step
                }
                _state.value = _state.value.copy(
                    phase = BootPhase.Error,
                    activeSystem = failedSystem,
                    committedSystem = switchState.committedSystem,
                    isSwitching = switchState.isSwitching,
                    steps = failedSteps,
                    ubuntuInstalled = probeAfterFail.ubuntuReady,
                    termuxInstalled = probeAfterFail.termuxReady,
                    termuxCapability = termuxCap,
                    errorMessage = msg,
                    fallbackOption = fallback,
                    showSetupOverlay = true,
                    overlayMinimized = false,
                    justCompletedSetup = false,
                )
                CodexEngineController.updateStatus {
                    it.copy(
                        phase = CodexEngineController.Phase.Idle,
                        headline = tr("运行时准备失败", "Runtime setup failed"),
                        detail = msg,
                        indeterminate = false,
                    )
                }
            } finally {
                bootInFlight.set(false)
            }
        }
    }

    /** Commit user's initial choice from the First-Launch Dual-System Chooser. */
    fun selectInitialSystem(context: Context, target: GuestSystem) {
        val app = context.applicationContext
        switchState = switchState.beginSwitch(target)
        boot(app, rebuild = false, repair = false, targetOverride = target, presentOverlay = true)
    }

    /**
     * Atomically switch to [target] via [DualSystemSwitchState].
     * NEVER overwrites `RuntimePreferences.selectedSystem` until [target] finishes provisioning
     * and passes verification.
     */
    fun switchSystem(context: Context, target: GuestSystem) {
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        if (prefs.selectedSystem == target && _state.value.phase == BootPhase.Ready && !switchState.isSwitching) {
            return
        }
        val cap = TermuxCapability.check(
            targetSdkVersion = app.applicationInfo.targetSdkVersion,
            supportedAbis = Build.SUPPORTED_ABIS,
        )
        if (target == GuestSystem.Termux && !cap.supported) {
            _state.value = _state.value.copy(
                phase = BootPhase.Error,
                activeSystem = GuestSystem.Termux,
                committedSystem = switchState.committedSystem,
                isSwitching = true,
                termuxCapability = cap,
                errorMessage = cap.reason ?: tr("当前构建不支持原生 Termux", "Native Termux is not supported on this build"),
                fallbackOption = DualSystemSwitchState.FallbackOption(
                    system = switchState.committedSystem,
                    isAlreadyReady = true,
                    isReturnFromSwitch = true,
                ),
                showSetupOverlay = true,
                overlayMinimized = false,
            )
            return
        }

        scope.launch(Dispatchers.IO) {
            CodexAppServerHost.shared.stop()
            ChannelBRepository.stopGateway()
        }
        CodexTerminalManager.closeAll()
        switchState = switchState.beginSwitch(target)
        boot(app, rebuild = false, repair = false, targetOverride = target, presentOverlay = true)
    }

    /** One-tap zero-bricking recovery to [fallback] (usually [DualSystemSwitchState.committedSystem]). */
    fun fallbackToSystem(context: Context, fallback: GuestSystem) {
        val app = context.applicationContext
        switchState = switchState.fallbackTo(fallback)
        boot(app, rebuild = false, repair = false, targetOverride = fallback, presentOverlay = true)
    }

    /** Retry the current target system cleanly. */
    fun retryCurrentSystem(context: Context) {
        val app = context.applicationContext
        boot(
            context = app,
            rebuild = false,
            repair = false,
            targetOverride = switchState.targetSystem,
            presentOverlay = true,
        )
    }

    fun minimizeSetupOverlay() {
        _state.value = _state.value.copy(overlayMinimized = true)
    }

    fun expandSetupOverlay() {
        _state.value = _state.value.copy(showSetupOverlay = true, overlayMinimized = false)
    }

    fun dismissSetupOverlay() {
        autoDismissJob?.cancel()
        _state.value = _state.value.copy(
            showSetupOverlay = false,
            overlayMinimized = false,
            justCompletedSetup = false,
        )
    }

    fun restartAppServer(context: Context) {
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        val system = prefs.selectedSystem
        val engine = prefs.selectedEngine
        val paths = RuntimePaths(
            filesDir = app.filesDir,
            nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
            systemOverride = system,
        )
        scope.launch(Dispatchers.IO) {
            CodexAppServerHost.shared.start(app, paths, system, engine)
        }
    }

    fun selectEngine(context: Context, engine: GuestEngine) {
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        prefs.setSelectedEngine(engine)
        _state.value = _state.value.copy(activeEngine = engine)
        if (prefs.selectedSystem == GuestSystem.Ubuntu) {
            CodexTerminalManager.closeAll()
            restartAppServer(app)
        }
    }

    private data class DiskProbe(
        val ubuntuReady: Boolean,
        val termuxReady: Boolean,
        val termuxNodeReady: Boolean,
    )

    private fun probeDiskState(paths: RuntimePaths): DiskProbe {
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

    private fun defaultSkeletonSteps(
        system: GuestSystem,
        isSwitching: Boolean,
        repair: Boolean,
    ): List<SetupStepRecord> = when (system) {
        GuestSystem.Termux -> listOf(
            SetupStepRecord("termux.preflight", tr("检查运行条件与 16B 定位约束", "Checking prerequisites & 16B relocation"), status = StepStatus.Active),
            SetupStepRecord("termux.bootstrap", tr("部署 Termux 基础系统", "Installing Termux bootstrap")),
            SetupStepRecord("termux.toolchain", tr("安装原生工具链 (git / rg / fd / Node)", "Installing native toolchain")),
            SetupStepRecord("termux.codex", tr("部署 Codex 原生引擎与 Code Mode", "Deploying Codex & Code Mode host")),
            SetupStepRecord("termux.workspace", tr("初始化独立 ~/.codex 与项目目录", "Preparing isolated ~/.codex")),
            SetupStepRecord("termux.verify", tr("端到端原生执行自检", "Verifying native execution")),
        )
        GuestSystem.Ubuntu -> listOf(
            SetupStepRecord("audit", tr("校验内置运行包完整性", "Verifying bundled packages"), status = StepStatus.Active),
            SetupStepRecord("ubuntu", tr("解压 Ubuntu 24.04 基础环境", "Unpacking Ubuntu 24.04 base")),
            SetupStepRecord("engine", tr("部署 Codex 引擎与 Code Mode", "Deploying Codex CLI & Code Mode")),
            SetupStepRecord("configure", tr("配置容器网络与用户工作区", "Configuring container & workspace")),
            SetupStepRecord(
                "finalize",
                when {
                    repair -> tr("校验并完成无损修复", "Finalizing non-destructive repair")
                    isSwitching -> tr("校验并切换至 Ubuntu 24.04", "Finalizing switch to Ubuntu 24.04")
                    else -> tr("校验运行环境完整性", "Finalizing runtime layout")
                },
            ),
        )
    }

    private fun mergeLiveSteps(
        current: List<SetupStepRecord>,
        incoming: RuntimeProvisioner.Step,
    ): List<SetupStepRecord> {
        val rawKey = incoming.phaseKey?.takeIf { it.isNotBlank() } ?: "step-${incoming.index}"
        // Map prebuilt bundle progress onto the bootstrap slot so Termux checklist stays clean.
        val normalizedKey = if (rawKey == "termux.prebuilt") "termux.bootstrap" else rawKey
        val existingIdx = current.indexOfFirst { it.key == normalizedKey }
        val detail = incoming.detail.orEmpty()
        return if (existingIdx >= 0) {
            current.mapIndexed { idx, rec ->
                when {
                    idx < existingIdx -> rec.copy(status = StepStatus.Done)
                    idx == existingIdx -> rec.copy(
                        label = incoming.label,
                        detail = detail,
                        status = StepStatus.Active,
                    )
                    else -> rec.copy(status = StepStatus.Pending)
                }
            }
        } else {
            val marked = current.map { rec ->
                if (rec.status == StepStatus.Active) rec.copy(status = StepStatus.Done) else rec
            }
            marked + SetupStepRecord(
                key = normalizedKey,
                label = incoming.label,
                detail = detail,
                status = StepStatus.Active,
            )
        }
    }

    private fun stepFraction(step: RuntimeProvisioner.Step): Float {
        if (step.total <= 0) return 0f
        val base = step.index.toFloat() / step.total.toFloat()
        val sub = (step.subProgress ?: 0f).coerceIn(0f, 1f) / step.total.toFloat()
        return (base + sub).coerceIn(0.02f, 0.99f)
    }

    private fun readRuntimeRevision(context: Context): String = runCatching {
        context.assets.open("runtime-revision.txt").bufferedReader().use { it.readText().trim() }
    }.getOrDefault("dev-local-000000")

    private fun readApkStamp(context: Context): String = runCatching {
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

    companion object {
        val shared: CodexRuntimeController = CodexRuntimeController()
    }
}
