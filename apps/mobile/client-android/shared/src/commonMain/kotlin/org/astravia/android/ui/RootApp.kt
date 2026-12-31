package org.astravia.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.reflect.KClass
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.app.AppContainer
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.CloudOnlineDesktop
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.work.LaunchTarget
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ProjectScope
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.work.searchDesktopId
import org.astravia.android.ui.settings.SessionAutomationEditor
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.resources.Res
import org.astravia.android.resources.cloud_auth_quick_state_mismatch
import org.astravia.android.resources.new_session_title
import org.astravia.android.app.showSchedulePush
import org.astravia.android.resources.cloud_push_title
import org.astravia.android.ui.cloud.SchedulePushDestination
import org.astravia.android.ui.cloud.SchedulePushOption
import org.astravia.android.resources.push_title
import org.astravia.android.resources.push_remove_failed
import org.astravia.android.ui.board.ApprovalLauncher
import org.astravia.android.ui.board.ApprovalSheet
import org.astravia.android.ui.board.TaskBoardSheet
import org.astravia.android.ui.cloud.CloudAuthSheet
import org.astravia.android.ui.cloud.rememberWorkspaceFileSelection
import org.astravia.android.ui.cloud.CloudWorkspaceFilesDialog
import org.astravia.android.ui.cloud.CloudChatScreen
import org.astravia.android.ui.cloud.CloudDrawerContent
import org.astravia.android.ui.cloud.rememberExternalBrowserLauncher
import org.astravia.android.ui.components.AstraviaInfoDialog
import org.astravia.android.ui.design.AstraviaMotion
import org.astravia.android.ui.home.HomeScreen
import org.astravia.android.ui.home.ProjectScreen
import org.astravia.android.ui.home.rememberProjectPageState
import org.astravia.android.ui.home.connectComputerDetail
import org.astravia.android.ui.home.homeEntries
import org.astravia.android.ui.navigation.HomePage
import org.astravia.android.ui.navigation.PlatformBackHandler
import org.astravia.android.ui.navigation.Slot
import org.astravia.android.ui.pairing.PairingSheet
import org.astravia.android.ui.pairing.UnlinkedView
import org.astravia.android.ui.pairing.UnpairedView
import org.astravia.android.ui.remote.RemoteDesktopScreen
import org.astravia.android.ui.settings.AbilitiesScreen
import org.astravia.android.ui.settings.AccountSettingsScreen
import org.astravia.android.ui.settings.ProjectManagementScreen
import org.astravia.android.ui.settings.AgentTeamsScreen
import org.astravia.android.ui.settings.AppearanceSettingsScreen
import org.astravia.android.ui.settings.ArchivedSessionsScreen
import org.astravia.android.ui.settings.AutomationsScreen
import org.astravia.android.ui.settings.BatchTasksScreen
import org.astravia.android.ui.settings.CloudAgentSettingsScreen
import org.astravia.android.ui.settings.ComputerSettingsScreen
import org.astravia.android.ui.settings.GlobalSearchScreen
import org.astravia.android.ui.settings.KnowledgeBaseScreen
import org.astravia.android.ui.settings.DesktopIntegrationsScreen
import org.astravia.android.ui.settings.DesktopSshScreen
import org.astravia.android.ui.settings.MemoryScreen
import org.astravia.android.ui.settings.NotificationSettingsScreen
import org.astravia.android.ui.settings.ResourceLibraryScreen
import org.astravia.android.ui.settings.SettingsScreen
import org.astravia.android.ui.settings.VoiceSettingsScreen
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import org.astravia.android.ui.shell.HomeBesideMinWidth
import org.astravia.android.ui.shell.HomeBesideWidth
import org.astravia.android.ui.shell.HomeDrawer
import org.astravia.android.ui.shell.LocalHomeBeside
import org.astravia.android.ui.theme.AstraviaTheme
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.NewSessionScreen
import org.astravia.android.ui.work.RemovedWorktreeScreen
import org.astravia.android.ui.work.SessionScreen
import org.astravia.android.ui.work.WorkViewModel

val LocalAppContainer =
    staticCompositionLocalOf<AppContainer> {
        error("AppContainer not provided")
    }

private class WorkViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        modelClass: KClass<T>,
        extras: CreationExtras,
    ): T = WorkViewModel(container.mirror) as T
}

private class AppViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        modelClass: KClass<T>,
        extras: CreationExtras,
    ): T = AppViewModel(container) as T
}

