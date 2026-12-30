package org.astravia.android.domain.work

import kotlin.math.roundToInt
import kotlin.math.roundToLong
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.remote.RemoteProjectSummary

enum class AutomationListLoad { Idle, Loading, Ready, Failed }

data class AutomationProjectOverview(
    val total: Int,
    val enabled: Int,
    val running: Int,
    val incomplete: Int,
    val featured: List<RemoteAutomationTask>,
)

enum class AutomationListFilter {
    All, Enabled, Paused, Done;

    fun matching(tasks: List<RemoteAutomationTask>, query: String, projectCwd: String? = null): List<RemoteAutomationTask> {
        val term = query.trim().lowercase()
        return tasks.filter { task ->
            (projectCwd == null || task.projectCwd == projectCwd) && (this == All || this == task.listCategory) &&
                (term.isEmpty() || task.name.lowercase().contains(term) || task.prompt.lowercase().contains(term))
        }.sortedByDescending { it.createdAt }
    }
}

data class AutomationProjectScope(val cwd: String, val name: String, val isConversation: Boolean) {
    val creationCwd: String? get() = if (isConversation) null else cwd

    fun overview(tasks: List<RemoteAutomationTask>): AutomationProjectOverview {
        val scoped = tasks.filter { it.projectCwd == cwd }
        return AutomationProjectOverview(
            total = scoped.size,
            enabled = scoped.count { it.enabled && it.suspendedReason.isNullOrEmpty() },
            running = scoped.count { it.running },
            incomplete = scoped.count { !it.running && it.lastStatus == "failed" },
            featured = scoped.sortedWith(
                compareByDescending<RemoteAutomationTask> { it.running }
                    .thenByDescending { it.enabled }
                    .thenByDescending { it.lastRunAt ?: 0L },
            ).take(5),
        )
    }

    fun task(id: String, tasks: List<RemoteAutomationTask>): RemoteAutomationTask? =
        tasks.firstOrNull { it.id == id && it.projectCwd == cwd }

    companion object {
        fun choices(projects: List<RemoteProjectSummary>, tasks: List<RemoteAutomationTask>): List<AutomationProjectScope> {
            val seen = mutableSetOf<String>()
            return buildList {
                for (project in projects) {
                    if (seen.add(project.cwd)) add(AutomationProjectScope(project.cwd, project.name, project.isConversation))
                }
                // A removed project may still have suspended tasks.
                for (task in tasks) {
                    if (task.projectCwd.isNotEmpty() && seen.add(task.projectCwd)) {
                        add(AutomationProjectScope(task.projectCwd, task.projectName, false))
                    }
                }
            }
        }
    }
}

data class AutomationCountdown(val count: Int, val unit: Unit) {
    enum class Unit { Minutes, Hours, Days }

    companion object {
        /** The desktop rounds at each boundary, before choosing the next unit. */
        fun fromMillis(remaining: Long): AutomationCountdown? {
            if (remaining <= 0) return null
            val minutes = (remaining / 60_000.0).roundToLong().coerceAtLeast(1)
            if (minutes < 60) return AutomationCountdown(minutes.toInt(), Unit.Minutes)
            val hours = (minutes / 60.0).roundToLong()
            if (hours < 48) return AutomationCountdown(hours.toInt(), Unit.Hours)
            return AutomationCountdown((hours / 24.0).roundToInt(), Unit.Days)
        }
    }
}

fun RemoteAutomationTask.upcomingRun(now: Long): Long? =
    nextRunAt?.takeIf { enabled && suspendedReason.isNullOrEmpty() && it > now }

/** A run can still be in progress after its schedule has been switched off. */
val RemoteAutomationTask.listCategory: AutomationListFilter
    get() = when {
        running -> AutomationListFilter.Enabled
        !suspendedReason.isNullOrEmpty() -> AutomationListFilter.Paused
        enabled -> AutomationListFilter.Enabled
        scheduleKind == "once" && lastRunAt != null -> AutomationListFilter.Done
        else -> AutomationListFilter.Paused
    }
