package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.domain.work.PromptAttachment

@OptIn(ExperimentalCoroutinesApi::class)
class CloudWorkspaceStoreTest {
    private val first = CloudWorkspace("cws_a", "A", "A instruction", 1, 1, 1)
    private val second = CloudWorkspace("cws_b", "B", "B instruction", 1, 1, 1)

    @Test
    fun createsEditsMovesAndDeletesWithoutInjectingSharedInstructionsOrMixingDrafts() = runTest {
        val api = FakeCloudApi().apply { spaces = mutableListOf(first) }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("user", "example")
        runCurrent()
        val applied = CloudWorkspaceResult.Applied
        store.setDraftText("Ungrouped")
        val create = CloudWorkspaceChange.Save(null, "  Review  ", "Instructions only the server applies")
        assertEquals(applied, store.changeWorkspace(create))
        runCurrent()
        val workspace = store.state.value.workspaces!!.first { it.id != first.id }
        assertEquals("Review", workspace.name)
        assertEquals(workspace.id, store.state.value.activeWorkspaceId)
        assertTrue(store.state.value.draftText.isEmpty())
        assertEquals(applied, store.changeWorkspace(CloudWorkspaceChange.Save(workspace, "Reviews", "Private context")))
        runCurrent()
        val revision = store.state.value.workspaces!!.first { it.id == workspace.id }
        assertEquals(2, revision.revision)
        assertEquals(CloudWorkspaceResult.Conflict, store.changeWorkspace(CloudWorkspaceChange.Delete(workspace)))
        store.setDefaultSystemPrompt("User preference")
        store.setDraftText("First prompt")
        assertEquals(CloudDraftResult.Accepted, store.sendDraft())
        runCurrent()
        assertEquals(workspace.id, api.createdConversations.single().workspaceId)
        assertEquals(listOf(workspace.id), api.agentSpaces)
        assertEquals("User preference", api.lastSystemPrompt)
        assertEquals("First prompt", api.appendedMessages.first().content)
        val file = PromptAttachment(AttachmentKind.File, "file.txt", "text/plain", byteArrayOf(1))
        store.setDraftText("Space draft")
        store.addDraftAttachments(listOf(file))
        val chat = store.state.value.activeChat!!
        assertEquals(applied, store.changeWorkspace(CloudWorkspaceChange.Move(chat, first.id)))
        runCurrent()
        assertEquals(first.id, store.state.value.activeWorkspaceId)
        assertTrue(store.state.value.conversations.isEmpty())
        assertTrue(store.state.value.draftText.isEmpty() && store.state.value.draftAttachments.isEmpty())
        assertTrue(store.sendMessage("Moved"))
        runCurrent()
        assertEquals(first.id, api.agentSpaces.last())
        store.selectWorkspace(workspace.id)
        runCurrent()
        assertEquals("Space draft", store.state.value.draftText)
        assertEquals(listOf(file), store.state.value.draftAttachments)
        store.selectWorkspace("")
        runCurrent()
        assertEquals("Ungrouped", store.state.value.draftText)
        store.selectConversation(chat.id)
        runCurrent()
        assertEquals(first.id, store.state.value.activeWorkspaceId)
        assertEquals(applied, store.changeWorkspace(CloudWorkspaceChange.Move(store.state.value.activeChat!!, "")))
        runCurrent()
        assertEquals("Ungrouped", store.state.value.draftText)
        assertEquals(applied, store.changeWorkspace(CloudWorkspaceChange.Move(store.state.value.activeChat!!, workspace.id)))
        runCurrent()
        assertEquals(applied, store.changeWorkspace(CloudWorkspaceChange.Delete(revision)))
        runCurrent()
        assertEquals(chat.id, store.state.value.activeConversationId)
        assertEquals("", store.state.value.activeWorkspaceId)
        assertEquals("Ungrouped", store.state.value.draftText)
        assertTrue(store.state.value.draftAttachments.isEmpty())
        assertTrue(store.state.value.conversations.single().workspaceId.isEmpty())
        assertTrue(store.sendMessage("After deletion"))
        runCurrent()
        assertEquals("", api.agentSpaces.last())
    }

