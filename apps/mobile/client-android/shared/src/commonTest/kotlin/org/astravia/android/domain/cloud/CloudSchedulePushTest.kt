package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.app.SchedulePush
import org.astravia.android.app.SchedulePushProblem
import org.astravia.android.app.showSchedulePush
import org.astravia.android.domain.remote.RemotePush
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.domain.work.Delivery
import org.astravia.android.domain.work.NotificationPrefs
import org.astravia.android.domain.work.QuietHours

@OptIn(ExperimentalCoroutinesApi::class)
class CloudSchedulePushTest {
    private val api = SchedulePushFixture()
    private val settings = MapSettings()
    private val secrets = SettingsSecretStore(MapSettings())
    private fun TestScope.store() = CloudChatStore(secrets, settings, api, this)
    private val desktopRoute = "pr_" + "d".repeat(32)

    @Test
    fun explicitRegistrationAndRotationAreIndependentOfDesktopAndColdTapKeepsTheDraft() = runTest {
        val cloud = store()
        val controller = SchedulePush(backgroundScope, cloud)
        controller.install({ true }) { "first" }
        cloud.login("user", "test")
        runCurrent()
        assertTrue(cloud.state.value.showSchedulePush)
        assertNull(cloud.state.value.schedulePushRoute)
        assertTrue(api.registrations.isEmpty())
        cloud.enablePush(desktopRoute, "first") {}
        controller.setEnabled(true)
        runCurrent()
        val route = cloud.state.value.schedulePushRoute!!
        assertTrue(CloudSchedulePush.validRoute(route))
        assertEquals(listOf(route to "first"), api.registrations)
        assertEquals(desktopRoute, cloud.state.value.pushRoute)
        controller.rotated("second")
        runCurrent()
        assertEquals(route to "second", api.registrations.last())

        val fresh = store()
        val next = SchedulePush(backgroundScope, fresh)
        next.install({ true }) { "after-restart" }
        val alert = CloudSchedulePush.read(api.data(route))!!
        next.request(alert)
        assertEquals(alert, next.requested.value)
        fresh.start()
        runCurrent()
        assertEquals(listOf(route), api.checks)
        assertEquals(route to "after-restart", api.registrations.last())
        fresh.selectWorkspace(api.other.id)
        runCurrent()
        fresh.setDraftText("Keep this")
        api.failMark = true
        assertTrue(fresh.openSchedulePush(alert)!!.markFailed)
        assertEquals(1, fresh.state.value.scheduleUnread[api.space.id])
        api.failMark = false
        assertEquals("Result", fresh.openSchedulePush(alert)!!.run.stdout)
        assertEquals(listOf(alert.runId), api.marks)
        assertTrue(fresh.state.value.scheduleUnread.isEmpty())
        assertEquals("Keep this", fresh.state.value.draftText)
        assertEquals(api.other.id, fresh.state.value.activeWorkspaceId)
        next.setEnabled(false)
        runCurrent()
        assertEquals(listOf(route), api.removals)
        assertEquals(desktopRoute, fresh.state.value.pushRoute)
        assertNull(fresh.state.value.schedulePushRoute)
        next.request(alert)
        assertNull(next.requested.value)
        next.setEnabled(true)
        runCurrent()
        assertNotEquals(route, fresh.state.value.schedulePushRoute)
        val latest = fresh.state.value.schedulePushRoute!!
        api.failDelete = true
        fresh.signOut()
        runCurrent()
        assertTrue(fresh.state.value.scheduleRemovalFailed)
        assertNull(fresh.state.value.schedulePushRoute)
        assertNull(store().state.value.schedulePushRoute)
        assertEquals(latest, api.removals.last())
        assertEquals(listOf("add $desktopRoute", "remove $desktopRoute", "logout"), api.fake.registrations)
    }

