package org.astravia.android.ui

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.astravia.android.app.AppContainer
import org.astravia.android.app.AppPreferences
import org.astravia.android.app.ThemeMode
import kotlinx.coroutines.test.runCurrent
import org.astravia.android.data.remote.MemorySessionCache
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.CloudChatStore
import org.astravia.android.domain.cloud.FakeCloudApi
import org.astravia.android.domain.cloud.MAX_CLOUD_ATTACHMENTS
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.domain.work.DesktopMirror
import org.astravia.android.domain.work.FakeDesktop
import org.astravia.android.domain.work.IncomingShare
import org.astravia.android.domain.work.MirrorPlatform
import org.astravia.android.domain.work.ModelChoice
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.work.eventually
import org.astravia.android.ui.work.NewSessionStart
import org.astravia.android.ui.work.WorkViewModel
import org.astravia.android.domain.remote.pairing.InviteCodeLookup
import org.astravia.android.domain.remote.pairing.PairingFailure
import org.astravia.android.domain.remote.protocol.InviteCode
import org.astravia.android.domain.work.ProjectScope
import org.astravia.android.domain.work.AutomationProjectScope
import org.astravia.android.resources.Res
import org.astravia.android.resources.invalid_pairing_invite
import org.astravia.android.resources.pair_invite_not_found
import org.astravia.android.resources.pair_failed_rejected
import org.astravia.android.ui.i18n.UiText
import org.astravia.android.ui.navigation.HomePage
import org.astravia.android.ui.navigation.Slot
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelWorkTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(preferences: AppPreferences = AppPreferences(MapSettings())) =
        AppViewModel(AppContainer(preferences = preferences, mirror = unpairedMirror(), cloud = unauthenticatedCloud()))

    @Test
    fun sharesWaitForAnExplicitDestinationAndSurviveAnOverflowAndASecondIntent() = runTest(dispatcher) {
        val api = FakeCloudApi()
        val cloud = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = backgroundScope)
        val desktop = FakeDesktop(backgroundScope)
        val mirror = DesktopMirror(
            MirrorPlatform(MapSettings(), SettingsSecretStore(MapSettings()), MemorySessionCache(), desktop.createTransport, "Phone", { testScheduler.currentTime }),
            backgroundScope,
        )
        val app = AppContainer(AppPreferences(MapSettings()), backgroundScope, mirror, cloud)
        val vm = AppViewModel(app)
        val work = WorkViewModel(mirror)
        val target = WorkViewModel.NEW_SESSION_DRAFT
        val file = PromptAttachment(AttachmentKind.File, "notes.txt", "text/plain", byteArrayOf(1))
        var reads = 0
        app.shares.enqueue { reads++; IncomingShare("one", listOf(file)) }
        app.shares.enqueue { reads++; IncomingShare("two") }
        runCurrent()
        val first = requireNotNull(app.shares.current.value)
        assertEquals(1, reads)
        assertFalse(vm.importSharedDraft(first, AppMode.Computer, work))
        assertFalse(vm.importSharedDraft(first, AppMode.Cloud, work))
        assertTrue(work.drafts.value.isEmpty())
        cloud.login("alice", "example")
        cloud.setDraftText("cloud")
        val prior = List(MAX_CLOUD_ATTACHMENTS) { PromptAttachment(AttachmentKind.File, "old$it", "text/plain", byteArrayOf(2)) }
        cloud.addDraftAttachments(prior)
        assertFalse(vm.importSharedDraft(first, AppMode.Cloud, work))
        assertEquals("cloud", cloud.state.value.draftText)
        assertEquals(prior, cloud.state.value.draftAttachments)
        assertTrue(first === app.shares.current.value)
        cloud.removeDraftAttachment(prior.first().id)
        assertTrue(vm.importSharedDraft(first, AppMode.Cloud, work))
        runCurrent()
        assertEquals("cloud\none", cloud.state.value.draftText)
        assertEquals(file, cloud.state.value.draftAttachments.last())
        assertTrue(api.appendedMessages.isEmpty())
        assertEquals(2, reads)
        val second = requireNotNull(app.shares.current.value)
        assertFalse(vm.importSharedDraft(first, AppMode.Cloud, work))
        app.shares.dismiss(first)
        assertTrue(second === app.shares.current.value)
        app.screenStarted()
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.online })
        work.setDraft(target, PromptDraft("computer"))
        vm.show("existing")
        vm.setMode(AppMode.Cloud)
        assertTrue(vm.importSharedDraft(second, AppMode.Computer, work))
        assertEquals(AppMode.Computer, vm.state.value.mode)
        assertTrue(vm.state.value.slot is Slot.NewSession)
        assertEquals("computer\ntwo", work.drafts.value[target]?.text)
        assertEquals("cloud\none", cloud.state.value.draftText)
        assertEquals(null, app.shares.current.value)
        mirror.unpair()
    }

    @Test
    fun computerSharesStayWithTheSameDesktopAndCannotInheritAnotherDesktopsDrafts() = runTest(dispatcher) {
        val first = FakeDesktop(backgroundScope)
        val second = FakeDesktop(backgroundScope)
        var current = first
        val mirror = DesktopMirror(
            MirrorPlatform(
                MapSettings(), SettingsSecretStore(MapSettings()), MemorySessionCache(),
                { url, secret -> current.createTransport(url, secret) }, "Phone", { testScheduler.currentTime },
            ),
            backgroundScope,
        )
        val app = AppContainer(AppPreferences(MapSettings()), backgroundScope, mirror, unauthenticatedCloud())
        val vm = AppViewModel(app)
        val work = WorkViewModel(mirror)
        app.screenStarted()
        runCurrent()
        assertTrue(mirror.pairWithCode(first.invite()))
        assertTrue(eventually { mirror.state.value.online })
        val key = WorkViewModel.NEW_SESSION_DRAFT
        val privateFile = PromptAttachment(AttachmentKind.File, "first.txt", "text/plain", byteArrayOf(1))
        val original = PromptDraft("First desktop", listOf(privateFile))
        work.setDraft(key, original)
        work.setDraft("s1", PromptDraft("Private chat"))
        app.shares.enqueue { IncomingShare("Shared note") }
        runCurrent()
        val entry = requireNotNull(app.shares.current.value)
        work.unpair()
        assertFalse(vm.importSharedDraft(entry, AppMode.Computer, work))
        assertEquals(original, work.drafts.value[key])
        assertTrue(mirror.pairWithCode(first.invite()))
        assertTrue(eventually { mirror.state.value.online })
        assertTrue(vm.importSharedDraft(entry, AppMode.Computer, work, first.identityKey))
        assertEquals(original.copy(text = "First desktop\nShared note"), work.drafts.value[key])

        // Leave the failed start parked while another chat is visible.
        var failed = false
        val start = NewSessionStart(requireNotNull(work.drafts.value[key]), ProjectScope.Project("/first"), ModelChoice())
        requireNotNull(work.startSession(start) { failed = true })
        vm.show("s1")
        assertTrue(eventually { failed })
        app.shares.enqueue { IncomingShare("Second desktop") }
        runCurrent()
        val next = requireNotNull(app.shares.current.value)
        work.unpair()
        current = second
        assertTrue(mirror.pairWithCode(second.invite()))
        assertTrue(eventually { mirror.state.value.online && mirror.state.value.desktop?.desktopIdentityKey == second.identityKey })
        assertEquals(Slot.NewSession(), vm.state.value.slot)
        assertTrue(work.drafts.value.isEmpty())
        assertEquals(null, work.takeFailedStart())
        assertFalse(vm.importSharedDraft(next, AppMode.Computer, work, first.identityKey))
        assertTrue(next === app.shares.current.value)
        assertTrue(vm.importSharedDraft(next, AppMode.Computer, work, second.identityKey))
        assertEquals(mapOf(key to PromptDraft("Second desktop")), work.drafts.value)
        assertEquals(null, app.shares.current.value)
        work.unpair()
    }

    @Test
    fun theAppOpensOnNewSessionWhereBackLeaves() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            assertEquals(Slot.NewSession(), vm.state.value.slot)
            assertFalse(vm.state.value.drawerOpen)
            assertFalse(vm.state.value.backEnabled)
        }

    @Test
    fun desktopNotificationAndBoardOpenTheSelectedChatOverCloud() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.setMode(AppMode.Cloud)
            vm.openCloudSettings()
            vm.show("from-notification")
            assertEquals(AppMode.Computer, vm.state.value.mode)
            assertFalse(vm.state.value.showCloudSettings)
            assertEquals(Slot.Session("from-notification"), vm.state.value.slot)
            vm.setMode(AppMode.Cloud)
            vm.openBoard()
            vm.show("from-board")
            assertEquals(AppMode.Computer, vm.state.value.mode)
            assertFalse(vm.state.value.showBoard)
            assertEquals(Slot.Session("from-board"), vm.state.value.slot)
        }

    @Test
    fun openingASessionFillsTheSlotAndPutsHomeAway() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.openDrawer()
            vm.show("s1")
            assertEquals(Slot.Session("s1"), vm.state.value.slot)
            assertFalse(vm.state.value.drawerOpen)
        }

    @Test
    fun backFromAChatOpensHomeThenShutsIt() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.show("s1")
            assertTrue(vm.state.value.backEnabled)

            vm.handleBack()
            assertTrue(vm.state.value.drawerOpen, "Home is the chat's parent")
            vm.handleBack()
            assertFalse(vm.state.value.drawerOpen)
            assertEquals(Slot.Session("s1"), vm.state.value.slot, "the chat is still there under Home")
        }

    @Test
    fun homesPagesStackAndBackWalksThemBeforeShuttingHome() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.push(HomePage.Project("/code/app"))
            vm.push(HomePage.Settings)
            assertTrue(vm.state.value.drawerOpen)
            assertEquals(listOf(HomePage.Project("/code/app"), HomePage.Settings), vm.state.value.homePath)

            vm.handleBack()
            assertEquals(listOf<HomePage>(HomePage.Project("/code/app")), vm.state.value.homePath)
            vm.closeDrawer()
            assertEquals(listOf<HomePage>(HomePage.Project("/code/app")), vm.state.value.homePath, "Home reopens where it was left")
        }

    @Test
    fun backFromProjectTasksReturnsToTheSameProjectInHomeAndGlobalSearch() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            val project = HomePage.Project("/a")
            val tasks = HomePage.Automations(AutomationProjectScope("/a", "Docs", false), "pair", taskId = "review")
            vm.push(project)
            vm.push(tasks)
            assertEquals(listOf(project, tasks), vm.state.value.homePath)
            vm.handleBack()
            assertEquals(listOf<HomePage>(project), vm.state.value.homePath)
            vm.pushCloudSettings(HomePage.GlobalSearch)
            vm.pushCloudSettings(project)
            vm.pushCloudSettings(tasks)
            vm.handleBack()
            assertEquals(listOf(HomePage.GlobalSearch, project), vm.state.value.cloudSettingsPath)
            vm.handleBack()
            assertEquals(listOf<HomePage>(HomePage.GlobalSearch), vm.state.value.cloudSettingsPath)
        }

    @Test
    fun newSessionInAProjectAndAFailedStartReturnsToNewSession() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.startNewSession(ProjectScope.Project("/code/astravia"))
            assertEquals(Slot.NewSession(ProjectScope.Project("/code/astravia")), vm.state.value.slot)

            vm.show("local-1")
            vm.returnToNewSession("local-1", ProjectScope.Project("/code/astravia"))
            assertEquals(Slot.NewSession(ProjectScope.Project("/code/astravia")), vm.state.value.slot)

            vm.show("s2")
            vm.returnToNewSession("local-1", ProjectScope.Conversations())
            assertEquals(Slot.Session("s2"), vm.state.value.slot, "a user who already left that chat stays where they are")
        }

    @Test
    fun theBoardMakesWayForTheSessionItOpensAndLeadsToHomesWholeList() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.openBoard()
            vm.show("s1")
            assertFalse(vm.state.value.showBoard)
            assertEquals(Slot.Session("s1"), vm.state.value.slot)

            vm.push(HomePage.Settings)
            vm.closeDrawer()
            vm.setMode(AppMode.Cloud)
            vm.openBoard()
            vm.showAllSessions()
            assertEquals(AppMode.Computer, vm.state.value.mode)
            assertFalse(vm.state.value.showBoard)
            assertTrue(vm.state.value.drawerOpen)
            assertEquals(emptyList(), vm.state.value.homePath, "all sessions is Home's own list, not the page left open")
        }

    @Test
    fun backClosesTheComputersScreenFirst() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.openDrawer()
            vm.openRemote()
            assertTrue(vm.state.value.backEnabled)
            vm.handleBack()
            assertFalse(vm.state.value.showRemote)
            assertTrue(vm.state.value.drawerOpen, "Home is still where the screen was opened from")
        }

    @Test
    fun besideTheSlotBackOnlyClosesWhatIsOverHome() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.show("s1")
            assertFalse(vm.state.value.backEnabledBeside, "a chat beside Home has nothing to go back to")
            vm.push(HomePage.Settings)
            vm.openRemote()
            vm.handleBack(beside = true)
            assertFalse(vm.state.value.showRemote)
            vm.handleBack(beside = true)
            assertEquals(emptyList(), vm.state.value.homePath)
            assertEquals(Slot.Session("s1"), vm.state.value.slot)
        }

    @Test
    fun theThemeChoiceIsKept() =
        runTest(dispatcher) {
            val preferences = AppPreferences(MapSettings())
            val vm = viewModel(preferences)
            vm.setThemeMode(ThemeMode.Dark)
            advanceUntilIdle()
            assertEquals(ThemeMode.Dark, vm.state.value.themeMode)
            assertEquals(ThemeMode.Dark, preferences.themeMode.value)
        }

    @Test
    fun anInvalidPairingLinkOpensPairingWithTheReasonAndNoNetworkAccess() =
        runTest(dispatcher) {
            val vm = viewModel()
            advanceUntilIdle()
            vm.handlePairingInvite("astravia://pair?nonsense")
            advanceUntilIdle()
            assertTrue(vm.state.value.showPairing)
            assertEquals(UiText.Resource(Res.string.invalid_pairing_invite), vm.state.value.pairingError?.title)
            assertFalse(vm.state.value.remoteConnecting)

            vm.closePairing()
            assertFalse(vm.state.value.showPairing)
            assertEquals(null, vm.state.value.pairingError, "the next attempt starts clean")
        }

    @Test
    fun aScannedCodeOnlyQrCodeIsLookedUpOnTheRelayItNames() =
        runTest(dispatcher) {
            val asked = mutableListOf<String>()
            val vm = AppViewModel(AppContainer(preferences = AppPreferences(MapSettings()), mirror = unpairedMirror(), cloud = unauthenticatedCloud()), InviteCodeLookup { url -> asked += url; 404 to "" })
            advanceUntilIdle()

            vm.connectDesktop("ASTRAVIA://PAIR/K7Q29MXD/482913")
            advanceUntilIdle()
            assertEquals(
                (listOf(InviteCode.DEFAULT_RELAY_BASE_URL) + InviteCode.LEGACY_RELAY_BASE_URLS).map { InviteCode.boxUrl(it, "K7Q29MXD") },
                asked,
            )
            assertEquals(UiText.Resource(Res.string.pair_invite_not_found), vm.state.value.pairingError?.message)

            // Opened from the camera: the link is checked, then looked up on the desktop's own relay.
            vm.handlePairingInvite("ASTRAVIA://PAIR/K7Q29MXD/482913?relay=wss%3A%2F%2Frelay.mine.test")
            advanceUntilIdle()
            assertEquals(InviteCode.boxUrl("wss://relay.mine.test", "K7Q29MXD"), asked.last())
        }

    @Test
    fun pairingFailuresAreWordedByTheirReason() {
        assertEquals(UiText.Resource(Res.string.pair_failed_rejected), AppViewModel.pairingError(PairingFailure.Rejected).message)
        assertEquals(UiText.Resource(Res.string.invalid_pairing_invite), AppViewModel.pairingError(PairingFailure.InvalidCode).title)
    }
}
