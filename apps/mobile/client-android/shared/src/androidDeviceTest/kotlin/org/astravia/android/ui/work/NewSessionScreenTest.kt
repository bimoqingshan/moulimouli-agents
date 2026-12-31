package org.astravia.android.ui.work

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.runner.RunWith
import org.astravia.android.app.ThemeMode
import org.astravia.android.core.nowEpochMs
import org.astravia.android.domain.remote.RemoteAgentProfileSummary
import org.astravia.android.domain.remote.RemoteDeviceStatus
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.domain.remote.RemoteSessionStatus
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.LinkStatus
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ModelChoice
import org.astravia.android.domain.work.ProjectScope
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.resources.Res
import org.astravia.android.resources.chat_level_max
import org.astravia.android.resources.work_conversation
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class NewSessionScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val online =
        MirrorState(
            ready = true,
            paired = true,
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true),
            projects = listOf(RemoteProjectSummary("/conv", "对话", "conversation", 1), RemoteProjectSummary("/code/astravia", "astravia", "project", 2)),
            newSessionModels = listOf(RemoteModelOption("zai/glm-5", "GLM 5", "zai", listOf("none", "max"), supportsImage = false)),
        )

    @Test
    fun startsANewProjectGoalFromTheSameDraft() {
        val current = online.copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, goalMode = true)),
        )
        var draft by mutableStateOf(PromptDraft())
        var started: NewSessionStart? = null
        val place = ProjectScope.Project("/code/astravia")
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                NewSessionScreen(current, draft, { draft = it }, place, null, {}, { started = it }, {}, {})
            }
        }
        composeRule.onNodeWithTag("chat.goal").performClick()
        composeRule.onNodeWithTag("goal.objective").performTextInput("Publish docs")
        composeRule.onNodeWithTag("goal.done").performClick()
        composeRule.runOnIdle { assertEquals("Publish docs", draft.text) }
        composeRule.onNodeWithTag("chat.goal").performClick()
        composeRule.onNodeWithTag("goal.start").performClick()
        composeRule.runOnIdle {
            assertEquals(NewSessionStart(PromptDraft("Publish docs"), place, ModelChoice(), asGoal = true), started)
        }
    }

    @Test
    fun retriesTheExpertLibrarySearchesDescriptionsAndStartsInTheSelectedProject() {
        val current = online.copy(
            link = LinkSnapshot(LinkStatus.Online, peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, sessionAgents = true)),
        )
        val writer = RemoteAgentProfileSummary("editor", "Reviewer", description = "Polish text", libraryHandle = "review")
        var draft by mutableStateOf(PromptDraft("Check docs"))
        var started: NewSessionStart? = null
        var ready = false
        val place = ProjectScope.Project("/code/astravia")
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                NewSessionScreen(current, draft, { draft = it }, place, null, {}, { started = it }, {}, {},
                    onLoadAgents = { if (!ready) null else listOf(writer, RemoteAgentProfileSummary("other", "Other", libraryHandle = "other")) },
                )
            }
        }
        composeRule.onNodeWithTag("newSession.agent").performClick()
        composeRule.runOnIdle { ready = true }
        composeRule.onNodeWithTag("sessionAgent.retry").performClick()
        composeRule.onNodeWithTag("sessionAgent.search").performTextInput("polish")
        composeRule.onNodeWithTag("sessionAgent.other").assertDoesNotExist()
        composeRule.onNodeWithTag("sessionAgent.editor").performClick()
        composeRule.onNodeWithTag("newSession.agent").performClick()
        composeRule.onNodeWithTag("sessionAgent.search").performTextInput("@REVIEW")
        composeRule.onNodeWithTag("sessionAgent.other").assertDoesNotExist()
        composeRule.onNodeWithTag("sessionAgent.editor").assertIsSelected().performClick()
        composeRule.onNodeWithText("Reviewer").assertIsDisplayed()
        composeRule.onNodeWithTag("composer.send").performClick()
        composeRule.runOnIdle { assertEquals(NewSessionStart(PromptDraft("Check docs"), place, ModelChoice(), agent = writer), started) }
    }

    @Test
    fun failedExpertSelectionCanBeClearedWithoutLosingThePrompt() {
        val expert = RemoteAgentProfileSummary("a", "Reviewer", libraryHandle = "review")
        val previous = NewSessionStart(PromptDraft("Keep draft"), ProjectScope.Conversations(), ModelChoice(), agent = expert)
        var draft by mutableStateOf(previous.draft)
        var started: NewSessionStart? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                NewSessionScreen(online, draft, { draft = it }, previous.target, previous, {}, { started = it }, {}, {}, onLoadAgents = { null })
            }
        }
        composeRule.onNodeWithText("Reviewer").assertIsDisplayed()
        composeRule.onNodeWithTag("newSession.agent").performClick()
        composeRule.onNodeWithTag("sessionAgent.plain").performClick()
        composeRule.onNodeWithTag("newSession.agent").assertDoesNotExist()
        composeRule.onNodeWithText(previous.draft.text).assertIsDisplayed()
        composeRule.onNodeWithTag("composer.send").performClick()
        composeRule.runOnIdle { assertEquals(previous.copy(agent = null), started) }
    }

    @Test
    fun startsInTheChosenProjectOnTheChosenModel() {
        var draft by mutableStateOf(PromptDraft())
        var started: NewSessionStart? = null
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                NewSessionScreen(online, draft, { draft = it }, ProjectScope.Conversations(), null, {}, { started = it }, {}, {})
            }
        }
        composeRule.onNodeWithText(str(Res.string.work_conversation)).assertIsDisplayed()
        composeRule.onNodeWithTag("newSession.location").performClick()
        composeRule.onNodeWithTag("projectSheet./code/astravia").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("newSession.model").performClick()
        composeRule.onNodeWithTag("modelSheet.model.zai/glm-5").performClick()
        composeRule.onNodeWithTag("modelSheet.level.max").performClick()
        composeRule.onNodeWithTag("modelSheet.done").performClick()

        composeRule.onNodeWithTag("composer.field").performTextInput("跑一下测试")
        composeRule.onNodeWithTag("composer.send").performClick()
        assertEquals(NewSessionStart(PromptDraft("跑一下测试"), ProjectScope.Project("/code/astravia"), ModelChoice("zai/glm-5", "max")), started)
    }

    @Test
    fun putsBackWhatAFailedStartHad() {
        val current = PromptDraft("没发出去的\nShared later")
        var draft by mutableStateOf(current)
        val restored = NewSessionStart(PromptDraft("没发出去的"), ProjectScope.Project("/code/astravia"), ModelChoice("zai/glm-5", "max"))
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                NewSessionScreen(online, draft, { draft = it }, ProjectScope.Conversations(), restored, {}, {}, {}, {})
            }
        }
        composeRule.waitForIdle()
        assertEquals(current, draft, "restoring a project and model must not roll back newer input")
        composeRule.onNodeWithText(current.text).assertIsDisplayed()
        composeRule.onNodeWithText("astravia").assertIsDisplayed()
        composeRule.onNodeWithText("GLM 5 · ${str(Res.string.chat_level_max)}").assertIsDisplayed()
    }

    @Test
    fun waitsForTheComputerWhileItIsOffline() {
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                NewSessionScreen(online.copy(link = LinkSnapshot.Offline), PromptDraft("写好的"), {}, ProjectScope.Conversations(), null, {}, {}, {}, {})
            }
        }
        // The link pill stands where the composer goes until the computer answers.
        composeRule.onNodeWithTag("link.status").assertIsDisplayed()
        composeRule.onNodeWithTag("composer.field").assertDoesNotExist()
    }

    @Test
    fun glanceOpensTheSessionThatNeedsYouAndTheRestOfTheBoard() {
        val now = nowEpochMs()
        val withWork =
            online.copy(
                sessionsLoaded = true,
                sessions =
                    listOf(
                        RemoteSessionSummary("ask", "/code/app", "登录项目", "修复登录页", "要不要继续", now, RemoteSessionStatus.WaitingInput, false),
                        RemoteSessionSummary("extra", "/code/docs", "文档", "补一篇说明", "第三件在等", now - 2_000, RemoteSessionStatus.WaitingInput, false),
                        RemoteSessionSummary("run", "/code/web", "官网", "打包脚本", "签名失败", now - 1_000, RemoteSessionStatus.Running, false),
                    ),
            )
        var opened: String? = null
        var board = false
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                NewSessionScreen(withWork, PromptDraft(), {}, ProjectScope.Conversations(), null, {}, {}, {}, {}, onOpenBoard = { board = true }, onOpenSession = { opened = it })
            }
        }
        composeRule.onNodeWithText("修复登录页").assertIsDisplayed()
        composeRule.onNodeWithText("要不要继续").assertIsDisplayed()
        composeRule.onNodeWithText("补一篇说明").assertIsDisplayed()
        composeRule.onNodeWithText("打包脚本").assertDoesNotExist()
        composeRule.onNodeWithTag("session.ask").performClick()
        assertEquals("ask", opened)
        composeRule.onNodeWithTag("newSession.board").performClick()
        assertTrue(board)
    }
}
