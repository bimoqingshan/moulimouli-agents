package org.astravia.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.astravia.android.app.AppContainer
import org.astravia.android.app.TextScale
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.remote.normalizeRelayBaseUrl
import org.astravia.android.domain.remote.pairing.InviteCodeLookup
import org.astravia.android.domain.remote.pairing.InviteLookup
import org.astravia.android.domain.remote.pairing.PairingFailure
import org.astravia.android.domain.remote.pairing.PairingPhase
import org.astravia.android.domain.remote.parsePairingInvite
import org.astravia.android.domain.remote.protocol.InviteCode
import org.astravia.android.domain.work.NotificationPrefs
import org.astravia.android.domain.work.ProjectScope
import org.astravia.android.domain.work.ShareInbox
import org.astravia.android.ui.work.WorkViewModel
import org.astravia.android.resources.Res
import org.astravia.android.resources.invalid_pairing_invite
import org.astravia.android.resources.invalid_pairing_invite_hint
import org.astravia.android.resources.pair_failed_rejected
import org.astravia.android.resources.pair_failed_unauthorized
import org.astravia.android.resources.pair_failed_unreachable
import org.astravia.android.resources.pair_invite_not_found
import org.astravia.android.resources.pair_invite_unreachable
import org.astravia.android.resources.pair_invite_wrong_password
import org.astravia.android.resources.pair_manual_invalid
import org.astravia.android.resources.remote_connect_failed
import org.astravia.android.ui.i18n.UiText
import org.astravia.android.ui.i18n.uiText
import org.astravia.android.ui.navigation.HomePage
import org.astravia.android.ui.navigation.Slot

/** Why a pairing failed, worded for the phone's language. */
data class PairingError(val title: UiText, val message: UiText)

/**
 * Navigation as the iPhone app's `Router` has it: one session in the root slot, and
 * Home as a drawer over it with its own stack of pages, kept while the drawer is shut
 * so it reopens where it was left. Pairing is a sheet over whatever is showing.
 */
data class AppUiState(
    val mode: AppMode = AppMode.Cloud,
    val showCloudAuth: Boolean = false,
    val showCloudSettings: Boolean = false,
    val cloudSettingsPath: List<HomePage> = emptyList(),
    val slot: Slot = Slot.NewSession(),
    val drawerOpen: Boolean = false,
    val homePath: List<HomePage> = emptyList(),
    val showPairing: Boolean = false,
    /** The task board, a sheet over whatever is showing. */
    val showBoard: Boolean = false,
    val showApprovals: Boolean = false,
    /** The computer's screen, full size over everything. */
    val showRemote: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.Light,
    val textScale: TextScale = TextScale.Standard,
    val defaultLaunchMode: AppMode = AppMode.Cloud,
    val openNewChatOnLaunch: Boolean = false,
    val voiceAutoRead: Boolean = false,
    val voiceRate: Float = 1.0f,
    val cloudMemoryEnabled: Boolean = true,
    val cloudMemoryText: String = "",
    /** Keeping the desktop link up in the background to notify about sessions. */
    val backgroundLink: Boolean = false,
    /** Which session news becomes a notification. */
    val notifications: NotificationPrefs = NotificationPrefs(),
    /** A pairing is under way. */
    val remoteConnecting: Boolean = false,
    /** Why the last pairing failed, shown on the pairing sheet until the next attempt. */
    val pairingError: PairingError? = null,
    /** Why the last connection code led nowhere, so its page can go back to the step to fix. */
    val inviteFailure: InviteLookup? = null,
) {
    /** Whether Back has somewhere to go inside the app; otherwise it leaves. */
    val backEnabled: Boolean
        get() = showCloudSettings || showRemote || drawerOpen || slot is Slot.Session

    /** The same while Home stays beside the slot, where only its pages and the remote screen go back. */
    val backEnabledBeside: Boolean
        get() = showCloudSettings || showRemote || homePath.isNotEmpty()
}

