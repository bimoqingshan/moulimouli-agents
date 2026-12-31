package org.astravia.android.domain.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

internal class SchedulePushFixture(val fake: FakeCloudApi = FakeCloudApi()) : CloudApi by fake {
    val space = CloudWorkspace("cws_" + "1".repeat(24), "Tasks", "", 1, 1, 1)
    val other = space.copy(id = "cws_" + "2".repeat(24), name = "Other")
    val record = CloudScheduleRun("crun_" + "3".repeat(24), "csched_" + "4".repeat(24), space.id,
        "ok", "Result", "", false, 11, 1, 2, true)
    var supported = true
    var registered = false
    var provider = true
    var failDelete = false
    var failMark = false
    var limit = false
    var offline = false
    var missing = false
    var account = 1
    var statusWait: CompletableDeferred<Unit>? = null
    var cancelStatus = false
    var historyRequests = 0
    var historyWait: CompletableDeferred<Unit>? = null
    var registrationWait: CompletableDeferred<Unit>? = null
    val registrations = mutableListOf<Pair<String, String>>()
    val removals = mutableListOf<String>()
    val marks = mutableListOf<String>()
    val checks = mutableListOf<String>()

    init {
        fake.pageHandler = { _, _ ->
            CloudConversationPage(emptyList(), listOf(space, other), workspaceFiles = true, workspaceSchedules = true,
                workspaceSchedulePush = supported, scheduleEnabled = true, scheduleUnread = mapOf(space.id to 1))
        }
    }

    fun data(route: String) = mapOf(
        "route" to route, "kind" to "schedule_completed", "workspaceId" to space.id,
        "scheduleId" to record.scheduleId, "runId" to record.id,
    )

    override suspend fun fetchMe(serverUrl: String, accessToken: String) = CloudUser(account, "test")

    override suspend fun schedulePushStatus(serverUrl: String, accessToken: String, route: String): CloudSchedulePushStatus {
        checks.add(route)
        if (cancelStatus) throw CancellationException("Cancelled lookup")
        val result = CloudSchedulePushStatus(registered, provider)
        statusWait?.await()
        return result
    }

    override suspend fun registerSchedulePush(
        serverUrl: String, accessToken: String, route: String, token: String, language: String,
    ): CloudSchedulePushStatus {
        if (limit) throw CloudApiException(409, 40907, "Limit reached")
        if (!provider) throw CloudApiException(503, 50300, "Not available")
        registrations.add(route to token)
        registrationWait?.await()
        registered = true
        return CloudSchedulePushStatus(true, true)
    }

    override suspend fun removeSchedulePush(serverUrl: String, accessToken: String, route: String): CloudSchedulePushStatus {
        removals += route
        if (failDelete) throw CloudApiException(503, 50300, "Offline")
        registered = false
        return CloudSchedulePushStatus(false, provider)
    }

    override suspend fun listScheduleRuns(
        serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String,
    ): List<CloudScheduleRun> {
        historyRequests++
        historyWait?.await()
        if (offline) throw CloudApiException(503, 50300, "Offline")
        if (missing || workspaceId != space.id || scheduleId != record.scheduleId) return emptyList()
        return listOf(record.copy(unread = marks.isEmpty()))
    }

    override suspend fun markScheduleRead(
        serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, runId: String,
    ): Boolean {
        if (failMark) return false
        check(workspaceId == space.id && scheduleId == record.scheduleId && runId == record.id)
        marks.add(runId)
        return true
    }
}
