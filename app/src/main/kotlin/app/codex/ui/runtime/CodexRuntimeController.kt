package app.codex.ui.runtime

import android.content.Context
import android.os.Build
import android.os.SystemClock
import app.codex.core.i18n.tr
import app.codex.core.runtime.DualSystemSwitchState
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.RuntimeProvisioner
import app.codex.core.runtime.RuntimeSelection
import app.codex.core.runtime.WorkspaceStore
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Domain-scoped lifecycle controller owning:
 *  - Serialized, generation-fenced dual-system provisioning (Ubuntu 24.04 + Native Termux)
 *  - Atomic teardown and workspace/daemon isolation during OS or engine switches
 *  - Anti-flicker boot overlay transitions driven by [CodexBootOverlayPolicy]
 *  - Zero-bricking recovery via [DualSystemSwitchState]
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
        val bootStartedAtElapsedMs: Long = 0L,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lifecycleMutex = Mutex()
    private val operationGeneration = AtomicLong(0L)
    private var autoDismissJob: Job? = null
    private var appServerLaunchJob: Job? = null

    @Volatile
    private var switchState: DualSystemSwitchState = DualSystemSwitchState(
        committedSystem = GuestSystem.Ubuntu,
        pendingSystem = null,
        hasCommittedInitialChoice = true,
    )

    private val _state = MutableStateFlow(RuntimeUiState())
    val state: StateFlow<RuntimeUiState> = _state.asStateFlow()

    fun boot(
        context: Context,
        rebuild: Boolean = false,
        repair: Boolean = false,
        targetOverride: GuestSystem? = null,
        presentOverlay: Boolean = false,
    ) {
        val app = context.applicationContext
        val isPassiveColdBoot = targetOverride == null && !rebuild && !repair && !presentOverlay
        if (isPassiveColdBoot && (lifecycleMutex.isLocked || _state.value.phase == BootPhase.Ready)) {
            if (_state.value.phase == BootPhase.Ready && !CodexAppServerHost.shared.isStoppedByUser) {
                scope.launch(Dispatchers.IO) { CodexAppServerHost.shared.ensureConnected(context = app) }
            }
            return
        }
        val intent = when {
            rebuild -> CodexBootOverlayPolicy.BootIntent.Rebuild
            repair -> CodexBootOverlayPolicy.BootIntent.Repair
            switchState.isSwitching -> CodexBootOverlayPolicy.BootIntent.SystemSwitch
            else -> CodexBootOverlayPolicy.BootIntent.ColdFastPath
        }
        runSerialized { gen ->
            executeBootLocked(app, rebuild, repair, targetOverride, presentOverlay, intent, gen)
        }
    }

    fun selectInitialSystem(context: Context, target: GuestSystem) {
        val app = context.applicationContext
        runSerialized { gen ->
            switchState = switchState.beginSwitch(target)
            executeBootLocked(
                app = app,
                rebuild = false,
                repair = false,
                targetOverride = target,
                presentOverlay = true,
                intent = CodexBootOverlayPolicy.BootIntent.FirstInstall,
                generation = gen,
            )
        }
    }

    fun switchSystem(context: Context, target: GuestSystem) {
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        if (prefs.selectedSystem == target && _state.value.phase == BootPhase.Ready && !switchState.isSwitching) {
            return
        }
        val cap = TermuxCapability.check(app.applicationInfo.targetSdkVersion, Build.SUPPORTED_ABIS)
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
        runSerialized { gen ->
            autoDismissJob?.cancel()
            appServerLaunchJob?.cancel()
            CodexRuntimeProbes.teardownActiveSystem(app, clearChannelBState = true)
            switchState = switchState.beginSwitch(target)
            executeBootLocked(
                app = app,
                rebuild = false,
                repair = false,
                targetOverride = target,
                presentOverlay = false,
                intent = CodexBootOverlayPolicy.BootIntent.SystemSwitch,
                generation = gen,
            )
        }
    }

    fun fallbackToSystem(context: Context, fallback: GuestSystem) {
        val app = context.applicationContext
        runSerialized { gen ->
            autoDismissJob?.cancel()
            appServerLaunchJob?.cancel()
            CodexRuntimeProbes.teardownActiveSystem(app, clearChannelBState = true)
            switchState = switchState.fallbackTo(fallback)
            executeBootLocked(
                app = app,
                rebuild = false,
                repair = false,
                targetOverride = fallback,
                presentOverlay = false,
                intent = CodexBootOverlayPolicy.BootIntent.SystemSwitch,
                generation = gen,
            )
        }
    }

    fun retryCurrentSystem(context: Context) {
        val app = context.applicationContext
        runSerialized { gen ->
            executeBootLocked(
                app = app,
                rebuild = false,
                repair = false,
                targetOverride = switchState.targetSystem,
                presentOverlay = true,
                intent = if (switchState.isSwitching) {
                    CodexBootOverlayPolicy.BootIntent.SystemSwitch
                } else {
                    CodexBootOverlayPolicy.BootIntent.FirstInstall
                },
                generation = gen,
            )
        }
    }

    fun minimizeSetupOverlay() {
        _state.value = _state.value.copy(overlayMinimized = true)
    }

    fun expandSetupOverlay() {
        _state.value = _state.value.copy(showSetupOverlay = true, overlayMinimized = false)
    }

    fun dismissSetupOverlay() {
        autoDismissJob?.cancel()
        _state.value = _state.value.copy(showSetupOverlay = false, overlayMinimized = false, justCompletedSetup = false)
    }

    fun restartAppServer(context: Context) {
        val app = context.applicationContext
        runSerialized {
            appServerLaunchJob?.cancel()
            ChannelBRepository.invalidateProxyProbeCache()
            val prefs = RuntimePreferences.get(app)
            val system = prefs.selectedSystem
            val engine = prefs.selectedEngine
            val paths = RuntimePaths(app.filesDir, File(app.applicationInfo.nativeLibraryDir), systemOverride = system)
            withContext(Dispatchers.IO) { CodexAppServerHost.shared.start(app, paths, system, engine) }
        }
    }

    fun selectEngine(context: Context, engine: GuestEngine) {
        val app = context.applicationContext
        runSerialized {
            appServerLaunchJob?.cancel()
            val prefs = RuntimePreferences.get(app)
            val system = prefs.selectedSystem
            val paths = RuntimePaths(app.filesDir, File(app.applicationInfo.nativeLibraryDir), systemOverride = system)
            if (system == GuestSystem.Ubuntu) {
                CodexTerminalManager.closeAllAndWait()
                CodexAppServerHost.shared.stop(byUser = false)
                ChannelBRepository.stopGateway(clearState = false)
                withContext(Dispatchers.IO) { RuntimeSelection.of(app, paths).setSelectedEngine(engine) }
                _state.value = _state.value.copy(activeEngine = engine)
                withContext(Dispatchers.IO) { CodexAppServerHost.shared.start(app, paths, system, engine) }
            } else {
                prefs.setSelectedEngine(engine)
                _state.value = _state.value.copy(activeEngine = engine)
            }
        }
    }

    fun stopEngineByUser() {
        runSerialized {
            appServerLaunchJob?.cancel()
            CodexAppServerHost.shared.stop(byUser = true)
            ChannelBRepository.stopGateway(clearState = false)
        }
    }

    private fun runSerialized(block: suspend (Long) -> Unit) {
        val myGen = operationGeneration.incrementAndGet()
        scope.launch {
            lifecycleMutex.withLock {
                if (operationGeneration.get() != myGen) return@withLock
                block(myGen)
            }
        }
    }

    private suspend fun executeBootLocked(
        app: Context,
        rebuild: Boolean,
        repair: Boolean,
        targetOverride: GuestSystem?,
        presentOverlay: Boolean,
        intent: CodexBootOverlayPolicy.BootIntent,
        generation: Long,
    ) {
        autoDismissJob?.cancel()
        appServerLaunchJob?.cancel()
        val prefs = RuntimePreferences.get(app)
        val termuxCap = TermuxCapability.check(app.applicationInfo.targetSdkVersion, Build.SUPPORTED_ABIS)

        if (targetOverride == null && !rebuild && !repair) {
            switchState = DualSystemSwitchState(
                committedSystem = prefs.selectedSystem,
                pendingSystem = null,
                hasCommittedInitialChoice = prefs.hasChosenSystem,
            )
        }
        val engine = prefs.selectedEngine
        var blockingShownAtMs: Long? = null

        try {
            val basePaths = RuntimePaths(app.filesDir, File(app.applicationInfo.nativeLibraryDir), switchState.targetSystem)
            val probe = withContext(Dispatchers.IO) { CodexRuntimeProbes.probeDiskState(basePaths) }

            if (targetOverride == null && !rebuild && !repair && !prefs.hasChosenSystem) {
                if (probe.ubuntuReady || probe.termuxReady) {
                    val existing = if (probe.termuxReady && !probe.ubuntuReady) GuestSystem.Termux else GuestSystem.Ubuntu
                    prefs.setSelectedSystem(existing)
                    switchState = DualSystemSwitchState(committedSystem = existing, pendingSystem = null, hasCommittedInitialChoice = true)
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
                    return
                }
            }

            val system = targetOverride ?: switchState.targetSystem
            val isSwitching = switchState.isSwitching
            val targetAlreadyReady = if (system == GuestSystem.Ubuntu) probe.ubuntuReady else probe.termuxReady
            val shouldShowBlocking = CodexBootOverlayPolicy.shouldShowBlockingAtStart(intent, targetAlreadyReady, presentOverlay)
            val bootStartedMs = SystemClock.elapsedRealtime()
            if (shouldShowBlocking) blockingShownAtMs = bootStartedMs

            val initialSteps = CodexRuntimeProbes.defaultSkeletonSteps(system, isSwitching, repair)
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
                stepLabel = if (isSwitching) {
                    val targetName = if (system == GuestSystem.Ubuntu) "Ubuntu 24.04" else "Termux"
                    tr("正在切换至 $targetName…", "Switching to $targetName…")
                } else {
                    tr("正在检查 Codex 运行时…", "Checking Codex runtime…")
                },
                stepDetail = CodexBootOverlayPolicy.systemTag(system, engine.name),
                progressFraction = 0.04f,
                steps = initialSteps,
                ubuntuInstalled = probe.ubuntuReady,
                termuxInstalled = probe.termuxReady,
                termuxCapability = termuxCap,
                errorMessage = null,
                fallbackOption = null,
                showSetupOverlay = shouldShowBlocking,
                overlayMinimized = false,
                justCompletedSetup = false,
                bootStartedAtElapsedMs = bootStartedMs,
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

            val paths = RuntimePaths(app.filesDir, File(app.applicationInfo.nativeLibraryDir), systemOverride = system)
            val revision = withContext(Dispatchers.IO) { CodexRuntimeProbes.readRuntimeRevision(app) }

            val onStep: (RuntimeProvisioner.Step) -> Unit = { step ->
                val frac = CodexBootOverlayPolicy.stepFraction(step)
                val cur = _state.value
                val nextShowBlocking = CodexBootOverlayPolicy.shouldPromoteToBlockingOnStep(
                    currentlyShowingBlocking = cur.showSetupOverlay,
                    intent = intent,
                    targetAlreadyReady = targetAlreadyReady,
                    stepMode = step.mode,
                )
                if (nextShowBlocking && blockingShownAtMs == null) blockingShownAtMs = SystemClock.elapsedRealtime()
                _state.value = cur.copy(
                    phase = BootPhase.Booting,
                    installMode = step.mode ?: cur.installMode,
                    stepIndex = step.index,
                    stepTotal = step.total,
                    phaseKey = step.phaseKey ?: cur.phaseKey,
                    stepLabel = step.label,
                    stepDetail = step.detail.orEmpty(),
                    progressFraction = frac,
                    steps = CodexBootOverlayPolicy.mergeLiveSteps(cur.steps, step),
                    showSetupOverlay = nextShowBlocking,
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
                GuestSystem.Ubuntu -> RuntimeProvisioner(paths, app.assets)
                    .ensureReady(revision = revision, rebuild = rebuild, repair = repair, onStep = onStep)
                    .getOrThrow()

                GuestSystem.Termux -> {
                    val apkStamp = withContext(Dispatchers.IO) { CodexRuntimeProbes.readApkStamp(app) }
                    withContext(Dispatchers.IO) {
                        TermuxProvisioner(app, paths.termux).ensureReady(revision, apkStamp, rebuild, repair, onStep)
                    }
                }
            }

            val layout = paths.layoutFor(system)
            val postProbe = withContext(Dispatchers.IO) {
                layout.hostCodexHome.mkdirs()
                File(layout.hostProjectsRoot, "default").mkdirs()
                CodexRuntimeProbes.probeDiskState(paths)
            }

            switchState = switchState.commitReady()
            prefs.setSelectedSystem(system)
            withContext(Dispatchers.IO) {
                WorkspaceStore.invalidateCache()
                runCatching { WorkspaceStore.refresh(app) }
            }

            val finishedSteps = _state.value.steps.map { it.copy(status = StepStatus.Done) }
            val wasShowingOverlay = _state.value.showSetupOverlay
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
                stepDetail = CodexBootOverlayPolicy.systemTag(system, engine.name),
                progressFraction = 1f,
                steps = finishedSteps,
                codexBinaryPresent = layout.isCodexInstalled(),
                codeModeHostPresent = CodexRuntimeProbes.isCodeModeHostPresent(paths, system),
                termuxNodePresent = postProbe.termuxNodeReady,
                ubuntuInstalled = postProbe.ubuntuReady,
                termuxInstalled = postProbe.termuxReady,
                termuxCapability = termuxCap,
                codexHomePath = layout.guestCodexHome,
                showSetupOverlay = wasShowingOverlay,
                overlayMinimized = _state.value.overlayMinimized,
                justCompletedSetup = wasShowingOverlay,
                bootStartedAtElapsedMs = bootStartedMs,
            )
            CodexEngineController.updateStatus {
                it.copy(
                    phase = CodexEngineController.Phase.Idle,
                    headline = tr("Codex 运行时已就绪", "Codex runtime ready"),
                    detail = CodexBootOverlayPolicy.systemTag(system, engine.name),
                    progressPercent = 100,
                    indeterminate = false,
                )
            }

            if (layout.isCodexInstalled() && operationGeneration.get() == generation) {
                appServerLaunchJob = scope.launch(Dispatchers.IO) {
                    if (operationGeneration.get() == generation) {
                        CodexAppServerHost.shared.start(app, paths, system, engine)
                    }
                }
            }
            if (wasShowingOverlay) {
                val dwellMs = CodexBootOverlayPolicy.computeCompletionDwellMs(blockingShownAtMs, SystemClock.elapsedRealtime())
                autoDismissJob = scope.launch {
                    if (dwellMs > 0L) delay(dwellMs)
                    _state.value = _state.value.copy(showSetupOverlay = false, overlayMinimized = false, justCompletedSetup = false)
                }
            }
        } catch (t: Throwable) {
            val msg = t.message ?: t::class.java.simpleName
            val failedSystem = targetOverride ?: switchState.targetSystem
            val probeAfterFail = withContext(Dispatchers.IO) {
                CodexRuntimeProbes.probeDiskState(
                    RuntimePaths(app.filesDir, File(app.applicationInfo.nativeLibraryDir), systemOverride = failedSystem),
                )
            }
            val fallback = switchState.fallbackCandidate(
                failedSystem = failedSystem,
                ubuntuReady = probeAfterFail.ubuntuReady,
                termuxReady = probeAfterFail.termuxReady,
                termuxSupported = termuxCap.supported,
            )
            _state.value = _state.value.copy(
                phase = BootPhase.Error,
                activeSystem = failedSystem,
                committedSystem = switchState.committedSystem,
                isSwitching = switchState.isSwitching,
                steps = _state.value.steps.map { s ->
                    if (s.status == StepStatus.Active) s.copy(status = StepStatus.Failed, detail = msg) else s
                },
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
        }
    }

    companion object {
        val shared: CodexRuntimeController = CodexRuntimeController()
    }
}
