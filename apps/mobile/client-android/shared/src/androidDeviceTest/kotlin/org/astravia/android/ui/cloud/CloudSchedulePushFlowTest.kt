package org.astravia.android.ui.cloud

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.astravia.android.app.SchedulePush
import org.astravia.android.app.SchedulePushProblem
import org.astravia.android.app.SessionNotifier
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.CloudChatStore
import org.astravia.android.domain.cloud.CloudSchedulePush
import org.astravia.android.domain.cloud.SchedulePushFixture
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.ui.settings.NotificationAccess
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudSchedulePushFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val api = SchedulePushFixture()
    private val settings = MapSettings()
    private val secrets = SettingsSecretStore(MapSettings())
    private val scope get() = rule.activity.lifecycleScope
    private fun store() = CloudChatStore(secrets, settings, api, scope)
    private var granted = true
    private fun toggle() = rule.onNodeWithTag("cloud.push.toggle")

    private fun render(cloud: CloudChatStore, push: SchedulePush) {
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                val state by cloud.state.collectAsState()
                Column {
                    SchedulePushOption(state, push) { onAnswer ->
                        NotificationAccess(granted) { onAnswer(granted) }
                    }
                }
                SchedulePushDestination(cloud, push)
            }
        }
    }

    @Test
    fun unpairedOptInRequiresPermissionAndFailedRemovalLocallyBlocksUntilRetry() {
        api.supported = false
        val cloud = store()
        runBlocking { cloud.login("mobile", "test") }
        val push = SchedulePush(scope, cloud)
        push.install({ granted }) { "local-test" }
        granted = false
        render(cloud, push)
        toggle().assertDoesNotExist()
        rule.runOnIdle { api.supported = true; cloud.refreshConversations() }
        toggle().assertIsOff().performClick()
        rule.runOnIdle {
            assertEquals(SchedulePushProblem.Permission, push.state.value.problem)
            assertTrue(api.registrations.isEmpty())
            granted = true
        }
        toggle().performClick()
        toggle().assertIsOn()
        val alert = CloudSchedulePush.read(api.data(api.registrations.single().first))!!
        rule.runOnIdle { api.failDelete = true }
        toggle().performClick()
        toggle().assertIsOff()
        rule.runOnIdle {
            assertFalse(alert.matches(cloud.state.value))
            push.request(alert)
            assertNull(push.requested.value)
            api.failDelete = false
        }
        rule.onNodeWithTag("cloud.push.remove").performClick()
        rule.onNodeWithTag("cloud.push.remove").assertDoesNotExist()
        assertNull(cloud.state.value.schedulePushRoute)
        assertTrue(api.fake.registrations.isEmpty())
    }

    @Test
    fun cancelledLookupAllowsRetryAndRevokedRegistrationClosesTheResultWithoutReadingIt() {
        val cloud = store()
        runBlocking { cloud.login("mobile", "test") }
        val push = SchedulePush(scope, cloud)
        rule.runOnIdle { push.install({ true }) { "test" } }
        render(cloud, push)
        toggle().performClick()
        toggle().assertIsOn()
        rule.runOnIdle {
            api.cancelStatus = true
            push.request(CloudSchedulePush.read(api.data(cloud.state.value.schedulePushRoute!!))!!)
        }
        rule.onNodeWithTag("cloud.push.problem").assertIsDisplayed()
        rule.runOnIdle { api.cancelStatus = false; api.registered = false }
        rule.onNodeWithTag("cloud.push.retry").performClick()
        rule.onNodeWithTag("cloud.push.back").assertDoesNotExist()
        toggle().assertIsOff()
        rule.runOnIdle {
            assertNull(push.requested.value)
            assertEquals(0, api.historyRequests)
            assertTrue(api.marks.isEmpty())
        }
    }

    @Test
    fun coldNotificationIntentOpensTheMatchingOutputWithoutReplacingTheWorkspaceDraft() {
        val original = store()
        runBlocking { original.login("mobile", "test") }
        rule.waitForIdle()
        runBlocking { original.enableSchedulePush(original.authEpoch, "local-test", "en") }
        val alert = CloudSchedulePush.read(api.data(original.state.value.schedulePushRoute!!))!!
        val launch = SessionNotifier.scheduleIntent(Intent(), alert)
        assertNull(SessionNotifier.takePush(launch))
        val fresh = store()
        val push = SchedulePush(scope, fresh)
        push.install({ true }) { "restored" }
        push.request(SessionNotifier.takeSchedulePush(launch)!!)
        assertNull(SessionNotifier.takeSchedulePush(launch))
        rule.runOnIdle {
            fresh.start()
            fresh.selectWorkspace(api.other.id)
            fresh.setDraftText("Keep this")
        }
        render(fresh, push)
        rule.onNodeWithTag("cloud.run.stdout").assertTextContains("Result")
        assertEquals(listOf(alert.runId), api.marks)
        assertEquals(api.other.id, fresh.state.value.activeWorkspaceId)
        assertEquals("Keep this", fresh.state.value.draftText)
        rule.onNodeWithTag("cloud.push.back").performClick()
        toggle().assertIsOn()
        rule.runOnIdle { api.offline = true; push.request(alert) }
        rule.onNodeWithTag("cloud.push.problem").assertIsDisplayed()
        rule.onNodeWithTag("cloud.run.stdout").assertDoesNotExist()
        rule.runOnIdle { api.offline = false; api.missing = true }
        rule.onNodeWithTag("cloud.push.retry").performClick()
        rule.onNodeWithTag("cloud.push.problem").assertIsDisplayed()
        rule.onNodeWithTag("cloud.push.retry").assertDoesNotExist()
        assertEquals(listOf(alert.runId), api.marks)
        rule.runOnIdle { fresh.signOut() }
        rule.onNodeWithTag("cloud.push.back").assertDoesNotExist()
        toggle().assertDoesNotExist()
    }
}
