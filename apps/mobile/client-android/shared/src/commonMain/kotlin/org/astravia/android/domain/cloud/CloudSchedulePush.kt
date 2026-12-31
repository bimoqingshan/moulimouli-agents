package org.astravia.android.domain.cloud

import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.astravia.android.domain.work.Delivery
import org.astravia.android.domain.work.NotificationPrefs

@Serializable
data class CloudSchedulePushStatus(
    val registered: Boolean,
    @SerialName("delivery_enabled") val deliveryEnabled: Boolean,
)

@Serializable
internal data class SchedulePushBinding(val server: String, val userId: Int, val route: String, val removing: Boolean = false)

@ConsistentCopyVisibility
data class CloudSchedulePush private constructor(
    val route: String, val kind: String, val workspaceId: String, val scheduleId: String, val runId: String,
) {
    val completed get() = kind == "schedule_completed"

    fun matches(state: CloudState): Boolean =
        route == state.schedulePushRoute && !state.schedulePushRemoving && (!state.ready || state.authenticated)

    fun delivery(state: CloudState, visible: Boolean, prefs: NotificationPrefs, minute: Int): Delivery {
        if (visible || !matches(state) || !(if (completed) prefs.finished else prefs.failed)) return Delivery.Skip
        return if (prefs.quietHours?.contains(minute) == true) Delivery.Silent else Delivery.Alert
    }

    companion object {
        private val routePattern = Regex("sp_[0-9a-f]{32}")
        private val workspacePattern = Regex("cws_[0-9a-f]{24}")
        private val schedulePattern = Regex("csched_[0-9a-f]{24}")
        private val runPattern = Regex("crun_[0-9a-f]{24}")
        fun validRoute(value: String) = routePattern.matches(value)
        internal fun newRoute() = "sp_" + UUID.randomUUID().toString().replace("-", "")

        fun read(data: Map<String, String>): CloudSchedulePush? {
            if (data.size != 5) return null
            val route = data["route"]?.takeIf(::validRoute) ?: return null
            val kind = data["kind"]?.takeIf { it == "schedule_completed" || it == "schedule_failed" } ?: return null
            val workspaceId = data["workspaceId"]?.takeIf(workspacePattern::matches) ?: return null
            val scheduleId = data["scheduleId"]?.takeIf(schedulePattern::matches) ?: return null
            val runId = data["runId"]?.takeIf(runPattern::matches) ?: return null
            return CloudSchedulePush(route, kind, workspaceId, scheduleId, runId)
        }
    }
}

data class SchedulePushResult(val run: CloudScheduleRun, val markFailed: Boolean)