@Composable
fun RootApp(
    container: AppContainer = LocalAppContainer.current,
    pairingInvite: String? = null,
    onPairingInviteHandled: () -> Unit = {},
    oauthCallback: String? = null,
    onOAuthCallbackHandled: () -> Unit = {},
    /** A session a notification was tapped for. */
    openSession: String? = null,
    onOpenSessionHandled: () -> Unit = {},
    /** Where a home screen shortcut or the quick settings tile asked to open. */
    launchTarget: LaunchTarget? = null,
    onLaunchTargetHandled: () -> Unit = {},
) {
    val vm: AppViewModel = viewModel(factory = remember(container) { AppViewModelFactory(container) })
    val state by vm.state.collectAsState()
    val work: WorkViewModel = viewModel(factory = remember(container) { WorkViewModelFactory(container) })
    val workState by work.state.collectAsState()
    val cloudState by container.cloud.state.collectAsState()

    LaunchedEffect(cloudState.authenticated) {
        if (cloudState.authenticated) {
            vm.syncCloudMemoryFromServer()
        }
    }
    // The desktop's screen, where the pairing has a relay to reach it through.
    // Only while paired: after an unpairing the computer's screen is out of reach.
    val viewerUrl = remember(workState.desktop, workState.paired) { container.mirror.viewerUrl() }

    // Home stays beside the slot once the window is wide enough; set as the window is measured.
    var beside by remember { mutableStateOf(false) }
    // A back swipe drags the drawer only where Back moves it: open from a chat, shut from Home's first page.
    var backProgress by remember { mutableStateOf<Float?>(null) }
    val backMovesDrawer = !beside && !state.showRemote && !state.showCloudSettings && ((state.drawerOpen && state.homePath.isEmpty()) || (!state.drawerOpen && state.slot is Slot.Session))
    val unpairedCloudReturn =
        state.mode == AppMode.Computer &&
            !workState.paired &&
            workState.unlinked == null &&
            cloudState.authenticated
    PlatformBackHandler(
        enabled = (if (beside) state.backEnabledBeside else state.backEnabled) || unpairedCloudReturn,
        onProgress = { if (backMovesDrawer) backProgress = it },
        onCancel = { backProgress = null },
        onBack = {
            backProgress = null
            vm.handleBack(beside)
        },
    )

    // The desktop link rests in the background (unless kept up for notifications) and reconnects at once when the app returns.
    val lifecycleOwner = LocalLifecycleOwner.current
    if (cloudState.workspaceSchedules) {
        LaunchedEffect(lifecycleOwner, cloudState.serverUrl, cloudState.user?.id) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    delay(30_000)
                    container.cloud.refreshScheduleReminders()
                }
            }
        }
    }
    DisposableEffect(lifecycleOwner, container) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        container.screenStarted()
                        if (container.cloud.state.value.authenticated) {
                            container.cloud.refreshWorkspace()
                        }
                    }
                    Lifecycle.Event.ON_STOP -> container.screenStopped()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(pairingInvite) {
        if (pairingInvite != null) {
            vm.handlePairingInvite(pairingInvite)
            onPairingInviteHandled()
        }
    }

    var oauthError by remember { mutableStateOf<String?>(null) }
    val oauthMismatchText = stringResource(Res.string.cloud_auth_quick_state_mismatch)
    LaunchedEffect(oauthCallback) {
        if (oauthCallback != null) {
            vm.handleOAuthCallback(oauthCallback) { reason ->
                oauthError = reason?.takeIf { it.isNotBlank() } ?: oauthMismatchText
                vm.openCloudAuth()
            }
            onOAuthCallbackHandled()
        }
    }

    val requestedPush by container.push.requested.collectAsState()
    LaunchedEffect(requestedPush, workState.online, workState.link.desktop?.pushRoute, cloudState.ready) {
        val push = requestedPush ?: return@LaunchedEffect
        if (!cloudState.ready || !workState.ready) return@LaunchedEffect
        if (!workState.paired || !cloudState.authenticated) {
            container.push.handled()
            return@LaunchedEffect
        }
        val desktop = workState.link.desktop?.takeIf { workState.online } ?: return@LaunchedEffect
        if (push.matches(cloudState.pushRoute, desktop.pushRoute, desktop.approvals == true)) {
            val id = push.sessionId
            if (id != null) vm.show(id) else {
                container.mirror.approvals.refresh()
                vm.openApprovals()
            }
        }
        container.push.handled()
    }

    LaunchedEffect(openSession) {
        if (openSession != null) {
            vm.show(openSession)
            onOpenSessionHandled()
        }
    }

    LaunchedEffect(launchTarget) {
        when (launchTarget) {
            null -> return@LaunchedEffect
            LaunchTarget.NewSession -> vm.startNewSession()
            LaunchTarget.TaskBoard -> if (workState.paired) vm.openBoard() else vm.openPairing()
            // Without a paired computer there is no screen to show: pairing comes first.
            LaunchTarget.RemoteControl ->
                when {
                    viewerUrl != null -> vm.openRemote()
                    !workState.paired -> vm.openPairing()
                }
        }
        onLaunchTargetHandled()
    }

    // The chat in the slot was deleted, here or on the desktop.
    val sessionIds = workState.sessions.map { it.id }
    var knownIds by remember { mutableStateOf(sessionIds) }
    LaunchedEffect(sessionIds) {
        val slotted = (state.slot as? Slot.Session)?.let { workState.resolve(it.sessionId) }
        if (slotted != null && slotted in knownIds && slotted !in sessionIds) vm.startNewSession()
        knownIds = sessionIds
    }

    AstraviaTheme(themeMode = state.themeMode, textScale = state.textScale.factor) {
        var filesId by rememberWorkspaceFileSelection(cloudState)
        val openFiles: (String) -> Unit = { id -> filesId = id }
        filesId?.let { id ->
            val space = cloudState.workspaces?.find { it.id == id }
            val session = remember(id, cloudState.workspaceSchedules, cloudState.scheduleEnabled) {
                container.cloud.openWorkspaceFiles(id)
            }
            if (space != null && session != null) CloudWorkspaceFilesDialog(session, space.name, cloudState.activeWorkspaceId == id,
                onAdded = { filesId = null; vm.setMode(AppMode.Cloud); vm.closeDrawer() },
                onDismiss = { filesId = null }, unread = cloudState.scheduleUnread[id] ?: 0,
                alerts = if (cloudState.showSchedulePush) ({ SchedulePushOption(cloudState, container.schedulePush) }) else null,
            )
        }
        SchedulePushDestination(container.cloud, container.schedulePush)
        Column(Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground)) {
            val pending by container.shares.current.collectAsState()
            if (workState.ready && cloudState.ready && !state.showRemote && !state.showPairing && !state.showCloudAuth &&
                !state.showCloudSettings && !state.showBoard && !state.showApprovals
            ) {
                pending?.let { entry ->
                    val desktopKey = workState.desktop?.desktopIdentityKey
                    SharedDraftPrompt(
                        entry, cloudState.authenticated, cloudState.preparingDraft, workState.paired, workState.online,
                        onImport = { mode -> vm.importSharedDraft(entry, mode, work, desktopKey) },
                        onDiscard = { container.shares.dismiss(entry) },
                    )
                }
            }
            if (!state.showRemote && !state.showCloudSettings) ApprovalLauncher(container.mirror.approvals, vm::openApprovals)
            BoxWithConstraints(Modifier.weight(1f)) {
                val isCloudMode = state.mode == AppMode.Cloud
                val showCloudChat = isCloudMode && cloudState.authenticated
                val useCloudDrawer = showCloudChat || (!workState.paired && workState.unlinked == null && cloudState.authenticated)
                // After an unpairing the sessions stay readable, so Home keeps its place.
                val hasSessions = showCloudChat || cloudState.authenticated || workState.paired || workState.unlinked != null
                val wide = maxWidth >= HomeBesideMinWidth && hasSessions
                LaunchedEffect(wide) { beside = wide }
                CompositionLocalProvider(LocalHomeBeside provides wide) {
                    if (wide) {
                        // Wide enough for both: Home keeps its place on the left, the slot fills the rest.
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.width(HomeBesideWidth).fillMaxHeight()) {
                                CloudDrawer(cloudState, workState, state.mode, container, vm, work, viewerUrl, openFiles)
                            }
                            VerticalDivider(color = MaterialTheme.astraviaExtra.border)
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                if (showCloudChat) {
                                    CloudChatScreen(
                                        state = cloudState, onWorkspaceFiles = openFiles,
                                        onOpenHome = vm::openDrawer,
                                        onNewChat = container.cloud::newConversation,
                                        onSelectModel = container.cloud::selectModel,
                                        onSetDefaultImageModel = container.cloud::setDefaultImageModel,
                                        onSetDefaultVideoModel = container.cloud::setDefaultVideoModel,
                                        onSend = container.cloud::sendMessage,
                                        onStop = container.cloud::stopStreaming,
                                        onRegenerate = container.cloud::regenerateFrom,
                                        onEditAndResend = container.cloud::editAndResend,
                                        onReasoningEffort = container.cloud::setReasoningEffort,
                                        onRenameConversation = container.cloud::renameConversation,
                                        onUpdateConversationSystemPrompt = container.cloud::updateConversationSystemPrompt,
                                        onExportMarkdown = container.cloud::exportConversationMarkdown,
                                        onDraftTextChange = container.cloud::setDraftText,
                                        onAgentModeChange = container.cloud::setAgentMode,
                                        onMediaOptionsChange = container.cloud::setMediaOptions,
                                        onWebSearchChange = container.cloud::setWebSearchEnabled,
                                        onLoadAssetBytes = container.cloud::downloadAssetBytes,
                                        onOpenAccount = { vm.pushCloudSettings(HomePage.Account) },
                                        onAddAttachments = container.cloud::addDraftAttachments,
                                        onRemoveAttachment = container.cloud::removeDraftAttachment,
                                        onSendDraft = container.cloud::sendDraft,
                                        onSwitchToComputer = { vm.setMode(AppMode.Computer) },
                                        onClearError = container.cloud::clearError,
                                        voiceRate = state.voiceRate,
                                        voiceAutoRead = state.voiceAutoRead,
                                        onReportMessage = { msg, reason, detail ->
                                            container.cloud.submitReport(
                                                category = "ai_content",
                                                conversationId = cloudState.activeConversationId,
                                                messageId = msg.id,
                                                reason = reason,
                                                detail = detail,
                                            )
                                        },
                                    )
                                } else {
                                    SlotContent(state.slot, workState, cloudState, container, vm, work)
                                }
                            }
                        }
                    } else {
                        HomeDrawer(
                            open = state.drawerOpen,
                            enabled = hasSessions,
                            onOpenChange = { if (it) vm.openDrawer() else vm.closeDrawer() },
                            closableByDrag = true,
                            backProgress = backProgress,
                            content = {
                                if (showCloudChat) {
                                    CloudChatScreen(
                                        state = cloudState, onWorkspaceFiles = openFiles,
                                        onOpenHome = vm::openDrawer,
                                        onNewChat = container.cloud::newConversation,
                                        onSelectModel = container.cloud::selectModel,
                                        onSetDefaultImageModel = container.cloud::setDefaultImageModel,
                                        onSetDefaultVideoModel = container.cloud::setDefaultVideoModel,
                                        onSend = container.cloud::sendMessage,
                                        onStop = container.cloud::stopStreaming,
                                        onRegenerate = container.cloud::regenerateFrom,
                                        onEditAndResend = container.cloud::editAndResend,
                                        onReasoningEffort = container.cloud::setReasoningEffort,
                                        onRenameConversation = container.cloud::renameConversation,
                                        onUpdateConversationSystemPrompt = container.cloud::updateConversationSystemPrompt,
                                        onExportMarkdown = container.cloud::exportConversationMarkdown,
                                        onDraftTextChange = container.cloud::setDraftText,
                                        onAgentModeChange = container.cloud::setAgentMode,
                                        onMediaOptionsChange = container.cloud::setMediaOptions,
                                        onWebSearchChange = container.cloud::setWebSearchEnabled,
                                        onLoadAssetBytes = container.cloud::downloadAssetBytes,
                                        onOpenAccount = { vm.pushCloudSettings(HomePage.Account) },
                                        onAddAttachments = container.cloud::addDraftAttachments,
                                        onRemoveAttachment = container.cloud::removeDraftAttachment,
                                        onSendDraft = container.cloud::sendDraft,
                                        onSwitchToComputer = { vm.setMode(AppMode.Computer) },
                                        onClearError = container.cloud::clearError,
                                        voiceRate = state.voiceRate,
                                        voiceAutoRead = state.voiceAutoRead,
                                        onReportMessage = { msg, reason, detail ->
                                            container.cloud.submitReport(
                                                category = "ai_content",
                                                conversationId = cloudState.activeConversationId,
                                                messageId = msg.id,
                                                reason = reason,
                                                detail = detail,
                                            )
                                        },
                                    )
                                } else {
                                    SlotContent(state.slot, workState, cloudState, container, vm, work)
                                }
                            },
                            drawer = {
                                CloudDrawer(cloudState, workState, state.mode, container, vm, work, viewerUrl, openFiles)
                            },
                        )
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        state.showCloudSettings,
                        enter = slideInHorizontally(AstraviaMotion.snappy(IntOffset.VisibilityThreshold)) { it / 3 } + fadeIn(AstraviaMotion.snappy()),
                        exit = slideOutHorizontally(AstraviaMotion.snappy(IntOffset.VisibilityThreshold)) { it / 3 } + fadeOut(AstraviaMotion.snappy()),
                    ) {
                        CloudSettingsOverlay(state, workState, cloudState, container, vm, work, viewerUrl)
                    }
                    if (state.showCloudAuth) {
                        CloudAuthSheet(
                            initialServerUrl = cloudState.serverUrl,
                            initialError = oauthError,
                            onLogin = container.cloud::login,
                            onRegister = container.cloud::register,
                            onVerify2FA = container.cloud::login2FA,
                            onStartBrowserOAuth = container.cloud::startBrowserOAuth,
                            onAuthenticated = {
                                oauthError = null
                                vm.closeCloudAuth()
                                vm.setMode(AppMode.Cloud)
                            },
                            onDismiss = {
                                oauthError = null
                                vm.closeCloudAuth()
                            },
                        )
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        state.showRemote,
                        enter = slideInVertically(AstraviaMotion.snappy(IntOffset.VisibilityThreshold)) { it / 3 } + fadeIn(AstraviaMotion.snappy()),
                        exit = slideOutVertically(AstraviaMotion.snappy(IntOffset.VisibilityThreshold)) { it / 3 } + fadeOut(AstraviaMotion.snappy()),
                    ) {
                        RemoteDesktopScreen(workState, viewerUrl, onClose = vm::closeRemote, onScreenOpen = work::setScreenOpen)
                    }
                    if (cloudState.pushRemovalFailed || cloudState.scheduleRemovalFailed) {
                        AstraviaInfoDialog(
                            title = stringResource(if (cloudState.scheduleRemovalFailed) Res.string.cloud_push_title else Res.string.push_title),
                            message = stringResource(Res.string.push_remove_failed),
                            onDismiss = container.cloud::acknowledgePushRemovalFailure,
                        )
                    }
                    if (state.showApprovals) {
                        ApprovalSheet(container.mirror.approvals, workState.online, workState.link.desktop?.approvals == true, vm::closeApprovals)
                    }
                    if (state.showBoard) {
                        TaskBoardSheet(
                            state = workState,
                            actions = work,
                            onOpenSession = vm::show,
                            onNewSession = { vm.setMode(AppMode.Computer); vm.startNewSession() },
                            onShowAllSessions = vm::showAllSessions,
                            onRefresh = work::refresh,
                            onDismiss = vm::closeBoard,
                        )
                    }
                    if (state.showPairing) {
                        PairingSheet(
                            phase = workState.pairing,
                            connecting = state.remoteConnecting,
                            error = state.pairingError,
                            onScanned = vm::connectDesktop,
                            onManual = vm::connectDesktopManually,
                            onCode = vm::connectDesktopWithCode,
                            inviteFailure = state.inviteFailure,
                            onCancelPairing = work::cancelPairing,
                            onDismiss = vm::closePairing,
                        )
                    }
                }
            }
        }
    }
}