    @Test
    fun oldServicesCannotActivateAndPermissionOrProviderFailuresNeverClaimSuccess() = runTest {
        api.supported = false
        val cloud = store()
        var permission = false
        val push = SchedulePush(backgroundScope, cloud)
        push.install({ permission }) { "token" }
        cloud.login("user", "test")
        runCurrent()
        assertFalse(cloud.state.value.showSchedulePush)
        push.setEnabled(true)
        runCurrent()
        assertTrue(api.registrations.isEmpty())
        api.supported = true
        cloud.refreshConversations()
        runCurrent()
        push.setEnabled(true)
        runCurrent()
        assertEquals(SchedulePushProblem.Permission, push.state.value.problem)
        permission = true
        api.limit = true
        push.setEnabled(true)
        runCurrent()
        assertEquals(SchedulePushProblem.Limit, push.state.value.problem)
        api.limit = false
        api.provider = false
        push.setEnabled(true)
        runCurrent()
        assertEquals(SchedulePushProblem.Provider, push.state.value.problem)
        assertNull(cloud.state.value.schedulePushRoute)
        api.provider = true
        push.setEnabled(true)
        runCurrent()
        val alert = CloudSchedulePush.read(api.data(cloud.state.value.schedulePushRoute!!))!!
        api.supported = false
        cloud.refreshConversations()
        runCurrent()
        assertTrue(cloud.state.value.showSchedulePush)
        api.failDelete = true
        push.setEnabled(false)
        runCurrent()
        assertEquals(SchedulePushProblem.Removal, push.state.value.problem)
        assertFalse(alert.matches(store().state.value))
        push.rotated("unused")
        runCurrent()
        assertEquals(1, api.registrations.size)
        api.failDelete = false
        push.setEnabled(false)
        runCurrent()
        assertFalse(cloud.state.value.showSchedulePush)
    }

    @Test
    fun deletedRoutesAndOtherAccountsCannotSilentlyReenableOrConsumeOldTaps() = runTest {
        val cloud = store()
        cloud.login("user", "test")
        runCurrent()
        cloud.enableSchedulePush(cloud.authEpoch, "test", "zh")
        val route = cloud.state.value.schedulePushRoute!!
        val alert = CloudSchedulePush.read(api.data(route))!!
        val switched = store()
        val push = SchedulePush(backgroundScope, switched)
        push.install({ true }) { "restored" }
        push.request(alert)
        api.account = 2
        switched.start()
        runCurrent()
        assertNull(switched.state.value.schedulePushRoute)
        assertNull(push.requested.value)
        assertTrue(api.checks.isEmpty())
        switched.enableSchedulePush(switched.authEpoch, "new", "en")
        val newRoute = switched.state.value.schedulePushRoute!!
        assertNotEquals(route, newRoute)
        api.registered = false
        val next = store()
        val restored = SchedulePush(backgroundScope, next)
        restored.install({ true }) { "restored" }
        next.start()
        runCurrent()
        assertEquals(listOf(newRoute), api.checks)
        assertNull(next.state.value.schedulePushRoute)
        assertEquals(SchedulePushProblem.Removed, restored.state.value.problem)
        assertEquals(2, api.registrations.size)
    }

    @Test
    fun openingAnOldAlertAlwaysChecksRegistrationEvenBeforeColdStartSync() = runTest {
        val cloud = store()
        cloud.login("user", "test")
        runCurrent()
        cloud.enableSchedulePush(cloud.authEpoch, "test", "en")
        val route = cloud.state.value.schedulePushRoute!!
        val alert = CloudSchedulePush.read(api.data(route))!!
        val cold = store()
        val controller = SchedulePush(backgroundScope, cold)
        controller.request(alert)
        cold.start()
        runCurrent()
        assertEquals(alert, controller.requested.value)
        api.registered = false
        assertNull(cold.openSchedulePush(alert))
        assertNull(cold.state.value.schedulePushRoute)
        assertNull(cloud.openSchedulePush(alert))
        assertNull(cloud.state.value.schedulePushRoute)
        assertEquals(listOf(route, route), api.checks)
        assertEquals(0, api.historyRequests)
        assertTrue(api.marks.isEmpty())
    }

