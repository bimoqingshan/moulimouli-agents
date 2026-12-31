package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.domain.work.IncomingShare
import org.astravia.android.domain.work.PromptAttachment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CloudServerSettingsTest {
    private val file = PromptAttachment(AttachmentKind.File, "notes.txt", "text/plain", byteArrayOf(1))

    @Test
    fun changingServersRequiresConsentBeforeClearingASharedDraftAndSignsOutOnTheOriginalServer() = runTest {
        val settings = MapSettings()
        val secrets = SettingsSecretStore(MapSettings())
        val signedOut = mutableListOf<String>()
        val api = object : CloudApi by FakeCloudApi() {
            override suspend fun logout(serverUrl: String, accessToken: String, refreshToken: String?) {
                signedOut += serverUrl
            }
        }
        val store = CloudChatStore(secrets, settings, api, this)
        val original = "https://original.example"
        assertTrue(store.updateServerUrl(CloudServerChange(store.state.value, "$original/"), confirmed = false))
        store.login("alice", "example")
        store.setDraftText("Review")
        assertTrue(store.stageShareForCloud(IncomingShare("These files", listOf(file))))
        val same = CloudServerChange(store.state.value, "  $original/// ")
        assertFalse(same.requiresSignOut)
        assertTrue(store.updateServerUrl(same, confirmed = false))

        val change = CloudServerChange(store.state.value, "https://next.example/")
        assertTrue(change.requiresSignOut)
        assertFalse(store.updateServerUrl(change, confirmed = false))
        runCurrent()
        assertTrue(store.state.value.authenticated)
        assertEquals(original, store.state.value.serverUrl)
        assertEquals("Review\nThese files", store.state.value.draftText)
        assertEquals(listOf(file), store.state.value.draftAttachments)
        assertTrue(signedOut.isEmpty())

        assertTrue(store.updateServerUrl(change, confirmed = true))
        runCurrent()
        assertEquals(listOf(original), signedOut)
        assertFalse(store.state.value.authenticated)
        assertEquals(null, store.state.value.user)
        assertEquals("https://next.example", store.state.value.serverUrl)
        assertTrue(store.state.value.draftText.isEmpty() && store.state.value.draftAttachments.isEmpty())
        val reopened = CloudChatStore(secrets, settings, api, this)
        reopened.start()
        runCurrent()
        assertFalse(reopened.state.value.authenticated)
        assertEquals("https://next.example", reopened.state.value.serverUrl)
        assertTrue(reopened.state.value.draftText.isEmpty())
    }

    @Test
    fun anOldConfirmationDoesNotSignOutTheNextAccountOrRedirectAnotherServer() = runTest {
        var account = CloudUser(1, "alice")
        val fake = FakeCloudApi()
        val api = object : CloudApi by fake {
            override suspend fun fetchMe(serverUrl: String, accessToken: String) = account
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("alice", "example")
        val first = CloudServerChange(store.state.value, "https://first.example")
        store.signOut()
        account = CloudUser(2, "bob")
        store.login("bob", "example")
        assertTrue(store.stageShareForCloud(IncomingShare("New draft", listOf(file))))
        assertFalse(store.updateServerUrl(first, confirmed = true))
        assertEquals(account, store.state.value.user)
        assertEquals("New draft", store.state.value.draftText)
        assertEquals(listOf(file), store.state.value.draftAttachments)

        val second = CloudServerChange(store.state.value, "https://second.example")
        store.signOut()
        store.login("bob", "example", "https://another.example")
        assertFalse(store.updateServerUrl(second, confirmed = true))
        runCurrent()
        assertEquals("https://another.example", store.state.value.serverUrl)
        assertTrue(store.state.value.authenticated)
        assertEquals(listOf("logout", "logout"), fake.registrations)
    }
}