/** The root slot: one session, or New Session; until a desktop is paired, how to pair. */
@Composable
private fun SlotContent(
    slot: Slot,
    workState: MirrorState,
    cloudState: CloudState,
    container: AppContainer,
    vm: AppViewModel,
    work: WorkViewModel,
) {
    // Remembered targets and agent choices belong to one desktop, even when both show New Session.
    key(workState.desktop?.desktopIdentityKey, slot) {
        val drafts by work.drafts.collectAsState()
        when (slot) {
            is Slot.NewSession ->
                if (!workState.paired) {
                    val unlinked = workState.unlinked
                    when {
                        unlinked != null -> UnlinkedView(workState.desktop?.desktopName.orEmpty(), unlinked, onPair = vm::openPairing, onOpenHome = vm::openDrawer)
                        workState.ready ->
                            UnpairedView(
                                onPair = vm::openPairing,
                                onSignIn = if (!cloudState.authenticated) vm::openCloudAuth else null,
                                onBackToCloud = if (cloudState.authenticated) ({ vm.setMode(AppMode.Cloud) }) else null,
                                onOpenHome = if (cloudState.authenticated) vm::openDrawer else null,
                                onlineDesktops = if (cloudState.authenticated) cloudState.onlineDesktops else emptyList(),
                                pairingDesktopId = cloudState.pairingDesktopId,
                                onConnectOnlineDesktop = vm::connectOnlineDesktop,
                                onRefreshDesktops = container.cloud::refreshOnlineDesktops,
                            )
                    }
                } else {
                    val restored = remember { work.takeFailedStart() }
                    NewSessionScreen(
                        state = workState,
                        draft = drafts[WorkViewModel.NEW_SESSION_DRAFT] ?: PromptDraft(),
                        onDraftChange = { work.setDraft(WorkViewModel.NEW_SESSION_DRAFT, it) },
                        initialTarget = slot.target,
                        restored = restored,
                        onPrepare = work::prepareNewSession,
                        onLoadAgents = work::sessionAgents,
                        onStart = { start ->
                            var started = ""
                            work.startSession(start) { vm.returnToNewSession(started, start.target) }?.let { id ->
                                started = id
                                vm.show(id)
                            }
                        },
                        onOpenHome = vm::openDrawer,
                        onClearError = work::clearError,
                        onOpenBoard = vm::openBoard,
                        onOpenSession = vm::show,
                        onReconnect = work::reconnect,
                        onPair = vm::openPairing,
                        onRefreshProjects = work::refreshProjects,
                        onLoadSkills = work::loadSkills,
                        onReferences = work::fileReferences,
                    )
                }
            // Every way into a chat comes through here; one whose worktree was deleted cannot open.
            is Slot.Session ->
                if (workState.worktreeRemoved(slot.sessionId)) {
                    RemovedWorktreeScreen(
                        slot.sessionId, workState, work,
                        onOpenHome = vm::openDrawer,
                        onOpenProjects = { vm.pushCloudSettings(HomePage.ProjectManagement) },
                    )
                } else {
                    SessionScreen(
                        sessionId = slot.sessionId,
                        state = workState,
                        draft = drafts[slot.sessionId] ?: PromptDraft(),
                        actions = work,
                        onOpenHome = vm::openDrawer,
                        onOpenSession = vm::show,
                        onPair = vm::openPairing,
                        headerActions = {
                            // New Session in the chat's own project.
                            val id = workState.resolve(slot.sessionId)
                            IconButton(
                                onClick = { vm.startNewSession(workState.newSessionTarget(workState.session(id))) },
                                enabled = !workState.isStarting(slot.sessionId),
                                modifier = Modifier.testTag("chat.newSession"),
                            ) { Icon(Icons.Outlined.EditNote, contentDescription = stringResource(Res.string.new_session_title)) }
                        },
                    )
                }
        }
    }
}

