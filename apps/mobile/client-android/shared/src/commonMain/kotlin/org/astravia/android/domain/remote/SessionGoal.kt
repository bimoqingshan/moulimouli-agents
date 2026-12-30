package org.astravia.android.domain.remote

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

enum class GoalStatus(val wire: String) {
    Active("active"), Paused("paused"), Blocked("blocked"), UsageLimited("usage_limited"), Complete("complete"),
}

enum class GoalReason(val wire: String) {
    Restored("restored"), ExecutionFailed("executionFailed"), NoProgress("noProgress"),
    SessionStartFailed("sessionStartFailed"), SessionResumeFailed("sessionResumeFailed"),
}

data class SessionGoal(
    val id: String,
    val objective: String,
    val status: GoalStatus,
    val tokensUsed: Long,
    val timeUsedSeconds: Double,
    val continuationCount: Long,
    val reason: GoalReason? = null,
    val detail: String? = null,
    val truncated: Boolean = false,
)

/** A known empty goal is distinct from missing or invalid state. */
data class GoalSnapshot(val goal: SessionGoal?)

internal fun readGoalSnapshot(value: JsonElement?): GoalSnapshot? {
    if (value === JsonNull) return GoalSnapshot(null)
    val obj = value as? JsonObject ?: return null
    fun string(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    fun number(key: String) = (obj[key] as? JsonPrimitive)?.takeUnless { it.isString }
    return GoalSnapshot(
        SessionGoal(
            id = string("goalId")?.takeIf { it.isNotEmpty() } ?: return null,
            objective = string("objective")?.takeIf { it.isNotEmpty() } ?: return null,
            status = GoalStatus.entries.firstOrNull { it.wire == string("status") } ?: return null,
            tokensUsed = number("tokensUsed")?.longOrNull?.takeIf { it >= 0 } ?: return null,
            timeUsedSeconds = number("timeUsedSeconds")?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 } ?: return null,
            continuationCount = number("continuationCount")?.longOrNull?.takeIf { it >= 0 } ?: return null,
            reason = GoalReason.entries.firstOrNull { it.wire == string("reason") },
            detail = string("detail"),
            truncated = obj["truncated"] == JsonPrimitive(true),
        ),
    )
}

sealed interface GoalAction {
    data object Read : GoalAction
    data class Start(val objective: String, val replacing: SessionGoal? = null) : GoalAction
    data class Pause(val goal: SessionGoal) : GoalAction
    data class Resume(val goal: SessionGoal) : GoalAction
    data class Clear(val goal: SessionGoal) : GoalAction

    fun request(): JsonObject? {
        fun update(verb: String, goal: SessionGoal) = buildJsonObject {
            put("action", verb)
            put("goalId", goal.id)
            put("status", goal.status.wire)
        }
        return when (this) {
            Read -> buildJsonObject { put("action", "read") }
            is Start -> {
                val text = objective.trim()
                if (text.isEmpty() || text.length > MAX_LENGTH || (replacing != null && replacing.status != GoalStatus.Complete)) return null
                buildJsonObject {
                    put("action", "start")
                    put("objective", text)
                    replacing?.let { put("goalId", it.id) }
                }
            }
            is Pause -> if (goal.status == GoalStatus.Active) update("pause", goal) else null
            is Resume -> if (goal.status == GoalStatus.Active || goal.status == GoalStatus.Complete) null else update("resume", goal)
            is Clear -> update("clear", goal)
        }
    }

    companion object {
        const val MAX_LENGTH = 16_000
    }
}

enum class GoalResult { Ok, Busy, Conflict, Failed }
