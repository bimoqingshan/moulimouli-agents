package org.astravia.android.domain.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

fun validScheduleName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.codePointCount(0, trimmed.length) in 1..80 && trimmed.none(Char::isISOControl)
}

internal val scheduleCycles = setOf("once", "daily", "weekly")

@Serializable
data class CloudScheduleReminders(
    @SerialName("workspace_schedules") val workspaceSchedules: Boolean,
    @SerialName("schedule_enabled") val scheduleEnabled: Boolean,
    @SerialName("schedule_unread") val scheduleUnread: Map<String, Int>,
) {
    init {
        require(workspaceSchedules || !scheduleEnabled && scheduleUnread.isEmpty())
        require(scheduleUnread.all { (id, count) -> id.isNotBlank() && count in 1..400 })
    }
}

@Serializable
data class CloudScheduleFile(val id: String, val path: String, val revision: Int) {
    init { require(id.isNotBlank() && validWorkspacePath(path) && revision > 0) }
}

@Serializable
data class CloudSchedule(
    val id: String,
    @SerialName("workspace_id") val workspaceId: String,
    val name: String,
    @SerialName("file_id") val fileId: String,
    val path: String,
    @SerialName("file_revision") val fileRevision: Int,
    val stdin: String,
    val files: List<CloudScheduleFile>,
    val cycle: String,
    val state: String,
    @SerialName("next_at") val nextAt: Long,
    @SerialName("started_at") val startedAt: Long,
    val revision: Int,
    @SerialName("created_at") val createdAt: Long,
    val unread: Int,
) {
    init {
        require(id.isNotBlank() && workspaceId.isNotBlank() && revision > 0 && validScheduleName(name))
        require(fileId.isNotBlank() && fileRevision > 0 && validWorkspacePath(path) && validWorkspaceStdin(stdin))
        require(files.size <= WORKSPACE_MAX_INPUTS && files.none { it.id == fileId } && files.distinctBy { it.id }.size == files.size)
        require(cycle in scheduleCycles && state in setOf("active", "paused", "running", "completed"))
        require(nextAt > 0 && startedAt >= 0 && createdAt > 0 && unread in 0..20)
    }
}

@Serializable
data class CloudScheduleRun(
    val id: String,
    @SerialName("schedule_id") val scheduleId: String,
    @SerialName("workspace_id") val workspaceId: String,
    val status: String,
    val stdout: String,
    val stderr: String,
    val truncated: Boolean,
    @SerialName("duration_ms") val durationMs: Long,
    @SerialName("due_at") val dueAt: Long,
    @SerialName("started_at") val startedAt: Long,
    val unread: Boolean,
) {
    init {
        require(id.isNotBlank() && scheduleId.isNotBlank() && workspaceId.isNotBlank())
        require(durationMs >= 0 && dueAt > 0 && startedAt >= 0)
        require(status in scriptStatuses || status in setOf("stale", "unavailable", "interrupted", "busy"))
        require(stdout.encodeToByteArray().size + stderr.encodeToByteArray().size <= 64 * 1024)
    }
}

interface CloudSchedules {
    val enabled: Boolean
    suspend fun list(): List<CloudSchedule>
    suspend fun create(
        name: String, script: CloudWorkspaceFile, stdin: String, inputs: List<CloudWorkspaceFile>,
        cycle: String, nextAt: Long,
    ): CloudSchedule
    suspend fun update(schedule: CloudSchedule, nextAt: Long?): CloudSchedule
    suspend fun delete(schedule: CloudSchedule)
    suspend fun runs(scheduleId: String): List<CloudScheduleRun>
    suspend fun markRead(run: CloudScheduleRun)
}
