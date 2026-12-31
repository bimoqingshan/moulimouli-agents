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
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.CloudConversationSummary
import org.astravia.android.domain.cloud.CloudDraftResult
import org.astravia.android.domain.cloud.CloudModelOption
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.CloudUser
import org.astravia.android.domain.cloud.CloudWorkspace
import org.astravia.android.domain.cloud.CloudWorkspaceChange
import org.astravia.android.domain.cloud.CloudWorkspaceResult
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudWorkspaceFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val space = CloudWorkspace("cws_a", "Reports", "Brief answers", 1, 1, 1)
    private val record = CloudConversationSummary("old", title = "Older chat")
    private var state by mutableStateOf(
        CloudState(
            ready = true, authenticated = true, user = CloudUser(1, "User"),
            models = listOf(CloudModelOption("one", "one", "Model")), workspaces = listOf(space),
        ),
    )
    private var showingChat by mutableStateOf(false)
    private val writes = mutableListOf<CloudWorkspaceChange>()
    private val sends = mutableListOf<Pair<String, String>>()

    private fun node(name: String) = rule.onNodeWithTag("cloud.workspace.$name")
    private fun list() = rule.onNodeWithTag("drawer.list")
    private fun open() {
        list().performScrollToIndex(0)
        node("menu").performClick()
    }

    private fun render() {
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                if (showingChat) {
                    CloudChatScreen(
                        state = state, onOpenHome = { showingChat = false }, onNewChat = {}, onSelectModel = {},
                        onSend = { _, _ -> false }, onStop = {}, onAddAttachments = { 0 }, onRemoveAttachment = {},
                        onSwitchToComputer = {}, onClearError = {}, onDraftTextChange = { state = state.copy(draftText = it) },
                        onSendDraft = {
                            sends += state.activeWorkspaceId to state.draftText
                            CloudDraftResult.Accepted
                        },
                    )
                } else {
                    CloudDrawerContent(
                        state = state, currentMode = AppMode.Cloud, onModeChange = {},
                        onNewChat = { showingChat = true },
                        onSelectConversation = { state = state.copy(activeConversationId = it); showingChat = true },
                        onPinConversation = { _, _ -> }, onDeleteConversation = {}, onConnectOnlineDesktop = {}, onOpenQrPairing = {},
                        onLoadMoreCloud = { state = state.copy(conversations = listOf(record), conversationOffset = null) },
                        onSelectWorkspace = { state = state.copy(workspaceFilterId = it) },
                        onChangeWorkspace = { change ->
                            writes += change
                            when (change) {
                                is CloudWorkspaceChange.Save -> state = state.copy(
                                    workspaces = listOf(space.copy(name = change.name, instructions = change.instructions)),
                                )
                                is CloudWorkspaceChange.Move -> state = state.copy(
                                    conversations = listOf(change.chat.copy(workspaceId = change.workspaceId)),
                                )
                                is CloudWorkspaceChange.Delete -> state = state.copy(workspaces = emptyList())
                            }
                            CloudWorkspaceResult.Applied
                        },
                    )
                }
            }
        }
    }

    @Test
    fun enablesSpacesOnlyForNewServersThenCreatesEditsSelectsAndSendsFromTheWorkspace() {
        state = state.copy(workspaces = null)
        render()
        node("menu").assertDoesNotExist()
        rule.runOnIdle { state = state.copy(workspaces = emptyList()) }
        open()
        node("add").performClick()
        node("name").performTextReplacement("  ")
        node("confirm").assertIsNotEnabled()
        node("name").performTextReplacement("Reports")
        node("instructions").performScrollTo().performTextReplacement("Brief answers")
        assertTrue(writes.isEmpty())
        node("confirm").performClick()
        open()
        node("edit.cws_a").performClick()
        node("instructions").assertTextContains("Brief answers")
        node("name").performTextReplacement("Daily")
        node("confirm").performClick()
        assertEquals(listOf<CloudWorkspaceChange>(
            CloudWorkspaceChange.Save(null, "Reports", "Brief answers"), CloudWorkspaceChange.Save(space, "Daily", "Brief answers")
        ), writes)
        open()
        node("pick.cws_a").performClick()
        node("newChat").assertTextContains("Daily", substring = true).performClick()
        node("heading").assertTextContains("Daily", substring = true)
        rule.onNodeWithTag("cloud.composer").performTextReplacement("First question")
        rule.onNodeWithTag("cloud.send").performClick()
        rule.runOnIdle { assertEquals(listOf("cws_a" to "First question"), sends) }
    }

    @Test
    fun pagesOlderChatsMovesThemIntoAndOutOfAWorkspaceAndRequiresDeleteConfirmation() {
        state = state.copy(conversationOffset = 50)
        render()
        list().performScrollToNode(hasTestTag("cloud.workspace.more"))
        node("more").performClick()
        fun move() {
            list().performScrollToNode(hasTestTag("cloud.recent.old"))
            rule.onNodeWithTag("cloud.recent.old").performTouchInput { longClick() }
            node("move").performClick()
        }
        move()
        node("pick.cws_a").performClick()
        assertTrue(writes.isEmpty())
        node("confirm").performClick()
        rule.onNodeWithTag("cloud.recent.old").assertTextContains("Reports")
        move()
        node("ungroup").performClick()
        node("confirm").performClick()
        open()
        node("delete.cws_a").performClick()
        node("cancel").performClick()
        assertEquals(2, writes.size)
        node("delete.cws_a").performClick()
        node("confirm").performClick()
        open()
        node("pick.cws_a").assertDoesNotExist()
        node("all").assertIsDisplayed().performClick()
        assertEquals(listOf(
            CloudWorkspaceChange.Move(record, space.id),
            CloudWorkspaceChange.Move(record.copy(workspaceId = space.id), ""),
            CloudWorkspaceChange.Delete(space),
        ), writes)
    }
}
