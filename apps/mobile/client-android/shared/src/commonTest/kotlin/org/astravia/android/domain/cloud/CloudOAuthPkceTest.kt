package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import io.ktor.http.Url
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.pairing.SecretStore
import org.astravia.android.domain.remote.pairing.SettingsSecretStore

@OptIn(ExperimentalCoroutinesApi::class)
class CloudOAuthPkceTest {
    private class FailingSecretStore : SecretStore {
        override fun get(key: String): String? = null

        override fun set(key: String, value: String) = Unit

        override fun remove(key: String) = Unit
    }

    @Test
    fun authorizeUrlContainsPkceChallengeAndSingleStateInsideRedirect() {
        val (session, url) =
            CloudOAuthPkce.createAuthorizeSession(
                serverUrl = "https://api.moulimouli.com/",
                clientVersion = "1.0.0",
                deviceId = "mob-1",
                deviceName = "Pixel",
                nowMs = 1_000L,
            )
        val parsed = Url(url)
        assertEquals("https", parsed.protocol.name)
        assertEquals("api.moulimouli.com", parsed.host)
        assertEquals("/auth/deep-link", parsed.encodedPath)
        assertEquals("mobile", parsed.parameters["client"])
        assertEquals("android", parsed.parameters["platform"])
        assertEquals("S256", parsed.parameters["code_challenge_method"])
        assertEquals(CloudOAuthPkce.sha256Base64Url(session.codeVerifier), parsed.parameters["code_challenge"])
        assertNull(parsed.parameters["state"], "state must live only inside client_redirect")
        val redirect = Url(assertNotNull(parsed.parameters["client_redirect"]))
        assertEquals("astravia", redirect.protocol.name)
        assertEquals("oauth", redirect.host)
        assertEquals("/callback", redirect.encodedPath)
        assertEquals(session.state, redirect.parameters["state"])
    }

    @Test
    fun createAuthorizeSessionNormalizesSchemeLessAndInvalidServerUrls() {
        assertEquals("https://api.moulimouli.com", CloudOAuthPkce.normalizeServerUrl("api.moulimouli.com/"))
        assertEquals(DEFAULT_CLOUD_SERVER_URL, CloudOAuthPkce.normalizeServerUrl("   "))
        assertEquals(DEFAULT_CLOUD_SERVER_URL, CloudOAuthPkce.normalizeServerUrl("not a valid url ://"))

        val (schemeLessSession, schemeLessUrl) =
            CloudOAuthPkce.createAuthorizeSession(
                serverUrl = "api.moulimouli.com/",
                clientVersion = "1.0.0",
                deviceId = "mob-1",
                deviceName = "Pixel",
                nowMs = 1_000L,
            )
        assertEquals("https://api.moulimouli.com", schemeLessSession.serverUrl)
        assertEquals("https", Url(schemeLessUrl).protocol.name)

        val (fallbackSession, fallbackUrl) =
            CloudOAuthPkce.createAuthorizeSession(
                serverUrl = "ftp://invalid host with spaces",
                clientVersion = "1.0.0",
                deviceId = "mob-1",
                deviceName = "Pixel",
                nowMs = 1_000L,
            )
        assertEquals(DEFAULT_CLOUD_SERVER_URL, fallbackSession.serverUrl)
        assertTrue(fallbackUrl.startsWith("$DEFAULT_CLOUD_SERVER_URL/auth/deep-link?"))
    }

    @Test
    fun completeBrowserOAuthValidatesStateAndExchangesCode() = runTest {
        val settings = MapSettings()
        val secrets = SettingsSecretStore(MapSettings())
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = secrets, settings = settings, api = api, scope = this)

        val authUrl = store.startBrowserOAuth("https://api.moulimouli.com")
        val redirect = Url(assertNotNull(Url(authUrl).parameters["client_redirect"]))
        val state = assertNotNull(redirect.parameters["state"])

        val rejected = store.completeBrowserOAuth("astravia://oauth/callback?code=c1&state=wrong-state")
        assertFalse(rejected)

        val authUrl2 = store.startBrowserOAuth("https://api.moulimouli.com")
        val redirect2 = Url(assertNotNull(Url(authUrl2).parameters["client_redirect"]))
        val state2 = assertNotNull(redirect2.parameters["state"])
        val ok = store.completeBrowserOAuth("astravia://oauth/callback?code=c2&state=$state2")
        runCurrent()
        advanceUntilIdle()
        assertTrue(ok)
        assertTrue(store.state.value.authenticated)
        assertEquals("oauth-access", secrets.get("moulimouli.cloud.access_token"))
    }

    @Test
    fun completeBrowserOAuthSucceedsWhenSecretStoreFailsAndIgnoresDuplicateCallback() = runTest {
        val settings = MapSettings()
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = FailingSecretStore(), settings = settings, api = api, scope = this)

        val authUrl = store.startBrowserOAuth("https://api.moulimouli.com")
        val redirect = Url(assertNotNull(Url(authUrl).parameters["client_redirect"]))
        val state = assertNotNull(redirect.parameters["state"])
        val callback = "astravia://oauth/callback?code=c-dup&state=$state"

        val first = store.completeBrowserOAuth(callback)
        runCurrent()
        advanceUntilIdle()
        assertTrue(first)
        assertTrue(store.state.value.authenticated)

        val second = store.completeBrowserOAuth(callback)
        assertTrue(second)
        assertTrue(store.state.value.authenticated)
    }
}