    @Test
    fun disablingWhileTheRegistrationLookupIsPendingDiscardsItsLateSuccess() = runTest {
        val cloud = store()
        cloud.login("user", "test")
        runCurrent()
        cloud.enableSchedulePush(cloud.authEpoch, "test", "en")
        val route = cloud.state.value.schedulePushRoute!!
        val status = CompletableDeferred<Unit>()
        api.statusWait = status
        val opening = async { cloud.openSchedulePush(CloudSchedulePush.read(api.data(route))!!) }
        runCurrent()
        assertEquals(listOf(route), api.checks)
        cloud.disableSchedulePush()
        status.complete(Unit)
        assertFailsWith<CancellationException> { opening.await() }
        assertEquals(0, api.historyRequests)
        assertTrue(api.marks.isEmpty())
    }

    @Test
    fun signOutDuringDeliveryOrReadingPreventsLateActivationAndMarks() = runTest {
        val cloud = store()
        cloud.login("user", "test")
        runCurrent()
        val push = SchedulePush(backgroundScope, cloud)
        push.install({ true }) { "test" }
        runCurrent()
        val registration = CompletableDeferred<Unit>()
        api.registrationWait = registration
        push.setEnabled(true)
        runCurrent()
        cloud.signOut()
        registration.complete(Unit)
        runCurrent()
        assertEquals(api.registrations.single().first, api.removals.single())
        assertFalse(api.registered)
        assertNull(cloud.state.value.schedulePushRoute)
        cloud.login("test", "test")
        runCurrent()
        push.setEnabled(true)
        runCurrent()
        val alert = CloudSchedulePush.read(api.data(cloud.state.value.schedulePushRoute!!))!!
        val wait = CompletableDeferred<Unit>()
        api.historyWait = wait
        val opening = async { cloud.openSchedulePush(alert) }
        runCurrent()
        val change = CloudServerChange(cloud.state.value, "https://other.example")
        assertTrue(cloud.updateServerUrl(change, true))
        wait.complete(Unit)
        assertFailsWith<CancellationException> { opening.await() }
        assertTrue(api.marks.isEmpty())
        assertNull(cloud.state.value.schedulePushRoute)
        assertNull(store().state.value.schedulePushRoute)
    }

    @Test
    fun onlyWellFormedMatchingDataReachesBackgroundAlerts() {
        val route = CloudSchedulePush.newRoute()
        val data = api.data(route)
        val push = CloudSchedulePush.read(data)!!
        val state = CloudState(schedulePushRoute = route, ready = true, authenticated = true)
        val prefs = NotificationPrefs(quietHours = QuietHours())
        assertNull(RemotePush.read(data))
        assertNull(CloudSchedulePush.read(data + ("name" to "private")))
        data.keys.forEach { field ->
            assertNull(CloudSchedulePush.read(data - field))
            assertNull(CloudSchedulePush.read(data + (field to "../invalid")))
        }
        assertNull(CloudSchedulePush.read(data + ("route" to desktopRoute)))
        assertEquals(Delivery.Skip, push.delivery(state.copy(schedulePushRoute = CloudSchedulePush.newRoute()), false, prefs, 720))
        assertEquals(Delivery.Skip, push.delivery(state, true, prefs, 720))
        assertEquals(Delivery.Skip, push.delivery(state, false, prefs.copy(finished = false), 720))
        assertEquals(Delivery.Silent, push.delivery(state, false, prefs, 12))
        assertEquals(Delivery.Alert, push.delivery(state, false, prefs, 720))
        val failed = CloudSchedulePush.read(data + ("kind" to "schedule_failed"))!!
        assertEquals(Delivery.Skip, failed.delivery(state, false, prefs.copy(failed = false), 720))
    }
}