@Composable
private fun CloudDrawer(
    cloudState: CloudState,
    workState: MirrorState,
    currentMode: AppMode,
    container: AppContainer,
    vm: AppViewModel,
    work: WorkViewModel,
    viewerUrl: String?,
    openFiles: (String) -> Unit,
) {
    var scheduling by remember(workState.desktop?.pairingId) { mutableStateOf<RemoteSessionSummary?>(null) }
    scheduling?.let { chat -> SessionAutomationEditor(chat, workState, work) { scheduling = null } }
    CloudDrawerContent(
        state = cloudState,
        onSelectWorkspace = container.cloud::selectWorkspace,
        onWorkspaceFiles = openFiles,
        onChangeWorkspace = container.cloud::changeWorkspace,
        onRefreshCloud = container.cloud::refreshConversations,
        onLoadMoreCloud = container.cloud::loadMoreConversations,
        currentMode = currentMode,
        onModeChange = vm::setMode,
        onNewChat = {
            vm.setMode(AppMode.Cloud)
            container.cloud.newConversation()
            vm.closeDrawer()
        },
        onSelectConversation = { id ->
            container.cloud.selectConversation(id)
            vm.closeDrawer()
        },
        onRenameConversation = container.cloud::renameConversation,
        onPinConversation = container.cloud::pinConversation,
        onDeleteConversation = container.cloud::deleteConversation,
        onConnectOnlineDesktop = vm::connectOnlineDesktop,
        onOpenQrPairing = {
            vm.closeDrawer()
            vm.openPairing()
        },
        onRefreshDesktops = container.cloud::refreshOnlineDesktops,
        onOpenSettings = vm::openCloudSettings,
        onSignOut = {
            container.cloud.signOut()
            vm.closeDrawer()
        },
        onClose = vm::closeDrawer,
        workState = workState,
        onMainChat = {
            vm.setMode(AppMode.Cloud)
            vm.closeDrawer()
        },
        onOpenComputerWorkspace = {
            vm.setMode(AppMode.Computer)
            if (workState.paired) vm.startNewSession()
            vm.closeDrawer()
        },
        onOpenDesktopSession = vm::show,
        onScheduleDesktopSession = { scheduling = it },
        onLoadMoreSessions = work::loadMoreSessions,
        onRefreshSessions = work::refresh,
        onOpenAutomations = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.Automations())
        },
        onOpenAbilities = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.Abilities)
        },
        onOpenMemory = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.Memory)
        },
        onOpenResources = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.Resources)
        },
        onOpenKnowledge = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.Knowledge)
        },
        onOpenTeams = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.Teams)
        },
        onOpenProjects = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.ProjectManagement)
        },
        onOpenBatchTasks = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.BatchTasks)
        },
        onOpenArchived = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.ArchivedSessions)
        },
        onArchiveDesktopSession = { sessionId ->
            work.archiveSession(sessionId, true)
        },
        onRenameDesktopSession = work::rename,
        onPinDesktopSession = work::setPinned,
        onDeleteDesktopSession = work::delete,
        onMoveDesktopSessionToSpace = { sessionId, spaceId ->
            work.moveSessionToSpace(sessionId, spaceId)
        },
        onCreateSpace = work::createSpace,
        onRenameSpace = work::renameSpace,
        onDeleteSpace = work::deleteSpace,
        onOpenSearch = {
            vm.closeDrawer()
            vm.pushCloudSettings(HomePage.GlobalSearch)
        },
        onOpenApprovals = vm::openApprovals,
        onOpenBoard = {
            vm.closeDrawer()
            vm.openBoard()
        },
        onOpenRemote =
            viewerUrl?.let {
                {
                    vm.closeDrawer()
                    vm.openRemote()
                }
            },
        onOpenAccountOrSignIn = {
            vm.closeDrawer()
            if (cloudState.authenticated) {
                vm.pushCloudSettings(HomePage.Account)
            } else {
                vm.openCloudAuth()
            }
        },
        onOpenAnnouncements = {
            vm.closeDrawer()
            if (cloudState.authenticated) {
                vm.pushCloudSettings(HomePage.Account)
            } else {
                vm.openCloudAuth()
            }
        },
    )
}

