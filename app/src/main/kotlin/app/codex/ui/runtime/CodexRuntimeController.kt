package app.codex.ui.runtime

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.codex.core.i18n.tr
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.RuntimeProvisioner
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxProvisioner
import app.codex.core.terminal.CodexEngineController
import app.codex.core.terminal.CodexTerminalManager
import app.codex.models.ChannelBRepository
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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Domain-scoped controller owning dual-system runtime provisioning (Ubuntu 24.04 4-engine
 * container + native Termux `app.cdx/files/tx`) and early Activity boot concurrency protection.
 */
class CodexRuntimeController {

    enum class BootPhase { Idle, Booting, Ready, Error }

    data class RuntimeUiState(
        val phase: BootPhase = BootPhase.Idle,
        val activeSystem: GuestSystem = GuestSystem.Ubuntu,
        val activeEngine: GuestEngine = GuestEngine.Tawcroot,
        val stepLabel: String = "",
        val stepDetail: String = "",
        val progressFraction: Float = 0f,
        val codexBinaryPresent: Boolean = false,
        val codexHomePath: String = "",
        val errorMessage: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bootInFlight = AtomicBoolean(false)

    private val _state = MutableStateFlow(RuntimeUiState())
    val state: StateFlow<RuntimeUiState> = _state.asStateFlow()

    /**
     * Trigger idempotent runtime boot before first Compose frame.
     * Guarded by [bootInFlight] so repeated Activity launches never duplicate extraction.
     */
    fun boot(
        context: Context,
        rebuild: Boolean = false,
        repair: Boolean = false,
    ) {
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        if (!bootInFlight.compareAndSet(false, true)) return

        val system = prefs.selectedSystem
        val engine = prefs.selectedEngine
        _state.value = _state.value.copy(
            phase = BootPhase.Booting,
            activeSystem = system,
            activeEngine = engine,
            stepLabel = tr("正在检查 Codex 运行时...", "Checking Codex runtime..."),
            stepDetail = "",
            progressFraction = 0.05f,
            errorMessage = null,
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

        scope.launch {
            try {
                val paths = RuntimePaths(
                    filesDir = app.filesDir,
                    nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
                    systemOverride = system,
                )
                val revision = withContext(Dispatchers.IO) { readRuntimeRevision(app) }
                val onStep: (RuntimeProvisioner.Step) -> Unit = { step ->
                    val frac = stepFraction(step)
                    _state.value = _state.value.copy(
                        phase = BootPhase.Booting,
                        stepLabel = step.label,
                        stepDetail = step.detail.orEmpty(),
                        progressFraction = frac,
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
                withContext(Dispatchers.IO) {
                    layout.hostCodexHome.mkdirs()
                    File(layout.hostProjectsRoot, "default").mkdirs()
                }
                _state.value = RuntimeUiState(
                    phase = BootPhase.Ready,
                    activeSystem = system,
                    activeEngine = engine,
                    stepLabel = tr("Codex 运行时已就绪", "Codex runtime ready"),
                    stepDetail = layout.guestCodexBinary,
                    progressFraction = 1f,
                    codexBinaryPresent = layout.isCodexInstalled(),
                    codexHomePath = layout.guestCodexHome,
                    errorMessage = null,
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
            } catch (t: Throwable) {
                val msg = t.message ?: t::class.java.simpleName
                _state.value = _state.value.copy(
                    phase = BootPhase.Error,
                    errorMessage = msg,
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

    fun switchSystem(context: Context, target: GuestSystem) {
        val app = context.applicationContext
        val prefs = RuntimePreferences.get(app)
        if (prefs.selectedSystem == target && _state.value.phase == BootPhase.Ready) return
        scope.launch(Dispatchers.IO) {
            CodexAppServerHost.shared.stop()
            ChannelBRepository.stopGateway()
        }
        CodexTerminalManager.closeAll()
        prefs.setSelectedSystem(target)
        _state.value = _state.value.copy(activeSystem = target)
        boot(app, rebuild = false, repair = false)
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
