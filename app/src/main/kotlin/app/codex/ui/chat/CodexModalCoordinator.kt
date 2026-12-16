package app.codex.ui.chat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for all transient overlays and bottom sheets on the Chat canvas.
 *
 * Guarantees mutual exclusion: at most ONE modal can ever be open at once,
 * completely eliminating Z-order traps, overlapping dialogs, and stale sheet toggles.
 */
sealed interface CodexChatModal {
    data object None : CodexChatModal

    /** Unified Session Control Sheet: 0=Model, 1=Permissions/Mode, 2=Workspace/Git/Env, 3=Thread/Timeline/Memory */
    data class SessionControl(val initialTab: Int = 0) : CodexChatModal

    /** Pure Attachment & Context Picker: Photo, @ Workspace Files, $ Skills, Persistent Thread Attachments */
    data class AttachPicker(val initialTab: Int = 0) : CodexChatModal

    /** Isolated Side Chat overlay inheriting active thread context */
    data class SideChat(val initialPrompt: String? = null) : CodexChatModal

    /** Multi-Agent & Subagent Command Center: 0=Active Thread Subagents, 1=All Threads */
    data class AgentsCenter(val initialTab: Int = 0) : CodexChatModal

    /** Live Realtime Voice overlay */
    data object RealtimeVoice : CodexChatModal

    /** Autonomous Goal Editor sheet */
    data class GoalEditor(val initialObjective: String = "") : CodexChatModal

    /** Turn & Timeline Jumper sheet (`thread/timeline/list`) */
    data object TurnTimeline : CodexChatModal

    /** Unified Touch-First Search & Action Palette */
    data object CommandPalette : CodexChatModal
}

class CodexModalCoordinator {
    private val _active = MutableStateFlow<CodexChatModal>(CodexChatModal.None)
    val active: StateFlow<CodexChatModal> = _active.asStateFlow()

    fun open(modal: CodexChatModal) {
        _active.value = modal
    }

    fun dismiss() {
        _active.value = CodexChatModal.None
    }

    companion object {
        val shared = CodexModalCoordinator()
    }
}