@Composable
private fun AutomationsDestination(
    page: HomePage.Automations,
    workState: MirrorState,
    work: WorkViewModel,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
    onPair: () -> Unit,
) {
    AutomationsScreen(
        state = workState,
        onBack = onBack,
        initialProject = page.project.takeIf { page.pairingId == workState.desktop?.pairingId },
        initialTaskId = page.taskId,
        onRefresh = work::refreshAutomations,
        onToggle = work::toggleAutomation,
        onRunNow = work::runAutomation,
        onStopRun = work::stopAutomation,
        onLatestSession = work::latestAutomationSession,
        onCreate = work::createAutomation,
        onLoadAgents = work::sessionAgents,
        onLoadSkills = work::loadSkills,
        onLoadModels = work::automationModels,
        onPreview = work::automationPreview,
        onLoadMoreSessions = work::loadMoreSessions,
        onUpdate = work::updateAutomation,
        onHistory = work::automationHistory,
        settings = work.desktopSettings(),
        onOpenSession = onOpenSession,
        onDelete = work::deleteAutomation,
        onPair = onPair,
    )
}

@Composable
private fun CloudSettingsOverlay(
    state: AppUiState,
    workState: MirrorState,
    cloudState: CloudState,
    container: AppContainer,
    vm: AppViewModel,
    work: WorkViewModel,
    viewerUrl: String?,
) {
    val openBrowser = rememberExternalBrowserLauncher()
    val scope = rememberCoroutineScope()
    val quotaText =
        cloudState.subscription?.let { sub ->
            sub.windows.firstOrNull()?.takeIf { it.limit > 0 }?.let { sub.currency.formatQuota(it.remaining) }
        }
    val projectState = rememberProjectPageState(state.cloudSettingsPath, workState.desktop?.pairingId)
    AnimatedContent(
        targetState = state.cloudSettingsPath,
        contentKey = { path -> path.size to path.lastOrNull() },
        transitionSpec = {
            val spring = AstraviaMotion.snappy(IntOffset.VisibilityThreshold)
            if (targetState.size >= initialState.size) {
                (slideInHorizontally(spring) { it } + fadeIn(AstraviaMotion.snappy())) togetherWith
                    (slideOutHorizontally(spring) { -it / 4 } + fadeOut(AstraviaMotion.snappy()))
            } else {
                (slideInHorizontally(spring) { -it / 4 } + fadeIn(AstraviaMotion.snappy())) togetherWith
                    (slideOutHorizontally(spring) { it } + fadeOut(AstraviaMotion.snappy()))
            }
        },
        label = "cloud settings stack",
    ) { path ->
        when (val page = path.lastOrNull()) {
            HomePage.Account, HomePage.Announcements ->
                AccountSettingsScreen(
                    state = cloudState,
                    onBack = vm::popCloudSettings,
                    onUpdateNickname = { container.cloud.updateNickname(it) },
                    onChangePassword = container.cloud::changePassword,
                    onRedeemCode = container.cloud::redeemCode,
                    onCreateWebHandoffUrl = container.cloud::createWebHandoffUrl,
                    onRefreshUsage = container.cloud::refreshUsage,
                    onRefreshAnnouncements = container.cloud::refreshAnnouncements,
                    onMarkAnnouncementRead = container.cloud::markAnnouncementRead,
                    onSignOut = container.cloud::signOut,
                    onDeleteAccount = container.cloud::deleteAccount,
                )
            HomePage.CloudAgent ->
                CloudAgentSettingsScreen(
                    state = cloudState,
                    onBack = vm::popCloudSettings,
                    onSetDefaultTextModel = container.cloud::setDefaultTextModel,
                    onSetDefaultImageModel = container.cloud::setDefaultImageModel,
                    onSetDefaultVideoModel = container.cloud::setDefaultVideoModel,
                    onReasoningEffort = container.cloud::setReasoningEffort,
                    onAutoExpandThinking = container.cloud::setAutoExpandThinking,
                    onDefaultSystemPrompt = container.cloud::setDefaultSystemPrompt,
                    onChangeServer = container.cloud::updateServerUrl,
                )
            HomePage.Notifications ->
                NotificationSettingsScreen(
                    prefs = state.notifications,
                    projects = workState.projects,
                    backgroundLink = state.backgroundLink,
                    onChange = vm::setNotifications,
                    onBack = vm::popCloudSettings,
                )
            is HomePage.Automations ->
                AutomationsDestination(page, workState, work, vm::popCloudSettings, onOpenSession = { id ->
                    vm.closeCloudSettings()
                    vm.setMode(AppMode.Computer)
                    vm.show(id)
                }, onPair = vm::openPairing)
            HomePage.Abilities ->
                AbilitiesScreen(
                    marketSkills = cloudState.marketSkills,
                    workState = workState,
                    onBack = vm::popCloudSettings,
                    onLoadComputerSkills = { work.loadSkills(null) },
                    onUseMarketAbility = { skill ->
                        val prompt = skill.prompt.ifBlank { skill.description }
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Cloud)
                        container.cloud.newConversation()
                        if (prompt.isNotBlank()) container.cloud.setDraftText(prompt)
                    },
                    onUseComputerSkill = { name ->
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Computer)
                        work.setDraft(WorkViewModel.NEW_SESSION_DRAFT, PromptDraft(text = "@skill:$name "))
                        vm.startNewSession()
                    },
                    onUninstallComputerSkill = { name -> work.uninstallSkill(name) },
                    onToggleComputerSkill = { name -> work.toggleSkill(name) },
                    onInstallMarketSkill = { slug -> work.installMarketSkill(slug) },
                )
            HomePage.Memory ->
                MemoryScreen(
                    cloudMemoryEnabled = state.cloudMemoryEnabled,
                    cloudMemoryText = state.cloudMemoryText,
                    workState = workState,
                    onCloudMemoryEnabled = vm::setCloudMemoryEnabled,
                    onSaveCloudMemory = vm::setCloudMemoryText,
                    onLoadDesktopMemory = work::loadMemory,
                    onSaveDesktopMemory = work::saveMemory,
                    onBack = vm::popCloudSettings,
                )
            HomePage.Resources ->
                ResourceLibraryScreen(
                    cloudState = cloudState,
                    workState = workState,
                    onRefreshCloud = container.cloud::refreshCloudResources,
                    onRefreshDesktop = { work.refreshResources() },
                    onDeleteCloudResource = { assetId ->
                        scope.launch { container.cloud.deleteCloudResource(assetId) }
                    },
                    onLoadCloudBytes = container.cloud::downloadAssetBytes,
                    fileSourceFor = work::files,
                    onOpenCloudConversation = { id ->
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Cloud)
                        container.cloud.selectConversation(id)
                    },
                    onOpenDesktopSession = { id ->
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Computer)
                        vm.show(id)
                    },
                    onBack = vm::popCloudSettings,
                )
            HomePage.Integrations -> DesktopIntegrationsScreen(workState, work.desktopSettings(), vm::popCloudSettings)
            HomePage.Ssh -> DesktopSshScreen(workState, work.desktopSettings(), work::refreshProjects, vm::popCloudSettings)
            HomePage.Knowledge ->
                KnowledgeBaseScreen(
                    workState = workState,
                    onRefresh = work::refreshKnowledge,
                    onScan = work::scanKnowledge,
                    onRetryFailed = work::retryFailedKnowledge,
                    onCreateBase = work::createKnowledgeBase,
                    onRename = work::renameKnowledge,
                    onUploadFile = work::uploadKnowledgeFile,
                    onDelete = work::deleteKnowledge,
                    onListDir = work::listKnowledgeDir,
                    onRecord = work::knowledgeRecord,
                    settings = work.desktopSettings(),
                    onBatch = work::applyKnowledgeBatch,
                    onReadFile = work::readKnowledgeFile,
                    onBack = vm::popCloudSettings,
                )
            HomePage.Teams ->
                AgentTeamsScreen(
                    workState = workState,
                    onRefresh = work::refreshTeams,
                    onUpdateTeam = work::updateTeamMembers,
                    onManageTeam = work::manageTeam,
                    onCreateSession = work::createTeamSession,
                    onLoadSession = work::getTeamSession,
                    onSendMessage = work::sendTeamMessage,
                    onAbortSession = work::abortTeamSession,
                    onRenameSession = work::renameTeamSession,
                    onDeleteSession = work::deleteTeamSession,
                    onBack = vm::popCloudSettings,
                )
            HomePage.ProjectManagement ->
                ProjectManagementScreen(
                    workState = workState,
                    request = work::projectRequest,
                    onRefreshProjects = work::refreshProjects,
                    onOpenSession = { sid ->
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Computer)
                        vm.show(sid)
                    },
                    onBack = vm::popCloudSettings,
                )
            HomePage.BatchTasks ->
                BatchTasksScreen(
                    workState = workState,
                    onRefresh = work::refreshBatchProjects,
                    onRefreshProjects = work::refreshProjects,
                    onCreate = work::createBatchProject,
                    onOptions = work::loadBatchOptions,
                    onUpdate = work::updateBatchProject,
                    onRecover = work::recoverBatch,
                    onAction = work::runBatchAction,
                    onOpenSession = { sid ->
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Computer)
                        vm.show(sid)
                    },
                    onBack = vm::popCloudSettings,
                )
            HomePage.ArchivedSessions ->
                ArchivedSessionsScreen(
                    workState = workState,
                    onRefresh = work::refreshArchivedSessions,
                    onRestore = work::unarchiveSession,
                    onBack = vm::popCloudSettings,
                )
            HomePage.GlobalSearch ->
                GlobalSearchScreen(
                    desktopId = workState.searchDesktopId,
                    onSearchDesktop = work::searchSessions,
                    advancedSearch = workState.link.desktop?.advancedSearch == true,
                    onTags = if (workState.link.desktop?.sessionTags == true) work::sessionTags else null,
                    conversations = cloudState.conversations,
                    sessions = workState.sessions,
                    projects = workState.projects,
                    onBack = vm::popCloudSettings,
                    onOpenCloudConversation = { id ->
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Cloud)
                        container.cloud.selectConversation(id)
                    },
                    onOpenDesktopSession = { id ->
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Computer)
                        vm.show(id)
                    },
                    onOpenProject = { cwd ->
                        vm.pushCloudSettings(HomePage.Project(cwd))
                    },
                )
            is HomePage.Project -> projectState.SaveableStateProvider(page.cwd) {
                ProjectScreen(
                    cwd = page.cwd,
                    state = workState,
                    actions = work,
                    onBack = vm::popCloudSettings,
                    onOpenSession = { id ->
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Computer)
                        vm.show(id)
                    },
                    onNewSession = {
                        vm.closeCloudSettings()
                        vm.setMode(AppMode.Computer)
                        vm.startNewSession(ProjectScope.Project(page.cwd))
                    },
                    onRefreshAutomations = work::refreshAutomations,
                    onOpenAutomations = { project, taskId ->
                        vm.pushCloudSettings(HomePage.Automations(project, workState.desktop?.pairingId, taskId))
                    },
                    onRefresh = work::refresh,
                )
            }
            HomePage.Appearance ->
                AppearanceSettingsScreen(
                    themeMode = state.themeMode,
                    textScale = state.textScale,
                    onThemeMode = vm::setThemeMode,
                    onTextScale = vm::setTextScale,
                    onBack = vm::popCloudSettings,
                )
            HomePage.VoiceSettings ->
                VoiceSettingsScreen(
                    voiceAutoRead = state.voiceAutoRead,
                    voiceRate = state.voiceRate,
                    onVoiceAutoRead = vm::setVoiceAutoRead,
                    onVoiceRate = vm::setVoiceRate,
                    onBack = vm::popCloudSettings,
                )
            HomePage.ComputerSettings ->
                ComputerSettingsScreen(
                    state = workState,
                    backgroundLink = state.backgroundLink,
                    onBackgroundLink = vm::setBackgroundLink,
                    onPair = vm::openPairing,
                    onUnpair = work::unpair,
                    onOpenRemote = viewerUrl?.let { vm::openRemote },
                    onlineDesktops = if (cloudState.authenticated) cloudState.onlineDesktops else emptyList(),
                    pairingDesktopId = cloudState.pairingDesktopId,
                    onConnectOnlineDesktop = vm::connectOnlineDesktop,
                    onBack = vm::popCloudSettings,
                )
            else ->
                SettingsScreen(
                    state = workState,
                    themeMode = state.themeMode,
                    onThemeMode = vm::setThemeMode,
                    onPreferences = work::setPreferences,
                    onUnpair = work::unpair,
                    onPair = vm::openPairing,
                    onBack = vm::popCloudSettings,
                    backgroundLink = state.backgroundLink,
                    onBackgroundLink = vm::setBackgroundLink,
                    onOpenRemote = viewerUrl?.let { vm::openRemote },
                    onOpenNotifications = { vm.pushCloudSettings(HomePage.Notifications) },
                    cloudUserName = if (cloudState.authenticated) cloudState.user?.displayName else null,
                    onCloudSignIn = vm::openCloudAuth,
                    onCloudSignOut = container.cloud::signOut,
                    onOpenAccount = { vm.pushCloudSettings(HomePage.Account) },
                    onOpenCloudAgent = { vm.pushCloudSettings(HomePage.CloudAgent) },
                    onlineDesktops = if (cloudState.authenticated) cloudState.onlineDesktops else emptyList(),
                    pairingDesktopId = cloudState.pairingDesktopId,
                    onConnectOnlineDesktop = vm::connectOnlineDesktop,
                    cloudServerUrl = cloudState.serverUrl,
                    onSubmitFeedback = { detail ->
                        container.cloud.submitReport(category = "feedback", reason = "feedback", detail = detail)
                    },
                    textScale = state.textScale,
                    openNewChatOnLaunch = state.openNewChatOnLaunch,
                    onOpenNewChatOnLaunch = vm::setOpenNewChatOnLaunch,
                    defaultLaunchMode = state.defaultLaunchMode,
                    onDefaultLaunchMode = vm::setDefaultLaunchMode,
                    cloudMemoryEnabled = state.cloudMemoryEnabled,
                    voiceRate = state.voiceRate,
                    activeModelName = cloudState.activeModel?.displayName,
                    quotaRemainingText = quotaText,
                    onOpenSubscribe = {
                        if (cloudState.authenticated) {
                            scope.launch {
                                runCatching { container.cloud.createWebHandoffUrl("/subscriptions") }
                                    .onSuccess { url -> openBrowser(url) }
                            }
                        } else {
                            vm.openCloudAuth()
                        }
                    },
                    onOpenVoice = { vm.pushCloudSettings(HomePage.VoiceSettings) },
                    onOpenAppearance = { vm.pushCloudSettings(HomePage.Appearance) },
                    onOpenMemory = { vm.pushCloudSettings(HomePage.Memory) },
                    onOpenComputerSettings = { vm.pushCloudSettings(HomePage.ComputerSettings) },
                    onOpenIntegrations = { vm.pushCloudSettings(HomePage.Integrations) },
                    onOpenSsh = { vm.pushCloudSettings(HomePage.Ssh) },
                    onOpenAutomations = { vm.pushCloudSettings(HomePage.Automations()) },
                    onOpenSearch = { vm.pushCloudSettings(HomePage.GlobalSearch) },
                )
        }
    }
}

