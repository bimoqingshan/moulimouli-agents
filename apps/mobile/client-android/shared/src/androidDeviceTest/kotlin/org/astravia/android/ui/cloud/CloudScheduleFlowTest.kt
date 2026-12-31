package org.astravia.android.ui.cloud

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudSchedule
import org.astravia.android.domain.cloud.CloudScheduleFile
import org.astravia.android.domain.cloud.CloudScheduleRun
import org.astravia.android.domain.cloud.CloudSchedules
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.CloudUser
import org.astravia.android.domain.cloud.CloudWorkspace
import org.astravia.android.domain.cloud.CloudWorkspaceFile
import org.astravia.android.domain.cloud.CloudWorkspaceFileDetail
import org.astravia.android.domain.cloud.CloudWorkspaceRunner
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudScheduleFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val space = CloudWorkspace("cws_a", "Reports", "", 1, 1, 1)
    private val main = CloudWorkspaceFile("main", space.id, "main.ts", "text", 12, 3, 1, 1, "text/plain")
    private val data = main.copy(id = "data", path = "data/in.txt", revision = 9)
    private val sample = CloudSchedule("task", space.id, "Daily", main.id, main.path, main.revision, "hello",
        listOf(CloudScheduleFile(data.id, data.path, data.revision)), "daily", "active", 100, 0, 1, 1, 1)
    private var task: CloudSchedule? = null
    private var unread by mutableStateOf(0)
    private var readFailed = false
    private var record = CloudScheduleRun("r", sample.id, space.id, "runtime_error", "partial", "warning", true, 31, 100, 102, true)
    private val endpoint = object : CloudSchedules {
        override var enabled = true
        override suspend fun list() = listOfNotNull(task)
        override suspend fun create(
            name: String, script: CloudWorkspaceFile, stdin: String, inputs: List<CloudWorkspaceFile>, cycle: String, nextAt: Long,
        ): CloudSchedule {
            assertEquals(main, script)
            assertEquals(listOf(data), inputs)
            assertEquals("hello", stdin)
            assertEquals("Daily", name)
            assertEquals("daily", cycle)
            assertTrue(nextAt > System.currentTimeMillis())
            return sample.copy(nextAt = nextAt, unread = 0).also { task = it }
        }
        override suspend fun update(schedule: CloudSchedule, nextAt: Long?): CloudSchedule {
            assertEquals(task, schedule)
            if (nextAt != null) assertTrue(nextAt > System.currentTimeMillis())
            return schedule.copy(revision = schedule.revision + 1, state = if (nextAt == null) "paused" else "active",
                nextAt = nextAt ?: schedule.nextAt).also { task = it }
        }
        override suspend fun delete(schedule: CloudSchedule) {
            assertEquals(task, schedule)
            task = null
            unread = 0
        }
        override suspend fun runs(scheduleId: String) = if (task?.unread == 1 || !record.unread) listOf(record) else emptyList()
        override suspend fun markRead(run: CloudScheduleRun) {
            assertEquals(record, run)
            if (readFailed) throw CloudApiException(503, 50300, "Unavailable")
            task = task?.copy(unread = 0)
            record = run.copy(unread = false)
            unread = 0
        }
    }

    private fun node(tag: String) = rule.onNodeWithTag("cloud.schedule." + tag)
    private fun unreadNode(tag: String) = rule.onNodeWithTag("cloud.schedule." + tag, useUnmergedTree = true)
    private fun tap(tag: String) { node(tag).performClick() }
    private fun render(legacy: Boolean = false) {
        val files = FileFixture(
            runner = if (endpoint.enabled) CloudWorkspaceRunner { _, _, _ -> error("No manual execution") } else null,
            schedules = if (legacy) null else endpoint,
        )
        files.saved[main.id] = CloudWorkspaceFileDetail(main, "console.log(stdin)")
        files.saved[data.id] = CloudWorkspaceFileDetail(data, "Data")
        var opened by mutableStateOf(false)
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                val state = CloudState(workspaces = listOf(space), workspaceFilterId = space.id, workspaceFiles = true,
                    workspaceSchedules = !legacy, scheduleUnread = if (unread > 0) mapOf(space.id to unread) else emptyMap())
                CloudChatHeading(state) { opened = true }
                if (opened) CloudWorkspaceFilesDialog(files, space.name, true, {}, { opened = false }, unread = unread)
            }
        }
        if (unread > 0) node("heading").assertTextContains(unread.toString(), substring = true)
        rule.onNodeWithTag("cloud.files.open").performClick()
    }
    private fun openScript() {
        rule.onNodeWithTag("cloud.files.row.main").performClick()
        rule.onNodeWithTag("cloud.run.open").performClick()
    }

    @Test
    fun schedulesReviewedInputsOnlyAfterConfirmationThenPausesResumesAndDeletes() {
        render()
        openScript()
        rule.onNodeWithTag("cloud.run.stdin").performTextReplacement("hello")
        val list = rule.onNodeWithTag("cloud.run.list")
        list.performScrollToNode(hasTestTag("cloud.run.input.data"))
        rule.onNodeWithTag("cloud.run.input.data").performClick()
        list.performScrollToNode(hasTestTag("cloud.schedule.new"))
        tap("new")
        node("stdin").performScrollTo().assertTextContains("hello")
        tap("cancel")
        assertNull(task)
        tap("new")
        node("name").performScrollTo().performTextReplacement(" ")
        node("confirm").assertIsNotEnabled()
        node("name").performTextReplacement("Daily")
        node("daily").performScrollTo().performClick()
        tap("confirm")
        node("state.active").assertIsDisplayed()
        tap("pause")
        node("state.paused").assertIsDisplayed()
        tap("edit")
        tap("confirm")
        node("state.active").assertIsDisplayed()
        assertEquals(3, task?.revision)
        tap("delete")
        tap("cancel")
        assertEquals("Daily", task?.name)
        tap("delete")
        tap("remove")
        node("empty").assertIsDisplayed()
        assertNull(task)
    }

    @Test
    fun disabledServicePreservesHistoryAndOnlyOpeningAResultMarksItRead() {
        endpoint.enabled = false
        task = sample
        unread = 1
        readFailed = true
        render()
        unreadNode("count").assertTextContains("1", substring = true)
        tap("open")
        node("disabled").assertIsDisplayed()
        unreadNode("badge.task").assertIsDisplayed()
        tap("item.task")
        node("edit").assertDoesNotExist()
        unreadNode("newrun.r").assertIsDisplayed()
        assertEquals(1, unread)
        tap("run.r")
        node("problem").assertIsDisplayed()
        assertEquals(1, unread)
        rule.runOnIdle { readFailed = false }
        tap("retry")
        node("status").assertTextContains("31", substring = true)
        node("truncated").assertIsDisplayed()
        rule.onNodeWithTag("cloud.run.stdout").assertTextContains("partial")
        rule.onNodeWithTag("cloud.run.stderr").assertTextContains("warning")
        assertEquals(0, unread)
        tap("back")
        unreadNode("newrun.r").assertDoesNotExist()
        tap("pause")
        node("state.paused").assertIsDisplayed()
        node("edit").assertDoesNotExist()
        tap("delete")
        tap("remove")
        node("empty").assertIsDisplayed()
        tap("back")
        unreadNode("count").assertDoesNotExist()
    }

    @Test
    fun reminderChangesKeepEditsButChangingWorkspaceOrAccountClosesFiles() {
        val other = space.copy(id = "cws_b")
        var state by mutableStateOf(CloudState(
            workspaces = listOf(space, other), workspaceFilterId = space.id, workspaceFiles = true, authenticated = true,
            user = CloudUser(1, "One"), workspaceSchedules = true, scheduleEnabled = true,
        ))
        val withTasks = FileFixture(schedules = endpoint)
        val plain = FileFixture()
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                var selection by rememberWorkspaceFileSelection(state)
                CloudChatHeading(state) { selection = it }
                if (selection != null) CloudWorkspaceFilesDialog(
                    if (state.workspaceSchedules) withTasks else plain, space.name, true, {}, { selection = null },
                )
            }
        }
        fun file(key: String) = rule.onNodeWithTag("cloud.files." + key)
        file("open").performClick()
        node("open").assertIsDisplayed()
        file("add").performClick()
        file("new").performClick()
        file("path").performTextReplacement("reports/today.txt")
        file("content").performScrollTo().performTextReplacement("Unsaved")
        rule.runOnIdle { state = state.copy(scheduleEnabled = false) }
        file("content").assertTextContains("Unsaved")
        rule.runOnIdle { state = state.copy(workspaceSchedules = false) }
        file("path").assertTextContains("reports/today.txt")
        file("content").assertTextContains("Unsaved")
        file("save").performClick()
        file("row.1").assertExists()
        assertEquals("Unsaved", plain.saved["1"]?.content)
        node("open").assertDoesNotExist()
        rule.runOnIdle { state = state.copy(workspaceSchedules = true, scheduleEnabled = true) }
        node("open").assertIsDisplayed()
        rule.runOnIdle { state = state.copy(workspaceFilterId = other.id) }
        file("search").assertDoesNotExist()
        rule.runOnIdle { state = state.copy(workspaceFilterId = space.id) }
        file("open").performClick()
        file("search").assertIsDisplayed()
        rule.runOnIdle { state = state.copy(user = CloudUser(2, "Two")) }
        file("search").assertDoesNotExist()
    }

    @Test
    fun olderServersHideSchedulingEvenWithManualRuns() {
        render(legacy = true)
        node("open").assertDoesNotExist()
        openScript()
        node("new").assertDoesNotExist()
        rule.onNodeWithTag("cloud.run.start").assertIsDisplayed()
    }
}
