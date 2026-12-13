package app.codex.core.runtime

import android.content.Context
import app.codex.core.runtime.termux.GuestSystem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide persisted & reactive runtime preferences:
 *  - [selectedSystem]: Ubuntu 24.04 container vs native Termux (`app.cdx/files/tx`)
 *  - [selectedEngine]: Ubuntu container engine (Tawcroot / Proot / Proroot / Chroot)
 */
class RuntimePreferences private constructor(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _selectedSystem = MutableStateFlow(readSystem())
    val selectedSystemFlow: StateFlow<GuestSystem> = _selectedSystem.asStateFlow()

    private val _selectedEngine = MutableStateFlow(readEngine())
    val selectedEngineFlow: StateFlow<GuestEngine> = _selectedEngine.asStateFlow()

    val selectedSystem: GuestSystem get() = _selectedSystem.value
    val selectedEngine: GuestEngine get() = _selectedEngine.value

    val hasChosenSystem: Boolean
        get() = prefs.getBoolean(KEY_SYSTEM_CHOSEN, false) || prefs.contains(KEY_SYSTEM)

    fun setSelectedSystem(system: GuestSystem) {
        prefs.edit()
            .putString(KEY_SYSTEM, system.name)
            .putBoolean(KEY_SYSTEM_CHOSEN, true)
            .apply()
        _selectedSystem.value = system
    }

    fun markSystemChosen() {
        prefs.edit().putBoolean(KEY_SYSTEM_CHOSEN, true).apply()
    }

    fun setSelectedEngine(engine: GuestEngine) {
        prefs.edit()
            .putString(KEY_ENGINE, engine.name)
            .apply()
        _selectedEngine.value = engine
    }

    private fun readSystem(): GuestSystem =
        GuestSystem.fromStoredName(prefs.getString(KEY_SYSTEM, null)) ?: GuestSystem.Ubuntu

    private fun readEngine(): GuestEngine {
        val stored = prefs.getString(KEY_ENGINE, null)
            ?.let { name -> GuestEngine.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
        return stored ?: RuntimeChoice.DEFAULT_ENGINE
    }

    companion object {
        const val PREFS_NAME = "codex-runtime-choice"
        const val KEY_ENGINE = "runtime.engine"
        const val KEY_SYSTEM = "runtime.system"
        const val KEY_SYSTEM_CHOSEN = "runtime.systemChosen"

        @Volatile
        private var instance: RuntimePreferences? = null

        fun init(context: Context): RuntimePreferences = get(context)

        fun get(context: Context): RuntimePreferences {
            val existing = instance
            if (existing != null) return existing
            return synchronized(this) {
                instance ?: RuntimePreferences(context).also { instance = it }
            }
        }

        fun shared(): RuntimePreferences? = instance
    }
}