/** Home and the pages pushed over it, sliding in from the right as a navigation stack does. */
@Composable
private fun HomeStack(
    state: AppUiState,
    workState: MirrorState,
    cloudState: CloudState,
    container: AppContainer,
    vm: AppViewModel,
    work: WorkViewModel,
    viewerUrl: String?,
) {
    val chosenFilter by work.filter.collectAsState()
    // A workspace the desktop no longer has falls back to the main one.
    val filter = remember(chosenFilter, workState.spaces) { chosenFilter.withScope(workState.workspaces.normalize(chosenFilter.scope)) }
    val projectState = rememberProjectPageState(state.homePath, workState.desktop?.pairingId)
    AnimatedContent(
        targetState = state.homePath,
        contentKey = { path -> path.size to path.lastOrNull() },
        transitionSpec = {
            val spring = AstraviaMotion.snappy(IntOffset.VisibilityThreshold)
            if (targetState.size >= initialState.size) {
                (slideInHorizontally(spring) { it } + fadeIn(AstraviaMotion.snappy())) togetherWith
                    (slideOutHorizontally(spring) { -it / 4 } + fadeOut(AstraviaMotion.snappy()))
            } else {
                (slideInHorizontally(spring) { -it / 4 } + fadeIn(AstraviaMotion.snappy())) togetherWith
                    (slideOutHorizontally(spring) { it } + fadeOut(AstraviaMotion.snappy()))
            }
        },
        label = "home stack",
    ) { path ->
        when (val page = path.lastOrNull()) {
            null ->
                HomeScreen(
                    state = workState,
                    filter = filter,
                    onFilterChange = work::setFilter,
                    actions = work,
                    entries =
                        homeEntries(
                            // Filtered to a project: a new session starts there, and the entry says so.
                            projectName = filter.projectCwd?.let(workState::projectName),
                            computerName = connectComputerDetail(workState.paired, workState.desktop?.desktopName),
                            onNewSession = { vm.startNewSession(workState.workspaces.startTarget(filter.scope)) },
                            onOpenBoard = vm::openBoard,
                            onConnect = vm::openPairing,
                            onRemote = viewerUrl?.let { vm::openRemote },
                            scheduleUnread = cloudState.scheduleUnread.values.sum(),
                            onSwitchToCloud = {
                                if (cloudState.authenticated) vm.setMode(AppMode.Cloud) else vm.openCloudAuth()
                            },
                        ),
                    onClose = vm::closeDrawer,
                    onOpenSession = vm::show,
                    onOpenProject = { vm.push(HomePage.Project(it)) },
                    onOpenSettings = { vm.push(HomePage.Settings) },
                    onRefresh = work::refresh,
                    onRefreshProjects = work::refreshProjects,
                    onReconnect = work::reconnect,
                    onPair = vm::openPairing,
                    selected = (state.slot as? Slot.Session)?.let { workState.resolve(it.sessionId) }?.takeIf { LocalHomeBeside.current },
                )
            is HomePage.Project -> projectState.SaveableStateProvider(page.cwd) {
                ProjectScreen(
                    cwd = page.cwd,
                    state = workState,
                    actions = work,
                    onBack = vm::pop,
                    onOpenSession = vm::show,
                    onNewSession = { vm.startNewSession(ProjectScope.Project(page.cwd)) },
                    onRefreshAutomations = work::refreshAutomations,
                    onOpenAutomations = { project, taskId ->
                        vm.push(HomePage.Automations(project, workState.desktop?.pairingId, taskId))
                    },
                    onRefresh = work::refresh,
                )
            }
            is HomePage.Automations ->
                AutomationsDestination(page, workState, work, vm::pop, vm::show, vm::openPairing)
            HomePage.Integrations -> DesktopIntegrationsScreen(workState, work.desktopSettings(), vm::pop)
            HomePage.Ssh -> DesktopSshScreen(workState, work.desktopSettings(), work::refreshProjects, vm::pop)
            HomePage.Settings ->
                SettingsScreen(
                    state = workState,
                    themeMode = state.themeMode,
                    onThemeMode = vm::setThemeMode,
                    onPreferences = work::setPreferences,
                    onUnpair = work::unpair,
                    onPair = vm::openPairing,
                    onBack = vm::pop,
                    backgroundLink = state.backgroundLink,
                    onBackgroundLink = vm::setBackgroundLink,
                    onOpenRemote = viewerUrl?.let { vm::openRemote },
                    onOpenNotifications = { vm.push(HomePage.Notifications) },
                    cloudUserName = if (cloudState.authenticated) cloudState.user?.displayName else null,
                    onCloudSignIn = vm::openCloudAuth,
                    onCloudSignOut = container.cloud::signOut,
                    onOpenAccount = { vm.push(HomePage.Account) },
                    onOpenCloudAgent = { vm.push(HomePage.CloudAgent) },
                    onOpenIntegrations = { vm.push(HomePage.Integrations) },
                    onOpenSsh = { vm.push(HomePage.Ssh) },
                    onlineDesktops = if (cloudState.authenticated) cloudState.onlineDesktops else emptyList(),
                    pairingDesktopId = cloudState.pairingDesktopId,
                    onConnectOnlineDesktop = vm::connectOnlineDesktop,
                    cloudServerUrl = cloudState.serverUrl,
                    onSubmitFeedback = { detail ->
                        container.cloud.submitReport(category = "feedback", reason = "feedback", detail = detail)
                    },
                )
            HomePage.Account ->
                AccountSettingsScreen(
                    state = cloudState,
                    onBack = vm::pop,
                    onUpdateNickname = { container.cloud.updateNickname(it) },
                    onChangePassword = container.cloud::changePassword,
                    onRedeemCode = container.cloud::redeemCode,
                    onCreateWebHandoffUrl = container.cloud::createWebHandoffUrl,
                    onRefreshUsage = container.cloud::refreshUsage,
                    onRefreshAnnouncements = container.cloud::refreshAnnouncements,
                    onMarkAnnouncementRead = container.cloud::markAnnouncementRead,
                    onSignOut = container.cloud::signOut,
                    onDeleteAccount = container.cloud::deleteAccount,
                )
            HomePage.CloudAgent ->
                CloudAgentSettingsScreen(
                    state = cloudState,
                    onBack = vm::pop,
                    onSetDefaultTextModel = container.cloud::setDefaultTextModel,
                    onSetDefaultImageModel = container.cloud::setDefaultImageModel,
                    onSetDefaultVideoModel = container.cloud::setDefaultVideoModel,
                    onReasoningEffort = container.cloud::setReasoningEffort,
                    onAutoExpandThinking = container.cloud::setAutoExpandThinking,
                    onDefaultSystemPrompt = container.cloud::setDefaultSystemPrompt,
                    onChangeServer = container.cloud::updateServerUrl,
                )
            HomePage.Notifications ->
                NotificationSettingsScreen(
                    prefs = state.notifications,
                    projects = workState.projects,
                    backgroundLink = state.backgroundLink,
                    onChange = vm::setNotifications,
                    onBack = vm::pop,
                )
            else -> Unit
        }
    }
}