class AppViewModel(
    private val container: AppContainer,
    private val inviteCodes: InviteCodeLookup = InviteCodeLookup(),
) : ViewModel() {
    private val _state = MutableStateFlow(
        AppUiState(
            mode = resolveInitialMode(container),
            themeMode = container.preferences.themeMode.value,
            textScale = container.preferences.textScale.value,
            defaultLaunchMode = container.preferences.defaultLaunchMode.value,
            openNewChatOnLaunch = container.preferences.openNewChatOnLaunch.value,
            voiceAutoRead = container.preferences.voiceAutoRead.value,
            voiceRate = container.preferences.voiceRate.value,
            cloudMemoryEnabled = container.preferences.cloudMemoryEnabled.value,
            cloudMemoryText = container.preferences.cloudMemoryText.value,
        ),
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    init {
        container.cloud.setMemoryProvider {
            if (container.preferences.cloudMemoryEnabled.value) {
                container.preferences.cloudMemoryText.value.trim().takeIf { it.isNotEmpty() }
            } else {
                null
            }
        }
        viewModelScope.launch {
            container.preferences.themeMode.collect { mode -> _state.update { it.copy(themeMode = mode) } }
        }
        viewModelScope.launch {
            container.preferences.textScale.collect { scale -> _state.update { it.copy(textScale = scale) } }
        }
        viewModelScope.launch {
            container.preferences.defaultLaunchMode.collect { mode -> _state.update { it.copy(defaultLaunchMode = mode) } }
        }
        viewModelScope.launch {
            container.preferences.openNewChatOnLaunch.collect { on -> _state.update { it.copy(openNewChatOnLaunch = on) } }
        }
        viewModelScope.launch {
            container.preferences.voiceAutoRead.collect { on -> _state.update { it.copy(voiceAutoRead = on) } }
        }
        viewModelScope.launch {
            container.preferences.voiceRate.collect { rate -> _state.update { it.copy(voiceRate = rate) } }
        }
        viewModelScope.launch {
            container.preferences.cloudMemoryEnabled.collect { on -> _state.update { it.copy(cloudMemoryEnabled = on) } }
        }
        viewModelScope.launch {
            container.preferences.cloudMemoryText.collect { text -> _state.update { it.copy(cloudMemoryText = text) } }
        }
        viewModelScope.launch {
            container.preferences.backgroundLink.collect { on -> _state.update { it.copy(backgroundLink = on) } }
        }
        viewModelScope.launch {
            container.preferences.notifications.collect { prefs -> _state.update { it.copy(notifications = prefs) } }
        }
        // An unpairing keeps the current desktop readable. Session and project IDs
        // are local to that computer, so a different desktop starts at a fresh slot.
        viewModelScope.launch {
            var previous = container.mirror.state.value.desktop?.desktopIdentityKey
            container.mirror.state.map { it.desktop?.desktopIdentityKey }.distinctUntilChanged().collect { identity ->
                if (identity == null || (previous != null && previous != identity)) reset()
                previous = identity
            }
        }
        container.mirror.start()
        container.cloud.start()
        if (container.preferences.openNewChatOnLaunch.value) {
            container.cloud.newConversation()
        }
    }

    fun setMode(mode: AppMode) {
        val mirrorState = container.mirror.state.value
        val shouldPersist = mode == AppMode.Cloud || mirrorState.paired
        if (shouldPersist) {
            container.preferences.setAppMode(mode)
        }
        if (mode == AppMode.Computer && !mirrorState.paired && container.cloud.state.value.authenticated) {
            container.cloud.refreshOnlineDesktops()
        }
        _state.update { it.copy(mode = mode, drawerOpen = false) }
    }

    fun importSharedDraft(
        entry: ShareInbox.Entry,
        mode: AppMode,
        work: WorkViewModel,
        expectedDesktop: String? = container.mirror.state.value.desktop?.desktopIdentityKey,
    ): Boolean {
        if (container.shares.current.value !== entry) return false
        when (mode) {
            AppMode.Cloud -> if (!container.cloud.stageShareForCloud(entry.share)) return false
            AppMode.Computer -> {
                if (!work.importShare(entry.share, expectedDesktop)) return false
                if (state.value.slot !is Slot.NewSession) startNewSession()
            }
        }
        setMode(mode)
        container.shares.dismiss(entry)
        return true
    }

    fun openCloudAuth() = _state.update { it.copy(showCloudAuth = true) }

    fun closeCloudAuth() = _state.update { it.copy(showCloudAuth = false) }

    private var activeOAuthCallback: String? = null

    fun handleOAuthCallback(callbackUri: String, onFailed: (String?) -> Unit = {}) {
        if (activeOAuthCallback == callbackUri) return
        activeOAuthCallback = callbackUri
        viewModelScope.launch {
            try {
                val ok = container.cloud.completeBrowserOAuth(callbackUri)
                if (ok) {
                    container.preferences.setAppMode(AppMode.Cloud)
                    _state.update { it.copy(showCloudAuth = false, mode = AppMode.Cloud, drawerOpen = false) }
                } else {
                    onFailed(null)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                onFailed(error.message)
            } finally {
                if (activeOAuthCallback == callbackUri) activeOAuthCallback = null
            }
        }
    }

    fun openCloudSettings() = _state.update { it.copy(showCloudSettings = true, cloudSettingsPath = emptyList(), drawerOpen = false) }

    fun closeCloudSettings() = _state.update { it.copy(showCloudSettings = false, cloudSettingsPath = emptyList()) }

    fun pushCloudSettings(page: HomePage) = _state.update { it.copy(showCloudSettings = true, cloudSettingsPath = it.cloudSettingsPath + page) }

    fun popCloudSettings() =
        _state.update { current ->
            if (current.cloudSettingsPath.isNotEmpty()) {
                current.copy(cloudSettingsPath = current.cloudSettingsPath.dropLast(1))
            } else {
                current.copy(showCloudSettings = false)
            }
        }

    fun connectOnlineDesktop(desktopId: String) {
        viewModelScope.launch {
            val inviteUri =
                runCatching { container.cloud.pairWithOnlineDesktop(desktopId) }
                    .getOrNull()
            if (!inviteUri.isNullOrBlank()) {
                setMode(AppMode.Computer)
                connectDesktop(inviteUri)
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) = container.preferences.setThemeMode(mode)

    fun setTextScale(scale: TextScale) = container.preferences.setTextScale(scale)

    fun setDefaultLaunchMode(mode: AppMode) = container.preferences.setDefaultLaunchMode(mode)

    fun setOpenNewChatOnLaunch(enabled: Boolean) = container.preferences.setOpenNewChatOnLaunch(enabled)

    fun setVoiceAutoRead(enabled: Boolean) = container.preferences.setVoiceAutoRead(enabled)

    fun setVoiceRate(rate: Float) = container.preferences.setVoiceRate(rate)

    fun setCloudMemoryEnabled(enabled: Boolean) {
        container.preferences.setCloudMemoryEnabled(enabled)
        container.cloud.syncCloudMemory(enabled, container.preferences.cloudMemoryText.value)
    }

    fun setCloudMemoryText(text: String) {
        container.preferences.setCloudMemoryText(text)
        container.cloud.syncCloudMemory(container.preferences.cloudMemoryEnabled.value, text)
    }

    suspend fun syncCloudMemoryFromServer() {
        val remote = container.cloud.fetchCloudMemory() ?: return
        container.preferences.setCloudMemoryEnabled(remote.enabled)
        container.preferences.setCloudMemoryText(remote.content)
    }

    fun setBackgroundLink(enabled: Boolean) = container.preferences.setBackgroundLink(enabled)

    fun setNotifications(update: (NotificationPrefs) -> NotificationPrefs) = container.preferences.setNotifications(update)

    // Drawer and slot

    fun openDrawer() = _state.update { it.copy(drawerOpen = true) }

    fun closeDrawer() = _state.update { it.copy(drawerOpen = false) }

    /** A blank New Session in the slot, starting at `target`. */
    fun startNewSession(target: ProjectScope.Target = ProjectScope.Conversations()) = fill(Slot.NewSession(target))

    /** Puts `sessionId`'s chat in the slot. */
    fun show(sessionId: String) {
        // A notification or task board can open above Cloud Chat or its settings.
        if (container.mirror.state.value.paired) container.preferences.setAppMode(AppMode.Computer)
        _state.update {
            it.copy(
                mode = AppMode.Computer,
                slot = Slot.Session(sessionId),
                showCloudAuth = false,
                showCloudSettings = false,
                cloudSettingsPath = emptyList(),
                showRemote = false,
                drawerOpen = false,
                showBoard = false,
                showApprovals = false,
            )
        }
    }

    /** Back to New Session with what was typed, unless the user already left `sessionId`'s chat. */
    fun returnToNewSession(sessionId: String, target: ProjectScope.Target) {
        if (_state.value.slot == Slot.Session(sessionId)) _state.update { it.copy(slot = Slot.NewSession(target)) }
    }

    /** The slot changes at once, under the drawer as it slides away; the board makes way too. */
    private fun fill(next: Slot) = _state.update { it.copy(slot = next, drawerOpen = false, showBoard = false, showApprovals = false) }

    fun openBoard() = _state.update { it.copy(showBoard = true, showApprovals = false) }

    fun openApprovals() = _state.update { it.copy(showBoard = false, showApprovals = true, drawerOpen = false) }

    fun closeApprovals() = _state.update { it.copy(showApprovals = false) }

    fun openRemote() = _state.update { it.copy(showRemote = true) }

    fun closeRemote() = _state.update { it.copy(showRemote = false) }

    fun closeBoard() = _state.update { it.copy(showBoard = false) }

    /** From the board to Home's whole list. */
    fun showAllSessions() {
        setMode(AppMode.Computer)
        _state.update { it.copy(showBoard = false, homePath = emptyList(), drawerOpen = true) }
    }

    fun push(page: HomePage) = _state.update { it.copy(homePath = it.homePath + page, drawerOpen = true) }

    fun pop() = _state.update { it.copy(homePath = it.homePath.dropLast(1)) }

    /**
     * Back walks Home's pages, then shuts the drawer; from a chat it opens Home, the
     * chat's parent. From an unpaired Computer screen while signed in to Cloud it returns
     * to Cloud chat instead of exiting the app.
     */
    fun handleBack(beside: Boolean = false) {
        val state = _state.value
        val unpairedCloudReturn =
            state.mode == AppMode.Computer &&
                !container.mirror.state.value.paired &&
                container.mirror.state.value.unlinked == null &&
                container.cloud.state.value.authenticated
        if (state.showCloudSettings) {
            popCloudSettings()
            return
        }
        if (beside) {
            // Home is not a drawer then: Back only closes what is over it.
            when {
                state.showRemote -> closeRemote()
                state.homePath.isNotEmpty() -> pop()
                unpairedCloudReturn -> setMode(AppMode.Cloud)
            }
            return
        }
        when {
            state.showRemote -> closeRemote()
            state.drawerOpen && state.homePath.isNotEmpty() -> pop()
            state.drawerOpen -> closeDrawer()
            state.slot is Slot.Session -> openDrawer()
            unpairedCloudReturn -> setMode(AppMode.Cloud)
        }
    }

    private fun reset() =
        _state.update { it.copy(slot = Slot.NewSession(), homePath = emptyList(), drawerOpen = false, showBoard = false, showApprovals = false, showRemote = false) }

    // Pairing

    fun openPairing() = _state.update { it.copy(showPairing = true, pairingError = null) }

    /** Closing the sheet stops a pairing still under way. */
    fun closePairing() {
        container.mirror.cancelPairing()
        _state.update { it.copy(showPairing = false, pairingError = null) }
    }

    /** A `astravia://pair` link from outside the app: checked before anything goes on the network. */
    fun handlePairingInvite(target: String) {
        _state.update { it.copy(showPairing = true) }
        if (InviteCode.parseQr(target) == null && parsePairingInvite(target) == null) {
            _state.update { it.copy(pairingError = pairingError(PairingFailure.InvalidCode)) }
            return
        }
        connectDesktop(target)
    }

    /**
     * Pairs with the desktop in a scanned code: a whole pairing link, or just a connection
     * code and password (ADR-0138), which is then looked up on the relay.
     */
    fun connectDesktop(target: String) {
        val qr = InviteCode.parseQr(target) ?: return pair { container.mirror.pairWithCode(target) }
        connectDesktopWithCode(qr.code, qr.password, qr.relayBaseUrl)
    }

    /** Pairs with the desktop at a typed `host:port`; the computer shows a code to allow. */
    fun connectDesktopManually(endpoint: String) = pair { container.mirror.pairManually(endpoint) }

    /**
     * Pairs with the desktop whose invite waits on the relay under a connection code
     * (ADR-0136); from there it is the same as scanning its QR code.
     */
    fun connectDesktopWithCode(code: String, password: String, relayBaseUrl: String? = null) =
        pair {
            // A bare host name is taken to mean the secure WebSocket address. Nothing typed:
            // the default relay, then the earlier ones a desktop not yet updated still uses.
            val relays =
                relayBaseUrl?.let { normalizeRelayBaseUrl(it) ?: normalizeRelayBaseUrl("wss://$it") }?.let(::listOf)
                    ?: (listOf(InviteCode.DEFAULT_RELAY_BASE_URL) + InviteCode.LEGACY_RELAY_BASE_URLS)
            when (val found = inviteCodes.lookup(code, password, relays)) {
                is InviteLookup.Found -> container.mirror.pairWithCode(found.uri)
                else -> {
                    _state.update { it.copy(pairingError = inviteError(found), inviteFailure = found) }
                    false
                }
            }
        }

    /** One pairing at a time; success closes the sheet, a failure says why, a cancelled one says nothing. */
    private fun pair(connect: suspend () -> Boolean) {
        if (_state.value.remoteConnecting) return
        _state.update { it.copy(remoteConnecting = true, pairingError = null, inviteFailure = null) }
        viewModelScope.launch {
            try {
                val paired =
                    try {
                        connect()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Throwable) {
                        _state.update { it.copy(pairingError = pairingError(PairingFailure.Unreachable)) }
                        return@launch
                    }
                if (paired) {
                    container.mirror.refreshLink()
                    container.preferences.setAppMode(AppMode.Computer)
                    _state.update { it.copy(showPairing = false, mode = AppMode.Computer) }
                } else {
                    val failure = (container.mirror.state.value.pairing as? PairingPhase.Failed)?.reason
                    // A code that led nowhere already said why; an earlier failure must not replace it.
                    if (failure != null && _state.value.pairingError == null) _state.update { it.copy(pairingError = pairingError(failure)) }
                }
            } finally {
                _state.update { it.copy(remoteConnecting = false) }
            }
        }
    }

    companion object {
        fun resolveInitialMode(container: AppContainer): AppMode {
            val saved = container.preferences.appMode.value
            val preferred = container.preferences.defaultLaunchMode.value
            val mirror = container.mirror.state.value
            val hasComputer = mirror.paired || mirror.unlinked != null
            return when {
                preferred == AppMode.Computer && hasComputer -> AppMode.Computer
                saved == AppMode.Computer && !hasComputer -> AppMode.Cloud
                saved != null -> saved
                mirror.paired -> AppMode.Computer
                else -> preferred
            }
        }

        fun inviteError(lookup: InviteLookup): PairingError =
            PairingError(
                uiText(Res.string.remote_connect_failed),
                uiText(
                    when (lookup) {
                        InviteLookup.WrongPassword -> Res.string.pair_invite_wrong_password
                        InviteLookup.NotFound -> Res.string.pair_invite_not_found
                        else -> Res.string.pair_invite_unreachable
                    },
                ),
            )

        fun pairingError(reason: PairingFailure): PairingError =
            if (reason == PairingFailure.InvalidCode) {
                PairingError(uiText(Res.string.invalid_pairing_invite), uiText(Res.string.invalid_pairing_invite_hint))
            } else {
                val message =
                    when (reason) {
                        PairingFailure.Rejected -> Res.string.pair_failed_rejected
                        PairingFailure.Unauthorized -> Res.string.pair_failed_unauthorized
                        PairingFailure.InvalidEndpoint -> Res.string.pair_manual_invalid
                        else -> Res.string.pair_failed_unreachable
                    }
                PairingError(uiText(Res.string.remote_connect_failed), uiText(message))
            }
    }
}
