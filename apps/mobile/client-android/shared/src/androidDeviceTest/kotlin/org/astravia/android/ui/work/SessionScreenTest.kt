package org.astravia.android.ui.work

import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.astravia.android.domain.remote.SessionTerminal
import org.astravia.android.domain.remote.SessionDiagnostics
import org.astravia.android.domain.remote.ModelRequestSummary
import org.astravia.android.domain.remote.WorkflowSummary
import org.astravia.android.domain.remote.ToolRunSummary
import org.astravia.android.resources.terminal_end
import org.astravia.android.resources.panel_tasks_stop
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.runner.RunWith
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.remote.AssistantTurn
import org.astravia.android.domain.remote.GoalAction
import org.astravia.android.domain.remote.GoalResult
import org.astravia.android.domain.remote.GoalSnapshot
import org.astravia.android.domain.remote.GoalStatus
import org.astravia.android.domain.remote.SessionGoal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.MessageVersion
import org.astravia.android.domain.remote.MessageVersions
import org.astravia.android.domain.remote.MessageVersionAction
import org.astravia.android.domain.remote.MessageVersionResult
import org.astravia.android.domain.remote.QueueAction
import org.astravia.android.domain.remote.QueueRecall
import org.astravia.android.domain.remote.RemoteQueueEntry
import org.astravia.android.domain.remote.RemoteSessionQueue
import org.astravia.android.domain.work.ChatExport
import org.astravia.android.domain.work.HtmlChatExport
import org.astravia.android.domain.work.ExportMessage
import org.astravia.android.domain.work.ToolOutputException
import org.astravia.android.domain.work.ToolOutputProblem
import org.astravia.android.domain.remote.TimelineHit
import org.astravia.android.domain.remote.TimelinePage
import org.astravia.android.domain.remote.AutomationPreviewResult
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.ui.board.TaskBoardSheet
import org.astravia.android.ui.home.ProjectScreen
import org.astravia.android.domain.remote.RemoteDeviceStatus
import org.astravia.android.domain.remote.RemoteSessionWorktree
import org.astravia.android.domain.remote.RemoteFileEntry
import org.astravia.android.domain.remote.RemoteFileInfo
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.TranscriptAttachment
import org.astravia.android.domain.work.RecalledMaterials
import org.astravia.android.domain.remote.RemoteBackgroundTask
import org.astravia.android.domain.remote.RemotePlanSnapshot
import org.astravia.android.domain.remote.RemoteSessionActivitySnapshot
import org.astravia.android.domain.remote.RemoteGitStatusEntry
import org.astravia.android.domain.remote.RemoteGitStatusResponse
import org.astravia.android.domain.remote.RemoteQuestionAnswer
import org.astravia.android.domain.remote.RemoteSessionState
import org.astravia.android.domain.remote.RemoteQuestionRequest
import org.astravia.android.domain.remote.RemoteQuestionOption
import org.astravia.android.domain.remote.RemoteQuestionItem
import org.astravia.android.domain.remote.RemoteSessionStatus
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.remote.ToolCard
import org.astravia.android.domain.remote.ToolCardStatus
import org.astravia.android.domain.remote.TranscriptAction
import org.astravia.android.domain.remote.TranscriptItem
import org.astravia.android.domain.remote.TranscriptReducer
import org.astravia.android.domain.remote.TranscriptState
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.LinkStatus
import org.astravia.android.domain.work.FileContent
import org.astravia.android.domain.work.GitFileDiff
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ModelChoice
import org.astravia.android.domain.work.ProjectReference
import org.astravia.android.domain.work.ProjectReferencePage
import org.astravia.android.domain.work.ProjectReferenceScope
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.resources.Res
import org.astravia.android.resources.timeline_missing
import org.astravia.android.resources.timeline_empty
import org.astravia.android.resources.versions_protected
import org.astravia.android.resources.versions_busy
import org.astravia.android.resources.chat_media_image
import org.astravia.android.resources.chat_export_file
import org.astravia.android.resources.chat_export_html_file
import org.astravia.android.resources.chat_export_share_failed
import org.astravia.android.resources.chat_export_too_large
import org.astravia.android.resources.chat_question_title
import org.astravia.android.resources.chat_model
import org.astravia.android.resources.chat_resync
import org.astravia.android.resources.chat_steps_done
import org.astravia.android.domain.work.ToolOutput
import org.astravia.android.resources.recalled_add_prompt
import org.astravia.android.resources.files_empty
import org.astravia.android.resources.files_title
import org.astravia.android.resources.panel_plan_approve
import org.astravia.android.resources.cancel
import org.astravia.android.resources.session_delete
import org.astravia.android.resources.session_pin
import org.astravia.android.resources.session_rename
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class SessionScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun buttonIsLeftOf(leftTag: String, rightTag: String): Boolean {
        val left = composeRule.onNodeWithTag(leftTag).getUnclippedBoundsInRoot()
        val right = composeRule.onNodeWithTag(rightTag).getUnclippedBoundsInRoot()
        return left.right <= right.left
    }

    private fun buttonIsInside(innerTag: String, outerTag: String): Boolean {
        val inner = composeRule.onNodeWithTag(innerTag).getUnclippedBoundsInRoot()
        val outer = composeRule.onNodeWithTag(outerTag).getUnclippedBoundsInRoot()
        return inner.left >= outer.left && inner.right <= outer.right && inner.top >= outer.top && inner.bottom <= outer.bottom
    }

    private class RecordingActions : SessionAutomationActions {
        val scheduled = mutableListOf<RemoteAutomationCreateRequest>()

        override fun createAutomation(request: RemoteAutomationCreateRequest, onDone: (Boolean) -> Unit) {
            scheduled.add(request)
            onDone(true)
        }

        override fun loadMoreSessions() = error("No more sessions")
        override suspend fun sessionAgents() = error("This session inherits its expert")
        override suspend fun automationModels() = error("Model selection is unavailable")
        override suspend fun automationPreview(request: RemoteAutomationCreateRequest): AutomationPreviewResult =
            error("The default daily schedule does not ask for a preview")

        val calls = mutableListOf<String>()
        var drafts = mapOf<String, PromptDraft>()

        override fun open(sessionId: String) {
            calls += "open $sessionId"
        }

        override fun send(sessionId: String, draft: PromptDraft) {
            calls += "send $sessionId ${draft.text}"
        }

        override fun stop(sessionId: String) {
            calls += "stop $sessionId"
        }

        override fun resync(sessionId: String) {
            calls += "resync $sessionId"
        }

        override fun rename(sessionId: String, title: String) {
            calls += "rename $sessionId $title"
        }

        override fun setPinned(sessionId: String, pinned: Boolean) {
            calls += "pin $sessionId $pinned"
        }

        override fun delete(sessionId: String) {
            calls += "delete $sessionId"
        }

        override fun configure(sessionId: String, next: ModelChoice, current: RemoteSessionState) {
            calls += "configure $sessionId ${next.modelKey} ${next.thinkingLevel}"
        }

        override fun setDraft(sessionId: String, draft: PromptDraft) {
            drafts = drafts + (sessionId to draft)
        }

        override fun respond(sessionId: String, requestId: String, answers: List<RemoteQuestionAnswer>, cancelled: Boolean) {
            calls += "respond $sessionId $requestId ${answers.joinToString { it.question + "=" + it.answers.joinToString("+") }} $cancelled"
        }

        override fun clearError() = Unit
    }

    private val models =
        listOf(
            RemoteModelOption("anthropic/fable", "Claude Fable", "anthropic", listOf("off", "high"), supportsImage = true),
            RemoteModelOption("zai/glm-5", "GLM 5", "zai", listOf("none", "max"), supportsImage = false),
        )

    private fun state(status: RemoteSessionStatus, items: List<TranscriptItem>): MirrorState =
        MirrorState(
            ready = true,
            paired = true,
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true),
            sessions = listOf(RemoteSessionSummary("s1", "/conv", "对话", "整理周报", null, 1, status, true)),
            models = mapOf("s1" to models),
            transcripts =
                mapOf(
                    "s1" to
                        TranscriptState.Empty.copy(
                            items = items,
                            loaded = true,
                            sessionState = RemoteSessionState(status, modelKey = "anthropic/fable", thinkingLevel = "high"),
                        ),
                ),
        )

    private val finishedTurn =
        listOf(
            TranscriptItem.User("u1", "帮我整理周报", 1_000),
            TranscriptItem.Assistant(
                AssistantTurn("a1", "", "先看看", listOf(ToolCard("t1", "web_search", ToolCardStatus.Done, args = """{"q":"周报"}""")), false, 2_000),
            ),
            TranscriptItem.Assistant(AssistantTurn("a2", "**已完成**", "", emptyList(), false, 3_000)),
            TranscriptItem.Assistant(AssistantTurn("a3", "", "", emptyList(), false, 4_000, error = "rate limited")),
            TranscriptItem.Assistant(AssistantTurn("a4", "", "", emptyList(), false, 5_000, error = "rate limited")),
        )

    @Test
    fun aRemovedWorktreeLinksToManagementAndAsksBeforeDeletingHistory() {
        val actions = RecordingActions()
        val base = state(RemoteSessionStatus.Idle, emptyList())
        var current by mutableStateOf(base.copy(sessions = listOf(base.sessions.single().copy(worktree = RemoteSessionWorktree(removed = true)))))
        var opened = false
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                RemovedWorktreeScreen("s1", current, actions, onOpenHome = {}, onOpenProjects = { opened = true })
            }
        }
        composeRule.onNodeWithTag("removedWorktree.projects").assertDoesNotExist()
        composeRule.runOnIdle {
            current = current.copy(link = current.link.copy(
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, projectManagement = true),
            ))
        }
        composeRule.onNodeWithTag("removedWorktree.projects").performClick()
        composeRule.runOnIdle { assertEquals(true, opened) }
        composeRule.onNodeWithTag("removedWorktree.delete").performClick()
        composeRule.onNodeWithText(str(Res.string.cancel)).performClick()
        composeRule.runOnIdle { assertEquals(emptyList(), actions.calls) }
        composeRule.onNodeWithTag("removedWorktree.delete").performClick()
        composeRule.onNode(hasAnyAncestor(isDialog()) and hasText(str(Res.string.session_delete))).performClick()
        composeRule.runOnIdle { assertEquals(listOf("delete s1"), actions.calls) }
    }

    @Test
    fun showsTheTurnFoldedWithItsCountedStepsAndRepeatedErrors() {
        val actions = RecordingActions()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", state(RemoteSessionStatus.Completed, finishedTurn), PromptDraft(), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithText("整理周报").assertIsDisplayed()
        composeRule.onNodeWithText("帮我整理周报").assertIsDisplayed()
        composeRule.onNodeWithTag("chat.list").performScrollToNode(hasText("×2"))
        composeRule.onNodeWithText("×2").assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.plurals.chat_steps_done, 2)).performClick()
        composeRule.onNodeWithText("web_search: 周报").assertIsDisplayed()
        composeRule.onNodeWithTag("turn.copy").assertIsDisplayed()
        assertEquals(listOf("open s1"), actions.calls)
    }

    @Test
    fun schedulesTheCurrentChatAfterReviewWithoutChangingItsComposer() {
        val base = state(RemoteSessionStatus.Completed, emptyList())
        val chat = base.sessions.single().copy(canBindAutomation = true)
        val desk = RemoteDeviceStatus("desk", null, emptyList(), false, 0, automations = true, automationBinding = true)
        var current by mutableStateOf(base.copy(
            projects = listOf(RemoteProjectSummary("/conv", "Chat", "conversation", 1)),
            sessions = listOf(chat),
            link = base.link.copy(desktop = desk.copy(automationBinding = false)),
        ))
        val actions = RecordingActions()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", current, PromptDraft("Unsent message"), actions, onOpenHome = {}) }
        }
        val menu = composeRule.onNodeWithTag("chat.more")
        menu.assertDoesNotExist()
        composeRule.runOnIdle { current = current.copy(link = current.link.copy(desktop = desk)) }
        menu.performClick()
        composeRule.onNodeWithTag("session.schedule.s1").performClick()
        composeRule.onNodeWithTag("auto.name").assertTextContains(chat.title)
        composeRule.onNodeWithTag("auto.enabled").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Review weekly changes")
        composeRule.onNodeWithTag("auto.reuse").performScrollTo().assertIsSelected()
        val create = composeRule.onNodeWithTag("auto.create")
        create.performClick()
        composeRule.onNodeWithTag("auto.cancelBind").performClick()
        composeRule.onNodeWithTag("auto.prompt").assertTextContains("Review weekly changes")
        composeRule.runOnIdle { assertTrue(actions.scheduled.isEmpty()) }
        create.performClick()
        val confirm = composeRule.onNodeWithTag("auto.confirm")
        composeRule.runOnIdle { current = current.copy(sessions = listOf(chat.copy(canBindAutomation = false))) }
        confirm.assertIsNotEnabled()
        composeRule.runOnIdle {
            assertTrue(actions.scheduled.isEmpty())
            current = current.copy(sessions = listOf(chat))
        }
        confirm.performClick()
        composeRule.onNodeWithText("Unsent message").assertExists()
        composeRule.runOnIdle {
            val sent = actions.scheduled.single()
            assertEquals(chat.title, sent.name)
            assertEquals("s1", sent.boundSessionId)
            assertEquals("/conv", sent.projectCwd)
            assertEquals("Review weekly changes", sent.prompt)
            assertEquals(false, sent.enabled)
        }
    }

    @Test
    fun schedulesFromTheTaskBoardWithoutOpeningOrStoppingTheRunningSession() {
        val base = state(RemoteSessionStatus.Running, emptyList())
        val desk = RemoteDeviceStatus("desk", null, emptyList(), false, 0, automations = true, automationBinding = true)
        val current = base.copy(
            projects = listOf(RemoteProjectSummary("/conv", "Chat", "conversation", 1)),
            sessions = listOf(base.sessions.single().copy(canBindAutomation = true)),
            link = base.link.copy(desktop = desk),
        )
        val actions = RecordingActions()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                TaskBoardSheet(
                    current, actions, onOpenSession = { error("Stay on the board") }, onNewSession = {},
                    onShowAllSessions = {}, onRefresh = {}, onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithTag("session.s1").performScrollTo().performTouchInput { longClick() }
        composeRule.onNodeWithTag("session.schedule.s1").performClick()
        composeRule.onNodeWithTag("auto.name").assertTextContains(current.sessions.single().title)
        composeRule.onNodeWithTag("auto.prompt").performTextInput("Review")
        composeRule.onNodeWithTag("auto.create").performClick()
        composeRule.onNodeWithTag("auto.confirm").performClick()
        composeRule.onNodeWithTag("session.s1").assertExists()
        composeRule.runOnIdle {
            assertTrue(actions.calls.isEmpty())
            assertEquals("s1", actions.scheduled.single().boundSessionId)
        }
    }

    @Test
    fun schedulesFromTheProjectSessionMenuWithoutGuessingByTitleOrReusingAStaleChoice() {
        val base = state(RemoteSessionStatus.Completed, emptyList())
        val chat = base.sessions.first().copy(projectCwd = "/a", projectName = "Docs", canBindAutomation = true)
        val desk = RemoteDeviceStatus("desk", null, emptyList(), false, 0, automations = true, automationBinding = true)
        val current = base.copy(
            projects = listOf(RemoteProjectSummary("/a", "Docs", "project", 1), RemoteProjectSummary("/b", "Docs", "project", 1)),
            sessions = listOf(chat.copy(id = "other", projectCwd = "/b"), chat),
            link = base.link.copy(desktop = desk),
        )
        val actions = RecordingActions()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                ProjectScreen(
                    "/a", current, actions, onBack = {}, onOpenSession = { error("Stay on the project") }, onNewSession = {},
                    onRefresh = {}, onRefreshAutomations = {}, onOpenAutomations = { _, _ -> },
                )
            }
        }
        composeRule.onNodeWithTag("session.s1.more").performClick()
        composeRule.onNodeWithTag("session.schedule.s1").performClick()
        composeRule.onNodeWithTag("auto.project").performScrollTo().assertTextContains("Docs · /a")
        composeRule.onNodeWithTag("auto.prompt").performScrollTo().performTextInput("Weekly")
        val save = composeRule.onNodeWithTag("auto.create")
        save.performClick()
        composeRule.onNodeWithText("Docs · /a").assertExists()
        composeRule.onNodeWithTag("auto.cancelBind").performClick()
        composeRule.onNodeWithTag("auto.fresh").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.reuse").performScrollTo().performClick()
        save.assertIsNotEnabled()
        composeRule.onNodeWithTag("auto.select").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto.target.other").assertDoesNotExist()
        composeRule.onNodeWithTag("auto.target.s1").performClick()
        save.performClick()
        composeRule.onNodeWithTag("auto.confirm").performClick()
        composeRule.onNodeWithTag("session.s1").assertExists()
        composeRule.runOnIdle {
            val sent = actions.scheduled.single()
            assertEquals("/a", sent.projectCwd)
            assertEquals("s1", sent.boundSessionId)
        }
    }

    @Test
    fun opensWritesResizesAndEndsAnApprovedTerminal() {
        val scope = composeRule.activity.lifecycleScope
        val active = state(RemoteSessionStatus.Completed, emptyList()).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, desktopControl = true, sessionTerminal = true)),
        )
        val sent = mutableListOf<JsonObject>()
        var version = 0
        val actions = object : WorkActions by RecordingActions() {
            override fun terminal(sessionId: String) = SessionTerminal(scope) { payload ->
                assertEquals("s1", sessionId)
                val action = payload.getValue("action").jsonPrimitive.content
                if (action != "read") {
                    sent += payload
                    version++
                }
                val output = if (action == "read") "" else ""","text":"screen $version""""
                if (action == "close") Json.parseToJsonElement("""{"status":"closed"}""")
                else Json.parseToJsonElement("""{"status":"ready","version":$version,"backend":"local","truncated":true,"exited":false,"resize":true$output}""")
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", active, PromptDraft("unsent"), actions, onOpenHome = {}) }
        }
        fun node(tag: String) = composeRule.onNodeWithTag("terminal.$tag")
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.terminal").performClick()
        node("open").assertIsDisplayed()
        assertTrue(sent.isEmpty())
        node("open").performClick()
        node("output").assertTextContains("screen 1")
        node("input").performTextReplacement("one")
        node("write").performClick()
        node("write").assertIsNotEnabled()
        node("input").performTextReplacement("two")
        node("enter").performClick()
        node("interrupt").performClick()
        node("tab").performClick()
        node("up").performClick()
        node("width.40").performScrollTo().performClick()
        node("width.40").assertIsSelected()
        node("output").assertTextContains("screen 7")
        node("close").performClick()
        composeRule.onNodeWithText(str(Res.string.cancel)).performClick()
        node("input").assertExists()
        node("close").performClick()
        composeRule.onNode(hasText(str(Res.string.terminal_end)) and !hasTestTag("terminal.close")).performClick()
        node("input").assertDoesNotExist()
        composeRule.onNodeWithText("unsent").assertExists()
        assertEquals(listOf("open", "write", "write", "write", "write", "write", "resize", "close"),
            sent.map { it.getValue("action").jsonPrimitive.content })
        assertEquals(listOf("one", "two\r", "\u0003", "\t", "\u001B[A"), sent.mapNotNull { it["data"]?.jsonPrimitive?.content })
        assertEquals("40", sent[6].getValue("cols").jsonPrimitive.content)
    }

    @Test
    fun cancelsAPendingTerminalAndDoesNotReopenAfterRevocation() {
        val scope = composeRule.activity.lifecycleScope
        fun snapshot(allowed: Boolean) = state(RemoteSessionStatus.Completed, emptyList()).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, desktopControl = allowed,
                    sessionTerminal = true, sessionExport = true)),
        )
        var current by mutableStateOf(snapshot(true))
        val sent = mutableListOf<JsonObject>()
        val actions = object : WorkActions by RecordingActions() {
            override fun terminal(sessionId: String) = SessionTerminal(scope) { payload ->
                sent += payload
                if (payload.getValue("action").jsonPrimitive.content == "open") awaitCancellation()
                Json.parseToJsonElement("""{"status":"cancelled"}""")
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", current, PromptDraft("draft"), actions, onOpenHome = {}) }
        }
        fun request() {
            composeRule.onNodeWithTag("chat.more").performClick()
            composeRule.onNodeWithTag("chat.terminal").performClick()
            composeRule.onNodeWithTag("terminal.open").performClick()
            composeRule.onNodeWithTag("terminal.pending").assertIsDisplayed()
        }
        request()
        composeRule.onNodeWithTag("terminal.close").performClick()
        composeRule.onNodeWithTag("terminal.pending").assertDoesNotExist()
        request()
        composeRule.runOnIdle { current = snapshot(false) }
        composeRule.onNodeWithTag("terminal.pending").assertDoesNotExist()
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.terminal").assertDoesNotExist()
        composeRule.onNodeWithTag("chat.diagnostics").assertDoesNotExist()
        composeRule.runOnIdle { current = snapshot(true) }
        composeRule.onNodeWithTag("terminal.open").assertDoesNotExist()
        assertEquals(listOf("open", "close", "open", "close"), sent.map { it.getValue("action").jsonPrimitive.content })
        assertEquals(sent[0]["terminalId"], sent[1]["terminalId"])
        assertTrue(sent[0]["terminalId"] != sent[2]["terminalId"])
    }

    @Test
    fun filtersDiagnosticsAndConfirmsWorkflowInterruption() {
        val active = state(RemoteSessionStatus.Completed, emptyList()).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, activity = true, sessionDiagnostics = true)),
        )
        var fail = true
        val stopped = mutableListOf<String>()
        val actions = object : WorkActions by RecordingActions(), SessionActivityActions {
            override suspend fun diagnostics(sessionId: String): SessionDiagnostics? {
                if (fail) return null
                val workflow = WorkflowSummary("w", "Quarterly report", if (stopped.isEmpty()) "running" else "interrupted", 2, 4)
                return SessionDiagnostics(
                    listOf(ModelRequestSummary(1, "Chat", "Desk", 1, 2, 3, 4, "stop")),
                    listOf(ToolRunSummary("t", "browser", 2, "error", 14), ToolRunSummary("p", "lookup", 1, "pending")),
                    listOf(workflow), 121, 2, 1, true,
                )
            }
            override suspend fun fetchSessionActivity(sessionId: String) = RemoteSessionActivitySnapshot()
            override suspend fun respondToPlanReview(sessionId: String, requestId: String, decision: String, feedback: String?) = false
            override suspend fun runSessionActivityAction(sessionId: String, action: String, taskId: String?, permissionMode: String?): Boolean {
                stopped += "$sessionId $action $taskId"
                return true
            }
            override suspend fun fetchGitStatus(sessionId: String) = RemoteGitStatusResponse()
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", active, PromptDraft("draft"), actions, onOpenHome = {}) }
        }
        fun node(tag: String) = composeRule.onNodeWithTag("diagnostics.$tag")
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.diagnostics").performClick()
        node("failed").assertIsDisplayed()
        composeRule.runOnIdle { fail = false }
        node("refresh").performClick()
        node("requests").assertTextContains("121", substring = true)
        composeRule.onNodeWithText("Desk · Chat").assertIsDisplayed()
        node("tools").performScrollTo().performClick()
        node("tool.p").assertExists()
        node("filter.error").performScrollTo().performClick()
        node("tool.t").assertIsDisplayed()
        node("tool.p").assertDoesNotExist()
        node("filter.ok").performScrollTo().performClick()
        node("empty").assertExists()
        node("workflows").performScrollTo().performClick()
        composeRule.onNodeWithText("2 / 4").assertIsDisplayed()
        node("stop.w").performClick()
        assertTrue(stopped.isEmpty())
        composeRule.onNode(hasText(str(Res.string.panel_tasks_stop)) and !hasTestTag("diagnostics.stop.w")).performClick()
        node("stop.w").assertDoesNotExist()
        assertEquals(listOf("s1 interrupt_subagent w"), stopped)
        node("close").performClick()
        composeRule.onNodeWithText("draft").assertExists()
    }

    @Test
    fun opensExportFromTheChatAndReviewsOlderTextBeforeSharing() {
        val current = state(RemoteSessionStatus.Completed, listOf(TranscriptItem.User("new", "Newest", 100))).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, sessionExport = true)),
        )
        var fail = true
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun exportChat(sessionId: String): ChatExport {
                assertEquals("s1", sessionId)
                if (fail) throw ToolOutputException(ToolOutputProblem.TooLarge)
                return ChatExport(listOf(ExportMessage(ExportMessage.Kind.User, "Oldest"), ExportMessage(ExportMessage.Kind.Assistant, "Full reply")))
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft("draft"), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.export").performClick()
        composeRule.onNodeWithText(str(Res.string.chat_export_too_large)).assertIsDisplayed()
        composeRule.onNodeWithTag("export.share").assertDoesNotExist()
        composeRule.runOnIdle { fail = false }
        composeRule.onNodeWithTag("export.retry").performClick()
        composeRule.waitUntil(5_000) { composeRule.onNodeWithTag("export.preview").isDisplayed() }
        composeRule.onNodeWithText("Oldest", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Full reply", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("export.share").assertIsDisplayed()
        composeRule.onNodeWithTag("export.close").performClick()
        composeRule.onNodeWithText("draft").assertExists()
    }

    @Test
    fun sharesExactlyThePreviewedMarkdownAndLetsTheUserRetryAFailedHandoff() {
        val chat = ChatExport(listOf(ExportMessage(ExportMessage.Kind.Assistant, "One 🦉\nTwo  ")))
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun exportChat(sessionId: String) = chat
        }
        val handedOff = mutableListOf<String>()
        val fileName = str(Res.string.chat_export_file)
        val export = object : FileExport {
            override suspend fun share(name: String, mimeType: String, data: ByteArray): Boolean {
                assertEquals(fileName, name)
                assertEquals("text/markdown", mimeType)
                handedOff += data.decodeToString()
                return handedOff.size > 1
            }
            override suspend fun open(name: String, mimeType: String, data: ByteArray): Boolean = error("Unexpected open")
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                ChatExportDialog("s1", "Project", actions, onDismiss = {}, export = export)
            }
        }
        val share = composeRule.onNodeWithTag("export.share")
        composeRule.waitUntil(5_000) { share.isDisplayed() }
        composeRule.onNodeWithTag("export.html").assertDoesNotExist()
        assertTrue(handedOff.isEmpty())
        share.performClick()
        composeRule.waitUntil(5_000) { composeRule.onNodeWithTag("export.problem").isDisplayed() }
        composeRule.onNodeWithText(str(Res.string.chat_export_share_failed)).assertIsDisplayed()
        composeRule.onNodeWithText(handedOff.single()).assertIsDisplayed()
        share.performClick()
        composeRule.waitUntil(5_000) { handedOff.size == 2 }
        assertEquals(handedOff.first(), handedOff.last())
        assertTrue(handedOff.last().endsWith("One 🦉\nTwo  \n"))
        composeRule.onNodeWithTag("export.problem").assertDoesNotExist()
    }

    @Test
    fun switchesToHtmlAndSharesTheExactStaticDocument() {
        val content = """<!doctype html><html><style>p{color:red}</style><main><h2>Q</h2><p>🦉 &amp; &lt;p&gt;</p><img src="data:image/png;base64,AA=="></main></html>"""
        val preview = "Q\n🦉 & <p>\n[" + str(Res.string.chat_media_image) + "]\n"
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun exportChat(sessionId: String) = ChatExport(listOf(ExportMessage(ExportMessage.Kind.User, "Markdown body")))
            override suspend fun exportHtml(sessionId: String) = HtmlChatExport(content)
        }
        val handedOff = mutableListOf<Triple<String, String, String>>()
        val export = object : FileExport {
            override suspend fun share(name: String, mimeType: String, data: ByteArray): Boolean {
                handedOff += Triple(name, mimeType, data.decodeToString())
                return true
            }
            override suspend fun open(name: String, mimeType: String, data: ByteArray): Boolean = error("Unexpected open")
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                ChatExportDialog("s1", "Project", actions, onDismiss = {}, export = export, htmlAvailable = true)
            }
        }
        val markdown = composeRule.onNodeWithText("Markdown body", substring = true)
        composeRule.waitUntil(5_000) { markdown.isDisplayed() }
        composeRule.onNodeWithTag("export.html").performClick()
        composeRule.waitUntil(5_000) { composeRule.onNodeWithText(preview).isDisplayed() }
        composeRule.onNodeWithText("color:red", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("base64", substring = true).assertDoesNotExist()
        markdown.assertDoesNotExist()
        assertTrue(handedOff.isEmpty())
        composeRule.onNodeWithTag("export.share").performClick()
        composeRule.waitUntil(5_000) { handedOff.size == 1 }
        val name = str(Res.string.chat_export_html_file)
        assertTrue(name.endsWith(".html"))
        assertEquals(Triple(name, "text/html", content), handedOff.single())
        composeRule.onNodeWithTag("export.markdown").performClick()
        composeRule.waitUntil(5_000) { markdown.isDisplayed() }
        composeRule.onNodeWithText(preview).assertDoesNotExist()
    }

    @Test
    fun pagesRecentMessagesAndRefreshesAResultThatNoLongerExists() {
        val current = state(RemoteSessionStatus.Completed, listOf(TranscriptItem.User("latest", "Newest", 100))).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, sessionTimeline = true)),
        )
        val newest = TimelineHit("latest", TimelineHit.Kind.User, "Newest")
        val old = TimelineHit("old", TimelineHit.Kind.User, "Past question")
        var removed = false
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun timeline(sessionId: String, query: String, after: TimelinePage?): TimelinePage {
                if (query.isNotEmpty()) return TimelinePage(query, emptyList(), false)
                if (after == null) return TimelinePage(query, listOf(newest), !removed)
                return TimelinePage(query, after.hits + old, false)
            }

            override suspend fun locateMessage(sessionId: String, hit: TimelineHit): Boolean {
                assertEquals(old, hit)
                removed = true
                return false
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft(), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.timeline").performClick()
        composeRule.onNodeWithTag("timeline.hit.latest").assertIsDisplayed()
        composeRule.onNodeWithTag("timeline.more").performClick()
        composeRule.onNodeWithTag("timeline.hit.old").performClick()
        composeRule.onNodeWithText(str(Res.string.timeline_missing)).assertIsDisplayed()
        composeRule.onNodeWithTag("timeline.retry").performClick()
        composeRule.onNodeWithTag("timeline.hit.old").assertDoesNotExist()
        composeRule.onNodeWithTag("timeline.more").assertDoesNotExist()
        composeRule.onNodeWithTag("timeline.query").performTextInput("no match")
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithText(str(Res.string.timeline_empty)).assertIsDisplayed()
        composeRule.onNodeWithTag("timeline.hit.latest").assertDoesNotExist()
    }

    @Test
    fun findsAnOlderReplyAndReturnsToTheLatestWithoutChangingTheDraft() {
        val newest = TranscriptItem.User("new", "Current message", 100)
        val base = state(RemoteSessionStatus.Completed, listOf(newest)).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, sessionTimeline = true)),
        )
        val first = base.transcript("s1").copy(olderBefore = "new")
        var current by mutableStateOf(base.copy(transcripts = mapOf("s1" to first)))
        val target = TimelineHit("a2", TimelineHit.Kind.Assistant, "Needle reply")
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun timeline(sessionId: String, query: String, after: TimelinePage?) =
                TimelinePage(query, if (query == "needle") listOf(target) else emptyList(), false)

            override suspend fun locateMessage(sessionId: String, hit: TimelineHit): Boolean {
                assertEquals(target, hit)
                val older = listOf(
                    TranscriptItem.User("u0", "First", 0),
                    TranscriptItem.Assistant(AssistantTurn("a1", "Another answer\n\n".repeat(35), "", emptyList(), false, 1)),
                    TranscriptItem.Assistant(AssistantTurn("a2", "Needle reply", "", emptyList(), false, 2)),
                ) + (3..30).map { TranscriptItem.User("u$it", "Earlier $it", it.toLong()) }
                current = base.copy(transcripts = mapOf(sessionId to first.copy(items = older + newest, olderBefore = null)))
                return true
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft("unsent"), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.timeline").performClick()
        composeRule.onNodeWithTag("timeline.query").performTextInput("needle")
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("timeline.hit.a2").performClick()
        composeRule.waitUntil(5_000) { composeRule.onNodeWithText("Needle reply").isDisplayed() }
        composeRule.onNodeWithTag("timeline.focus.a2").assertIsDisplayed()
        composeRule.onNodeWithTag("chat.toBottom").performClick()
        composeRule.onNodeWithText("Current message").assertIsDisplayed()
        composeRule.onNodeWithText("unsent").assertExists()
    }

    @Test
    fun loadingEarlierMessagesKeepsThePreviouslyVisibleBubbleOnScreen() {
        val newest = TranscriptItem.User("u15", "Current message", 100)
        val base = state(RemoteSessionStatus.Completed, listOf(newest))
        val first = base.transcript("s1").copy(olderBefore = "u15")
        var current by mutableStateOf(base.copy(transcripts = mapOf("s1" to first)))
        val actions = object : WorkActions by RecordingActions() {
            override fun loadOlderHistory(sessionId: String) {
                val older = (1..14).map { TranscriptItem.User("u$it", "Earlier $it", it.toLong()) }
                current = base.copy(transcripts = mapOf(sessionId to first.copy(items = older + newest, olderBefore = null)))
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft(), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("chat.older").performClick()
        composeRule.onNodeWithText("Current message").assertIsDisplayed()
        composeRule.onNodeWithTag("chat.list").performScrollToNode(hasText("Earlier 1"))
        composeRule.onNodeWithText("Earlier 1").assertIsDisplayed()
        composeRule.onNodeWithTag("chat.older").assertDoesNotExist()
    }

    @Test
    fun aGitOnlyComputerOpensReviewWithoutReadingFilesOrLoadingActivity() {
        val calls = mutableListOf<String>()
        val actions = object : WorkActions by RecordingActions(), SessionActivityActions {
            override fun files(sessionId: String) = object : FileSource {
                override suspend fun list(path: String): List<RemoteFileEntry> = error("no file access")
                override suspend fun stat(href: String): RemoteFileInfo = error("no file access")
                override suspend fun read(info: RemoteFileInfo): FileContent = error("no file access")
                override suspend fun diff(path: String): GitFileDiff {
                    calls += "diff $sessionId $path"
                    return GitFileDiff(path, "", "+added", binary = false, truncated = false)
                }
            }

            override suspend fun fetchSessionActivity(sessionId: String): RemoteSessionActivitySnapshot = error("no activity")
            override suspend fun respondToPlanReview(sessionId: String, requestId: String, decision: String, feedback: String?) = false
            override suspend fun runSessionActivityAction(sessionId: String, action: String, taskId: String?, permissionMode: String?) = false
            override suspend fun fetchGitStatus(sessionId: String): RemoteGitStatusResponse {
                calls += "status $sessionId"
                return RemoteGitStatusResponse(isRepo = true, entries = listOf(RemoteGitStatusEntry("a.txt", "??")))
            }
        }
        val current = state(RemoteSessionStatus.Completed, finishedTurn).copy(
            link = LinkSnapshot(
                LinkStatus.Online,
                peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, gitDiff = true),
            ),
        )
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", current, PromptDraft(), actions, onOpenHome = {}) }
        }
        composeRule.onNodeWithTag("chat.files").performClick()
        composeRule.onNodeWithTag("panel.git").assertIsDisplayed()
        composeRule.onNodeWithTag("panel.files").assertDoesNotExist()
        composeRule.onNodeWithTag("panel.plan").assertDoesNotExist()
        composeRule.onNodeWithText("a.txt").performClick()
        composeRule.onNodeWithText("+added").assertIsDisplayed()
        composeRule.onNodeWithTag("git.diff.open").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(listOf("status s1", "diff s1 a.txt"), calls) }
    }

    @Test
    fun opensCommandLogFromTasksRefreshesSearchAndReturnsToTasks() {
        val reads = mutableListOf<String>()
        val actions = object : WorkActions by RecordingActions(), SessionActivityActions {
            override fun files(sessionId: String) = object : FileSource {
                override suspend fun list(path: String): List<RemoteFileEntry> = emptyList()
                override suspend fun stat(href: String): RemoteFileInfo = error("not used")
                override suspend fun read(info: RemoteFileInfo): FileContent = error("not used")
            }

            override suspend fun fetchSessionActivity(sessionId: String) = RemoteSessionActivitySnapshot(
                backgroundTasks = listOf(
                    RemoteBackgroundTask("build", title = "make", detail = "preview"),
                    RemoteBackgroundTask("agent", kind = "subagent", title = "review"),
                ),
            )

            override suspend fun taskOutput(sessionId: String, taskId: String): ToolOutput {
                reads += "$sessionId/$taskId"
                return ToolOutput("first line\nresult ${reads.size}\n", false)
            }

            override suspend fun respondToPlanReview(sessionId: String, requestId: String, decision: String, feedback: String?) = false
            override suspend fun runSessionActivityAction(sessionId: String, action: String, taskId: String?, permissionMode: String?) = false
            override suspend fun fetchGitStatus(sessionId: String) = RemoteGitStatusResponse()
        }
        val current = state(RemoteSessionStatus.Completed, finishedTurn).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, activity = true, fileRead = true, taskOutput = true)),
        )
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", current, PromptDraft(), actions, onOpenHome = {}) }
        }
        composeRule.onNodeWithTag("chat.files").performClick()
        composeRule.onNodeWithTag("panel.tasks").performClick()
        composeRule.onNodeWithText("preview").assertIsDisplayed()
        composeRule.onNodeWithTag("task.output.open.agent").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(emptyList<String>(), reads) }
        composeRule.onNodeWithTag("task.output.open.build").performClick()
        composeRule.onNodeWithTag("tool.output.search").performTextInput("result")
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("result 1").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("task.output.refresh").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("result 2").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("tool.output.copy").performClick()
        composeRule.onNodeWithTag("tool.output.close").performClick()
        composeRule.onNodeWithText("preview").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(listOf("s1/build", "s1/build"), reads) }
    }

    @Test
    fun openingAWaitingPlanLoadsTheReviewAndSubmitsTheDisplayedRequest() {
        val decisions = mutableListOf<String>()
        val actions = object : WorkActions by RecordingActions(), SessionActivityActions {
            override fun files(sessionId: String) = object : FileSource {
                override suspend fun list(path: String): List<RemoteFileEntry> = emptyList()
                override suspend fun stat(href: String): RemoteFileInfo = error("not used")
                override suspend fun read(info: RemoteFileInfo): FileContent = error("not used")
            }

            override suspend fun fetchSessionActivity(sessionId: String) =
                RemoteSessionActivitySnapshot(plan = RemotePlanSnapshot("Check the change", pendingRequestId = "review-7"))

            override suspend fun respondToPlanReview(sessionId: String, requestId: String, decision: String, feedback: String?): Boolean {
                decisions += "$sessionId/$requestId/$decision"
                return true
            }

            override suspend fun runSessionActivityAction(sessionId: String, action: String, taskId: String?, permissionMode: String?) = false
            override suspend fun fetchGitStatus(sessionId: String) = RemoteGitStatusResponse()
        }
        val waiting = state(RemoteSessionStatus.WaitingInput, finishedTurn)
        val current = waiting.copy(
            link = LinkSnapshot(
                LinkStatus.Online,
                peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, activity = true),
            ),
            sessions = waiting.sessions.map { it.copy(pendingPlanReview = true) },
        )
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft(), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithText(str(Res.string.panel_plan_approve)).assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(listOf("s1/review-7/approve"), decisions) }
    }

    @Test
    fun keepsARejectedGoalThenStartsPausesResumesAndConfirmsClearing() {
        var current by mutableStateOf(state(RemoteSessionStatus.Completed, finishedTurn).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, goalMode = true)),
        ))
        var editor by mutableStateOf(PromptDraft("Ship docs"))
        var reject = true
        var cleared = false
        val actions = object : WorkActions by RecordingActions() {
            override fun setDraft(sessionId: String, draft: PromptDraft) { editor = draft }
            override suspend fun sessionGoal(sessionId: String, action: GoalAction): GoalResult {
                assertEquals("s1", sessionId)
                val next = when (action) {
                    GoalAction.Read -> null
                    is GoalAction.Start -> {
                        if (reject) {
                            reject = false
                            return GoalResult.Busy
                        }
                        SessionGoal("g", action.objective, GoalStatus.Active, 15, 2.5, 1)
                    }
                    is GoalAction.Pause -> action.goal.copy(status = GoalStatus.Paused)
                    is GoalAction.Resume -> action.goal.copy(status = GoalStatus.Active)
                    is GoalAction.Clear -> { cleared = true; null }
                }
                current = current.copy(transcripts = mapOf(sessionId to current.transcript(sessionId).copy(goalSnapshot = GoalSnapshot(next))))
                return GoalResult.Ok
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", current, editor, actions, onOpenHome = {}) }
        }
        composeRule.onNodeWithTag("chat.goal").performClick()
        composeRule.onNodeWithTag("goal.start").performScrollTo().performClick()
        composeRule.onNodeWithTag("goal.error").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals("Ship docs", editor.text) }
        composeRule.onNodeWithTag("goal.start").performScrollTo().performClick()
        composeRule.onNodeWithText("Ship docs").assertExists()
        composeRule.runOnIdle { assertEquals(PromptDraft(), editor) }
        composeRule.onNodeWithTag("goal.pause").performScrollTo().performClick()
        composeRule.onNodeWithTag("goal.resume").performScrollTo().performClick()
        composeRule.onNodeWithTag("goal.pause").assertExists()
        composeRule.onNodeWithTag("goal.clear").performScrollTo().performClick()
        composeRule.onNodeWithTag("goal.cancel").performClick()
        composeRule.runOnIdle { assertEquals(false, cleared) }
        composeRule.onNodeWithTag("goal.clear").performScrollTo().performClick()
        composeRule.onNodeWithTag("goal.confirm").performClick()
        composeRule.onNodeWithTag("goal.start").assertIsNotEnabled()
        composeRule.runOnIdle { assertEquals(true, cleared) }
    }

    @Test
    fun selectsAndRemovesProjectReferencesBeforeSending() {
        val current = state(RemoteSessionStatus.Completed, finishedTurn).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, fileReferences = true)),
        )
        val folder = ProjectReference("folder", "docs", true)
        val file = ProjectReference("file", "docs/Read me.md", false)
        var editor by mutableStateOf(PromptDraft("Please review"))
        var sent: PromptDraft? = null
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun fileReferences(scope: ProjectReferenceScope, query: String): ProjectReferencePage {
                assertEquals(ProjectReferenceScope.Session("s1"), scope)
                return ProjectReferencePage(listOf(folder, file).filter { query in it.path }, false)
            }
            override fun setDraft(sessionId: String, draft: PromptDraft) { editor = draft }
            override fun send(sessionId: String, draft: PromptDraft) { sent = draft }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", current, editor, actions, onOpenHome = {}) }
        }
        composeRule.onNodeWithTag("composer.attach").performClick()
        composeRule.onNodeWithTag("attach.references").performClick()
        composeRule.onNodeWithText(folder.path).performClick()
        composeRule.onNodeWithTag("references.search").performTextInput("Read")
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithText(file.path).performClick()
        composeRule.onNodeWithTag("references.done").performClick()
        composeRule.onNodeWithTag("references.remove.folder").performClick()
        composeRule.onNodeWithTag("composer.send").performClick()
        composeRule.runOnIdle { assertEquals(PromptDraft("Please review", references = listOf(file)), sent) }
    }

    @Test
    fun aFileOnlyBubbleShowsInlineImagesAndTracksChangesWithoutLeavingOldChips() {
        val actions = RecordingActions()
        val reducer = TranscriptReducer { 10L }
        var transcript by mutableStateOf(TranscriptState.Empty)
        fun refresh(text: String, materials: String) {
            val entries = RemoteApi.readTranscriptEntries(Json.parseToJsonElement(
                """{"entries":[{"kind":"user","id":"u","text":"$text","materials":$materials}]}""",
            ))
            transcript = reducer.reduce(transcript, TranscriptAction.History(entries, RemoteSessionState(RemoteSessionStatus.Idle)))
        }
        refresh("", """[{"kind":"image"},{"kind":"directory","name":"docs"}]""")
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", state(RemoteSessionStatus.Idle, transcript.items), PromptDraft(), actions, onOpenHome = {})
            }
        }
        val imageChip = hasText(str(Res.string.chat_media_image)) and hasAnyAncestor(hasTestTag("bubble.attachments"))
        composeRule.onNode(imageChip).assertIsDisplayed()
        composeRule.onNodeWithText("docs").assertIsDisplayed()
        composeRule.runOnIdle { refresh("", """[{"kind":"reference","name":"plan.md"}]""") }
        composeRule.onNodeWithText("plan.md").assertIsDisplayed()
        composeRule.onNodeWithText("docs").assertDoesNotExist()
        composeRule.onNode(imageChip).assertDoesNotExist()
        composeRule.runOnIdle { refresh("Updated text", "[]") }
        composeRule.onNodeWithText("Updated text").assertIsDisplayed()
        composeRule.onNodeWithTag("bubble.attachments").assertDoesNotExist()
    }

    @Test
    fun olderDesktopKeepsMessagesWithoutMaterialMetadataProtected() {
        val current = state(RemoteSessionStatus.Completed, finishedTurn).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, messageVersions = true, messageDeletion = true)),
        )
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun messageVersions(sessionId: String, after: MessageVersions?) = RemoteApi.versionPage(
                Json.parseToJsonElement("""{"status":"ready","version":"v1","hasMore":false,"messages":[
                    {"entryId":"old","text":"With attachments","canEdit":false,"index":0,"count":1}
                ]}"""), after,
            )
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", current, PromptDraft(), actions, onOpenHome = {}) }
        }
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.versions").performClick()
        composeRule.onNodeWithText("With attachments").assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.versions_protected)).assertIsDisplayed()
        composeRule.onNodeWithTag("versions.edit.old").assertDoesNotExist()
        composeRule.onNodeWithTag("versions.delete.old").assertDoesNotExist()
        composeRule.onNodeWithTag("versions.fork.old").assertIsEnabled()
    }

    @Test
    fun revisesAMaterialsOnlyMessageAndKeepsTheSelectionWhenTheComputerIsBusy() {
        val current = state(RemoteSessionStatus.Completed, finishedTurn).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, messageVersions = true, messageDeletion = true)),
        )
        val submitted = mutableListOf<JsonElement>()
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun messageVersions(sessionId: String, after: MessageVersions?) = RemoteApi.versionPage(
                Json.parseToJsonElement("""{"status":"ready","version":"v2","hasMore":false,"messages":[
                    {"entryId":"rich","text":"","canEdit":false,"index":0,"count":1,
                     "materials":[{"kind":"image"},{"kind":"file","name":"report.pdf"},{"kind":"reference","name":"notes.md"}]}
                ]}"""), after,
            )

            override suspend fun changeMessageVersion(
                sessionId: String,
                page: MessageVersions,
                item: MessageVersion,
                action: MessageVersionAction,
            ): MessageVersionResult {
                assertEquals("s1", sessionId)
                submitted.add(checkNotNull(action.request(item, page)))
                return if (submitted.size == 1) MessageVersionResult.Busy else MessageVersionResult.Changed
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft("unsent"), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.versions").performClick()
        composeRule.onNodeWithText("report.pdf", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("versions.delete.rich").assertDoesNotExist()
        composeRule.onNodeWithTag("versions.edit.rich").performClick()
        val send = composeRule.onNodeWithTag("versions.send")
        val draft = composeRule.onNodeWithTag("versions.draft")
        val photo = composeRule.onNodeWithTag("versions.material.0")
        val file = composeRule.onNodeWithTag("versions.material.1")
        val reference = composeRule.onNodeWithTag("versions.material.2")
        photo.assertTextContains(str(Res.string.chat_media_image)).assertIsSelected()
        file.assertTextContains("report.pdf").assertIsSelected()
        reference.assertTextContains("notes.md").assertIsSelected()
        send.assertIsNotEnabled()
        draft.performTextReplacement("Summarize")
        send.assertIsEnabled().performClick()
        composeRule.onNodeWithText(str(Res.string.versions_busy)).assertExists()
        draft.assertTextContains("Summarize")
        photo.assertIsSelected()
        file.assertIsSelected().performClick().assertIsNotSelected()
        reference.assertIsSelected()
        draft.performTextReplacement("")
        photo.performClick()
        reference.performClick()
        send.assertIsNotEnabled()
        photo.performClick()
        reference.performClick()
        send.assertIsEnabled().performClick()
        composeRule.onNodeWithTag("versions.draft").assertDoesNotExist()
        composeRule.onNodeWithText("unsent").assertExists()
        composeRule.runOnIdle {
            assertEquals(
                listOf(
                    Json.parseToJsonElement("""{"entryId":"rich","version":"v2","action":"editWithMaterials","text":"Summarize","keep":[0,1,2]}"""),
                    Json.parseToJsonElement("""{"entryId":"rich","version":"v2","action":"editWithMaterials","text":"","keep":[0,2]}"""),
                ),
                submitted.toList(),
            )
        }
    }

    @Test
    fun editsASeparateDraftKeepsItOnFailureAndOpensAFork() {
        val current = state(RemoteSessionStatus.Completed, finishedTurn).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, messageVersions = true)),
        )
        val old = MessageVersion("u1", "first", true, 0, 1)
        var saved = old
        var first = true
        var opened: String? = null
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun messageVersions(sessionId: String, after: MessageVersions?) =
                MessageVersionResult.Ready(MessageVersions("v", listOf(saved), false))

            override suspend fun changeMessageVersion(
                sessionId: String,
                page: MessageVersions,
                item: MessageVersion,
                action: MessageVersionAction,
            ): MessageVersionResult {
                assertEquals("s1", sessionId)
                when (action) {
                    is MessageVersionAction.Edit -> {
                        if (first) {
                            first = false
                            return MessageVersionResult.Busy
                        }
                        saved = MessageVersion("u2", action.text, true, 1, 2, emptyList())
                    }
                    MessageVersionAction.Previous -> saved = old.copy(count = 2)
                    MessageVersionAction.Fork -> return MessageVersionResult.Forked(current.sessions.first().copy(id = "fork"))
                    else -> error("Unexpected version action")
                }
                return MessageVersionResult.Changed
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft("unsent"), actions, onOpenHome = {}, onOpenSession = { opened = it })
            }
        }
        fun show() {
            composeRule.onNodeWithTag("chat.more").performClick()
            composeRule.onNodeWithTag("chat.versions").performClick()
        }
        show()
        composeRule.onNodeWithTag("versions.delete.u1").assertDoesNotExist()
        composeRule.onNodeWithTag("versions.edit.u1").performClick()
        composeRule.onNodeWithTag("versions.attach").assertDoesNotExist()
        composeRule.onNodeWithTag("versions.send").assertIsNotEnabled()
        composeRule.onNodeWithTag("versions.draft").performTextInput("corrected")
        composeRule.onNodeWithTag("versions.send").performClick()
        composeRule.onNodeWithText("corrected", substring = true).assertExists()
        composeRule.onNodeWithTag("versions.send").performClick()
        composeRule.onNodeWithText("unsent").assertExists()
        show()
        composeRule.onNodeWithTag("versions.next.u2").assertIsNotEnabled()
        composeRule.onNodeWithTag("versions.edit.u2").performClick()
        composeRule.onNodeWithTag("versions.attach").assertIsEnabled()
        composeRule.onNodeWithTag("versions.draft").performTextReplacement("")
        composeRule.onNodeWithTag("versions.send").assertIsNotEnabled()
        composeRule.onNodeWithText(str(Res.string.cancel)).performClick()
        composeRule.onNodeWithTag("versions.previous.u2").performClick()
        show()
        composeRule.onNodeWithTag("versions.fork.u1").performClick()
        composeRule.runOnIdle { assertEquals("fork", opened) }
    }

    @Test
    fun checksTheWholeMessageAndRequiresASecondReviewAfterAConflict() {
        var current by mutableStateOf(state(RemoteSessionStatus.Completed, finishedTurn).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, messageVersions = true, messageDeletion = true)),
        ))
        val first = MessageVersion("saved", "first\\nsecond\\nthird\\nfourth\\nfifth\\nsixth\\nlast line", true, 0, 1)
        val rich = MessageVersion("protected", "with attachment", false, 0, 1)
        val attempts = mutableListOf<String>()
        val actions = object : WorkActions by RecordingActions() {
            override suspend fun messageVersions(sessionId: String, after: MessageVersions?): MessageVersionResult {
                val page = if (attempts.isEmpty()) MessageVersions("old", listOf(first, rich), false)
                else MessageVersions("current", listOf(first.copy(text = "updated")), false)
                return MessageVersionResult.Ready(page)
            }

            override suspend fun changeMessageVersion(
                sessionId: String,
                page: MessageVersions,
                item: MessageVersion,
                action: MessageVersionAction,
            ): MessageVersionResult {
                assertEquals("s1", sessionId)
                assertEquals("saved", item.id)
                assertEquals(MessageVersionAction.Delete, action)
                attempts.add(page.version)
                if (page.version == "old") return MessageVersionResult.Conflict
                current = current.copy(transcripts = mapOf("s1" to current.transcript("s1").copy(items = finishedTurn.drop(1))))
                return MessageVersionResult.Changed
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft("unsent"), actions, onOpenHome = {}, onOpenSession = {})
            }
        }
        composeRule.onNodeWithTag("chat.more").performClick()
        composeRule.onNodeWithTag("chat.versions").performClick()
        composeRule.onNodeWithTag("versions.delete.protected").assertDoesNotExist()
        val remove = composeRule.onNodeWithTag("versions.delete.saved")
        val confirm = composeRule.onNodeWithTag("versions.delete.confirm")
        remove.performClick()
        composeRule.onNodeWithText(first.text).assertExists()
        composeRule.onNodeWithText(str(Res.string.cancel)).performClick()
        composeRule.runOnIdle { assertTrue(attempts.isEmpty()) }
        remove.performClick()
        confirm.performClick()
        remove.assertDoesNotExist()
        confirm.assertDoesNotExist()
        composeRule.onNodeWithTag("versions.refresh").performClick()
        remove.performClick()
        composeRule.onNodeWithText("updated").assertIsDisplayed()
        confirm.performClick()
        composeRule.onNodeWithText("unsent").assertExists()
        composeRule.onNodeWithText("帮我整理周报").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(listOf("old", "current"), attempts) }
    }

    @Test
    fun movesAFollowUpAndTakesItBackIntoTheComposer() {
        val a = RemoteQueueEntry("a", "first", RemoteQueueEntry.Behavior.FollowUp, RemoteQueueEntry.Kind.Message)
        val b = a.copy(id = "b", displayText = "second")
        var current by mutableStateOf(state(RemoteSessionStatus.Running, finishedTurn).copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, sessionQueue = true, queueEditing = true)),
        ))
        var draft by mutableStateOf(PromptDraft())
        fun publish(entries: List<RemoteQueueEntry>) {
            val chat = current.transcript("s1")
            val updated = chat.copy(sessionState = chat.sessionState.copy(queue = RemoteSessionQueue(false, entries)))
            current = current.copy(transcripts = mapOf("s1" to updated))
        }
        fun updateEditor(next: PromptDraft) { draft = next }
        publish(listOf(a, b))
        val actions = object : WorkActions by RecordingActions() {
            override fun setDraft(sessionId: String, draft: PromptDraft) { updateEditor(draft) }
            override suspend fun swapQueued(sessionId: String, first: String, second: String): Boolean {
                assertEquals("a", first)
                assertEquals("b", second)
                publish(listOf(b, a))
                return true
            }
            override suspend fun recallFollowUp(sessionId: String, itemId: String): QueueRecall {
                assertEquals("b", itemId)
                draft = PromptDraft(
                    "",
                    materials = RecalledMaterials("original", listOf(TranscriptAttachment(AttachmentKind.File, "report.md")), 1, 2, 0),
                )
                publish(listOf(a))
                return QueueRecall.Restored
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", current, draft, actions, onOpenHome = {}) }
        }
        composeRule.onNodeWithTag("chat.queue").performClick()
        composeRule.onNodeWithTag("queue.down.a").performClick()
        composeRule.onNodeWithTag("queue.down.b").assertExists()
        composeRule.onNodeWithTag("queue.up.b").assertDoesNotExist()
        composeRule.onNodeWithTag("queue.recall.b").performClick()
        composeRule.onNodeWithTag("composer.field").assertContentDescriptionEquals(str(Res.string.recalled_add_prompt))
        composeRule.onNodeWithTag("composer.field").performTextInput("second restored")
        composeRule.onNodeWithText("second restored").assertExists()
        composeRule.onNodeWithTag("composer.materials").performClick()
        composeRule.onNodeWithText("2").assertIsDisplayed()
        composeRule.onNodeWithTag("materials.cancel").performClick()
        composeRule.onNodeWithTag("composer.materials").performClick()
        composeRule.onNodeWithTag("materials.remove").performClick()
        composeRule.onNodeWithTag("composer.materials").assertDoesNotExist()
        composeRule.onNodeWithText("second restored").assertExists()
    }

    @Test
    fun followUpAndStopRemainSeparateAndTheQueueOnlyOffersValidActions() {
        val entry = RemoteQueueEntry("item", "Add a summary", RemoteQueueEntry.Behavior.FollowUp, RemoteQueueEntry.Kind.Message)
        val initial = state(RemoteSessionStatus.Running, finishedTurn)
        var current by mutableStateOf(initial.copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, sessionQueue = true)),
        ))
        var draft by mutableStateOf(PromptDraft())
        val updates = mutableListOf<QueueAction>()
        fun publish(queue: RemoteSessionQueue) {
            val chat = current.transcript("s1")
            current = current.copy(transcripts = mapOf("s1" to chat.copy(sessionState = chat.sessionState.copy(queue = queue))))
        }
        val actions = object : WorkActions by RecordingActions() {
            override fun followUp(sessionId: String, draft: PromptDraft) {
                assertEquals("s1", sessionId)
                assertEquals(entry.displayText, draft.text)
                publish(RemoteSessionQueue(false, listOf(entry)))
            }
            override fun changeQueue(sessionId: String, action: QueueAction, itemId: String?) {
                updates += action
                when (action) {
                    QueueAction.Guide -> {
                        assertEquals("item", itemId)
                        publish(RemoteSessionQueue(false, listOf(entry.copy(behavior = RemoteQueueEntry.Behavior.Steer))))
                    }
                    QueueAction.Remove -> publish(RemoteSessionQueue(false, emptyList()))
                    else -> error("Unexpected queue action")
                }
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, draft, actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("chat.followUp").assertIsNotEnabled()
        composeRule.runOnIdle { draft = PromptDraft(entry.displayText) }
        composeRule.onNodeWithTag("composer.stop").assertIsDisplayed()
        composeRule.onNodeWithTag("chat.followUp").performClick()
        composeRule.onNodeWithTag("chat.queue").performClick()
        composeRule.onNodeWithTag("queue.guide.item").performClick()
        composeRule.onNodeWithTag("queue.guide.item").assertDoesNotExist()
        composeRule.onNodeWithTag("queue.remove.item").performClick()
        composeRule.onNodeWithTag("queue.remove.item").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(listOf(QueueAction.Guide, QueueAction.Remove), updates) }
    }

    @Test
    fun sendsWhatIsTypedAndStopsARunningTurn() {
        val actions = RecordingActions()
        var current by mutableStateOf(state(RemoteSessionStatus.Completed, finishedTurn))
        // What the composer holds, fed back into the screen as the view model would.
        var typed by mutableStateOf(PromptDraft())
        val typing =
            object : WorkActions by actions {
                override fun setDraft(sessionId: String, draft: PromptDraft) {
                    typed = draft
                }
            }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, typed, typing, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("composer.field").performTextInput("再写一份月报")
        assertTrue(buttonIsInside("composer.attach", "composer.box"), "attach sits inside the field")
        assertTrue(buttonIsLeftOf("composer.attach", "composer.field"), "attach sits to the left of the text")
        assertTrue(buttonIsInside("composer.voice", "composer.box"), "voice sits inside the field")
        assertTrue(buttonIsLeftOf("composer.field", "composer.voice"), "voice sits to the right of the text")
        assertTrue(buttonIsLeftOf("composer.box", "composer.send"), "send sits to the right of the field")
        composeRule.onNodeWithTag("composer.send").performClick()
        assertEquals("send s1 再写一份月报", actions.calls.last())

        // The bare test activity pans for the keyboard, which the app itself does not.
        Espresso.closeSoftKeyboard()
        current = state(RemoteSessionStatus.Running, finishedTurn)
        composeRule.waitForIdle()
        assertTrue(buttonIsInside("composer.attach", "composer.box"), "attach stays inside the field")
        assertTrue(buttonIsInside("composer.voice", "composer.box"), "voice stays inside the field")
        assertTrue(buttonIsLeftOf("composer.box", "composer.stop"), "stop sits to the right of the field")
        composeRule.onNodeWithTag("chat.followUp").assertDoesNotExist()
        composeRule.onNodeWithTag("composer.stop").performClick()
        assertEquals("stop s1", actions.calls.last())
        composeRule.onNodeWithTag("turn.status").assertIsDisplayed()
    }

    @Test
    fun readingHistoryIsNotInterruptedAndTheButtonReturnsToTheLatest() {
        val history =
            (1..30).flatMap { n ->
                listOf(
                    TranscriptItem.User("u$n", "问题 $n", n * 1_000L),
                    TranscriptItem.Assistant(AssistantTurn("a$n", "回答 $n\n\n第二段 $n", "", emptyList(), false, n * 1_000L + 500)),
                )
            }
        var current by mutableStateOf(state(RemoteSessionStatus.Running, history))
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", current, PromptDraft(), RecordingActions(), onOpenHome = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("问题 30").assertIsDisplayed()

        // The user reads further up; a new reply must not pull them back down.
        composeRule.onNodeWithTag("chat.list").performTouchInput { swipeDown(durationMillis = 300) }
        composeRule.waitForIdle()
        current = state(RemoteSessionStatus.Running, history + TranscriptItem.Assistant(AssistantTurn("a31", "新的回复", "", emptyList(), false, 40_000)))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("新的回复").assertDoesNotExist()

        composeRule.onNodeWithTag("chat.toBottom").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("新的回复").assertIsDisplayed()
    }

    @Test
    fun switchesModelAndLevelFromTheTitle() {
        val actions = RecordingActions()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", state(RemoteSessionStatus.Completed, finishedTurn), PromptDraft(), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("chat.modelMenu").performClick()
        composeRule.onNodeWithTag("modelSheet.model.zai/glm-5").performClick()
        assertEquals("configure s1 zai/glm-5 null", actions.calls.last(), "the level the new model lacks is dropped")
        composeRule.onNodeWithTag("modelSheet.level.max").performClick()
        assertEquals("configure s1 zai/glm-5 max", actions.calls.last())
        composeRule.onNodeWithText(str(Res.string.chat_model)).assertIsDisplayed()
    }

    private val question =
        RemoteQuestionRequest(
            "q1",
            listOf(
                RemoteQuestionItem("继续吗？", "确认", listOf(RemoteQuestionOption("继续", ""), RemoteQuestionOption("先停下", "")), false),
                RemoteQuestionItem("通知谁？", "通知", listOf(RemoteQuestionOption("产品", ""), RemoteQuestionOption("测试", "")), true),
            ),
        )

    private fun asking(): MirrorState {
        val base = state(RemoteSessionStatus.WaitingInput, finishedTurn)
        val transcript = base.transcript("s1")
        return base.copy(transcripts = mapOf("s1" to transcript.copy(pendingQuestion = question)))
    }

    @Test
    fun answersEveryQuestionInTurnThenSubmits() {
        val actions = RecordingActions()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", asking(), PromptDraft(), actions, onOpenHome = {}) }
        }
        composeRule.onNodeWithTag("composer.field").assertDoesNotExist()
        composeRule.onNodeWithText(str(Res.string.chat_question_title)).assertIsDisplayed()
        composeRule.onNodeWithTag("question.next").assertIsNotEnabled()
        composeRule.onNodeWithTag("question.option.继续").performClick()
        composeRule.onNodeWithTag("question.next").performClick()

        composeRule.onNodeWithText("通知谁？").assertIsDisplayed()
        composeRule.onNodeWithTag("question.option.测试").performClick()
        composeRule.onNodeWithTag("question.other").performClick()
        composeRule.onNodeWithTag("question.otherField").performTextInput("设计")
        composeRule.onNodeWithTag("question.submit").performClick()
        assertEquals("respond s1 q1 继续吗？=继续, 通知谁？=测试+设计 false", actions.calls.last())
    }

    @Test
    fun headerHidesDesktopActionsWithoutALink() {
        val actions = RecordingActions()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", state(RemoteSessionStatus.Completed, finishedTurn), PromptDraft(), actions, onOpenHome = {})
            }
        }
        composeRule.onNodeWithTag("chat.more").assertDoesNotExist()
        composeRule.onNodeWithTag("chat.files").assertDoesNotExist()
        composeRule.onNodeWithText(str(Res.string.session_pin)).assertDoesNotExist()
        composeRule.onNodeWithText(str(Res.string.session_rename)).assertDoesNotExist()
        composeRule.onNodeWithText(str(Res.string.chat_resync)).assertDoesNotExist()
    }

    @Test
    fun headerOpensFilesAndNoLongerOffersPinRenameOrRefresh() {
        val actions = RecordingActions()
        val reading =
            object : WorkActions by actions {
                override fun files(sessionId: String): FileSource =
                    object : FileSource {
                        override suspend fun list(path: String): List<RemoteFileEntry> = emptyList()

                        override suspend fun stat(href: String): RemoteFileInfo = error("not used")

                        override suspend fun read(info: RemoteFileInfo): FileContent = error("not used")
                    }
            }
        val linked =
            state(RemoteSessionStatus.Completed, finishedTurn).copy(
                link =
                    LinkSnapshot(
                        LinkStatus.Online,
                        peerOnline = true,
                        desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0),
                    ),
            )
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionScreen("s1", linked, PromptDraft(), reading, onOpenHome = {})
            }
        }
        composeRule.onNodeWithText(str(Res.string.files_title)).assertDoesNotExist()
        composeRule.onNodeWithTag("chat.files").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("files.panel").assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.files_empty)).assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.session_pin)).assertDoesNotExist()
        composeRule.onNodeWithText(str(Res.string.session_rename)).assertDoesNotExist()
    }

    @Test
    fun cancelsTheQuestion() {
        val actions = RecordingActions()
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { SessionScreen("s1", asking(), PromptDraft(), actions, onOpenHome = {}) }
        }
        composeRule.onNodeWithTag("question.tab.1").performClick()
        composeRule.onNodeWithText("通知谁？").assertIsDisplayed()
        composeRule.onNodeWithTag("question.cancel").performClick()
        assertEquals("respond s1 q1  true", actions.calls.last())
    }
}
