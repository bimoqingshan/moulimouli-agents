package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.pairing.SettingsSecretStore

@OptIn(ExperimentalCoroutinesApi::class)
class CloudSchedulesTest {
    private val a = CloudWorkspace("cws_a", "A", "", 1, 1, 1)
    private val b = a.copy(id = "cws_b", name = "B")
    private val script = CloudWorkspaceFile("script", a.id, "job.ts", "text", 10, 3, 1, 1, "text/plain")
    private val data = script.copy(id = "data", path = "in.txt", revision = 8)
    private val task = CloudSchedule("task", a.id, "Daily", script.id, script.path, script.revision, "test",
        listOf(CloudScheduleFile(data.id, data.path, data.revision)), "daily", "active", 100, 0, 1, 1, 1)
    private val run = CloudScheduleRun("run", task.id, a.id, "ok", "out", "", false, 5, 100, 101, true)
    private val page = CloudConversationPage(emptyList(), listOf(a, b), workspaceFiles = true, workspaceRun = true,
        workspaceSchedules = true, scheduleEnabled = true, scheduleUnread = mapOf(a.id to 1))

    @Test
    fun versionedCreationPreservesInputsAndDisablingSchedulingStillAllowsManagement() = runTest {
        val fake = FakeCloudApi().apply { pageHandler = { _, _ -> page.copy(workspaceSchedules = false) } }
        var attempts = 0
        var deleted = false
        val api = object : CloudApi by fake {
            override suspend fun createSchedule(
                serverUrl: String, accessToken: String, workspaceId: String, name: String, fileId: String, fileRevision: Int,
                stdin: String, files: List<CloudRunInput>, cycle: String, nextAt: Long,
            ): CloudSchedule {
                attempts++
                if (name == "Expired") throw CloudApiException(401, 40100, "Expired")
                assertEquals(listOf(a.id, "Daily", script.id, "test", "daily"), listOf(workspaceId, name, fileId, stdin, cycle))
                assertEquals(3, fileRevision)
                assertEquals(listOf(CloudRunInput("data", 8)), files)
                assertEquals(100L, nextAt)
                return task
            }
            override suspend fun listSchedules(serverUrl: String, accessToken: String, workspaceId: String) = listOf(task)
            override suspend fun updateSchedule(
                serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, revision: Int, nextAt: Long?,
            ): CloudSchedule {
                assertNull(nextAt)
                assertEquals(task.id, scheduleId)
                assertEquals(task.revision, revision)
                return task.copy(state = "paused", revision = 2)
            }
            override suspend fun deleteSchedule(
                serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, revision: Int,
            ): Boolean {
                assertEquals(2, revision)
                deleted = true
                return true
            }
            override suspend fun deleteWorkspace(
                serverUrl: String, accessToken: String, workspace: CloudWorkspace, deleteFiles: Boolean, deleteGit: Boolean,
            ): Boolean = throw CloudApiException(409, 40905, "Has schedules")
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("user", "test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        assertNull(store.openWorkspaceFiles(a.id)!!.schedules)
        assertTrue(store.state.value.scheduleUnread.isEmpty())
        fake.pageHandler = { _, _ -> page }
        store.refreshConversations()
        runCurrent()
        val service = store.openWorkspaceFiles(a.id)!!.schedules!!
        assertFailsWith<IllegalArgumentException> {
            service.create("Daily", script, "", listOf(data.copy(workspaceId = b.id)), "daily", 100)
        }
        assertFailsWith<CloudApiException> { service.create("Expired", script, "test", listOf(data), "daily", 100) }
        assertEquals(0, fake.refreshCalls)
        assertEquals(task, service.create("Daily", script, "test", listOf(data), "daily", 100))
        assertEquals(2, attempts)
        assertEquals(CloudWorkspaceResult.HasSchedules, store.changeWorkspace(CloudWorkspaceChange.Delete(a)))
        runCurrent()
        fake.pageHandler = { _, _ -> page.copy(workspaceRun = false, scheduleEnabled = false) }
        store.refreshConversations()
        runCurrent()
        assertFailsWith<CancellationException> { service.list() }
        val files = store.openWorkspaceFiles(a.id)!!
        assertNull(files.runner)
        val disabled = files.schedules!!
        assertFalse(disabled.enabled)
        val active = disabled.list().single()
        assertFailsWith<IllegalArgumentException> { disabled.create("Daily", script, "test", listOf(data), "daily", 100) }
        val paused = disabled.update(active, null)
        assertFailsWith<IllegalArgumentException> { disabled.update(paused, 200) }
        assertFailsWith<IllegalArgumentException> { disabled.delete(paused.copy(state = "running")) }
        disabled.delete(paused)
        assertTrue(deleted)
        assertTrue(store.state.value.scheduleUnread.isEmpty())
    }

    @Test
    fun unreadPollingKeepsPaginationAndLateResponsesCannotResurrectReadOrCrossAccounts() = runTest {
        val rows = (1..51).map { CloudConversationSummary("chat" + it, workspaceId = a.id) }
        val fake = FakeCloudApi().apply {
            pageHandler = { _, offset -> page.copy(conversations = rows.drop(offset).take(CLOUD_CHAT_PAGE_SIZE)) }
        }
        val delayedList = CompletableDeferred<List<CloudSchedule>>()
        val api = object : CloudApi by fake {
            override suspend fun listSchedules(serverUrl: String, accessToken: String, workspaceId: String) = delayedList.await()
            override suspend fun listScheduleRuns(
                serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String,
            ) = listOf(run)
            override suspend fun markScheduleRead(
                serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, runId: String,
            ): Boolean {
                assertEquals(listOf(a.id, task.id, run.id), listOf(workspaceId, scheduleId, runId))
                return true
            }
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("user", "test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        store.loadMoreConversations()
        runCurrent()
        val service = store.openWorkspaceFiles(a.id)!!.schedules!!
        val first = service.runs(task.id).single()
        assertEquals(page.scheduleUnread, store.state.value.scheduleUnread)
        val requests = fake.pageQueries.toList()
        val reminder = CloudScheduleReminders(true, true, page.scheduleUnread)
        val pending = CompletableDeferred<CloudScheduleReminders>()
        fake.reminders = { pending.await() }
        val old = async { store.refreshScheduleReminders() }
        runCurrent()
        service.markRead(first)
        pending.complete(reminder)
        old.await()
        assertTrue(store.state.value.scheduleUnread.isEmpty())
        fake.reminders = { reminder.copy(scheduleUnread = mapOf(b.id to 2)) }
        store.refreshScheduleReminders()
        assertEquals(mapOf(b.id to 2), store.state.value.scheduleUnread)
        assertEquals(requests, fake.pageQueries)
        assertEquals(rows, store.state.value.conversations)
        assertEquals(a.id, store.state.value.workspaceFilterId)
        val late = async { service.list() }
        runCurrent()
        fake.pageHandler = { _, _ -> page.copy(scheduleUnread = mapOf(b.id to 2)) }
        store.selectWorkspace(b.id)
        runCurrent()
        delayedList.complete(listOf(task))
        assertFailsWith<CancellationException> { late.await() }
        assertEquals(mapOf(b.id to 2), store.state.value.scheduleUnread)

        val account = CompletableDeferred<CloudScheduleReminders>()
        fake.reminders = { account.await() }
        val stale = async { store.refreshScheduleReminders() }
        runCurrent()
        store.signOut()
        account.complete(reminder)
        assertFailsWith<CancellationException> { stale.await() }
        assertTrue(store.state.value.scheduleUnread.isEmpty())
        assertFalse(store.state.value.workspaceSchedules)
    }

    @Test
    fun aReminderRefreshInvalidatesOnlyScheduleActionsNotFileRequests() = runTest {
        val pending = CompletableDeferred<List<CloudWorkspaceFile>>()
        val fake = FakeCloudApi().apply {
            fileList = { pending.await() }
            pageHandler = { _, _ -> page }
            reminders = { CloudScheduleReminders(true, false, emptyMap()) }
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), fake, this)
        store.login("user", "test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        val original = store.openWorkspaceFiles(a.id)!!
        val opening = async { original.list() }
        runCurrent()
        store.refreshScheduleReminders()
        pending.complete(listOf(script))
        assertEquals(listOf(script), opening.await())
        assertFailsWith<CancellationException> { original.schedules!!.create("Daily", script, "", emptyList(), "once", 100) }
        assertFalse(store.openWorkspaceFiles(a.id)!!.schedules!!.enabled)
        fake.reminders = { CloudScheduleReminders(false, false, emptyMap()) }
        store.refreshScheduleReminders()
        assertNull(store.openWorkspaceFiles(a.id)!!.schedules)
        assertEquals(listOf(script), original.list())
    }

    @Test
    fun nameAndRunLimitsUseCodePointsAndUtf8() {
        val name = "🦉".repeat(80)
        assertTrue(validScheduleName(" $name "))
        assertFalse(validScheduleName(name + "x"))
        assertFalse(validScheduleName("bad\nname"))
        assertFalse(validScheduleName("   "))
        for (status in listOf("stale", "interrupted", "unavailable", "busy")) assertEquals(status, run.copy(status = status).status)
        assertFailsWith<IllegalArgumentException> { run.copy(stdout = "🦉".repeat(16384), stderr = "x") }
    }
}
