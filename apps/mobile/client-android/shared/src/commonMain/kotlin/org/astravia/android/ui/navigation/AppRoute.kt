package org.astravia.android.ui.navigation

import org.astravia.android.domain.work.AutomationProjectScope
import org.astravia.android.domain.work.ProjectScope

/** What the root shows: one session at a time, New Session when there is none (the iPhone's `Slot`). */
sealed interface Slot {
    /** `target` is chosen up front: a project, or a workspace's conversations. */
    data class NewSession(val target: ProjectScope.Target = ProjectScope.Conversations()) : Slot

    /** One desktop session; `sessionId` may be the local id of one New Session is starting. */
    data class Session(val sessionId: String) : Slot
}

/** Pages inside the Home drawer, pushed over Home's list. */
sealed interface HomePage {
    data class Project(val cwd: String) : HomePage

    data object Settings : HomePage

    /** MouliMouli Cloud account, subscription, redeem code, usage, and announcements. */
    data object Account : HomePage

    /** Cloud model, reasoning effort, system prompt presets, and server endpoint. */
    data object CloudAgent : HomePage

    /** Which session news becomes a notification; opened from Settings. */
    data object Notifications : HomePage

    /** Desktop scheduled tasks (automations). */
    data class Automations(
        val project: AutomationProjectScope? = null,
        val pairingId: String? = null,
        val taskId: String? = null,
    ) : HomePage

    /** Marketplace abilities & desktop skills. */
    data object Abilities : HomePage

    /** Cloud user memory & desktop MEMORY.md editor. */
    data object Memory : HomePage

    /** Unified resource library across cloud chats and paired desktop sessions. */
    data object Resources : HomePage

    /** Desktop knowledge bases. */
    data object Knowledge : HomePage

    /** Desktop agent teams and multi-agent chats. */
    data object Teams : HomePage

    /** Desktop batch task queue and execution status. */
    data object BatchTasks : HomePage

    data object ProjectManagement : HomePage

    /** Archived desktop sessions. */
    data object ArchivedSessions : HomePage

    /** Global search across cloud chats, desktop sessions, and projects. */
    data object GlobalSearch : HomePage

    /** Font size & theme mode settings with live preview. */
    data object Appearance : HomePage

    /** Read-aloud voice rate & auto-read settings. */
    data object VoiceSettings : HomePage

    /** Paired computer, remote control, online computers, and pairing actions. */
    data object ComputerSettings : HomePage

    data object Integrations : HomePage

    data object Ssh : HomePage

    /** Announcements and notifications center. */
    data object Announcements : HomePage
}
