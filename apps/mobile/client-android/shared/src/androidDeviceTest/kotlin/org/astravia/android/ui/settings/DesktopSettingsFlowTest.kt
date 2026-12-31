package org.astravia.android.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.CloudConversationSummary
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.remote.RemoteSkillOption
import org.astravia.android.domain.remote.TagCatalog
import org.astravia.android.domain.remote.TagChange
import org.astravia.android.domain.remote.SessionTag
import org.astravia.android.domain.remote.RemoteSessionHit
import org.astravia.android.domain.remote.RemoteSessionSearch
import org.astravia.android.domain.remote.RemoteSessionStatus
import org.astravia.android.domain.remote.RemoteSessionWorktree
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.remote.BatchCreationResult
import org.astravia.android.domain.remote.BatchOptions
import org.astravia.android.domain.remote.BatchRecovery
import org.astravia.android.domain.remote.RemoteBatchConfiguration
import org.astravia.android.domain.remote.RemoteBatchProjectSummary
import org.astravia.android.domain.remote.RemoteBatchTaskItem
import org.astravia.android.domain.remote.RemoteBatchCreateRequest
import org.astravia.android.domain.remote.RemoteAutomationModel
import org.astravia.android.domain.remote.RemoteAutomationPolicy
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.domain.remote.AutomationPreview
import org.astravia.android.domain.remote.AutomationPreviewResult
import org.astravia.android.domain.remote.AutomationStopResult
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.remote.RemoteAutomationTiming
import org.astravia.android.domain.remote.RemoteAutomationHistory
import org.astravia.android.domain.remote.AutomationChatResult
import org.astravia.android.domain.remote.RemoteAutomationRun
import org.astravia.android.domain.remote.WorkspaceSaveResult
import org.astravia.android.domain.remote.TeamChange
import org.astravia.android.domain.remote.TeamMembersDraft
import org.astravia.android.domain.remote.RemoteTeamSummary
import org.astravia.android.domain.remote.RemoteTeamMemberSummary
import org.astravia.android.domain.remote.RemoteAgentProfileSummary
import org.astravia.android.domain.remote.RemoteDeviceStatus
import org.astravia.android.domain.remote.RemoteMemoryFile
import org.astravia.android.domain.remote.RemoteMemorySnapshot
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.LinkStatus
import org.astravia.android.domain.work.AutomationHistorySource
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.AutomationListLoad
import org.astravia.android.domain.work.AutomationProjectScope
import org.astravia.android.domain.work.SkillCatalog
import org.astravia.android.ui.cloud.CloudDrawerContent
import org.astravia.android.resources.Res
import org.astravia.android.resources.cloud_chat_rename
import org.astravia.android.resources.cloud_chat_delete
import org.astravia.android.resources.cron_picker_either
import org.astravia.android.resources.cron_picker_text_only
import org.astravia.android.resources.cron_picker_every_minute
import org.astravia.android.resources.task_template_morning_brief_name
import org.astravia.android.resources.task_template_morning_brief_prompt
import org.astravia.android.resources.task_template_daily_summary_name
import org.astravia.android.resources.task_template_daily_summary_prompt
import org.astravia.android.resources.task_template_weekly_review_name
import org.astravia.android.resources.task_template_weekly_review_prompt
import org.astravia.android.resources.task_activation_create
import org.astravia.android.resources.task_activation_paused
import org.astravia.android.resources.task_activation_failed
import org.astravia.android.resources.task_start_sending
import org.astravia.android.resources.task_start_unconfirmed
import org.astravia.android.resources.task_scope_history_hint
import org.astravia.android.resources.work_conversation
import org.astravia.android.resources.task_scope_all
import org.astravia.android.resources.task_overview_empty
import org.astravia.android.resources.task_overview_failed
import org.astravia.android.resources.task_overview_retry
import org.astravia.android.resources.task_countdown_hours
import org.astravia.android.resources.task_countdown_minutes
import org.astravia.android.resources.task_time_last
import org.astravia.android.resources.task_time_next
import org.astravia.android.resources.task_policy_unavailable
import org.astravia.android.resources.task_policy_no_alerts
import org.astravia.android.resources.task_policy_no_check
import org.astravia.android.resources.task_policy_failure
import org.astravia.android.resources.automation_stop_action
import org.astravia.android.resources.automations_run_now
import org.astravia.android.resources.automation_stop_incomplete
import org.astravia.android.resources.automation_stop_warning
import org.astravia.android.resources.automation_stop_requested
import org.astravia.android.resources.confirm
import org.astravia.android.resources.cancel
import org.astravia.android.resources.team_editor_confirm_action
import org.astravia.android.resources.team_editor_deletes_copy
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DesktopSettingsFlowTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val connected = MirrorState(
        ready = true,
        paired = true,
        link = LinkSnapshot(
            LinkStatus.Online,
            peerOnline = true,
            desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, automations = true, memory = true),
        ),
        projects = listOf(
            RemoteProjectSummary("/a", "First", "project", 1),
            RemoteProjectSummary("/b", "Target", "project", 1),
        ),
    )

    @Test
    fun loadMoreInTheDrawerMakesTheOlderDesktopChatReachable() {
        val first = RemoteSessionSummary("s1", "/a", "First", "Recent chat", null, 2, RemoteSessionStatus.Idle, true)
        val desk = checkNotNull(connected.link.desktop).copy(automationBinding = true, workspaceAdmin = false)
        val older = first.copy(
            id = "s2", title = "Older chat", updatedAt = 1,
            worktree = RemoteSessionWorktree("feature/docs", false), canBindAutomation = true,
        )
        var current by mutableStateOf(connected.copy(
            sessions = listOf(first), nextSessionsBefore = first.id, link = connected.link.copy(desktop = desk),
        ))
        var opened: String? = null
        var scheduling: RemoteSessionSummary? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                CloudDrawerContent(
                    state = CloudState(),
                    currentMode = AppMode.Cloud,
                    onModeChange = {},
                    onNewChat = {},
                    onSelectConversation = {},
                    onPinConversation = { _, _ -> },
                    onDeleteConversation = {},
                    onConnectOnlineDesktop = {},
                    onOpenQrPairing = {},
                    workState = current,
                    onOpenDesktopSession = { opened = it },
                    onScheduleDesktopSession = { scheduling = it },
                    onLoadMoreSessions = { current = current.copy(sessions = listOf(first, older), nextSessionsBefore = null) },
                    onRefreshSessions = { current = current.copy(sessions = listOf(first)) },
                )
            }
        }
        composeRule.onNodeWithTag("drawer.list").performScrollToNode(hasTestTag("drawer.loadMoreSessions"))
        composeRule.onNodeWithTag("drawer.loadMoreSessions").performClick()
        composeRule.onNodeWithTag("drawer.list").performScrollToNode(hasText("Older chat"))
        composeRule.onNodeWithText("feature/docs").assertIsDisplayed()
        composeRule.onNodeWithText("Older chat").performTouchInput { longClick() }
        composeRule.onNodeWithText(str(Res.string.cloud_chat_rename)).assertDoesNotExist()
        composeRule.onNodeWithText(str(Res.string.cloud_chat_delete)).assertDoesNotExist()
        composeRule.onNodeWithTag("session.schedule.s2").performClick()
        composeRule.runOnIdle {
            assertEquals(older, scheduling)
            assertNull(opened)
        }
        composeRule.onNodeWithText("Older chat").performClick()
        composeRule.onNodeWithTag("drawer.loadMoreSessions").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals("s2", opened) }
        composeRule.onNodeWithTag("drawer.list").performScrollToIndex(0).performTouchInput { swipeDown() }
        composeRule.runOnIdle { assertEquals(listOf(first), current.sessions) }
        composeRule.onNodeWithTag("drawer.list").performScrollToNode(hasText("Recent chat"))
        composeRule.onNodeWithText("Older chat").assertDoesNotExist()
    }

    @Test
    fun createsEditsUnassignsAndConfirmsDeletingAComputerTag() {
        var tag: SessionTag? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionTagsDialog("desk", "session", onTags = { _, sessionId, change ->
                    assertEquals("session", sessionId)
                    tag = when (change) {
                        TagChange.List -> tag
                        is TagChange.Save -> SessionTag("t", change.name, change.color, tag?.assigned ?: true)
                        is TagChange.Assign -> tag?.copy(assigned = change.assigned)
                        is TagChange.Delete -> null
                    }
                    TagCatalog("v", listOfNotNull(tag))
                }, onDismiss = {})
            }
        }
        composeRule.onNodeWithTag("tags.new").performClick()
        composeRule.onNodeWithTag("tags.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("tags.name").performTextInput("Review")
        composeRule.onNodeWithTag("tags.save").performClick()
        composeRule.onNodeWithTag("tags.choose.t").assertIsSelected().assertTextContains("Review")
        composeRule.onNodeWithTag("tags.edit.t").performClick()
        composeRule.onNodeWithTag("tags.name").performTextReplacement("Checked")
        composeRule.onNodeWithTag("tags.save").performClick()
        composeRule.onNodeWithTag("tags.choose.t").assertTextContains("Checked").performClick()
        composeRule.runOnIdle { assertEquals(false, tag?.assigned) }
        composeRule.onNodeWithTag("tags.delete.t").performClick()
        composeRule.runOnIdle { assertEquals("Checked", tag?.name) }
        composeRule.onNodeWithTag("tags.confirmDelete").performClick()
        composeRule.onNodeWithTag("tags.choose.t").assertDoesNotExist()
    }

    @Test
    fun filtersByTagWithoutTextAndLoadsTheNextComputerPage() {
        val chat = RemoteSessionSummary("first", "/a", "Project", "First hit", null, 2, RemoteSessionStatus.Idle, true)
        var opened: String? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                GlobalSearchScreen(
                    conversations = listOf(CloudConversationSummary("cloud", title = "Cloud hit")),
                    sessions = emptyList(), projects = emptyList(),
                    onBack = {}, onOpenCloudConversation = {}, onOpenDesktopSession = { opened = it }, onOpenProject = {},
                    desktopId = "desk", advancedSearch = true,
                    onTags = { _, _, _ -> TagCatalog("1", listOf(SessionTag("t", "Review", "#ff5f57", false))) },
                    onSearchDesktop = { query, _, filters, before ->
                        assertTrue(query == "" || query == "hit")
                        assertEquals("t", filters.tagId)
                        val hit = if (before == null) chat else chat.copy(id = "second", title = "Older hit")
                        RemoteSessionSearch(listOf(RemoteSessionHit(hit, "")), before == null)
                    },
                )
            }
        }
        composeRule.onNodeWithTag("search.filters").performClick()
        composeRule.onNodeWithTag("tags.choose.t").performScrollTo().performClick()
        composeRule.onNodeWithTag("search.apply").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithText("First hit").assertExists()
        composeRule.onNodeWithTag("search.query").performTextInput("hit")
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithText("First hit").assertExists()
        composeRule.onNodeWithText("Cloud hit").assertDoesNotExist()
        composeRule.onNodeWithTag("search.results").performScrollToNode(hasTestTag("search.more"))
        composeRule.onNodeWithTag("search.more").performClick()
        composeRule.onNodeWithTag("search.results").performScrollToNode(hasText("Older hit"))
        composeRule.onNodeWithText("Older hit").performClick()
        composeRule.runOnIdle { assertEquals("second", opened) }
    }

    @Test
    fun desktopSearchKeepsLocalHitsWhileRetryingAndOpensAnOlderBodyMatch() {
        val local = RemoteSessionSummary("s1", "/a", "First", "Budget local", null, 2, RemoteSessionStatus.Idle, true)
        val old = local.copy(id = "older", title = "Other title")
        var opened: String? = null
        var fail = true
        var key by mutableStateOf<String?>("desk")
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                GlobalSearchScreen(
                    conversations = listOf(CloudConversationSummary("cloud", title = "Budget cloud")),
                    sessions = listOf(local),
                    projects = emptyList(),
                    onBack = {},
                    onOpenCloudConversation = {},
                    onOpenDesktopSession = { opened = it },
                    onOpenProject = {},
                    desktopId = key,
                    onSearchDesktop = { query, computer, _, _ ->
                        assertEquals("Budget", query)
                        assertEquals("desk", computer)
                        if (fail) null else RemoteSessionSearch(
                            listOf(RemoteSessionHit(old, "Budget in body"), RemoteSessionHit(local, "Another match")), false,
                        )
                    },
                )
            }
        }
        composeRule.onNodeWithTag("search.query").performTextInput("Budget")
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("search.results").performScrollToNode(hasText("Budget cloud"))
        composeRule.onNodeWithText("Budget cloud").assertExists()
        composeRule.onNodeWithTag("search.results").performScrollToNode(hasText("Budget local"))
        composeRule.onNodeWithText("Budget local").assertExists()
        composeRule.runOnIdle { fail = false }
        composeRule.onNodeWithTag("search.retry").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("search.results").performScrollToNode(hasText("Budget local"))
        composeRule.onNodeWithText("Budget local").assertExists()
        composeRule.onNodeWithTag("search.results").performScrollToNode(hasText("Budget in body"))
        composeRule.onNodeWithText("Budget in body").performClick()
        composeRule.runOnIdle {
            assertEquals("older", opened)
            key = null
        }
        composeRule.onNodeWithText("Budget in body").assertDoesNotExist()
        composeRule.onNodeWithTag("search.results").performScrollToNode(hasText("Budget local"))
        composeRule.onNodeWithText("Budget local").assertIsDisplayed()
    }

    @Test
    fun confirmsTheReviewedTaskAndProjectWaitsForTheComputerAndRetriesAnUnconfirmedRun() {
        val task = RemoteAutomationTask("job", "Daily report", projectName = "First", projectCwd = "/a", updatedAt = 1)
        var state by mutableStateOf(connected.copy(automations = listOf(task)))
        val sent = mutableListOf<RemoteAutomationTask>()
        var complete: ((Boolean) -> Unit)? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> error("toggle") },
                    onCreate = { _, _ -> }, onDelete = {}, onPair = {},
                    onRunNow = { reviewed, done ->
                        sent.add(reviewed)
                        state = state.copy(startingAutomations = setOf(reviewed.id))
                        complete = done
                    },
                )
            }
        }
        val run = composeRule.onNodeWithTag("auto.run.job")
        val confirm = composeRule.onNode(hasAnyAncestor(isDialog()) and hasText(str(Res.string.automations_run_now)))
        run.performClick()
        composeRule.onNode(hasAnyAncestor(isDialog()) and hasText(task.name)).assertIsDisplayed()
        composeRule.onNode(hasAnyAncestor(isDialog()) and hasText("First · /a", substring = true)).assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.cancel)).performClick()
        run.performClick()
        val revised = task.copy(projectName = "Target", projectCwd = "/b", updatedAt = 2)
        composeRule.runOnIdle { state = state.copy(automations = listOf(revised)) }
        confirm.assertDoesNotExist()
        composeRule.runOnIdle { assertTrue(sent.isEmpty()) }
        run.performClick()
        composeRule.onNode(hasAnyAncestor(isDialog()) and hasText("Target · /b", substring = true)).assertIsDisplayed()
        confirm.performClick()
        run.assertIsNotEnabled()
        composeRule.onNodeWithText(str(Res.string.task_start_sending)).assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(listOf(revised), sent)
            state = state.copy(startingAutomations = emptySet())
            checkNotNull(complete)(false)
        }
        composeRule.onNodeWithText(str(Res.string.task_start_unconfirmed)).assertIsDisplayed()
        run.assertIsEnabled().performClick()
        confirm.performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(revised, revised), sent)
            state = state.copy(automations = listOf(revised.copy(running = true)), startingAutomations = emptySet())
            checkNotNull(complete)(true)
        }
        run.assertIsNotEnabled()
        composeRule.onNodeWithText(str(Res.string.task_start_unconfirmed)).assertDoesNotExist()
    }

    @Test
    fun stopsTheDisplayedRunAfterConfirmationAndKeepsTheSchedule() {
        val task = RemoteAutomationTask("daily", "Daily report", enabled = true, running = true, runId = "one")
        val desk = checkNotNull(connected.link.desktop)
        var state by mutableStateOf(connected.copy(automations = listOf(task)))
        val stopped = mutableListOf<String?>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> error("toggle") },
                    onRunNow = { _, _ -> error("start") }, onCreate = { _, _ -> }, onDelete = { error("delete") }, onPair = {},
                    onStopRun = {
                        stopped.add(it.runId)
                        state = state.copy(automations = listOf(it.copy(running = false, runId = null, lastStatus = "failed")))
                        AutomationStopResult.Requested
                    },
                )
            }
        }
        val stop = composeRule.onNodeWithTag("auto.stop.daily")
        stop.assertDoesNotExist()
        composeRule.runOnIdle { state = state.copy(link = state.link.copy(desktop = desk.copy(automationAbort = true))) }
        stop.performClick()
        composeRule.onNodeWithText(str(Res.string.automation_stop_warning)).assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.cancel)).performClick()
        stop.performClick()
        composeRule.runOnIdle { state = state.copy(automations = listOf(task.copy(runId = "two"))) }
        composeRule.onNodeWithText(str(Res.string.automation_stop_warning)).assertDoesNotExist()
        composeRule.runOnIdle { assertTrue(stopped.isEmpty()) }
        stop.performClick()
        composeRule.onNode(hasAnyAncestor(isDialog()) and hasText(str(Res.string.automation_stop_action))).performClick()
        composeRule.onNodeWithText(str(Res.string.automation_stop_requested)).assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.automation_stop_incomplete)).assertIsDisplayed()
        stop.assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(listOf<String?>("two"), stopped)
            assertTrue(state.automations.single().enabled)
        }
    }

    @Test
    fun expandsAndPreviewsMarkdownWithoutChangingTheTaskUntilSaved() {
        val desk = checkNotNull(connected.link.desktop).copy(automationManagement = true)
        val prefix = "@skill:\"Release Notes\"\n"
        val task = RemoteAutomationTask(
            "digest", "Digest", prefix + "# Before", projectCwd = "/a", scheduleKind = "daily", updatedAt = 7,
            targetMode = "new-session", timing = RemoteAutomationTiming("daily", 9, 0),
        )
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk), automations = listOf(task)))
        val writes = mutableListOf<RemoteAutomationCreateRequest>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> error("Expected an update") }, onDelete = {}, onPair = {},
                    onUpdate = { original, request, done ->
                        writes += request
                        state = state.copy(automations = listOf(original.copy(prompt = request.prompt, updatedAt = 8)))
                        done(WorkspaceSaveResult.Saved)
                    },
                )
            }
        }
        fun heading(text: String) {
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText(text).assertIsDisplayed()
        }
        composeRule.onNodeWithTag("auto.edit.digest").performClick()
        composeRule.onNodeWithTag("auto.prompt.preview").performScrollTo().performClick()
        heading("Before")
        composeRule.onNodeWithTag("auto.prompt.skill").assertTextContains("Release Notes", substring = true)
        composeRule.onNodeWithTag("auto.prompt.mode.edit").performClick()
        composeRule.onNodeWithTag("auto.prompt.draft").performTextReplacement("# Discard")
        composeRule.onNodeWithTag("auto.prompt.cancel").performClick()
        composeRule.onNodeWithTag("auto.prompt").performScrollTo().assertTextContains("# Before")

        val body = "# Notes\n\n- Item\n- Next\n\n```text\n  indented\n```\n" + "\nDetails".repeat(40)
        composeRule.onNodeWithTag("auto.prompt.expand").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.prompt.draft").performTextReplacement(body)
        composeRule.onNodeWithTag("auto.prompt.mode.preview").performClick()
        heading("Notes")
        composeRule.onNodeWithTag("auto.prompt.mode.edit").performClick()
        composeRule.onNodeWithTag("auto.prompt.draft").assertTextContains(body)
        composeRule.onNodeWithTag("auto.prompt.done").performClick()
        composeRule.onNodeWithTag("auto.prompt").performScrollTo().assertTextContains(body)
        composeRule.runOnIdle { assertTrue(writes.isEmpty()) }
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.edit.digest").performClick()
        composeRule.onNodeWithTag("auto.prompt.expand").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.prompt.draft").assertTextContains(body)
        composeRule.runOnIdle {
            val saved = writes.single()
            assertEquals(prefix + body, saved.prompt)
            assertEquals(task.name, saved.name)
            assertEquals(task.projectCwd, saved.projectCwd)
            assertEquals(task.scheduleKind, saved.scheduleKind)
        }
    }

    @Test
    fun startsAnExpandedBlankInstructionThenPreviewsAndCreatesIt() {
        var saved: RemoteAutomationCreateRequest? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = connected, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { input, done -> saved = input; done(true) }, onDelete = {}, onPair = {},
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Agenda")
        composeRule.onNodeWithTag("auto.prompt.preview").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.prompt.expand").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.prompt.mode.preview").performClick()
        composeRule.onNodeWithTag("auto.prompt.empty").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.prompt.mode.edit").performClick()
        composeRule.onNodeWithTag("auto.prompt.draft").performTextInput("# Agenda\n\n1. Review")
        composeRule.onNodeWithTag("auto.prompt.mode.preview").performClick()
        composeRule.onNodeWithTag("auto.prompt.done").performClick()
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.runOnIdle {
            assertEquals("Agenda", saved?.name)
            assertEquals("# Agenda\n\n1. Review", saved?.prompt)
        }
    }

    @Test
    fun choosesASkillBySlashAndOnlyAppliesTheExpandedReplacementOnDone() {
        var state by mutableStateOf(connected)
        val release = RemoteSkillOption("Release Notes", "Highlights", "Notes", RemoteSkillOption.Kind.Skill, "project")
        val options = listOf(
            release, release.copy(name = "pdf", alias = null, description = "Documents"),
            release.copy(name = "off", enabled = false), release.copy(name = "weekly", kind = RemoteSkillOption.Kind.Scene),
        )
        var failed = true
        var saved: RemoteAutomationCreateRequest? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, initialProject = AutomationProjectScope("/a", "First", false),
                    onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { input, done -> saved = input; done(true) }, onDelete = {}, onPair = {},
                    onLoadSkills = { cwd ->
                        assertEquals("/a", cwd)
                        val catalog = SkillCatalog(options, failed = failed)
                        failed = false
                        state = state.copy(skillCatalogs = state.skillCatalogs + (checkNotNull(cwd) to catalog))
                    },
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Report")
        val prompt = composeRule.onNodeWithTag("auto.prompt")
        prompt.performScrollTo().performTextInput("/tmp/a")
        composeRule.onNodeWithTag("auto.suggest.dismiss").assertDoesNotExist()
        prompt.performTextReplacement("/")
        composeRule.onNodeWithTag("auto.suggest.Release Notes").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.suggest.retry").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.suggest.Release Notes").assertExists()
        prompt.performTextReplacement("/literal")
        composeRule.onNodeWithTag("auto.suggest.empty").assertExists()
        composeRule.onNodeWithTag("auto.suggest.dismiss").performScrollTo().performClick()
        prompt.assertTextContains("/literal")
        composeRule.onNodeWithTag("auto.suggest.empty").assertDoesNotExist()
        prompt.performTextReplacement("/HIGH # Notes")
        composeRule.onNodeWithTag("auto.suggest.list").performScrollTo()
        composeRule.onNodeWithTag("auto.suggest.Release Notes").assertTextContains("Highlights", substring = true).performClick()
        prompt.assertTextContains("# Notes")
        composeRule.onNodeWithTag("auto.skill").performScrollTo().assertTextContains("Highlights", substring = true)
        fun replaceInEditor(separator: String) {
            composeRule.onNodeWithTag("auto.prompt.expand").performScrollTo().performClick()
            composeRule.onNodeWithTag("auto.prompt.skill").assertTextContains("Release Notes", substring = true)
            composeRule.onNodeWithTag("auto.prompt.draft").performTextReplacement("/pdf${separator}# Changed")
            composeRule.onNodeWithTag("auto.suggest.pdf").performClick()
            composeRule.onNodeWithTag("auto.prompt.mode.preview").performClick()
            composeRule.onNodeWithTag("auto.prompt.skill").assertTextContains("pdf", substring = true)
        }
        replaceInEditor("\n")
        composeRule.onNodeWithTag("auto.prompt.removeSkill").performClick()
        composeRule.onNodeWithTag("auto.prompt.skill").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.prompt.cancel").performClick()
        prompt.assertTextContains("# Notes")
        replaceInEditor("\u3000")
        composeRule.onNodeWithTag("auto.prompt.done").performClick()
        prompt.assertTextContains("# Changed")
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.runOnIdle {
            assertEquals("@skill:pdf\u3000# Changed", saved?.prompt)
            assertEquals("/a", saved?.projectCwd)
        }
    }

    @Test
    fun picksAnActiveTaskSkillReviewsItInANewProjectAndRemovesItOnEdit() {
        val desk = checkNotNull(connected.link.desktop).copy(automationManagement = true)
        val skill = RemoteSkillOption("Release Notes", "Highlights", "Write notes", RemoteSkillOption.Kind.Skill, "project")
        val template = RemoteAutomationTask(
            "report", "Report", "", projectCwd = "/b", scheduleKind = "daily", updatedAt = 3,
            targetMode = "new-session", timing = RemoteAutomationTiming("daily", 9, 0),
        )
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk)))
        val loaded = mutableListOf<String?>()
        val saved = mutableListOf<String>()
        fun save(request: RemoteAutomationCreateRequest) {
            assertEquals("/b", request.projectCwd)
            saved += request.prompt
            state = state.copy(automations = listOf(template.copy(prompt = request.prompt)))
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { input, done -> save(input); done(true) }, onDelete = {}, onPair = {},
                    onUpdate = { _, input, done -> save(input); done(WorkspaceSaveResult.Saved) },
                    onLoadSkills = { cwd ->
                        loaded += cwd
                        val catalog = when {
                            loaded.size == 1 -> SkillCatalog(failed = true)
                            cwd == "/a" -> SkillCatalog(listOf(
                                skill, skill.copy(name = "off", enabled = false), skill.copy(name = "weekly", kind = RemoteSkillOption.Kind.Scene),
                            ))
                            else -> SkillCatalog(listOf(skill.copy(name = "Team Report", alias = "Summary")))
                        }
                        state = state.copy(skillCatalogs = state.skillCatalogs + (checkNotNull(cwd) to catalog))
                    },
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Report")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Write @skill:inline")
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("First · /a").performClick()
        composeRule.onNodeWithTag("auto.skill").performScrollTo().performClick()
        composeRule.onNodeWithTag("skills.retry").performClick()
        composeRule.onNodeWithTag("skills.option.skill:off").assertDoesNotExist()
        composeRule.onNodeWithTag("skills.option.scene:weekly").assertDoesNotExist()
        composeRule.onNodeWithTag("skills.search").performTextInput("highlights")
        composeRule.onNodeWithTag("skills.option.skill:Release Notes").performClick()
        composeRule.onNodeWithTag("auto.skill").performScrollTo().assertTextContains("Highlights", substring = true)
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("Target · /b").performClick()
        composeRule.onNodeWithTag("auto.reviewSkill").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.skill").performScrollTo().performClick()
        composeRule.onNodeWithTag("skills.option.skill:Release Notes").assertDoesNotExist()
        composeRule.onNodeWithTag("skills.option.skill:Team Report").performClick()
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.onNodeWithTag("auto.skill.report").assertTextContains("Team Report", substring = true)
        composeRule.onNodeWithText("Write @skill:inline").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.edit.report").performClick()
        composeRule.onNodeWithTag("auto.prompt").assertTextContains("Write @skill:inline")
        composeRule.onNodeWithTag("auto.removeSkill").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.skill.report").assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(listOf<String?>("/a", "/a", "/b"), loaded)
            assertEquals(listOf("@skill:\"Team Report\" Write @skill:inline", "Write @skill:inline"), saved)
        }
    }

    @Test
    fun choosesATaskExpertKeepsTheDraftAndClearsItForFutureChats() {
        val desk = checkNotNull(connected.link.desktop).copy(
            automationManagement = true, sessionAgents = true, automationAgents = true, automationBinding = true,
        )
        val agent = RemoteAgentProfileSummary("review", "Reviewer", description = "Organize notes", libraryHandle = "editor")
        val choices = mutableListOf<String?>()
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk)))
        val template = RemoteAutomationTask(
            "summary", "Summary", "Report", scheduleKind = "daily", updatedAt = 7, projectCwd = "/a",
            targetMode = "new-session", timing = RemoteAutomationTiming("daily", 9, 0),
        )
        fun save(input: RemoteAutomationCreateRequest) {
            choices.add(input.agentProfileId)
            state = state.copy(automations = listOf(template.copy(
                agentProfileId = input.agentProfileId,
                agentName = input.agentProfileId?.let { agent.name },
            )))
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { request, done -> save(request); done(true) }, onDelete = {}, onPair = {},
                    onLoadAgents = { listOf(agent) },
                    onUpdate = { _, request, done -> save(request); done(WorkspaceSaveResult.Saved) },
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Summary")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Report")
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("First · /a").performClick()
        composeRule.onNodeWithTag("auto.agent").performScrollTo().performClick()
        composeRule.onNodeWithTag("sessionAgent.search").performTextInput("@editor")
        composeRule.onNodeWithTag("sessionAgent.review").performClick()
        composeRule.onNodeWithTag("auto.reuse").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.agent").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.fresh").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.agent").performScrollTo().assertTextContains("Reviewer", substring = true)
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.onNodeWithTag("auto.agent.summary").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.edit.summary").performClick()
        composeRule.onNodeWithTag("auto.templates").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.enabled").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.policy").performScrollTo().assertTextContains(str(Res.string.task_policy_unavailable))
        composeRule.onNodeWithTag("auto.agent").performScrollTo().performClick()
        composeRule.onNodeWithTag("sessionAgent.review").assertIsSelected()
        composeRule.onNodeWithTag("sessionAgent.plain").performClick()
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.agent.summary").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(listOf("review", null), choices) }
    }

    @Test
    fun waitsForTheProjectListBeforeOfferingAnEmptyStateAndKeepsTheProjectOnRetry() {
        var current by mutableStateOf(connected)
        val project = AutomationProjectScope.choices(connected.projects, emptyList()).first { it.cwd == "/a" }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = current, initialProject = project, onBack = {},
                    onRefresh = {
                        if (current.automationLoad == AutomationListLoad.Failed) {
                            current = current.copy(automationLoad = AutomationListLoad.Ready)
                        }
                    },
                    onToggle = { _, _ -> }, onRunNow = { _, _ -> }, onCreate = { _, _ -> }, onDelete = {}, onPair = {},
                )
            }
        }
        val empty = composeRule.onNodeWithText(str(Res.string.task_overview_empty))
        empty.assertDoesNotExist()
        composeRule.runOnIdle { current = current.copy(automationLoad = AutomationListLoad.Loading) }
        empty.assertDoesNotExist()
        composeRule.runOnIdle { current = current.copy(automationLoad = AutomationListLoad.Failed) }
        empty.assertDoesNotExist()
        composeRule.onNodeWithText(str(Res.string.task_overview_failed)).assertIsDisplayed()
        composeRule.onNodeWithTag("auto.scope").assertTextContains("First · /a")
        composeRule.onNodeWithText(str(Res.string.task_overview_retry)).performClick()
        empty.assertIsDisplayed()
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.project").assertTextContains("First · /a")
    }

    @Test
    fun picksFiveCronFieldsAndKeepsTextOnlyDatesThroughPreviewAndSave() {
        val desk = checkNotNull(connected.link.desktop).copy(
            automationManagement = true, automationCalendar = true, automationCron = true,
        )
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk)))
        val finalPlan = "*/15 9-11 L * 5-7"
        val previewReady = CompletableDeferred<Unit>()
        var saved: RemoteAutomationCreateRequest? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onDelete = {}, onPair = {}, onUpdate = { _, _, _ -> },
                    onCreate = { request, done ->
                        saved = request
                        state = state.copy(automations = listOf(RemoteAutomationTask(
                            "pick", request.name, request.prompt, scheduleKind = "custom", timing = request.timing,
                            enabled = request.enabled, projectCwd = "/a", updatedAt = 1L, targetMode = "new-session",
                        )))
                        done(true)
                    },
                    onPreview = { request ->
                        if (request.cron == finalPlan) previewReady.await()
                        AutomationPreviewResult.Ready(AutomationPreview("Asia/Kathmandu", 1_800_000_000_000L))
                    },
                )
            }
        }
        fun open(field: String) = composeRule.onNodeWithTag("auto.cron.$field").performScrollTo().performClick()
        fun choose(value: Int) = composeRule.onNodeWithTag("auto.cron.value.$value").performScrollTo().performClick()
        fun apply() = composeRule.onNodeWithTag("auto.cron.apply").performClick()
        val text = composeRule.onNodeWithTag("auto.cron")
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Inspect")
        composeRule.onNodeWithTag("auto.enabled").performClick()
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Report")
        composeRule.onNodeWithTag("auto.interval").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        open("start")
        open("minute")
        choose(15)
        composeRule.onNodeWithTag("auto.cron.cancel").performClick()
        text.assertTextContains("0 9 * * *")
        open("minute")
        choose(15); choose(30); choose(45)
        apply()
        open("hour")
        choose(10); choose(11)
        apply()
        open("day")
        choose(1)
        apply()
        open("month")
        choose(2); choose(9)
        apply()
        open("weekday")
        choose(0); choose(5)
        apply()
        text.assertTextContains("0,15,30,45 9-11 1 2,9 0,5")
        composeRule.onNodeWithText(str(Res.string.cron_picker_either)).performScrollTo().assertIsDisplayed()
        open("month")
        composeRule.onNodeWithTag("auto.cron.any").performClick()
        apply()
        text.performScrollTo().assertTextContains("0,15,30,45 9-11 1 * 0,5")
        text.performTextReplacement("* * * * *")
        composeRule.onNodeWithText(str(Res.string.cron_picker_every_minute)).performScrollTo().assertIsDisplayed()
        text.performScrollTo().performTextReplacement("*/15 9 L * 5-7")
        composeRule.onNodeWithTag("auto.cron.day").performScrollTo().assertIsNotEnabled()
            .assertTextContains(str(Res.string.cron_picker_text_only))
        open("minute")
        composeRule.onNodeWithTag("auto.cron.value.30").performScrollTo().assertIsSelected()
        apply()
        text.assertTextContains("*/15 9 L * 5-7")
        open("hour")
        choose(10); choose(11)
        apply()
        val create = composeRule.onNodeWithTag("auto.create")
        composeRule.mainClock.advanceTimeBy(350)
        create.assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.preview").assertDoesNotExist()
        previewReady.complete(Unit)
        composeRule.onNodeWithTag("auto.preview").performScrollTo().assertTextContains("Asia/Kathmandu", substring = true)
        create.performClick()
        composeRule.runOnIdle {
            assertEquals(finalPlan, saved?.cron)
            assertEquals(false, saved?.enabled)
        }
        composeRule.onNodeWithTag("auto.edit.pick").performClick()
        text.performScrollTo().assertTextContains(finalPlan)
    }

    @Test
    fun validatesCustomCronClearsStalePreviewsAndReopensTheSavedExpression() {
        val desk = checkNotNull(connected.link.desktop).copy(automationManagement = true, automationCalendar = true)
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk)))
        val plans = mutableListOf<RemoteAutomationTiming>()
        var online = false
        var cancelled = false
        fun save(input: RemoteAutomationCreateRequest) {
            val timing = checkNotNull(input.timing)
            plans.add(timing)
            state = state.copy(automations = listOf(RemoteAutomationTask(
                "plan", input.name, input.prompt, scheduleKind = timing.scheduleKind, timing = timing,
                projectCwd = "/a", updatedAt = plans.size.toLong(), targetMode = "new-session",
            )))
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { request, done -> save(request); done(true) },
                    onUpdate = { _, request, done -> save(request); done(WorkspaceSaveResult.Saved) },
                    onDelete = {}, onPair = {},
                    onPreview = { request ->
                        when (request.cron) {
                            "99 9 * * *" -> AutomationPreviewResult.Invalid
                            "0 1 * * *" -> try { awaitCancellation() } finally { cancelled = true }
                            "5 6 * * 1-5" -> if (!online) AutomationPreviewResult.Unavailable else {
                                AutomationPreviewResult.Ready(AutomationPreview("Asia/Kathmandu", 1_800_000_000_000L))
                            }
                            else -> AutomationPreviewResult.Ready(AutomationPreview("Asia/Shanghai", 1_800_000_000_000L))
                        }
                    },
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Weekdays")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Check")
        val custom = composeRule.onNodeWithTag("auto.custom")
        custom.assertDoesNotExist()
        composeRule.runOnIdle { state = state.copy(link = state.link.copy(desktop = desk.copy(automationCron = true))) }
        custom.performScrollTo().performClick()
        val field = composeRule.onNodeWithTag("auto.cron")
        field.performScrollTo().assertTextContains("0 9 * * *")
        val submit = composeRule.onNodeWithTag("auto.create")
        val preview = composeRule.onNodeWithTag("auto.preview")
        composeRule.mainClock.advanceTimeBy(350)
        preview.performScrollTo().assertTextContains("Asia/Shanghai", substring = true)
        field.performScrollTo().performTextReplacement("0 9 * *")
        preview.assertDoesNotExist()
        submit.assertIsNotEnabled()
        field.performTextReplacement("99 9 * * *")
        composeRule.mainClock.advanceTimeBy(350)
        composeRule.onNodeWithTag("auto.cron.invalid").performScrollTo().assertIsDisplayed()
        submit.assertIsNotEnabled()
        field.performScrollTo().performTextReplacement("0 1 * * *")
        composeRule.mainClock.advanceTimeBy(350)
        submit.assertIsNotEnabled()
        field.performTextReplacement("5 6 * * 1-5")
        composeRule.mainClock.advanceTimeBy(350)
        val retry = composeRule.onNodeWithTag("auto.preview.retry")
        retry.performScrollTo().assertIsDisplayed()
        submit.assertIsNotEnabled()
        composeRule.runOnIdle {
            assertTrue(cancelled)
            assertTrue(plans.isEmpty())
            online = true
        }
        retry.performClick()
        composeRule.mainClock.advanceTimeBy(350)
        preview.performScrollTo().assertTextContains("Asia/Kathmandu", substring = true)
        composeRule.onNodeWithTag("auto.weekly").performScrollTo().performClick()
        custom.performScrollTo().performClick()
        field.performScrollTo().assertTextContains("5 6 * * 1-5")
        composeRule.mainClock.advanceTimeBy(350)
        submit.assertIsEnabled().performClick()
        val edit = composeRule.onNodeWithTag("auto.edit.plan")
        edit.performClick()
        field.performScrollTo().assertTextContains("5 6 * * 1-5")
        field.performTextReplacement("15 8 L * *")
        composeRule.mainClock.advanceTimeBy(350)
        preview.performScrollTo().assertTextContains("Asia/Shanghai", substring = true)
        composeRule.onNodeWithTag("auto.save").assertIsEnabled().performClick()
        edit.performClick()
        field.performScrollTo().assertTextContains("15 8 L * *")
        composeRule.runOnIdle { assertEquals(listOf("5 6 * * 1-5", "15 8 L * *"), plans.map { it.cron }) }
    }

    @Test
    fun previewsAnHourlyPlanThenEditsTheTaskToRunOnSelectedDatesAndMonthEnd() {
        val desk = checkNotNull(connected.link.desktop).copy(automationManagement = true, automationCalendar = true)
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk)))
        var previewAvailable = false
        var oldPreviewCancelled = false
        val plans = mutableListOf<RemoteAutomationTiming>()
        val previews = mutableListOf<RemoteAutomationTiming>()
        fun save(input: RemoteAutomationCreateRequest) {
            val timing = checkNotNull(input.timing)
            plans.add(timing)
            state = state.copy(automations = listOf(RemoteAutomationTask(
                "clock", input.name, input.prompt, scheduleKind = timing.scheduleKind, timing = timing,
                projectCwd = checkNotNull(input.projectCwd), updatedAt = 7, targetMode = "new-session",
            )))
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { request, done -> save(request); done(true) },
                    onDelete = {}, onPair = {},
                    onPreview = { request ->
                        previews.add(checkNotNull(request.timing))
                        if (request.scheduleKind == "daily") {
                            try {
                                awaitCancellation()
                            } finally {
                                oldPreviewCancelled = true
                            }
                        }
                        if (previewAvailable) AutomationPreviewResult.Ready(AutomationPreview("Asia/Kathmandu", 1_800_000_000_000L))
                        else AutomationPreviewResult.Unavailable
                    },
                    onUpdate = { _, request, done -> save(request); done(WorkspaceSaveResult.Saved) },
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Report")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Summarize")
        composeRule.mainClock.advanceTimeBy(350)
        composeRule.onNodeWithTag("auto.hourly").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.minute").performScrollTo().performTextReplacement("60")
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.minute").performTextReplacement("45")
        composeRule.mainClock.advanceTimeBy(350)
        composeRule.onNodeWithTag("auto.preview.retry").performScrollTo().assertIsDisplayed()
        composeRule.runOnIdle {
            assertTrue(oldPreviewCancelled)
            previewAvailable = true
        }
        composeRule.onNodeWithTag("auto.preview.retry").performClick()
        composeRule.mainClock.advanceTimeBy(350)
        composeRule.onNodeWithTag("auto.preview").performScrollTo()
            .assertTextContains("Asia/Kathmandu", substring = true)
            .assertTextContains(":45", substring = true)
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("First · /a").performClick()
        composeRule.onNodeWithTag("auto.create").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("auto.edit.clock").performClick()
        composeRule.onNodeWithTag("auto.minute").performScrollTo().assertTextContains("45")
        composeRule.onNodeWithTag("auto.monthly").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.preview").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.monthday.31").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.monthday.1").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.lastDay").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(350)
        composeRule.onNodeWithTag("auto.preview").performScrollTo()
            .assertTextContains("Asia/Kathmandu", substring = true)
            .assertTextContains(":45", substring = true)
        composeRule.onNodeWithTag("auto.save").assertIsEnabled().performClick()
        composeRule.runOnIdle {
            assertEquals(2, plans.size)
            assertEquals(RemoteAutomationTiming("hourly", minute = 45), plans.first())
            assertEquals(listOf(1, 31), plans.last().monthDays)
            assertEquals(true, plans.last().lastDay)
            assertEquals(plans.last(), previews.last())
        }
        composeRule.onNodeWithTag("auto.edit.clock").performClick()
        composeRule.onNodeWithTag("auto.monthday.31").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("auto.monthday.1").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("auto.lastDay").performScrollTo().assertIsSelected()
    }

    @Test
    fun retriesTheModelListPicksReasoningAndRestoresTheDesktopDefault() {
        val task = RemoteAutomationTask(
            "daily", "Daily", "Prompt", scheduleKind = "daily", updatedAt = 7, projectCwd = "/a",
            targetMode = "new-session", timing = RemoteAutomationTiming("daily", 8, 15),
            model = RemoteAutomationModel("old/model", "low"),
            policy = RemoteAutomationPolicy(notifyClaw = false),
        )
        val desk = checkNotNull(connected.link.desktop).copy(automationManagement = true, automationModels = true)
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk), automations = listOf(task)))
        var available = false
        val saved = mutableListOf<RemoteAutomationModel?>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> error("unexpected create") }, onDelete = {}, onPair = {},
                    onLoadModels = {
                        if (available) listOf(RemoteModelOption("local/pro", "Pro", "local", listOf("off", "high"), supportsImage = false))
                        else null
                    },
                    onUpdate = { original, update, done ->
                        saved.add(update.model)
                        state = state.copy(automations = listOf(original.copy(model = update.model)))
                        done(WorkspaceSaveResult.Saved)
                    },
                )
            }
        }
        composeRule.onNodeWithTag("auto.edit.daily").performClick()
        composeRule.onNodeWithTag("auto.policy.daily").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.policy").performScrollTo()
            .assertTextContains(str(Res.string.task_policy_no_check), substring = true)
            .assertTextContains(str(Res.string.task_policy_no_alerts), substring = true)
        composeRule.onNodeWithTag("auto.model").performScrollTo().assertIsNotEnabled()
        composeRule.runOnIdle { available = true }
        composeRule.onNodeWithTag("auto.models.retry").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.model").performScrollTo().performClick()
        composeRule.onNodeWithTag("modelSheet.model.local/pro").performClick()
        composeRule.onNodeWithTag("modelSheet.level.high").performClick()
        composeRule.onNodeWithTag("modelSheet.done").performClick()
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.model.daily").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.edit.daily").performClick()
        composeRule.onNodeWithTag("auto.model.default").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.model.daily").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(listOf(RemoteAutomationModel("local/pro", "high"), null), saved) }
    }

    @Test
    fun changesAnExistingTasksTargetAfterConfirmationAndPreservesThePreviousDraft() {
        val desk = checkNotNull(connected.link.desktop).copy(
            automationManagement = true, automationBinding = true, automationDedicated = true, automationRetarget = true,
        )
        val original = RemoteAutomationTask(
            "job", "Weekly", "Check", projectCwd = "/a", projectName = "First", scheduleKind = "daily",
            targetMode = "same-session", boundSessionId = "unloaded", updatedAt = 8, timing = RemoteAutomationTiming("daily", 9, 0),
            policy = RemoteAutomationPolicy(true, 30, RemoteAutomationPolicy.Webhooks(2, RemoteAutomationPolicy.Delivery.Failure)),
        )
        val next = RemoteSessionSummary("target", "/b", "Target", "Another conversation", null, 7, RemoteSessionStatus.Idle, false, canBindAutomation = true)
        var state by mutableStateOf(connected.copy(
            link = connected.link.copy(desktop = desk), sessions = listOf(next), automations = listOf(original),
        ))
        val edits = mutableListOf<RemoteAutomationCreateRequest>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> error("must update the original task") }, onDelete = {}, onPair = {},
                    onUpdate = { task, input, done ->
                        edits.add(input)
                        state = state.copy(automations = listOf(task.copy(
                            name = input.name, updatedAt = checkNotNull(task.updatedAt) + 1,
                            targetMode = if (input.dedicated || input.boundSessionId != null) "same-session" else "new-session",
                            boundSessionId = input.boundSessionId, projectCwd = checkNotNull(input.projectCwd),
                        )))
                        done(WorkspaceSaveResult.Saved)
                    },
                )
            }
        }
        composeRule.onNodeWithTag("auto.policy.job").assertTextContains("30", substring = true)
        composeRule.onNodeWithTag("auto.policy.job").assertTextContains(str(Res.string.task_policy_failure), substring = true)
        composeRule.onNodeWithTag("auto.edit.job").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.keep").assertIsSelected()
        composeRule.onNodeWithTag("auto.project").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.policy").performScrollTo().assertTextContains("2", substring = true)
        composeRule.onNodeWithTag("auto.name").performTextReplacement("Revised")
        composeRule.onNodeWithTag("auto.reuse").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("Target · /b").performClick()
        composeRule.onNodeWithTag("auto.select").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.target.target").performClick()
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.confirmPolicy").performScrollTo().assertTextContains("30", substring = true)
        composeRule.onNodeWithTag("auto.cancelBind").performClick()
        composeRule.runOnIdle { assertTrue(edits.isEmpty()) }
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.confirm").performClick()
        composeRule.onNodeWithTag("auto.policy.job").assertTextContains("Claw", substring = true)
        composeRule.onNodeWithTag("auto.bound.job").assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals("target", edits.single().boundSessionId)
            assertEquals("Revised", edits.single().name)
            assertEquals("/b", edits.single().projectCwd)
            assertTrue(edits.single().retarget)
        }
        composeRule.onNodeWithTag("auto.edit.job").performClick()
        composeRule.onNodeWithTag("auto.dedicated").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.confirm").performClick()
        composeRule.onNodeWithTag("auto.pending.job").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.edit.job").performClick()
        composeRule.onNodeWithTag("auto.fresh").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithTag("auto.confirm").performClick()
        composeRule.onNodeWithTag("auto.pending.job").assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(listOf(false, true, false), edits.map { it.dedicated })
            assertTrue(edits.all { it.retarget && it.projectCwd == "/b" })
            assertEquals("new-session", state.automations.single().targetMode)
        }
    }

    @Test
    fun findsTheLatestChatDirectlyFromTheTaskCardAndRetriesWhenItIsUnavailable() {
        val first = RemoteAutomationTask("report", "Report", lastRunAt = 12L, targetMode = "new-session")
        val neverRan = first.copy(id = "future", lastRunAt = null)
        var state by mutableStateOf(connected.copy(automations = listOf(first, neverRan)))
        var next: AutomationChatResult = AutomationChatResult.Unavailable
        var opened: String? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> error("unexpected create") }, onDelete = {}, onPair = {},
                    onLatestSession = { task -> assertEquals("report", task.id); next },
                    onHistory = { _, _ -> error("opening a task card should not page the history") },
                    onOpenSession = { opened = it },
                )
            }
        }
        composeRule.onNodeWithTag("auto.latest.report").assertDoesNotExist()
        composeRule.runOnIdle {
            state = state.copy(link = state.link.copy(desktop = state.link.desktop?.copy(automationLatest = true)))
        }
        composeRule.onNodeWithTag("auto.latest.future").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.latest.report").performClick()
        composeRule.onNodeWithTag("auto.noChat.report").assertIsDisplayed()
        composeRule.runOnIdle { assertNull(opened); next = AutomationChatResult.Failed }
        composeRule.onNodeWithTag("auto.latest.report").performClick()
        composeRule.onNodeWithTag("auto.chatFailed.report").assertIsDisplayed()
        composeRule.runOnIdle { next = AutomationChatResult.Available("old") }
        composeRule.onNodeWithTag("auto.latest.report").performClick()
        composeRule.runOnIdle { assertEquals("old", opened) }
        composeRule.onNodeWithTag("auto.chatFailed.report").assertDoesNotExist()
    }

    @Test
    fun opensTheChosenProjectsHistoryLoadsMoreKeepsOlderRunsAndOpensTheirChat() {
        val task = RemoteAutomationTask("daily", "Daily", projectCwd = "/a", projectName = "First")
        val older = RemoteAutomationRun("old", 1234, "success", "chat", "Earlier report", null, null, null, taskName = "Audit")
        var state by mutableStateOf(connected.copy(automations = listOf(task)))
        val scopes = mutableListOf<AutomationHistorySource>()
        var updated = false
        var opened: String? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> error("unexpected create") }, onDelete = {}, onPair = {},
                    onHistory = { source, before ->
                        scopes.add(source)
                        when (before) {
                            null -> RemoteAutomationHistory(listOf(older.copy(
                                id = "new", startedAt = 5678, sessionId = null, taskName = "Daily",
                                preview = if (updated) "Ready" else null, status = if (updated) "success" else "running",
                            )), true)
                            "new" -> RemoteAutomationHistory(listOf(older), false)
                            else -> error("invalid history cursor")
                        }
                    },
                    onOpenSession = { opened = it },
                )
            }
        }
        val open = composeRule.onNodeWithTag("auto.projectHistory")
        open.assertDoesNotExist()
        composeRule.onNodeWithTag("auto.scope").performClick()
        composeRule.onNodeWithText("First · /a").performClick()
        open.assertDoesNotExist()
        composeRule.runOnIdle {
            val desk = checkNotNull(state.link.desktop).copy(automationProjectHistory = true, automationEvents = true)
            state = state.copy(link = state.link.copy(desktop = desk))
        }
        open.performClick()
        composeRule.waitUntil(5_000) { composeRule.onNodeWithTag("auto.historyTask.new").isDisplayed() }
        composeRule.onNodeWithText(str(Res.string.task_scope_history_hint)).assertIsDisplayed()
        composeRule.onNodeWithTag("auto.historyTask.new").assertTextContains("Daily")
        val list = composeRule.onNodeWithTag("auto.historyRows")
        list.performScrollToNode(hasTestTag("auto.moreHistory"))
        composeRule.onNodeWithTag("auto.moreHistory").performClick()
        composeRule.waitForIdle()
        list.performScrollToNode(hasTestTag("auto.historyTask.old"))
        composeRule.onNodeWithTag("auto.historyTask.old").assertTextContains("Audit")
        composeRule.runOnIdle { updated = true; state = state.copy(automationChanges = 1) }
        composeRule.waitForIdle()
        list.performScrollToNode(hasText("Ready"))
        composeRule.onNodeWithText("Ready").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("auto.open.old"))
        composeRule.onNodeWithTag("auto.open.old").performClick()
        composeRule.runOnIdle {
            assertEquals("chat", opened)
            assertEquals(setOf<AutomationHistorySource>(AutomationHistorySource.Project("/a")), scopes.toSet())
        }
        list.assertDoesNotExist()
    }

    @Test
    fun filtersByProjectPausesOnlyTheMatchingTaskAndCreatesInThatProject() {
        val tasks = listOf(
            RemoteAutomationTask("a", "Daily", "Report", enabled = true, projectCwd = "/a", projectName = "Docs"),
            RemoteAutomationTask("b", "Daily", "Report", enabled = true, projectCwd = "/b", projectName = "Docs"),
            RemoteAutomationTask("c", "Chat digest", projectCwd = "/chat"),
        )
        var state by mutableStateOf(connected.copy(
            projects = connected.projects.map { it.copy(name = "Docs") } + RemoteProjectSummary("/chat", "Chat", "conversation", 0),
            automations = tasks,
        ))
        val created = mutableListOf<RemoteAutomationCreateRequest>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onRunNow = { _, _ -> }, onDelete = {}, onPair = {},
                    onToggle = { id, enabled ->
                        state = state.copy(automations = state.automations.map { if (it.id == id) it.copy(enabled = enabled) else it })
                    },
                    onCreate = { request, done ->
                        created.add(request)
                        state = state.copy(automations = listOf(RemoteAutomationTask(
                            "new", request.name, request.prompt, enabled = request.enabled, projectCwd = checkNotNull(request.projectCwd),
                        )) + state.automations)
                        done(true)
                    },
                )
            }
        }
        fun chooseProject(label: String) {
            composeRule.onNodeWithTag("auto.scope").performClick()
            composeRule.onNodeWithText(label).performClick()
        }
        chooseProject("Docs · /b")
        composeRule.onNodeWithTag("auto.search").performTextInput("report")
        composeRule.onNodeWithTag("auto.filter.enabled").performClick()
        composeRule.onNodeWithTag("auto.status.b").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.status.a").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Daily").performClick()
        composeRule.onNodeWithTag("auto.reset").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(listOf(true, false, false), state.automations.map { it.enabled }) }
        composeRule.onNodeWithTag("auto.filter.paused").performClick()
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.project").performScrollTo().assertTextContains("Docs · /b")
        composeRule.onNodeWithTag("auto.name").performScrollTo().performTextInput("Night")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Report")
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.runOnIdle { assertEquals("/b", created.single().projectCwd) }
        composeRule.onNodeWithText("Night").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.filter.enabled").performClick()
        composeRule.onNodeWithText("Night").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.filter.all").performClick()
        chooseProject(str(Res.string.work_conversation))
        composeRule.onNodeWithTag("auto.clear").performClick()
        composeRule.onNodeWithText("Chat digest").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.filter.enabled").performClick()
        composeRule.onNodeWithTag("auto.reset").performClick()
        composeRule.onNodeWithTag("auto.scope").assertTextContains(str(Res.string.task_scope_all))
    }

    @Test
    fun updatesTheVisibleCountdownAndHidesItExactlyWhenDue() {
        val clock = composeRule.mainClock
        val epoch = 1_735_689_600_000L
        val task = RemoteAutomationTask("brief", "Brief", lastRunAt = epoch - 1000, enabled = true, nextRunAt = epoch + 125_000)
        clock.autoAdvance = false
        try {
            val start = clock.currentTime
            composeRule.setContent {
                AstraviaTheme(ThemeMode.Light) {
                    AutomationRunTimes(task) { epoch + clock.currentTime - start }
                }
            }
            clock.advanceTimeByFrame()
            val next = composeRule.onNodeWithTag("auto.next.brief")
            next.assertTextContains(str(Res.plurals.task_countdown_minutes, 2), substring = true)
            clock.advanceTimeBy(61_000)
            next.assertTextContains(str(Res.plurals.task_countdown_minutes, 1), substring = true)
            clock.advanceTimeBy(63_000)
            next.assertExists()
            clock.advanceTimeBy(1_100)
            next.assertDoesNotExist()
            composeRule.onNodeWithTag("auto.last.brief").assertExists()
        } finally {
            clock.autoAdvance = true
        }
    }

    @Test
    fun checksRunTimesAndPausesThePlanWithoutLosingThePreviousRun() {
        val task = RemoteAutomationTask(
            "digest", "Daily digest", enabled = true, lastRunAt = 1_735_689_600_000L, nextRunAt = System.currentTimeMillis() + 3_600_000L,
        )
        var state by mutableStateOf(connected.copy(automations = listOf(task)))
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {},
                    onToggle = { _, enabled -> state = state.copy(automations = listOf(task.copy(enabled = enabled))) },
                    onRunNow = { _, _ -> }, onCreate = { _, _ -> error("unexpected create") }, onDelete = {}, onPair = {},
                )
            }
        }
        val last = composeRule.onNodeWithTag("auto.last.digest")
        val next = composeRule.onNodeWithTag("auto.next.digest")
        last.assertTextContains(str(Res.string.task_time_last), substring = true)
        next.assertTextContains(str(Res.string.task_time_next), substring = true)
        next.assertTextContains(str(Res.plurals.task_countdown_hours, 1), substring = true)
        val dates = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        last.assertTextContains(dates.format(java.util.Date(checkNotNull(task.lastRunAt))), substring = true)
        next.assertTextContains(dates.format(java.util.Date(checkNotNull(task.nextRunAt))), substring = true)
        val toggle = composeRule.onNodeWithContentDescription("Daily digest")
        toggle.performClick()
        next.assertDoesNotExist()
        last.assertIsDisplayed()
        toggle.performClick()
        next.assertIsDisplayed()
        composeRule.runOnIdle { state = state.copy(automations = listOf(task.copy(lastRunAt = null, nextRunAt = 1))) }
        last.assertDoesNotExist()
        next.assertDoesNotExist()
    }

    @Test
    fun newlyCreatedTasksRemainFirstAfterARefreshAndAnOlderEdit() {
        val first = RemoteAutomationTask("first", "First", "Review", projectCwd = "/a", enabled = true, createdAt = 10)
        var current by mutableStateOf(connected.copy(automations = listOf(first)))
        var stored = listOf(first)
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = current, onBack = {}, onRefresh = { current = current.copy(automations = stored) },
                    onToggle = { _, _ -> }, onRunNow = { _, _ -> }, onDelete = {}, onPair = {},
                    initialProject = AutomationProjectScope("/a", "First", false),
                    onCreate = { request, done ->
                        val new = first.copy(id = "latest", name = request.name, prompt = request.prompt, createdAt = 20)
                        stored = listOf(first.copy(name = "Revised", updatedAt = 90), new)
                        current = current.copy(automations = listOf(new, first))
                        done(true)
                    },
                )
            }
        }
        fun top(id: String) = composeRule.onNodeWithTag("auto.toggle.$id").fetchSemanticsNode().boundsInRoot.top
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Latest")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Review")
        composeRule.onNodeWithTag("auto.create").performClick()
        assertTrue(top("latest") < top("first"))
        composeRule.runOnIdle { current = current.copy(automationChanges = 1) }
        composeRule.onNodeWithText("Revised").assertExists()
        assertTrue(top("latest") < top("first"))
        composeRule.onNodeWithTag("auto.search").performTextInput("review")
        composeRule.onNodeWithTag("auto.filter.enabled").performClick()
        assertTrue(top("latest") < top("first"))
    }

    @Test
    fun searchesInstructionsAndFiltersTasksWhileDesktopStatusChanges() {
        val running = RemoteAutomationTask("live", "Morning", "Write report", running = true)
        val paused = RemoteAutomationTask("pause", "Report archive", "Summary")
        val done = RemoteAutomationTask("done", "Done", "Report", scheduleKind = "once", lastRunAt = 0)
        val missing = done.copy(id = "missing", name = "Unlinked", suspendedReason = "project-removed")
        val other = RemoteAutomationTask("other", "Unrelated", "More notes", enabled = true)
        var state by mutableStateOf(connected.copy(automations = listOf(running, paused, done, missing, other)))
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> error("unexpected create") }, onDelete = {}, onPair = {},
                )
            }
        }
        val search = composeRule.onNodeWithTag("auto.search")
        search.performTextInput("  RePORT ")
        composeRule.onNodeWithTag("auto.filter.enabled").performClick()
        composeRule.onNodeWithText("Morning").assertIsDisplayed()
        composeRule.onNodeWithText("Report archive").assertDoesNotExist()
        composeRule.runOnIdle {
            state = state.copy(automationChanges = 1, automations = listOf(running.copy(running = false), paused, done, missing, other))
        }
        composeRule.onNodeWithTag("auto.reset").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.filter.paused").performClick()
        composeRule.onNodeWithText("Morning").assertIsDisplayed()
        search.performTextReplacement("unlinked")
        composeRule.onNodeWithTag("auto.status.missing").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.filter.done").performClick()
        composeRule.onNodeWithTag("auto.reset").performClick()
        composeRule.onNodeWithTag("auto.filter.all").assertIsSelected()
        composeRule.onNodeWithTag("auto.filter.done").performClick()
        composeRule.onNodeWithTag("auto.status.done").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.status.missing").assertDoesNotExist()
        search.performTextInput("xx")
        composeRule.onNodeWithTag("auto.clear").performClick()
        composeRule.onNodeWithTag("auto.status.done").assertIsDisplayed()
    }

    @Test
    fun refreshesLiveTasksAndHistoryDuringPaginationWithoutReplacingTheEditDraft() {
        val desk = checkNotNull(connected.link.desktop).copy(automationManagement = true, automationEvents = true)
        val original = RemoteAutomationTask(
            "report", "Summary", "Outline", projectCwd = "/a", targetMode = "new-session",
            updatedAt = 7, scheduleKind = "daily", timing = RemoteAutomationTiming("daily", 8, 15),
        )
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk), automations = listOf(original)))
        val started = RemoteAutomationRun("run", 4000, "running", "s1", null, null, null, null)
        val older = RemoteAutomationRun("older", 1000, "success", "s0", "Yesterday", null, null, null)
        val pending = CompletableDeferred<Unit>()
        var paging = false
        var finished = false
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onRefresh = {
                        if (finished) state = state.copy(automations = listOf(original.copy(name = "Ready", updatedAt = 8)))
                    },
                    onCreate = { _, _ -> error("unexpected create") }, onDelete = {}, onPair = {},
                    onUpdate = { _, _, _ -> error("unexpected save") },
                    onHistory = { _, before ->
                        if (before == null) {
                            val latest = if (finished) started.copy(status = "success", preview = "Today", durationMs = 4200) else started
                            RemoteAutomationHistory(listOf(latest), true)
                        } else {
                            paging = true
                            pending.await()
                            RemoteAutomationHistory(listOf(older), false)
                        }
                    },
                )
            }
        }
        composeRule.onNodeWithTag("auto.history.report").performClick()
        composeRule.onNodeWithTag("auto.moreHistory").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { paging }
        composeRule.runOnIdle {
            finished = true
            state = state.copy(automationChanges = 1)
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { pending.complete(Unit) }
        composeRule.waitUntil(5_000) { composeRule.onNodeWithTag("auto.elapsed.run").isDisplayed() }
        composeRule.onNodeWithText("Today").assertIsDisplayed()
        composeRule.onNodeWithText("Yesterday").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.open.run").performClick()
        composeRule.onNodeWithText("Ready").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.edit.report").performClick()
        composeRule.onNodeWithTag("auto.name").performTextReplacement("Draft")
        composeRule.runOnIdle {
            state = state.copy(automationChanges = 2, automations = listOf(original.copy(name = "New desktop title")))
        }
        composeRule.onNodeWithTag("auto.name").assertTextContains("Draft")
    }

    @Test
    fun pagesThroughDeliveryAndMissedRunDetailsWithoutLosingTheResult() {
        val task = RemoteAutomationTask("report", "Report", "Summarize")
        val desk = checkNotNull(connected.link.desktop).copy(automationManagement = true)
        val state = connected.copy(link = connected.link.copy(desktop = desk), automations = listOf(task))
        val cursors = mutableListOf<String?>()
        var opened: String? = null
        val success = RemoteAutomationRun(
            "recent", 200_000L, "success", "s1", "Summary ready", null, null, null,
            durationMs = 61_250, notificationFailed = true,
        )
        val missed = RemoteAutomationRun(
            "earlier", 2_000L, "missed", null, null, null, "system-sleep", 3, missedUntil = 122_000L,
        )
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> error("unexpected create") }, onDelete = {}, onPair = {},
                    onHistory = { _, before ->
                        cursors.add(before)
                        if (before == null) RemoteAutomationHistory(listOf(success), true)
                        else RemoteAutomationHistory(listOf(missed), false)
                    },
                    onOpenSession = { opened = it },
                )
            }
        }
        composeRule.onNodeWithTag("auto.history.report").performClick()
        composeRule.waitUntil(5_000) { composeRule.onNodeWithTag("auto.delivery.recent").isDisplayed() }
        composeRule.onNodeWithTag("auto.elapsed.recent").assertTextContains("1 ", substring = true)
        composeRule.onNodeWithText("Summary ready").assertIsDisplayed()
        val list = composeRule.onNodeWithTag("auto.historyRows")
        list.performScrollToNode(hasTestTag("auto.moreHistory"))
        composeRule.onNodeWithTag("auto.moreHistory").performClick()
        composeRule.waitUntil(5_000) { cursors.size == 2 }
        composeRule.waitForIdle()
        list.performScrollToNode(hasTestTag("auto.lastMissed.earlier"))
        val date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        composeRule.onNodeWithTag("auto.lastMissed.earlier")
            .assertTextContains(date.format(java.util.Date(122_000L)), substring = true)
        composeRule.onNodeWithTag("auto.delivery.earlier").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.elapsed.earlier").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.moreHistory").assertDoesNotExist()
        list.performScrollToNode(hasTestTag("auto.open.recent"))
        composeRule.onNodeWithTag("auto.open.recent").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(null, "recent"), cursors)
            assertEquals("s1", opened)
        }
    }

    @Test
    fun editsAnExistingTaskAndOpensItsHistory() {
        val task = RemoteAutomationTask(
            "morning", "Morning", "Report", scheduleKind = "daily", updatedAt = 7, projectCwd = "/a",
            targetMode = "new-session", timing = RemoteAutomationTiming("daily", 8, 15),
        )
        val desk = checkNotNull(connected.link.desktop).copy(automationManagement = true)
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk), automations = listOf(task)))
        var session = ""
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> error("unexpected create") }, onDelete = {}, onPair = {},
                    onUpdate = { original, update, done ->
                        assertEquals(task, original)
                        assertEquals("08:15", "%02d:%02d".format(update.hour, update.minute))
                        assertEquals("/a", update.projectCwd)
                        state = state.copy(automations = listOf(task.copy(name = update.name)))
                        done(WorkspaceSaveResult.Saved)
                    },
                    onHistory = { _, _ ->
                        RemoteAutomationHistory(listOf(RemoteAutomationRun("r", 200L, "failed", "s1", null, "Busy", null, null)), false)
                    },
                    onOpenSession = { session = it },
                )
            }
        }
        composeRule.onNodeWithTag("auto.edit.morning").performClick()
        composeRule.onNodeWithTag("auto.name").performTextReplacement("Revised")
        composeRule.onNodeWithTag("auto.save").performClick()
        composeRule.onNodeWithText("Revised").assertExists()
        composeRule.onNodeWithTag("auto.history.morning").performClick()
        composeRule.waitUntil(5_000) { composeRule.onNodeWithText("Busy").isDisplayed() }
        composeRule.onNodeWithTag("auto.open.r").performClick()
        composeRule.runOnIdle { assertEquals("s1", session) }
    }

    @Test
    fun reviewsADedicatedTaskBeforeCreatingAndOpensItsFirstSavedChat() {
        val desk = checkNotNull(connected.link.desktop).copy(
            automationBinding = true, automationDedicated = true, sessionAgents = true, automationAgents = true,
        )
        val agent = RemoteAgentProfileSummary("editor", "Editor", libraryHandle = "editor")
        val chat = RemoteSessionSummary("first", "/a", "First", "Weekly", null, 2, RemoteSessionStatus.Idle, false)
        val pending = RemoteAutomationTask(
            "job", "Weekly", "Review", projectCwd = "/a", targetMode = "same-session", agentProfileId = agent.id, agentName = agent.name,
        )
        var state by mutableStateOf(connected.copy(link = connected.link.copy(desktop = desk)))
        var created: RemoteAutomationCreateRequest? = null
        var opened: String? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> },
                    onRunNow = { _, done ->
                        state = state.copy(sessions = listOf(chat), automations = listOf(pending.copy(boundSessionId = chat.id)))
                        done(true)
                    },
                    onCreate = { request, done ->
                        created = request
                        state = state.copy(automations = listOf(pending))
                        done(true)
                    },
                    onLoadAgents = { listOf(agent) },
                    onDelete = {}, onPair = {}, onOpenSession = { opened = it },
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.enabled").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Weekly")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Review")
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("First · /a").performClick()
        composeRule.onNodeWithTag("auto.fresh").assertIsSelected()
        composeRule.onNodeWithTag("auto.reuse").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.dedicated").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.select").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.agent").performScrollTo().performClick()
        composeRule.onNodeWithTag("sessionAgent.editor").performClick()
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.onNodeWithText("/a").assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.task_activation_paused)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auto.cancelBind").performClick()
        composeRule.runOnIdle { assertNull(created) }
        composeRule.onNodeWithTag("auto.dedicated").assertIsSelected()
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.onNodeWithTag("auto.confirm").performClick()
        composeRule.runOnIdle {
            assertEquals(true, created?.dedicated)
            assertEquals(false, created?.enabled)
            assertEquals("editor", created?.agentProfileId)
            assertEquals("/a", created?.projectCwd)
            assertNull(created?.boundSessionId)
        }
        composeRule.onNodeWithTag("auto.pending.job").assertIsDisplayed()
        composeRule.onNodeWithTag("auto.bound.job").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.run.job").performClick()
        composeRule.onNode(hasAnyAncestor(isDialog()) and hasText(str(Res.string.automations_run_now))).performClick()
        composeRule.onNodeWithTag("auto.pending.job").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.bound.job").performClick()
        composeRule.runOnIdle { assertEquals("first", opened) }
    }

    @Test
    fun selectsAnEarlierChatReviewsPermissionsAndOpensTheBoundTask() {
        val first = RemoteSessionSummary("first", "/a", "First", "First conversation", null, 2, RemoteSessionStatus.Idle, false, canBindAutomation = true)
        val older = first.copy(id = "old", projectCwd = "/b", title = "Release report", preview = "Needle", projectName = "Target")
        var current by mutableStateOf(connected.copy(
            link = connected.link.copy(desktop = connected.link.desktop?.copy(automationBinding = true)),
            sessions = listOf(
                first,
                older.copy(id = "removed", worktree = RemoteSessionWorktree(removed = true)),
                older.copy(id = "read-only", canBindAutomation = false),
            ),
            nextSessionsBefore = "read-only",
        ))
        var created: RemoteAutomationCreateRequest? = null
        var opened: String? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = current, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { request, done ->
                        created = request
                        current = current.copy(automations = listOf(RemoteAutomationTask(
                            "job", request.name, targetMode = "same-session", boundSessionId = request.boundSessionId, projectCwd = "/b",
                        )))
                        done(true)
                    },
                    onDelete = {}, onPair = {}, onOpenSession = { opened = it },
                    onLoadMoreSessions = { current = current.copy(sessions = current.sessions + older, nextSessionsBefore = null) },
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Report")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Continue")
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("First · /a").performClick()
        composeRule.onNodeWithTag("auto.reuse").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.select").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.target.first").performClick()
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("Target · /b").performClick()
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.select").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.target.first").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.target.read-only").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.target.removed").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.search").performTextInput("needle")
        composeRule.onNodeWithTag("auto.earlier").performClick()
        composeRule.onNodeWithTag("auto.target.old").performClick()
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.onNodeWithTag("auto.cancelBind").performClick()
        composeRule.runOnIdle { assertEquals(null, created) }
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.runOnIdle { current = current.copy(sessions = current.sessions - older) }
        composeRule.onNodeWithTag("auto.confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.cancelBind").performClick()
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        composeRule.runOnIdle { current = current.copy(sessions = current.sessions + older) }
        composeRule.onNodeWithTag("auto.select").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.target.old").performClick()
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.onNodeWithTag("auto.confirm").performClick()
        composeRule.runOnIdle {
            assertEquals("old", created?.boundSessionId)
            assertEquals("/b", created?.projectCwd)
            assertEquals("Report", created?.name)
            assertEquals("Continue", created?.prompt)
            assertEquals(9, created?.hour)
        }
        composeRule.onNodeWithTag("auto.bound.job").performClick()
        composeRule.runOnIdle { assertEquals("old", opened) }
    }

    @Test
    fun previewsCancelsAndAppliesTemplatesWithoutLosingTheProjectOrPausedChoice() {
        val writes = mutableListOf<RemoteAutomationCreateRequest>()
        val project = AutomationProjectScope.choices(connected.projects, emptyList()).first { it.cwd == "/b" }
        val state = connected.copy(automationLoad = AutomationListLoad.Ready)
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, initialProject = project, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { request, done -> writes.add(request); done(true) }, onDelete = {}, onPair = {},
                )
            }
        }
        val menu = composeRule.onNodeWithTag("auto.templates")
        fun preview(item: String) {
            menu.performClick()
            composeRule.onNodeWithTag("auto.template.$item").performScrollTo().performClick()
        }
        val name = composeRule.onNodeWithTag("auto.name")
        val prompt = composeRule.onNodeWithTag("auto.prompt")
        val enabled = composeRule.onNodeWithTag("auto.enabled")
        val apply = composeRule.onNodeWithTag("auto.template.apply")
        composeRule.onNodeWithTag("auto.new").performClick()
        name.performTextInput("Keep")
        prompt.performTextInput("Notes")
        enabled.performScrollTo().performClick()
        preview("MorningBrief")
        composeRule.onNodeWithText(str(Res.string.task_template_morning_brief_prompt)).assertExists()
        composeRule.onNodeWithTag("auto.template.cancel").performClick()
        name.performScrollTo().assertTextContains("Keep")
        prompt.performScrollTo().assertTextContains("Notes")
        preview("MorningBrief")
        apply.performClick()
        name.performScrollTo().assertTextContains(str(Res.string.task_template_morning_brief_name))
        prompt.assertTextContains(str(Res.string.task_template_morning_brief_prompt))
        composeRule.onNodeWithTag("auto.weekly").performScrollTo().assertIsSelected()
        for (day in 1..5) composeRule.onNodeWithTag("auto.day.$day").assertIsSelected()
        composeRule.onNodeWithTag("auto.clock").performScrollTo().assertTextContains("09:00")
        preview("DailySummary")
        apply.performClick()
        name.performScrollTo().assertTextContains(str(Res.string.task_template_daily_summary_name))
        prompt.assertTextContains(str(Res.string.task_template_daily_summary_prompt))
        composeRule.onNodeWithTag("auto.daily").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("auto.day.1").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.clock").performScrollTo().assertTextContains("18:00")
        preview("WeeklyReview")
        apply.performClick()
        name.performScrollTo().assertTextContains(str(Res.string.task_template_weekly_review_name))
        name.performTextReplacement("Edited")
        enabled.assertIsOff()
        val weekly = str(Res.string.task_template_weekly_review_prompt)
        assertTrue(weekly.contains("\n"))
        prompt.performScrollTo().assertTextContains(weekly).performTextReplacement("$weekly\nDocs")
        composeRule.onNodeWithTag("auto.project").performScrollTo().assertTextContains("Target · /b")
        composeRule.runOnIdle { assertTrue(writes.isEmpty()) }
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.runOnIdle {
            val created = writes.single()
            assertEquals("Edited", created.name)
            assertEquals("$weekly\nDocs", created.prompt)
            assertEquals("/b", created.projectCwd)
            assertEquals(false, created.enabled)
            assertEquals("0 17 * * 5", created.timing?.cronDraft)
        }
    }

    @Test
    fun createsAPausedTaskFromTheEnabledListThenEnablesItFromTheCard() {
        val previous = RemoteAutomationTask("before", "Scheduled", enabled = true)
        var state by mutableStateOf(connected.copy(automations = listOf(previous)))
        val writes = mutableListOf<RemoteAutomationCreateRequest>()
        val changes = mutableListOf<Pair<String, Boolean>>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onRunNow = { _, _ -> },
                    onCreate = { request, done ->
                        writes.add(request)
                        val saved = writes.size > 1
                        if (saved) {
                            val created = RemoteAutomationTask("new", request.name, request.prompt, enabled = request.enabled)
                            state = state.copy(automations = listOf(created, previous))
                        }
                        done(saved)
                    },
                    onToggle = { id, enabled ->
                        changes.add(id to enabled)
                        state = state.copy(automations = state.automations.map { if (it.id == id) it.copy(enabled = enabled) else it })
                    },
                    onDelete = {}, onPair = {},
                )
            }
        }
        composeRule.onNodeWithTag("auto.filter.enabled").performClick()
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Draft")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Review")
        val enabled = composeRule.onNodeWithTag("auto.enabled")
        enabled.performScrollTo().assertIsOn().performClick()
        val save = composeRule.onNodeWithTag("auto.create")
        save.assertTextContains(str(Res.string.task_activation_create)).performClick()
        val problem = composeRule.onNodeWithText(str(Res.string.task_activation_failed))
        problem.assertIsDisplayed()
        enabled.performScrollTo().assertIsOff().performClick()
        problem.assertIsDisplayed()
        enabled.assertIsOn().performClick()
        save.performClick()
        composeRule.onNodeWithTag("auto.filter.paused").assertIsSelected()
        val toggle = composeRule.onNodeWithTag("auto.toggle.new")
        toggle.assertIsOff().performClick()
        composeRule.onNodeWithTag("auto.filter.enabled").performClick()
        toggle.assertIsOn()
        composeRule.runOnIdle {
            assertEquals(listOf(false, false), writes.map { it.enabled })
            assertEquals(listOf("new" to true), changes)
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        enabled.assertIsOn()
    }

    @Test
    fun onceUsesTheSelectedProjectAndAFutureInstant() {
        var created: RemoteAutomationCreateRequest? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = connected, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { request, done -> created = request; done(true) }, onDelete = {}, onPair = {},
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Agenda")
        composeRule.onNodeWithTag("auto.reuse").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.dedicated").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Write notes")
        composeRule.onNodeWithTag("auto.once").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.date").performScrollTo().performClick()
        composeRule.onNodeWithText(str(Res.string.confirm)).performClick()
        composeRule.onNodeWithTag("auto.time").performScrollTo().performClick()
        composeRule.onNodeWithText(str(Res.string.confirm)).performClick()
        composeRule.onNodeWithTag("auto.project").performScrollTo().performClick()
        composeRule.onNodeWithText("Target · /b").performClick()
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.runOnIdle {
            assertEquals("once", created?.scheduleKind)
            assertEquals(true, created?.enabled)
            assertEquals("/b", created?.projectCwd)
            assertTrue(checkNotNull(created?.at) > System.currentTimeMillis())
        }
    }

    @Test
    fun createsATeamFromALibraryExpert() {
        var state by mutableStateOf(connected.copy(
            link = connected.link.copy(desktop = connected.link.desktop!!.copy(teams = true, teamManagement = true)),
        ))
        var sent: TeamMembersDraft? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AgentTeamsScreen(
                    workState = state, onRefresh = {}, onBack = {},
                    onCreateSession = { _, _ -> error("Unexpected session") },
                    onLoadSession = { _, _ -> null }, onSendMessage = { _, _, _, _ -> false }, onAbortSession = {},
                    onManageTeam = { change, done ->
                        val draft = (change as TeamChange.Save).draft
                        state = state.copy(agentProfiles = listOf(RemoteAgentProfileSummary("a", draft.name, libraryHandle = draft.handle)))
                        done(WorkspaceSaveResult.Saved)
                    },
                    onUpdateTeam = { draft, done -> sent = draft; done(WorkspaceSaveResult.Saved) },
                )
            }
        }
        composeRule.onNodeWithTag("teams.agents").performClick()
        composeRule.onNodeWithTag("agent.create").performClick()
        composeRule.onNodeWithTag("agent.name").performTextInput("Reviewer")
        composeRule.onNodeWithTag("agent.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("agent.handle").performTextInput("review")
        composeRule.onNodeWithTag("agent.save").performClick()
        composeRule.onNodeWithText("Reviewer").assertIsDisplayed()
        composeRule.onNodeWithText("@review").assertIsDisplayed()
        composeRule.onNodeWithTag("teams.teams").performClick()
        composeRule.onNodeWithTag("team.create").performClick()
        composeRule.onNodeWithTag("team.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("team.name").performTextInput("Release")
        composeRule.onNodeWithTag("team.add.a").performScrollTo().performClick()
        composeRule.onNodeWithTag("team.save").performClick()
        composeRule.runOnIdle {
            val draft = checkNotNull(sent)
            assertEquals("Release", draft.name)
            assertEquals("profile:a", draft.leader)
        }
    }

    @Test
    fun addsAnExpertAndTransfersLeadership() {
        val member = RemoteTeamMemberSummary("m", "lead", "Lead", isLeader = true, bindingKind = "reference", responsibility = "")
        val team = RemoteTeamSummary("t", "Review team", leaderMemberId = "m", members = listOf(member), editableRevision = 1)
        val state = connected.copy(
            link = connected.link.copy(desktop = connected.link.desktop!!.copy(teams = true, teamMembers = true)),
            agentTeams = listOf(team), agentProfiles = listOf(RemoteAgentProfileSummary("a", "Reviewer", libraryHandle = "review")),
        )
        var sent: TeamMembersDraft? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AgentTeamsScreen(
                    workState = state, onRefresh = {}, onBack = {},
                    onCreateSession = { _, _ -> error("Unexpected session") },
                    onLoadSession = { _, _ -> null }, onSendMessage = { _, _, _, _ -> false }, onAbortSession = {},
                    onManageTeam = { _, _ -> error("Unexpected team management") },
                    onUpdateTeam = { draft, done -> sent = draft; done(WorkspaceSaveResult.Saved) },
                )
            }
        }
        composeRule.onNodeWithTag("team.edit.t").performClick()
        composeRule.onNodeWithTag("team.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("team.add.a").performScrollTo().performClick()
        composeRule.onNodeWithTag("team.leader.profile:a").performScrollTo().performClick()
        composeRule.onNodeWithTag("team.copy.profile:a").performScrollTo().performClick()
        composeRule.onNodeWithTag("team.save").performClick()
        composeRule.runOnIdle {
            val draft = checkNotNull(sent)
            assertEquals("profile:a", draft.leader)
            assertTrue(draft.members.last().teamCopy)
        }
    }

    @Test
    fun removingATeamCopyNeedsExplicitConfirmation() {
        val lead = RemoteTeamMemberSummary("m", "lead", "Lead", isLeader = true, bindingKind = "reference", responsibility = "")
        val editor = RemoteTeamMemberSummary("e", "editor", "Editor", bindingKind = "copy", responsibility = "")
        val team = RemoteTeamSummary("t", "Review team", leaderMemberId = "m", members = listOf(lead, editor), editableRevision = 1)
        val saved = mutableListOf<TeamMembersDraft>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                TeamMembersEditor(
                    team, emptyList(), onClose = {},
                    onSave = { draft, done -> saved.add(draft); done(WorkspaceSaveResult.Saved) },
                )
            }
        }
        composeRule.onNodeWithTag("team.remove.e").performScrollTo().performClick()
        composeRule.onNodeWithTag("team.save").performClick()
        composeRule.onNodeWithText(str(Res.string.team_editor_deletes_copy), substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Editor @editor", substring = true).assertIsDisplayed()
        composeRule.runOnIdle { assertTrue(saved.isEmpty()) }
        composeRule.onNodeWithText(str(Res.string.team_editor_confirm_action)).performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(editor), saved.single().removed)
            assertEquals("m", saved.single().leader)
        }
    }

    @Test
    fun editsABatchAndReviewsFailedTasksBeforeRetry() {
        val project = RemoteBatchProjectSummary("reports", "Reports", prompt = "Review", updatedAt = 2,
            tasks = listOf(RemoteBatchTaskItem("task", "Draft", status = "failed")))
        val state = connected.copy(batchProjects = listOf(project), link = connected.link.copy(
            desktop = connected.link.desktop!!.copy(batchTasks = true, batchConfiguration = true),
        ))
        val config = RemoteBatchConfiguration("local/text", emptyList(), 60, emptyList(), true)
        val sent = mutableListOf<RemoteBatchCreateRequest>()
        val actions = mutableListOf<BatchRecovery>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                BatchTasksScreen(
                    workState = state, onRefresh = {}, onRefreshProjects = {},
                    onAction = { _, _, _ -> error("Unexpected action") }, onBack = {},
                    onOptions = { BatchOptions(mapOf("local/text" to "Text"), mapOf("audit" to "Audit"), setOf("/a"), config) },
                    onUpdate = { _, draft -> sent.add(draft) },
                    onRecover = { _, action -> actions.add(action) },
                    onCreate = { _, _ -> error("Unexpected creation") },
                )
            }
        }
        composeRule.onNodeWithTag("batch.edit.reports").performClick()
        composeRule.onNodeWithTag("batch.folder./b").performScrollTo().performClick()
        composeRule.onNodeWithTag("batch.timeout").performScrollTo().performTextReplacement("0")
        composeRule.onNodeWithTag("batch.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("batch.timeout").performTextReplacement("30")
        composeRule.onNodeWithTag("batch.skills").performScrollTo().performClick()
        composeRule.onNodeWithTag("batch.skill.audit").performScrollTo().performClick()
        composeRule.onNodeWithTag("batch.save").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("/b"), sent.single().folders)
            assertEquals(config.copy(timeoutMinutes = 30, skills = listOf("audit")), sent.single().configuration)
        }
        composeRule.onNodeWithTag("batch.retryFailed.reports").performClick()
        composeRule.runOnIdle { assertTrue(actions.isEmpty()) }
        composeRule.onNodeWithTag("batch.confirmRecovery").performClick()
        composeRule.runOnIdle { assertEquals(BatchRecovery.Retry, actions.single()) }
    }

    @Test
    fun batchNeedsAFolderAndKeepsTheDraftOnConflict() {
        val state = connected.copy(link = connected.link.copy(
            desktop = connected.link.desktop!!.copy(batchTasks = true, batchCreate = true),
        ))
        val sent = mutableListOf<RemoteBatchCreateRequest>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                BatchTasksScreen(
                    workState = state, onRefresh = {}, onRefreshProjects = {},
                    onAction = { _, _, _ -> error("Unexpected action") }, onBack = {},
                    onOptions = { error("Older computer") }, onUpdate = { _, _ -> error("Older computer") },
                    onRecover = { _, _ -> error("Older computer") },
                    onCreate = { draft, done ->
                        sent.add(draft)
                        done(if (sent.size == 1) BatchCreationResult.NameTaken else BatchCreationResult.Created)
                    },
                )
            }
        }
        composeRule.onNodeWithTag("batch.new").performClick()
        composeRule.onNodeWithTag("batch.name").performTextInput("Reports")
        composeRule.onNodeWithTag("batch.prompt").performTextInput("Review")
        composeRule.onNodeWithTag("batch.create").assertIsNotEnabled()
        composeRule.onNodeWithTag("batch.folder./b").performScrollTo().performClick()
        composeRule.onNodeWithTag("batch.create").performClick()
        composeRule.onNodeWithTag("batch.name").performScrollTo().performTextReplacement("Reports v2")
        composeRule.onNodeWithTag("batch.create").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("Reports", "Reports v2"), sent.map { it.name })
            assertEquals(RemoteBatchCreateRequest("Reports v2", "Review", listOf("/b"), 1, false), sent.last())
        }
    }

    @Test
    fun weeklyAutomationRequiresADayAndAcceptsSeveralIncludingSunday() {
        var created: RemoteAutomationCreateRequest? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = connected,
                    onBack = {},
                    onRefresh = {},
                    onToggle = { _, _ -> },
                    onRunNow = { _, _ -> },
                    onCreate = { request, done -> created = request; done(true) },
                    onDelete = {},
                    onPair = {},
                )
            }
        }
        composeRule.onNodeWithTag("auto.new").performClick()
        composeRule.onNodeWithTag("auto.name").performTextInput("Reports")
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Summarize the updates")
        composeRule.onNodeWithTag("auto.hourly").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.monthly").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.weekly").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.day.1").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.create").assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.day.3").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.day.0").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.runOnIdle {
            assertEquals("weekly", created?.scheduleKind)
            assertEquals("[0,3]", created?.toJson()?.get("weekdays").toString())
        }
    }

    @Test
    fun projectMemoryRequiresExplicitSelectionAndSavesOnlyToThatDirectory() {
        var current by mutableStateOf(connected)
        val saves = mutableListOf<String>()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                MemoryScreen(
                    cloudMemoryEnabled = true,
                    cloudMemoryText = "",
                    workState = current,
                    onCloudMemoryEnabled = {},
                    onSaveCloudMemory = {},
                    onLoadDesktopMemory = { cwd ->
                        current = connected.copy(
                            memoryCwd = cwd,
                            memory = RemoteMemorySnapshot(RemoteMemoryFile("User"), cwd?.let { RemoteMemoryFile(it) }),
                        )
                    },
                    onSaveDesktopMemory = { scope, content, cwd, done ->
                        saves += "$scope $cwd $content"
                        done(true)
                    },
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("memory.project").performScrollTo().performClick()
        composeRule.onNodeWithTag("memory.save").assertDoesNotExist()
        composeRule.onNodeWithTag("memory.selectProject").performScrollTo().performClick()
        composeRule.onNodeWithText("Target · /b").performClick()
        composeRule.onNodeWithTag("memory.editor").performScrollTo().performTextReplacement("Updated")
        composeRule.onNodeWithTag("memory.save").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(listOf("project /b Updated"), saves) }
    }
}
