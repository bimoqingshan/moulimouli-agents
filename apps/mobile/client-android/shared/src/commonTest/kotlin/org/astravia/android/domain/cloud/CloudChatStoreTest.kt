package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.pairing.SettingsSecretStore

private class FakeCloudApi : CloudApi {
    var failFirstFetchMeWith401 = false
    var refreshCalls = 0
    val createdConversations = mutableListOf<CloudConversationSummary>()
    val appendedMessages = mutableListOf<CloudMessage>()

    override suspend fun login(serverUrl: String, username: String, password: String, deviceId: String, deviceName: String): CloudAuthResult =
        CloudAuthResult.Authenticated("access-1", "refresh-1")

    override suspend fun login2FA(serverUrl: String, challenge: String, code: String, deviceId: String, deviceName: String): CloudAuthResult =
        CloudAuthResult.Authenticated("access-2fa", "refresh-2fa")

    override suspend fun register(serverUrl: String, username: String, password: String, nickname: String, deviceId: String, deviceName: String): CloudAuthResult =
        CloudAuthResult.Authenticated("access-reg", "refresh-reg")

    override suspend fun refresh(serverUrl: String, refreshToken: String): CloudAuthResult.Authenticated {
        refreshCalls += 1
        return CloudAuthResult.Authenticated("access-refreshed", "refresh-2")
    }

    override suspend fun logout(serverUrl: String, accessToken: String, refreshToken: String?) = Unit

    override suspend fun fetchMe(serverUrl: String, accessToken: String): CloudUser {
        if (failFirstFetchMeWith401 && accessToken == "access-1") {
            failFirstFetchMeWith401 = false
            throw CloudApiException(401, 40100, "expired")
        }
        return CloudUser(id = 1, username = "alice", nickname = "Alice")
    }

    override suspend fun fetchSubscription(serverUrl: String, accessToken: String): CloudSubscription =
        CloudSubscription(active = true, goEnabled = true, tierName = "Pro")

    override suspend fun fetchModels(serverUrl: String, accessToken: String): List<CloudModelOption> =
        listOf(CloudModelOption(id = "gpt-4o-mini", modelId = "gpt-4o-mini", name = "GPT-4o mini"))

    override suspend fun listConversations(serverUrl: String, accessToken: String): List<CloudConversationSummary> =
        createdConversations.toList()

    override suspend fun createConversation(serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String): CloudConversationSummary =
        CloudConversationSummary(id = "conv-1", title = title, model = model).also { createdConversations += it }

    override suspend fun getConversation(serverUrl: String, accessToken: String, conversationId: String): Pair<CloudConversationSummary, List<CloudMessage>> =
        createdConversations.first { it.id == conversationId } to appendedMessages.toList()

    override suspend fun updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, pinned: Boolean?): CloudConversationSummary =
        createdConversations.first { it.id == conversationId }.copy(title = title ?: "", pinned = pinned ?: false)

    override suspend fun deleteConversation(serverUrl: String, accessToken: String, conversationId: String) {
        createdConversations.removeAll { it.id == conversationId }
    }

    override suspend fun appendMessages(serverUrl: String, accessToken: String, conversationId: String, messages: List<CloudMessage>): Pair<CloudConversationSummary, List<CloudMessage>> {
        appendedMessages += messages
        val conv = createdConversations.first { it.id == conversationId }.copy(
            title = messages.firstOrNull { it.role == "user" }?.content.orEmpty(),
            messageCount = appendedMessages.size,
            lastMessagePreview = messages.lastOrNull()?.content.orEmpty(),
        )
        return conv to messages
    }

    override suspend fun listOnlineDesktops(serverUrl: String, accessToken: String): List<CloudOnlineDesktop> = emptyList()

    override suspend fun requestDesktopPair(serverUrl: String, accessToken: String, targetDeviceId: String, mobileDeviceId: String, mobileDeviceName: String, mobileIdentityKey: String): CloudPairRequestState =
        CloudPairRequestState("prq-1", targetDeviceId, "pending")

    override suspend fun pollDesktopPairRequest(serverUrl: String, accessToken: String, requestId: String): CloudPairRequestState =
        CloudPairRequestState(requestId, "mac-1", "approved", "astravia://pair?v=2")

    override suspend fun streamChatCompletion(serverUrl: String, accessToken: String, model: String, messages: List<CloudMessage>, onDelta: (String) -> Unit, onReasoningDelta: (String) -> Unit) {
        onReasoningDelta("thinking...")
        onDelta("Hello ")
        onDelta("world")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CloudChatStoreTest {
    @Test
    fun loginStreamsPersistsAndSignsOut() = runTest {
        val settings = MapSettings()
        val secrets = SettingsSecretStore(MapSettings())
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = secrets, settings = settings, api = api, scope = this)

        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()
        assertTrue(store.state.value.authenticated, "expected authenticated after login")
        assertEquals("gpt-4o-mini", store.state.value.selectedModelId, "expected model selected after refreshWorkspace")

        store.sendMessage("Hi MouliMouli")
        runCurrent()
        advanceUntilIdle()
        assertEquals(2, store.state.value.messages.size, "expected user and assistant messages")
        assertEquals("Hello world", store.state.value.messages.last().content, "expected streamed assistant content")
        assertEquals("thinking...", store.state.value.messages.last().reasoning, "expected streamed reasoning content")
        assertEquals(2, api.appendedMessages.size, "expected both turn messages persisted")

        store.signOut()
        assertFalse(store.state.value.authenticated, "expected unauthenticated after signOut")
    }

    @Test
    fun refreshesTokenOn401DuringRestore() = runTest {
        val secrets = SettingsSecretStore(MapSettings()).apply {
            set("moulimouli.cloud.access_token", "access-1")
            set("moulimouli.cloud.refresh_token", "refresh-1")
        }
        val api = FakeCloudApi().apply { failFirstFetchMeWith401 = true }
        val store = CloudChatStore(secrets = secrets, settings = MapSettings(), api = api, scope = this)

        store.start()
        runCurrent()
        advanceUntilIdle()
        assertEquals(1, api.refreshCalls, "expected token refresh once on 401")
        assertTrue(store.state.value.authenticated, "expected authenticated after token refresh")
        assertEquals("access-refreshed", secrets.get("moulimouli.cloud.access_token"), "expected refreshed access token saved")
    }
}