    @Test
    fun selectsServerFilteredPagesAndDoesNotFallbackForGroupedAgentFailures() = runTest {
        val api = FakeCloudApi().apply {
            spaces = mutableListOf(first, second)
            repeat(103) { i ->
                createdConversations += CloudConversationSummary("row-$i", workspaceId = if (i < 51) first.id else second.id)
            }
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("alice", "example")
        runCurrent()
        assertEquals(50, store.state.value.conversations.size)
        store.loadMoreConversations()
        runCurrent()
        assertEquals(100, store.state.value.conversations.size)
        store.selectWorkspace(second.id)
        runCurrent()
        assertEquals("row-51", store.state.value.conversations.first().id)
        store.loadMoreConversations()
        runCurrent()
        assertEquals(52, store.state.value.conversations.size)
        assertNull(store.state.value.conversationOffset)
        assertEquals(listOf("" to 0, "" to 50, second.id to 0, second.id to 50), api.pageQueries)
        store.selectConversation("row-102")
        runCurrent()
        api.simulateAgent404 = true
        assertTrue(store.sendMessage("Keep workspace context"))
        runCurrent()
        assertEquals(listOf(second.id), api.agentSpaces)
        assertTrue(api.appendedMessages.isEmpty())
        assertTrue(store.state.value.messages.last().error != null)
    }

    @Test
    fun handlesExternalMovesAndAgentErrorsWithoutSavingASuccessfulReply() = runTest {
        val original = CloudConversationSummary("moved", workspaceId = first.id)
        val api = FakeCloudApi().apply {
            spaces = mutableListOf(first, second)
            createdConversations += original
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("alice", "example")
        runCurrent()
        store.selectWorkspace(first.id)
        runCurrent()
        store.selectConversation(original.id)
        runCurrent()
        api.createdConversations[0] = original.copy(workspaceId = second.id)
        assertEquals(CloudWorkspaceResult.Conflict, store.changeWorkspace(CloudWorkspaceChange.Move(original, "")))
        runCurrent()
        assertEquals(second.id, store.state.value.activeWorkspaceId)
        assertTrue(store.state.value.conversations.isEmpty())
        assertEquals(first.id, store.state.value.workspaceFilterId)
        store.selectWorkspace(second.id)
        runCurrent()
        store.selectConversation(original.id)
        runCurrent()
        api.createdConversations[0] = original
        api.agentStreamHandler = { _, _, _, _ -> throw CloudApiException(409, 40900, "Moved") }
        assertTrue(store.sendMessage("Changed elsewhere"))
        runCurrent()
        assertEquals(first.id, store.state.value.activeWorkspaceId)
        assertEquals("Moved", store.state.value.messages.last().error)
        assertTrue(api.appendedMessages.isEmpty())
        api.agentStreamHandler = { _, _, _, emit ->
            emit(CloudAgentEvent.Text("Partial output"))
            emit(CloudAgentEvent.Error(40900, "Stream error"))
            emit(CloudAgentEvent.Done("stop"))
        }
        assertTrue(store.sendMessage("Try again"))
        runCurrent()
        assertEquals(listOf(second.id, first.id), api.agentSpaces)
        assertEquals(listOf("Try again"), api.agentHistory.map { it.content })
        val state = store.state.value
        assertFalse(state.streaming)
        assertEquals("Stream error", state.error)
        assertEquals("Partial output", state.messages.last().content)
        assertEquals("Stream error", state.messages.last().error)
        assertTrue(api.appendedMessages.isEmpty())
    }

    @Test
    fun removingAFilteredWorkspaceElsewhereKeepsTheChatAndReportsItsFailedRun() = runTest {
        val chat = CloudConversationSummary("chat", workspaceId = first.id)
        val api = FakeCloudApi().apply {
            spaces = mutableListOf(first)
            createdConversations += chat
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("alice", "example")
        runCurrent()
        store.setDraftText("Personal draft")
        store.selectWorkspace(first.id)
        runCurrent()
        store.selectConversation(chat.id)
        runCurrent()
        api.spaces?.clear()
        api.createdConversations[0] = chat.copy(workspaceId = "")
        api.pageHandler = { id, _ ->
            if (id == first.id) throw CloudApiException(404, 40400, "Workspace gone")
            CloudConversationPage(api.createdConversations.toList(), emptyList())
        }
        api.agentStreamHandler = { _, _, _, _ -> throw CloudApiException(409, 40900, "Workspace changed") }
        store.setDraftText("Question")
        assertEquals(CloudDraftResult.Accepted, store.sendDraft())
        runCurrent()
        val state = store.state.value
        assertEquals("", state.workspaceFilterId)
        assertEquals("", state.activeWorkspaceId)
        assertEquals(chat.id, state.activeConversationId)
        assertEquals("Personal draft", state.draftText)
        assertEquals("Workspace changed", state.messages.last().error)
        assertEquals(listOf(first.id), api.agentSpaces)
        assertTrue(api.appendedMessages.isEmpty())
    }

    @Test
    fun discardsLateListsAndPendingCreationAfterChangingWorkspaceAndSigningOut() = runTest {
        val api = FakeCloudApi().apply { spaces = mutableListOf(first, second) }
        val settings = MapSettings()
        val secrets = SettingsSecretStore(MapSettings())
        settings["moulimouli.cloud.cached_conversations"] = """[{"id":"legacy","title":"Stale"}]"""
        val store = CloudChatStore(secrets, settings, api, this)
        assertTrue(store.state.value.conversations.isEmpty())
        store.login("alice", "example")
        runCurrent()
        val delayed = CompletableDeferred<CloudConversationPage>()
        val creating = CompletableDeferred<CloudConversationSummary>()
        api.pageHandler = { id, _ ->
            if (id == first.id) delayed.await() else CloudConversationPage(emptyList(), listOf(first, second))
        }
        api.createHandler = { creating.await() }
        store.selectWorkspace(first.id)
        store.setDraftText("First prompt")
        assertEquals(CloudDraftResult.Accepted, store.sendDraft())
        runCurrent()
        store.selectWorkspace(second.id)
        store.setDraftText("Second draft")
        runCurrent()
        creating.complete(CloudConversationSummary("late", workspaceId = first.id))
        delayed.complete(CloudConversationPage(listOf(CloudConversationSummary("late", workspaceId = first.id)), listOf(first)))
        runCurrent()
        val current = store.state.value
        assertEquals(second.id, current.activeWorkspaceId)
        assertEquals("Second draft", current.draftText)
        assertNull(current.activeConversationId)
        assertTrue(current.messages.isEmpty() && current.conversations.isEmpty())
        assertEquals(listOf(first.id), api.agentSpaces)
        val previousServer = CompletableDeferred<CloudConversationPage>()
        api.pageHandler = { _, _ -> previousServer.await() }
        store.refreshConversations()
        runCurrent()
        store.signOut()
        api.pageHandler = null
        api.createdConversations.clear()
        api.spaces = null
        store.login("new-user", "example", "https://another.example")
        runCurrent()
        previousServer.complete(CloudConversationPage(listOf(CloudConversationSummary("old")), listOf(second)))
        runCurrent()
        assertNull(store.state.value.workspaces)
        assertTrue(store.state.value.conversations.isEmpty())
        assertEquals("", store.state.value.draftText)
        assertEquals(CloudWorkspaceResult.Failed, store.changeWorkspace(CloudWorkspaceChange.Save(null, "Unsupported")))
    }

    @Test
    fun limitsWorkspaceNamesAndInstructionsByUnicodeCodePoint() {
        val valid = CloudWorkspaceChange.Save(null, "🦉".repeat(80), "🦉".repeat(8000))
        assertTrue(valid.valid)
        assertFalse(valid.copy(name = " ").valid)
        assertFalse(valid.copy(name = "a\nb").valid)
        assertFalse(valid.copy(name = valid.name + "x").valid)
        assertFalse(valid.copy(instructions = valid.instructions + "x").valid)
        assertFalse(valid.copy(instructions = "a\u0000b").valid)
        assertTrue(valid.copy(instructions = valid.instructions + " ").valid)
    }
}
