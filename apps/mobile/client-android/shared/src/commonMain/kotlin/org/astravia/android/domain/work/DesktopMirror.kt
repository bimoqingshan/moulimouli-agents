package org.astravia.android.domain.work

import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.astravia.android.data.remote.SessionCache
import org.astravia.android.domain.remote.MAIN_SPACE_ID
import org.astravia.android.domain.remote.QueueAction
import org.astravia.android.domain.remote.QueueRecall
import org.astravia.android.domain.remote.RemoteAgentProfileSummary
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.DesktopSettingsClient
import org.astravia.android.domain.remote.SessionTerminal
import org.astravia.android.domain.remote.SessionDiagnostics
import org.astravia.android.domain.remote.RemoteArchivedSession
import org.astravia.android.domain.remote.BatchCreationResult
import org.astravia.android.domain.remote.BatchOptions
import org.astravia.android.domain.remote.BatchRecovery
import org.astravia.android.domain.remote.RemoteBatchCreateRequest
import org.astravia.android.domain.remote.AutomationStopResult
import org.astravia.android.domain.remote.AutomationChatResult
import org.astravia.android.domain.remote.AutomationPreview
import org.astravia.android.domain.remote.AutomationPreviewResult
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.remote.RemoteAutomationHistory
import org.astravia.android.domain.remote.WorkspaceSaveResult
import org.astravia.android.domain.remote.TranscriptAttachment
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.TeamMembersDraft
import org.astravia.android.domain.remote.TeamChange
import org.astravia.android.domain.remote.RemoteBatchProjectSummary
import org.astravia.android.domain.remote.RemoteFileEntry
import org.astravia.android.domain.remote.RemoteFileInfo
import org.astravia.android.domain.remote.KnowledgeRecordResult
import org.astravia.android.domain.remote.RemoteKnowledgeBase
import org.astravia.android.domain.remote.RemoteKnowledgeEntry
import org.astravia.android.domain.remote.RemoteKnowledgeReadResponse
import org.astravia.android.domain.remote.RemoteMemorySnapshot
import org.astravia.android.domain.remote.RemoteMessageEvent
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.domain.remote.RemoteQuestionAnswer
import org.astravia.android.domain.remote.RemoteResourceItem
import org.astravia.android.domain.remote.RemoteScreenCursor
import org.astravia.android.domain.remote.RemoteScreenStatus
import org.astravia.android.domain.remote.RemoteSessionActivitySnapshot
import org.astravia.android.domain.remote.TimelineHit
import org.astravia.android.domain.remote.TimelinePage
import org.astravia.android.domain.remote.MessageVersion
import org.astravia.android.domain.remote.MessageVersions
import org.astravia.android.domain.remote.MessageVersionAction
import org.astravia.android.domain.remote.MessageVersionResult
import org.astravia.android.domain.remote.RemoteSessionQueue
import org.astravia.android.domain.remote.RemoteSessionSearch
import org.astravia.android.domain.remote.SearchFilters
import org.astravia.android.domain.remote.TagChange
import org.astravia.android.domain.remote.TagCatalog
import org.astravia.android.domain.remote.GoalAction
import org.astravia.android.domain.remote.GoalResult
import org.astravia.android.domain.remote.GoalSnapshot
import org.astravia.android.domain.remote.readGoalSnapshot
import org.astravia.android.domain.remote.RemoteSessionState
import org.astravia.android.domain.remote.RemoteSessionStatus
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.remote.RemoteSpace
import org.astravia.android.domain.remote.RemoteTeamSessionSnapshot
import org.astravia.android.domain.remote.RemoteTeamSessionSummary
import org.astravia.android.domain.remote.RemoteTeamSummary
import org.astravia.android.domain.remote.RemoteTeamMessageMention
import org.astravia.android.domain.remote.RemoteWorkspaceFeaturesApi
import org.astravia.android.domain.pluginviews.PluginAssetCache
import org.astravia.android.domain.pluginviews.PluginAssetChunk
import org.astravia.android.domain.pluginviews.PluginAssetKey
import org.astravia.android.domain.pluginviews.PluginAssetException
import org.astravia.android.domain.pluginviews.PluginAssetSource
import org.astravia.android.domain.pluginviews.PluginCallMethod
import org.astravia.android.domain.pluginviews.PluginView
import org.astravia.android.domain.pluginviews.PluginViewApi
import org.astravia.android.domain.pluginviews.PluginViewSource
import org.astravia.android.domain.pluginviews.PluginViews
import org.astravia.android.domain.pluginviews.RemoteToolCall
import org.astravia.android.domain.remote.TranscriptAction
import org.astravia.android.domain.remote.TranscriptReducer
import org.astravia.android.domain.remote.TranscriptState
import org.astravia.android.domain.remote.connection.NoopRemoteLogger
import org.astravia.android.domain.remote.connection.RemoteRequestException
import org.astravia.android.domain.remote.connection.RemoteLogger
import org.astravia.android.domain.remote.desktopViewerUrl
import org.astravia.android.domain.remote.link.DesktopLink
import org.astravia.android.domain.remote.link.DesktopLinkOptions
import org.astravia.android.domain.remote.link.LinkOfflineException
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.P2pRemoteTransportFactory
import org.astravia.android.domain.remote.link.RemoteTransportFactory
import org.astravia.android.domain.remote.pairing.DesktopRecord
import org.astravia.android.domain.remote.pairing.PairingFlow
import org.astravia.android.domain.remote.pairing.PairingFlowOptions
import org.astravia.android.domain.remote.pairing.PairingPhase
import org.astravia.android.domain.remote.pairing.PairingStore
import org.astravia.android.domain.remote.pairing.SecretStore
import org.astravia.android.domain.remote.pairing.StoredDesktop
import org.astravia.android.domain.remote.protocol.RemoteCrypto
import org.astravia.android.domain.remote.protocol.RemoteErrorCode
import org.astravia.android.domain.remote.protocol.RemoteEvent
import org.astravia.android.domain.remote.protocol.RemoteEventName
import org.astravia.android.domain.remote.ToolCard
import org.astravia.android.domain.remote.ToolCardStatus
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod

@Serializable
enum class ConfirmPolicy {
    @SerialName("major") Major,
    @SerialName("important") Important,
    @SerialName("auto") Auto,
}

@Serializable
data class MirrorPreferences(
    val liveThinking: Boolean = true,
    val haptics: Boolean = true,
    val confirmPolicy: ConfirmPolicy = ConfirmPolicy.Important,
)

/** What the last failed action should tell the user; the screens word it. */
enum class MirrorError {
    AgentUnavailable,
    StaleReference,
    RecalledUnavailable,
    DesktopUpdateRequired,
    NotConnected,
    Unknown,
}

/** Why the phone no longer syncs with the computer whose sessions it still shows. */
@Serializable
enum class UnlinkReason {
    /** Unpaired from the phone's settings. */
    @SerialName("here") UnpairedHere,

    /** The computer removed this phone. */
    @SerialName("computer") UnpairedOnComputer,
}

/** The computer an unpairing left behind, kept so its sessions stay readable across launches. */
@Serializable
private data class UnlinkedDesktop(val desktop: StoredDesktop, val reason: UnlinkReason)

/** The phone's whole view of the paired desktop. */
data class MirrorState(
    val ready: Boolean = false,
    val paired: Boolean = false,
    val desktop: StoredDesktop? = null,
    val link: LinkSnapshot = LinkSnapshot.Offline,
    val sessions: List<RemoteSessionSummary> = emptyList(),
    val sessionsLoaded: Boolean = false,
    val nextSessionsBefore: String? = null,
    val loadingMoreSessions: Boolean = false,
    val updatingQueues: Set<String> = emptySet(),
    /** The desktop's project list, the conversation bucket first; kept across launches. */
    val projects: List<RemoteProjectSummary> = emptyList(),
    /** The desktop's custom workspaces in its order, the main one not included; kept across launches. */
    val spaces: List<RemoteSpace> = emptyList(),
    /** Models each opened session may switch to, fetched on demand. */
    val models: Map<String, List<RemoteModelOption>> = emptyMap(),
    /** Models a new session may start with, kept across launches; see [DesktopMirror.loadNewSessionModels]. */
    val newSessionModels: List<RemoteModelOption> = emptyList(),
    /**
     * The model and level last used on this desktop, to start or switch a session;
     * New Session starts on it. Kept across launches.
     */
    val lastModelChoice: ModelChoice = ModelChoice(),
    val transcripts: Map<String, TranscriptState> = emptyMap(),
    /** Sessions opened by [DesktopMirror.startSession]: the local id the chat opened on → the desktop's id. */
    val startedSessions: Map<String, String> = emptyMap(),
    val startingSessions: Set<String> = emptySet(),
    val preferences: MirrorPreferences = MirrorPreferences(),
    val pairing: PairingPhase = PairingPhase.Idle,
    val lastError: MirrorError? = null,
    /**
     * Set after an unpairing: the phone no longer syncs with [desktop], but everything it
     * had from it stays readable. Pairing with that computer again carries on from there.
     */
    val unlinked: UnlinkReason? = null,
    /**
     * What the desktop said about its screen while the remote screen is open; null
     * otherwise, and from desktops that share it without being asked (ADR-0140).
     */
    val screen: RemoteScreenStatus? = null,
    /** Skills the composer may reference, per project; "" holds the global ones. In memory only. */
    val skillCatalogs: Map<String, SkillCatalog> = emptyMap(),
    /** The desktop's pointer shape while the screen is open; null draws a plain arrow. */
    val screenCursor: RemoteScreenCursor? = null,
    /** The tools whose call row a plugin draws itself, from the desktop that declares it (ADR-0173). In memory only. */
    val pluginViews: PluginViews? = null,
    /** Scheduled tasks loaded from the paired desktop when `link.desktop.automations == true`. */
    val automations: List<RemoteAutomationTask> = emptyList(),
    val automationLoad: AutomationListLoad = AutomationListLoad.Idle,
    val startingAutomations: Set<String> = emptySet(),
    val automationChanges: Long = 0,
    /** Desktop MEMORY.md snapshot loaded on demand. */
    val memory: RemoteMemorySnapshot? = null,
    val loadingMemory: Boolean = false,
    val memoryCwd: String? = null,
    /** Cross-session files aggregated from the paired desktop when `link.desktop.resources == true`. */
    val resources: List<RemoteResourceItem> = emptyList(),
    val loadingResources: Boolean = false,
    /** Knowledge bases loaded from the desktop when `link.desktop.knowledge == true`. */
    val knowledgeProcessing: Boolean = false,
    val knowledgeBases: List<RemoteKnowledgeBase> = emptyList(),
    val loadingKnowledge: Boolean = false,
    /** Agent profiles, teams, and team sessions when `link.desktop.teams == true`. */
    val agentProfiles: List<RemoteAgentProfileSummary> = emptyList(),
    val agentTeams: List<RemoteTeamSummary> = emptyList(),
    val teamSessions: List<RemoteTeamSessionSummary> = emptyList(),
    val loadingTeams: Boolean = false,
    /** Batch task projects when `link.desktop.batchTasks == true`. */
    val batchProjects: List<RemoteBatchProjectSummary> = emptyList(),
    val loadingBatch: Boolean = false,
    /** Archived desktop sessions when `link.desktop.workspaceAdmin == true`. */
    val archivedSessions: List<RemoteArchivedSession> = emptyList(),
    val loadingArchived: Boolean = false,
) {
    val online: Boolean
        get() = link.isUsable

    /** The plugin view for `toolName`, only while the desktop says it serves plugin views. */
    fun pluginViewFor(toolName: String): PluginView? = if (link.desktop?.pluginViews == true) pluginViews?.viewFor(toolName) else null

    /** The plugin views to draw, or null where the desktop does not serve them. */
    val shownPluginViews: PluginViews?
        get() = pluginViews?.takeIf { link.desktop?.pluginViews == true }

    val conversationCwd: String?
        get() = projects.firstOrNull { it.isConversation }?.cwd

    /** The workspaces to list; with no custom workspace nothing about workspaces shows. */
    val workspaces: Workspaces
        get() = if (spaces.isEmpty()) Workspaces.None else Workspaces(spaces)

    /**
     * Where New Session starts from a chat: in its project, or for a conversation in its own
     * workspace (the main one when the desktop no longer has that workspace).
     */
    fun newSessionTarget(session: RemoteSessionSummary?): ProjectScope.Target =
        when {
            session == null -> ProjectScope.Conversations()
            session.projectCwd == conversationCwd -> ProjectScope.Conversations(workspaces.resolve(session.spaceId))
            else -> ProjectScope.Project(session.projectCwd)
        }

    /** The skill list for a prompt in `cwd`: a project's, or the global one. */
    fun skillCatalog(cwd: String?): SkillCatalog = skillCatalogs[skillScope(cwd)] ?: SkillCatalog()

    /** The desktop's display name for a referenced skill, when any list has it. */
    fun skillName(skill: SkillReference): String =
        skillCatalogs.values.firstNotNullOfOrNull { catalog -> catalog.options?.firstOrNull { it.id == skill.id }?.displayName } ?: skill.name

    /** A project's own skills, or "" for the global list: the conversation root has none of its own. */
    fun skillScope(cwd: String?): String = cwd?.takeIf { it.isNotEmpty() && it != conversationCwd } ?: ""

    /** What to call the project at `cwd`: its name on the desktop, else its folder's. */
    fun projectName(cwd: String): String =
        projects.firstOrNull { it.cwd == cwd }?.name
            ?: sessions.firstOrNull { it.projectCwd == cwd }?.projectName
            ?: cwd.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')

    fun count(group: SessionStatusGroup): Int = sessions.count { SessionStatusGroup.of(it.status) == group }

    fun transcript(sessionId: String): TranscriptState = transcripts[sessionId] ?: TranscriptState.Empty

    fun session(sessionId: String): RemoteSessionSummary? {
        sessions.firstOrNull { it.id == sessionId }?.let { return it }
        val chat = transcripts[sessionId] ?: return null
        return chat.openedSession?.copy(status = chat.sessionState.status, pendingPlanReview = chat.sessionState.pendingPlanReview)
    }

    fun canSchedule(chat: RemoteSessionSummary): Boolean =
        paired && online && link.desktop?.automations == true && link.desktop.automationBinding == true &&
            projects.any { chat.allowsAutomation(it.cwd) }

    /** The session's worktree was deleted: the desktop cannot open it any more, so its chat is not shown or fetched. */
    fun worktreeRemoved(sessionId: String): Boolean = session(resolve(sessionId))?.worktree?.removed == true

    /** The desktop's id for a session started with [DesktopMirror.startSession], or `sessionId` itself. */
    fun resolve(sessionId: String): String = startedSessions[sessionId] ?: sessionId

    /** Whether the first prompt of a session started with [DesktopMirror.startSession] is still on its way. */
    fun isStarting(sessionId: String): Boolean = sessionId in startingSessions
}

/** What the mirror needs from the device; tests swap in memory stores and a fake desktop. */
class MirrorPlatform(
    val settings: Settings,
    val secrets: SecretStore,
    val cache: SessionCache,
    val createTransport: RemoteTransportFactory,
    val deviceName: String,
    val now: () -> Long,
    val onTurnEnd: () -> Unit = {},
    /** The phone identity an earlier build stored in its preferences. */
    val legacyIdentitySecret: String? = null,
    val configureLink: (DesktopLinkOptions) -> DesktopLinkOptions = { it },
    val configurePairing: (PairingFlowOptions) -> PairingFlowOptions = { it },
    val logger: RemoteLogger = NoopRemoteLogger,
    val createP2pTransport: P2pRemoteTransportFactory? = null,
    /** Where the desktop's plugin view files are kept (ADR-0173); null shows plugin tool calls as plain cards. */
    val pluginViewsDir: File? = null,
    /** What the plugin view files are written on; tests run it on their own scheduler. */
    val pluginViewsDispatcher: CoroutineDispatcher = Dispatchers.Default,
)

/**
 * The phone's whole state for the paired desktop and every user action on it
 * (port of the iOS `AppModel.swift`). Owns the [DesktopLink]; screens read
 * [state] and call the actions.
 *
 * Everything runs on [scope], which must be confined to one thread (the main
 * thread in the app, the test dispatcher in tests): state is mutated without
 * locks, like the iOS main actor.
 */
class DesktopMirror(
    private val platform: MirrorPlatform,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(MirrorState())
    val state: StateFlow<MirrorState> = _state.asStateFlow()
    val approvals = ApprovalInbox(scope)

    private val pairingStore = PairingStore(platform.settings, platform.secrets)
    private val reducer = TranscriptReducer(platform.now)
    private var deviceId = ""
    private var link: DesktopLink? = null
    private var linkJobs = emptyList<Job>()
    private var desktopKey: String? = null

    private val fileCache = FileContentCache()
    private var fileEditOwner = FileEditOwner()

    /** The view host page's and plugins' files, fetched from the desktop on first use (ADR-0173). */
    private val pluginAssets: PluginAssetCache? =
        platform.pluginViewsDir?.let { dir ->
            PluginAssetCache(
                root = dir,
                dispatcher = platform.pluginViewsDispatcher,
                source = PluginAssetSource { key, offset, length -> fetchPluginAsset(key, offset, length) },
                // A WebRTC data channel drops a message over 256 KiB, as for `file.read`.
                chunkBytes = { RemoteFileReader.chunkBytes(_state.value.link.channel) },
                // A file the desktop no longer has under that revision: its views changed.
                onStale = { scope.launch { refreshPluginViews() } },
                log = { platform.logger.info(it, emptyMap()) },
            )
        }
    private var pluginViewsLoad: Job? = null
    /** Disables plugin.views for desktops that reject the method (e.g. unpatched 0.6.58). */
    private var pluginViewsDisabledForKey: String? = null

    /** Sessions [startSession] just sent their first prompt to; see [openSession]. */
    private val freshSessions = mutableSetOf<String>()
    /** A newer open or branch change invalidates any earlier page still in flight for that chat. */
    private val openingHistory = mutableMapOf<String, Any>()
    private var flow: PairingFlow? = null
    private val transcriptSaves = mutableMapOf<String, Job>()
    private var unsavedSequence: Pair<String, Long>? = null
    private var sequenceSave: Job? = null
    private var active = true

    /** The remote screen is open; the desktop captures only while it is and the app is in front. */
    private var screenOpen = false

    /** The desktop answers `screen.subscribe`, from its last `device.status`. */
    private var desktopScreen = false
    private var newSessionModelsLoad: Deferred<Unit>? = null
    private var recentSync: Job? = null
    private var listRevision = 0L
    private var automationRevision = 0L
    private var memoryRevision = 0L

    /** The link, for the few callers that speak the protocol directly. */
    val currentLink: DesktopLink?
        get() = link

    private inline fun mutate(block: (MirrorState) -> MirrorState) {
        _state.update(block)
    }

    // Lifecycle

    fun start() {
        if (_state.value.ready) return
        pairingStore.load(platform.legacyIdentitySecret)
        deviceId = platform.settings.getStringOrNull(DEVICE_ID_KEY)
            ?: "mobile-${RemoteCrypto.toBase64Url(RemoteCrypto.randomBytes(8))}".also { platform.settings[DEVICE_ID_KEY] = it }
        mutate { it.copy(preferences = decodePreferences(platform.settings.getStringOrNull(PREFERENCES_KEY))) }
        pairingStore.getCurrent()?.let(::attachLink) ?: restoreUnlinked()
        mutate { it.copy(ready = true) }
    }

    /** The app came to the foreground or went to the background. */
    fun setActive(value: Boolean) {
        val wasActive = active
        active = value
        if (!value) saveProgress()
        link?.setForeground(value)
        if (value && !wasActive) {
            link?.refresh()
            approvals.refresh()
            if (_state.value.link.desktop?.automationEvents == true) signalAutomationChange()
        }
        if (screenOpen && value != wasActive) syncScreen()
    }

    /** The remote screen opened or closed: the desktop starts or stops capturing (ADR-0140). */
    fun setScreenOpen(open: Boolean) {
        if (screenOpen == open) return
        screenOpen = open
        syncScreen()
    }

    private fun syncScreen() {
        val current = link ?: return
        val wanted = screenOpen && active
        if (!wanted) mutate { it.copy(screen = null, screenCursor = null) }
        // An older desktop shares the screen whenever the P2P link is up and knows no such request.
        if (!desktopScreen) return
        scope.launch {
            try {
                // `cursor`: this phone draws the pointer itself and wants its shape (ADR-0140).
                val result =
                    current.request(
                        RemoteRequestMethod.ScreenSubscribe,
                        buildJsonObject {
                            put("active", wanted)
                            if (wanted) put("cursor", true)
                        },
                    )
                // A later open or close has its own answer coming.
                if (wanted == (screenOpen && active)) mutate { it.copy(screen = if (wanted) RemoteApi.readScreenStatus(result) else null) }
            } catch (error: Throwable) {
                platform.logger.warn("screen subscription failed", mapOf("active" to wanted, "error" to (error.message ?: "")))
            }
        }
    }

    fun refreshLink() {
        link?.refresh()
    }

    /** The relay's screen-sharing viewer for the paired desktop, when it has a relay. */
    fun viewerUrl(): String? {
        val record = pairingStore.getCurrent() ?: return null
        val relay = record.relayBaseUrl ?: return null
        return desktopViewerUrl(relay, record.pairingId, record.mobileSecret)
    }

    // Pairing

    suspend fun pairWithCode(text: String): Boolean {
        val record = startFlow().pairWithCode(text) ?: return false
        finishPairing(record)
        return true
    }

    /** Pairs with the desktop at `host:port` on the local network, approved on the desktop. */
    suspend fun pairManually(endpoint: String): Boolean {
        val record = startFlow().pairManually(endpoint) ?: return false
        finishPairing(record)
        return true
    }

    fun cancelPairing() {
        flow?.cancel()
        flow = null
        mutate { it.copy(pairing = PairingPhase.Idle) }
    }

    /** Unpairs from the phone's settings: it stops syncing, and keeps what it has. */
    fun unpair() = unlink(UnlinkReason.UnpairedHere)

    /**
     * Ends the pairing, from either side, without taking anything away: the sessions and
     * chats the phone has stay on screen and across launches, read-only. Only the pairing's
     * credentials go. Pairing with the same computer again resumes syncing them.
     */
    private fun unlink(reason: UnlinkReason) {
        val key = desktopKey ?: return
        val desktop = _state.value.desktop
        pluginViewsDisabledForKey = null
        detachLink()
        pairingStore.revoke(key)
        if (desktop != null) {
            platform.settings[UNLINKED_KEY] = json.encodeToString(UnlinkedDesktop.serializer(), UnlinkedDesktop(desktop, reason))
        }
        mutate {
            it.copy(
                paired = false,
                unlinked = reason,
                models = emptyMap(),
                pluginViews = null,
                link = LinkSnapshot.Offline,
            )
        }
    }

    /** At launch without a pairing: the computer an earlier unpairing left, still readable. */
    private fun restoreUnlinked() {
        val saved =
            platform.settings.getStringOrNull(UNLINKED_KEY)
                ?.let { runCatching { json.decodeFromString(UnlinkedDesktop.serializer(), it) }.getOrNull() }
                ?: return
        val key = saved.desktop.desktopIdentityKey
        desktopKey = key
        val cached = platform.cache.loadSessions(key)
        mutate {
            it.copy(
                desktop = saved.desktop,
                unlinked = saved.reason,
                sessions = cached,
                sessionsLoaded = cached.isNotEmpty(),
                projects = loadList(PROJECTS_KEY_PREFIX + key, RemoteProjectSummary.serializer()),
                spaces = loadList(SPACES_KEY_PREFIX + key, RemoteSpace.serializer()),
            )
        }
    }

    private fun startFlow(): PairingFlow {
        flow?.cancel()
        val options =
            PairingFlowOptions(
                identity = pairingStore.getIdentity(),
                deviceId = deviceId,
                deviceName = platform.deviceName,
                createTransport = platform.createTransport,
                onPhase = { phase -> mutate { it.copy(pairing = phase) } },
                now = platform.now,
                logger = platform.logger,
            )
        return PairingFlow(platform.configurePairing(options), scope).also { flow = it }
    }

    private fun finishPairing(record: DesktopRecord) {
        pairingStore.save(record)
        platform.settings.remove(UNLINKED_KEY)
        attachLink(record)
        mutate { it.copy(pairing = PairingPhase.Idle) }
    }

    // Link

    private fun attachLink(record: DesktopRecord) {
        detachLink()
        freshSessions.clear()
        fileCache.clear()
        fileEditOwner = FileEditOwner()
        val key = record.desktopIdentityKey
        desktopKey = key
        val cached = platform.cache.loadSessions(key)
        mutate {
            it.copy(
                paired = true,
                unlinked = null,
                automations = emptyList(),
                batchProjects = emptyList(),
                agentTeams = emptyList(),
                agentProfiles = emptyList(),
                teamSessions = emptyList(),
                nextSessionsBefore = null,
                desktop = record.stored,
                sessions = cached,
                sessionsLoaded = cached.isNotEmpty(),
                projects = loadList(PROJECTS_KEY_PREFIX + key, RemoteProjectSummary.serializer()),
                spaces = loadList(SPACES_KEY_PREFIX + key, RemoteSpace.serializer()),
                models = emptyMap(),
                newSessionModels = loadList(MODELS_KEY_PREFIX + key, RemoteModelOption.serializer()),
                lastModelChoice =
                    platform.settings.getStringOrNull(LAST_MODEL_KEY_PREFIX + key)
                        ?.let { runCatching { json.decodeFromString(ModelChoice.serializer(), it) }.getOrNull() }
                        ?: ModelChoice(),
                transcripts = emptyMap(),
                skillCatalogs = emptyMap(),
                pluginViews = null,
                link = LinkSnapshot.Offline,
            )
        }
        keepPluginFilesOf(key)
        startLink(record)
    }

    /** Opens the link to `record`'s desktop; what the phone shows of it is left as it is. */
    private fun startLink(record: DesktopRecord) {
        val key = record.desktopIdentityKey
        val options =
            DesktopLinkOptions(
                desktop = record,
                identity = pairingStore.getIdentity(),
                deviceId = deviceId,
                deviceName = platform.deviceName,
                createTransport = platform.createTransport,
                createP2pTransport = platform.createP2pTransport,
                p2pTarget = record.relayBaseUrl?.let { desktopViewerUrl(it, record.pairingId, record.mobileSecret) },
                now = platform.now,
                onSequence = { sequence -> keepSequence(key, sequence) },
                onLanEndpoints = { endpoints -> pairingStore.update(key) { it.copy(lanEndpoints = endpoints) } },
                logger = platform.logger,
            )
        val next = DesktopLink(platform.configureLink(options), scope)
        link = next
        linkJobs =
            listOf(
                scope.launch {
                    next.snapshot.collect { snapshot ->
                        // Unpair nulls [link] before the socket stops. A late "connecting"
                        // frame from that stop must not put the page back into connecting.
                        if (link !== next) return@collect
                        val wasOnline = _state.value.link.isUsable
                        mutate { it.copy(link = snapshot) }
                        approvals.connect(next, snapshot)
                        if (!wasOnline && snapshot.isUsable) scope.launch { refreshSessions() }
                    }
                },
                scope.launch { next.events.collect(::handleEvent) },
            )
        next.setForeground(active)
        next.start()
    }

    /**
     * Remembers the last event seen, for a relaunch to resume from. A streaming reply is
     * hundreds of events, and saving the pairing for each one kept the main thread busy
     * and made leaving the app wait for every write; it is saved at most every couple of
     * seconds, and at once when the app leaves the screen. A relaunch that resumes a little
     * early only sees a few events again, which are dropped as duplicates.
     */
    private fun keepSequence(key: String, sequence: Long) {
        unsavedSequence = key to sequence
        if (sequenceSave?.isActive == true) return
        sequenceSave =
            scope.launch {
                delay(SEQUENCE_SAVE_DELAY_MS)
                sequenceSave = null
                saveProgress()
            }
    }

    /** Saves where the phone got to in the desktop's events now, as the app leaves the screen. */
    fun saveProgress() {
        sequenceSave?.cancel()
        sequenceSave = null
        val (key, sequence) = unsavedSequence ?: return
        unsavedSequence = null
        pairingStore.update(key) { it.copy(lastEventSequence = sequence, lastSeenAt = platform.now()) }
    }

    private fun detachLink() {
        approvals.reset()
        saveProgress()
        linkJobs.forEach(Job::cancel)
        linkJobs = emptyList()
        val stopping = link
        openingHistory.clear()
        listRevision++
        memoryRevision++
        mutate { state ->
            state.copy(
                loadingMoreSessions = false,
                loadingTeams = false,
                loadingBatch = false,
                automationLoad = AutomationListLoad.Idle,
                startingAutomations = emptySet(),
                updatingQueues = emptySet(),
                transcripts = state.transcripts.mapValues { (_, t) -> t.copy(loadingOlder = false) },
                memory = null,
                memoryCwd = null,
                loadingMemory = false,
            )
        }
        link = null
        stopping?.stop()
    }

    /**
     * The desktop moved access away from home to another relay, and says so before it
     * switches: remember the new address and reconnect with it, keeping the chats as
     * they are, so the phone is not left calling a relay the desktop no longer uses.
     */
    private fun followRelay(relay: String?) {
        if (relay == null) return
        val record = pairingStore.getCurrent() ?: return
        if (record.desktopIdentityKey != desktopKey || record.relayBaseUrl == relay) return
        pairingStore.update(record.desktopIdentityKey) { it.copy(relayBaseUrl = relay) }
        platform.logger.info("desktop moved to another relay", emptyMap())
        // Not from inside the event collection that detaching the link cancels.
        scope.launch {
            val moved = pairingStore.getCurrent()?.takeIf { it.desktopIdentityKey == desktopKey } ?: return@launch
            detachLink()
            mutate { it.copy(desktop = moved.stored) }
            startLink(moved)
        }
    }

    private fun requireLink(): DesktopLink = link ?: throw LinkOfflineException()

    private fun reportError(error: Throwable) {
        if (error is CancellationException) throw error
        platform.logger.warn("desktop action failed", mapOf("error" to error::class.simpleName))
        val failure =
            when (error) {
                is LinkOfflineException -> MirrorError.NotConnected
                is DesktopUpdateRequired -> MirrorError.DesktopUpdateRequired
                is SessionAgentUnavailable -> MirrorError.AgentUnavailable
                is RecalledDraftUnavailable -> MirrorError.RecalledUnavailable
                is RemoteRequestException -> if (error.remoteError.code == RemoteErrorCode.FileChanged) MirrorError.StaleReference else MirrorError.Unknown
                else -> MirrorError.Unknown
            }
        mutate { it.copy(lastError = failure) }
    }

    // Events

    private fun dispatch(sessionId: String, action: TranscriptAction) {
        val next = reducer.reduce(_state.value.transcript(sessionId), action)
        mutate { it.copy(transcripts = it.transcripts + (sessionId to next)) }
        scheduleTranscriptSave(sessionId, next)
    }

    private fun scheduleTranscriptSave(sessionId: String, transcript: TranscriptState) {
        val key = desktopKey ?: return
        if (transcript.stale || !transcript.loaded) return
        transcriptSaves[sessionId]?.cancel()
        transcriptSaves[sessionId] =
            scope.launch {
                delay(TRANSCRIPT_SAVE_DELAY_MS)
                transcriptSaves.remove(sessionId)
                platform.cache.saveTranscript(key, sessionId, transcript.items)
            }
    }

    private fun patchSession(sessionId: String, patch: (RemoteSessionSummary) -> RemoteSessionSummary) {
        mutate { state -> state.copy(sessions = state.sessions.map { if (it.id == sessionId) patch(it) else it }) }
    }

    private fun handleEvent(event: RemoteEvent) {
        val sessionId = event.sessionId
        when (event.name) {
            RemoteEventName.DeviceRevoked -> onRevoked()
            RemoteEventName.AutomationChanged -> if (active && _state.value.link.desktop?.automationEvents == true) signalAutomationChange()
            RemoteEventName.DeviceStatus -> {
                val status = RemoteApi.readDeviceStatus(event.payload)
                if (active && status?.automationEvents == true) signalAutomationChange()
                followRelay(status?.relayBaseUrl)
                desktopScreen = status?.screen == true
                // Sent on every connection, so the views are asked for again after a reconnect.
                if (status?.pluginViews == true) refreshPluginViews() else if (status != null) applyPluginViews(null)
                // Sent on every connection: a desktop that lost the phone for a moment forgot it was watching.
                if (screenOpen && active) syncScreen()
            }
            RemoteEventName.ScreenStatus ->
                if (screenOpen && active) mutate { it.copy(screen = RemoteApi.readScreenStatus(event.payload) ?: it.screen) }
            RemoteEventName.ScreenCursor ->
                if (screenOpen && active) RemoteApi.readScreenCursor(event.payload)?.let { cursor -> mutate { it.copy(screenCursor = cursor) } }
            RemoteEventName.PluginViews -> if (_state.value.link.desktop?.pluginViews == true) applyPluginViews(PluginViewApi.readViews(event.payload))
            RemoteEventName.SessionList -> {
                listRevision++
                keepSessions(RemoteApi.readSessionSummaries(event.payload), RemoteApi.hasMore(event.payload))
            }
            RemoteEventName.SessionState -> {
                if (sessionId == null) return
                if ((event.payload as? JsonObject)?.get("historyChanged") == JsonPrimitive(true)) {
                    val opening = openingHistory.remove(sessionId) != null
                    transcriptSaves.remove(sessionId)?.cancel()
                    if (opening || _state.value.transcript(sessionId).loaded) {
                        dispatch(sessionId, TranscriptAction.Resync)
                        scope.launch { openSession(sessionId) }
                    }
                }
                if (state.value.link.desktop?.goalMode == true) {
                    readGoalSnapshot((event.payload as? JsonObject)?.get("goal"))?.let { updateGoal(sessionId, it, changed = true) }
                }
                dispatch(sessionId, TranscriptAction.State(RemoteApi.readSessionState(event.payload)))
                // The reducer keeps a pending question over a plain "running"; the list follows it.
                val current = _state.value.transcript(sessionId).sessionState
                patchSession(sessionId) {
                    it.copy(status = current.status, pendingPlanReview = current.pendingPlanReview, updatedAt = platform.now())
                }
            }
            RemoteEventName.SessionMessage -> {
                if (sessionId == null) return
                val message = RemoteApi.readMessageEvent(event.payload, platform.now) ?: return
                if (message is RemoteMessageEvent.ThinkingDelta && !_state.value.preferences.liveThinking) return
                dispatch(sessionId, TranscriptAction.Message(message))
                if (message is RemoteMessageEvent.TurnEnd && _state.value.preferences.haptics && active) platform.onTurnEnd()
                if (message is RemoteMessageEvent.User) patchSession(sessionId) { it.copy(preview = message.text, updatedAt = message.at) }
            }
            RemoteEventName.SessionTool -> {
                if (sessionId == null) return
                val tool = RemoteApi.readToolEvent(event.payload) ?: return
                dispatch(sessionId, TranscriptAction.Tool(tool))
            }
            RemoteEventName.SessionInput -> {
                if (sessionId == null) return
                val payload = event.payload as? JsonObject ?: return
                when (payload.string("kind")) {
                    "question" -> {
                        val request = RemoteApi.readQuestionRequest(payload["request"]) ?: return
                        dispatch(sessionId, TranscriptAction.Question(request))
                        patchSession(sessionId) { it.copy(status = RemoteSessionStatus.WaitingInput, updatedAt = platform.now()) }
                    }
                    "resolved" -> {
                        val requestId = payload.string("requestId") ?: return
                        dispatch(sessionId, TranscriptAction.QuestionResolved(requestId))
                    }
                }
            }
            RemoteEventName.SessionResync -> {
                approvals.refresh()
                mutate { state -> state.copy(transcripts = state.transcripts.mapValues { (_, value) -> reducer.reduce(value, TranscriptAction.Resync) }) }
                scope.launch { refreshSessions() }
            }
            else -> Unit
        }
    }

    /** The computer removed this phone: it stops syncing, and keeps what it has. */
    private fun onRevoked() {
        // Detaching the link cancels the collector delivering this event, so it runs apart.
        scope.launch { unlink(UnlinkReason.UnpairedOnComputer) }
    }

    // Actions

    /** Search is scoped to the computer shown when the debounce started. Errors stay inline with local matches. */
    suspend fun searchSessions(query: String, desktopId: String, filters: SearchFilters = SearchFilters(), before: String? = null): RemoteSessionSearch? {
        val current = link ?: return null
        if (_state.value.searchDesktopId != desktopId) return null
        val caps = _state.value.link.desktop
        if ((filters.active || before != null) && caps?.advancedSearch != true) return null
        if (filters.tagId != null && caps?.sessionTags != true) return null
        val payload = RemoteSessionSearch.request(query, filters, before) ?: return null
        return try {
            val result = current.request(RemoteRequestMethod.SessionSearch, payload)
            if (current === link && _state.value.searchDesktopId == desktopId) RemoteApi.readSessionSearch(result) else null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun diagnostics(sessionId: String): SessionDiagnostics? {
        val owner = link ?: return null
        fun available() = owner === link && state.value.paired && state.value.online &&
            state.value.link.desktop?.sessionDiagnostics == true
        if (!available()) return null
        return try {
            val reply = owner.request(RemoteRequestMethod.SessionDiagnostics, buildJsonObject {}, state.value.resolve(sessionId))
            if (!available()) return null
            SessionDiagnostics.read(reply)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    fun terminal(sessionId: String): SessionTerminal? {
        val owner = link ?: return null
        val id = state.value.resolve(sessionId)
        val since = owner.snapshot.value.onlineSince
        fun available(): Boolean = owner === link && state.value.paired && owner.snapshot.value.let {
            it.isUsable && it.onlineSince == since && it.desktop?.canOpenTerminal == true
        }
        if (!available()) return null
        return SessionTerminal(scope) { payload ->
            if (!available()) return@SessionTerminal null
            val method = RemoteRequestMethod.SessionTerminal
            val response = if (payload["action"] == JsonPrimitive("open")) owner.request(method, payload, id, 120_000)
            else owner.request(method, payload, id)
            response.takeIf { available() }
        }
    }

    fun desktopSettings(): DesktopSettingsClient {
        val owner = state.value.desktop
        return DesktopSettingsClient { method, payload ->
            val current = link ?: return@DesktopSettingsClient null
            fun available(): Boolean {
                val snapshot = state.value
                val status = snapshot.link.desktop ?: return false
                if (owner == null || current !== link || !snapshot.paired || !snapshot.online ||
                    snapshot.desktop?.desktopIdentityKey != owner.desktopIdentityKey || snapshot.desktop.pairingId != owner.pairingId
                ) return false
                return when (method) {
                    RemoteRequestMethod.KnowledgeSettings -> status.knowledge && status.knowledgeSettings == true
                    RemoteRequestMethod.AutomationNotifications -> status.automations && status.automationNotifications == true
                    RemoteRequestMethod.DesktopIntegrations -> status.desktopIntegrations == true
                    RemoteRequestMethod.DesktopSsh -> status.canManageSsh
                    else -> false
                }
            }
            if (!available()) return@DesktopSettingsClient null
            val action = (payload["action"] as? JsonPrimitive)?.content
            val response = if (action == "list" || action == "get" && method == RemoteRequestMethod.KnowledgeSettings) current.request(method, payload)
            else current.request(method, payload, timeoutMs = 120_000)
            response.takeIf { available() }
        }
    }

    suspend fun sessionTags(desktopId: String, sessionId: String?, change: TagChange): TagCatalog? {
        val current = link ?: return null
        fun available() = current === link && _state.value.online && _state.value.desktop?.desktopIdentityKey == desktopId &&
            _state.value.link.desktop?.sessionTags == true
        if (!available()) return null
        return try {
            val result = current.request(RemoteRequestMethod.SessionTags, change.payload(), sessionId)
            if (available()) TagCatalog.read(result) else null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    suspend fun refreshSessions() = refreshSessions(reloadOlder = false)

    suspend fun refreshSessions(reloadOlder: Boolean) {
        val current = link ?: return
        val revision = ++listRevision
        val target = if (reloadOlder) _state.value.sessions.size else 0
        try {
            val window = readSessionWindow(target) { before ->
                val result = current.request(RemoteRequestMethod.SessionList, sessionListPayload(before))
                result.takeIf { current === link && revision == listRevision }
            }
            if (current !== link) return
            if (window != null) keepSessions(window.rows, window.hasMore, preserveOlder = !reloadOlder)
            val list = _state.value.sessions
            // Ready before New Session opens. Only when it is cheap or there is nothing yet:
            // borrowing a session that is not open makes the desktop load it.
            if (_state.value.newSessionModels.isEmpty() || list.any { it.live }) scope.launch { loadNewSessionModels() }
            launchRecentSync()
            refreshProjects()
        } catch (_: LinkOfflineException) {
            // Offline: what was loaded or cached stays on screen.
        } catch (error: Throwable) {
            if (current === link && revision == listRevision) reportError(error)
        }
    }

    private fun launchRecentSync() {
        if (recentSync?.isActive == true) return
        recentSync = scope.launch { syncRecent() }
    }

    /**
     * Keeps the whole chat of the most recent sessions on the phone, not only those opened
     * here, so they read in full offline and after an unpairing. Runs in the background once
     * the list is fresh, one session at a time, and fetches a session again only after it
     * changed on the desktop. `session.history` reads the saved chat without loading the
     * session on the desktop. Sessions still at work wait for their turn to end; one on
     * screen keeps its own copy up to date.
     */
    private suspend fun syncRecent() {
        val key = desktopKey ?: return
        val syncedKey = SYNCED_KEY_PREFIX + key
        val synced =
            platform.settings.getStringOrNull(syncedKey)
                ?.let { runCatching { json.decodeFromString(syncedSerializer, it) }.getOrNull() }
                .orEmpty()
                .toMutableMap()
        val due =
            _state.value.sessions
                .sortedByDescending { it.updatedAt }
                .take(RECENT_SYNC_LIMIT)
                .filter { session ->
                    SessionStatusGroup.of(session.status) != SessionStatusGroup.Processing &&
                        session.status != RemoteSessionStatus.WaitingInput &&
                        synced[session.id] != session.updatedAt &&
                        _state.value.transcripts[session.id]?.let { it.loaded && !it.stale } != true
                }
        for (session in due) {
            if (desktopKey != key) return
            try {
                val history = requireLink().request(RemoteRequestMethod.SessionHistory, sessionId = session.id)
                val entries = RemoteApi.readTranscriptEntries(history)
                val state = RemoteApi.readSessionState((history as? JsonObject)?.get("state"))
                val items = reducer.reduce(TranscriptState.Empty, TranscriptAction.History(entries, state)).items
                if (desktopKey != key) return
                platform.cache.saveTranscript(key, session.id, items)
                synced[session.id] = session.updatedAt
            } catch (error: CancellationException) {
                throw error
            } catch (_: LinkOfflineException) {
                break
            } catch (error: Throwable) {
                // One session that cannot be read does not stop the others.
                platform.logger.info("recent session sync skipped", mapOf("error" to error::class.simpleName))
            }
        }
        // Only sessions still listed are remembered, so the record does not grow forever.
        val listed = _state.value.sessions.mapTo(HashSet()) { it.id }
        platform.settings[syncedKey] = json.encodeToString(syncedSerializer, synced.filterKeys { it in listed })
    }

    suspend fun refreshProjects() {
        try {
            val result = requireLink().request(RemoteRequestMethod.ProjectList)
            val list = RemoteApi.readProjectSummaries(result)
            if (list.isEmpty()) return
            val spaces = RemoteApi.readSpaces(result)
            mutate { it.copy(projects = list, spaces = spaces) }
            desktopKey?.let {
                saveList(PROJECTS_KEY_PREFIX + it, RemoteProjectSummary.serializer(), list)
                saveList(SPACES_KEY_PREFIX + it, RemoteSpace.serializer(), spaces)
            }
        } catch (_: LinkOfflineException) {
            // Offline: what was loaded or cached stays on screen.
        } catch (error: Throwable) {
            reportError(error)
        }
    }

    /**
     * Fetches the session's history, except right after [startSession]: the desktop
     * accepts a prompt before its agent records it, so history taken then lacks the
     * prompt and would wipe it off the chat. The chat already has everything then.
     */
    suspend fun openSession(sessionId: String) {
        if (_state.value.worktreeRemoved(sessionId)) return
        val ticket = Any()
        openingHistory[sessionId] = ticket
        fun currentRead() = openingHistory[sessionId] === ticket
        val fresh = freshSessions.remove(sessionId) && _state.value.transcripts[sessionId]?.stale == false
        val key = desktopKey
        try {
            // A cached transcript can fill an unopened chat, but belongs to the previous branch after an invalidation.
            val existing = _state.value.transcript(sessionId)
            if (!existing.loaded && !existing.stale && key != null) {
                platform.cache.loadTranscript(key, sessionId)?.let { cached ->
                    if (!currentRead()) return
                    val restored = existing.copy(items = cached, loaded = true, stale = true)
                    mutate { it.copy(transcripts = it.transcripts + (sessionId to restored)) }
                }
            }
            if (!currentRead()) return
            val current = requireLink()
            val queueRevision = _state.value.transcript(sessionId).queueRevision
            val opened = current.request(RemoteRequestMethod.SessionOpen, sessionId = sessionId) as? JsonObject
            if (!currentRead()) return
            val initial = RemoteApi.readSessionState(opened?.get("state"))
            if (state.value.link.desktop?.goalMode == true) scope.launch {
                if (current === link) sessionGoal(sessionId, GoalAction.Read)
            }
            if (fresh) {
                if (initial.queue != null && queueRevision == _state.value.transcript(sessionId).queueRevision) {
                    dispatch(sessionId, TranscriptAction.Queue(initial.queue))
                }
                patchSession(sessionId) { it.copy(live = true) }
                return
            }
            val history = current.request(RemoteRequestMethod.SessionHistory, buildJsonObject { put("limit", HISTORY_LIMIT) }, sessionId)
            if (!currentRead()) return
            val entries = RemoteApi.readTranscriptEntries(history)
            val snapshot = (history as? JsonObject)?.get("state")?.let(RemoteApi::readSessionState) ?: initial
            val sessionState = snapshot.copy(
                queue = if (queueRevision == _state.value.transcript(sessionId).queueRevision) snapshot.queue ?: initial.queue else null,
            )
            val summary = RemoteApi.readSessionSummary(opened?.get("session"))?.takeIf { it.id == sessionId }
            dispatch(sessionId, TranscriptAction.History(entries, sessionState, RemoteApi.hasMore(history), summary))
            patchSession(sessionId) { it.copy(status = sessionState.status, pendingPlanReview = sessionState.pendingPlanReview, live = true) }
        } catch (_: LinkOfflineException) {
            // Offline: what was loaded or cached stays on screen.
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (currentRead()) reportError(error)
        } finally {
            if (currentRead()) openingHistory.remove(sessionId)
        }
    }

    suspend fun loadOlderHistory(sessionId: String) {
        val current = link ?: return
        val transcript = _state.value.transcript(sessionId)
        val before = transcript.olderBefore ?: return
        if (transcript.loadingOlder || transcript.stale || !_state.value.online) return
        fun loading(value: Boolean) {
            mutate { state ->
                val latest = state.transcripts[sessionId] ?: return@mutate state
                state.copy(transcripts = state.transcripts + (sessionId to latest.copy(loadingOlder = value)))
            }
        }
        loading(true)
        try {
            val payload = buildJsonObject { put("limit", HISTORY_LIMIT); put("before", before) }
            val page = current.request(RemoteRequestMethod.SessionHistory, payload, sessionId)
            if (current === link && _state.value.transcript(sessionId).loadingOlder) {
                dispatch(sessionId, TranscriptAction.Older(before, RemoteApi.readTranscriptEntries(page), RemoteApi.hasMore(page)))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (current === link) reportError(error)
        } finally {
            if (current === link) loading(false)
        }
    }

    // Files (ADR-0139)

    private fun requireFiles(): DesktopLink {
        val current = requireLink()
        if (_state.value.link.desktop?.fileRead != true) throw FileViewException(FileViewError.UnsupportedDesktop)
        return current
    }

    /** A folder inside the session's working directory; "" is the directory itself. Throws [FileViewException]. */
    suspend fun listFiles(sessionId: String, path: String): List<RemoteFileEntry> =
        fileRequest {
            val payload = if (path.isEmpty()) null else buildJsonObject { put("path", path) }
            RemoteApi.readFileEntries(requireFiles().request(RemoteRequestMethod.FileList, payload, sessionId))
                .sortedWith(compareBy<RemoteFileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
        }

    /** What `href` (a link as the assistant wrote it, or a listed path) points at. Throws [FileViewException]. */
    suspend fun statFile(sessionId: String, href: String): RemoteFileInfo =
        fileRequest {
            RemoteApi.readFileInfo(requireFiles().request(RemoteRequestMethod.FileStat, buildJsonObject { put("path", href) }, sessionId))
                ?: throw FileViewException(FileViewError.Failed)
        }

    /** The whole file, from this launch's cache while it is unchanged. Throws [FileViewException]. */
    suspend fun readFile(sessionId: String, info: RemoteFileInfo): FileContent =
        fileRequest {
            if (info.isDirectory) throw FileViewException(FileViewError.NotAFile)
            // Not judged by `info.size`: the desktop scales a large photo down to fit, so only
            // the size of what it sends, in the first chunk, says whether it is too large.
            fileCache.get(sessionId, info)?.let { return@fileRequest it }
            val current = requireFiles()
            val revision = fileCache.revision
            RemoteFileReader.read(info.path, { RemoteFileReader.chunkBytes(_state.value.link.channel) }) { payload ->
                current.request(RemoteRequestMethod.FileRead, payload, sessionId)
            }.also {
                if (current !== link) throw LinkOfflineException()
                if (fileCache.revision == revision) fileCache.put(sessionId, info, it)
            }
        }

    suspend fun manageFile(sessionId: String, command: FileCommand): FileManagementResult {
        val current = link ?: return FileManagementResult.Problem.Permission
        if (!state.value.online || state.value.link.desktop?.fileManagement != true || sessionId.isBlank()) {
            return FileManagementResult.Problem.Permission
        }
        val owner = fileEditOwner
        val payload = FileManagement.request(owner, sessionId, command) ?: return FileManagementResult.Problem.Unavailable
        val failed = when (command) {
            is FileCommand.Inspect -> FileManagementResult.Problem.ReadFailed
            is FileCommand.Trash -> FileManagementResult.Problem.TrashFailed
            else -> FileManagementResult.Problem.Failed
        }
        return try {
            val receipt = current.request(RemoteRequestMethod.FileManage, payload, sessionId)
            if (link !== current) return failed
            FileManagement.read(owner, sessionId, command, receipt)
        } catch (error: CancellationException) {
            throw error
        } catch (error: RemoteRequestException) {
            when (error.remoteError.code) {
                RemoteErrorCode.Forbidden, RemoteErrorCode.InvalidFrame -> FileManagementResult.Problem.Unavailable
                RemoteErrorCode.FileChanged, RemoteErrorCode.NotFound -> FileManagementResult.Problem.Conflict
                else -> failed
            }
        } catch (_: Exception) {
            failed
        } finally {
            if (command !is FileCommand.Inspect && owner === fileEditOwner) fileCache.clear()
        }
    }

    suspend fun editFile(sessionId: String, path: String): FileEditSnapshot =
        fileRequest {
            val current = requireFileChanges(sessionId)
            val owner = fileEditOwner
            val result = current.request(RemoteRequestMethod.FileEdit, FileChanges.editPayload(path), sessionId)
            if (current !== link) throw LinkOfflineException()
            FileChanges.snapshot(result, owner, sessionId, path).also { fileCache.invalidate(path) }
        }

    suspend fun saveFile(sessionId: String, snapshot: FileEditSnapshot, text: String): String =
        fileRequest {
            val current = requireFileChanges(sessionId)
            val payload = FileChanges.savePayload(fileEditOwner, sessionId, snapshot, text)
            try {
                val result = current.request(RemoteRequestMethod.FileSave, payload, sessionId)
                if (current !== link) throw LinkOfflineException()
                FileChanges.version(result)
            } catch (error: RemoteRequestException) {
                if (error.remoteError.code == RemoteErrorCode.FileChanged) throw FileViewException(FileViewError.Changed)
                throw error
            } finally {
                // A conflict or lost reply also means stat's size and mtime may describe a stale copy.
                if (current === link) fileCache.invalidate(snapshot.path)
            }
        }

    suspend fun fetchGitDiff(sessionId: String, path: String): GitFileDiff =
        fileRequest {
            val current = requireFileChanges(sessionId, diff = true)
            val result = current.request(RemoteRequestMethod.ProjectGitDiff, FileChanges.diffPayload(path), sessionId)
            if (current !== link) throw LinkOfflineException()
            FileChanges.diff(result, path)
        }

    private fun requireFileChanges(sessionId: String, diff: Boolean = false): DesktopLink {
        if (sessionId.isBlank()) throw FileViewException(FileViewError.Forbidden)
        val current = requireLink()
        val state = _state.value
        if (!state.online) throw LinkOfflineException()
        val desktop = state.link.desktop
        val supported = if (diff) desktop?.gitDiff else desktop?.fileWrite
        if (supported != true) throw FileViewException(FileViewError.UnsupportedDesktop)
        return current
    }

    private inline fun <T> fileRequest(block: () -> T): T =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            throw error as? FileViewException ?: FileViewException(FileViewError.from(error))
        }

    // Plugin views (ADR-0173)

    /** Asks the desktop which tools plugins draw, unless that is already being asked. */
    private fun refreshPluginViews() {
        val key = desktopKey
        if (pluginAssets == null || pluginViewsLoad?.isActive == true || (key != null && pluginViewsDisabledForKey == key)) return
        val current = link ?: return
        pluginViewsLoad =
            scope.launch {
                try {
                    applyPluginViews(PluginViewApi.readViews(current.request(RemoteRequestMethod.PluginViews)), fromLoad = true)
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    val code = (error as? RemoteRequestException)?.remoteError?.code
                    if (code == RemoteErrorCode.TransportClosed || code == RemoteErrorCode.InvalidFrame) {
                        pluginViewsDisabledForKey = key
                    }
                    platform.logger.info("plugin.views failed", mapOf("error" to error::class.simpleName, "code" to code?.name))
                }
            }
    }

    /** What the desktop lists now; files of builds and revisions it no longer lists are deleted. */
    private fun applyPluginViews(views: PluginViews?, fromLoad: Boolean = false) {
        if (!fromLoad) pluginViewsLoad?.cancel()
        if (pluginAssets == null || _state.value.pluginViews == views) return
        mutate { it.copy(pluginViews = views) }
        if (views != null) {
            scope.launch { pluginAssets.retain(views.hostVersion, views.views.map { it.plugin.id to it.plugin.revision }.toSet()) }
        }
    }

    /** Files cached from another computer say nothing about this one's plugins. */
    private fun keepPluginFilesOf(desktopKey: String) {
        if (pluginAssets == null || platform.settings.getStringOrNull(PLUGIN_FILES_OWNER_KEY) == desktopKey) return
        platform.settings[PLUGIN_FILES_OWNER_KEY] = desktopKey
        scope.launch { pluginAssets.clear() }
    }

    private suspend fun fetchPluginAsset(key: PluginAssetKey, offset: Long, length: Int?): PluginAssetChunk {
        // The link is used from [scope] only; the cache calls from its own threads. The failure is
        // carried out as a value so that it ends this request, not the scope it runs in.
        val outcome =
            scope.async {
                try {
                    Result.success(
                        PluginViewApi.readAssetChunk(
                            requireLink().request(RemoteRequestMethod.PluginAsset, PluginViewApi.assetPayload(key, offset, length)),
                        ) ?: throw PluginAssetException(PluginAssetException.Kind.Failed, "unreadable chunk"),
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: RemoteRequestException) {
                    Result.failure(
                        PluginAssetException(
                            when (error.remoteError.code) {
                                RemoteErrorCode.FileChanged -> PluginAssetException.Kind.Stale
                                RemoteErrorCode.NotFound, RemoteErrorCode.Forbidden, RemoteErrorCode.InvalidFrame -> PluginAssetException.Kind.NotFound
                                else -> PluginAssetException.Kind.Failed
                            },
                            error.message,
                            error,
                        ),
                    )
                } catch (error: LinkOfflineException) {
                    Result.failure(PluginAssetException(PluginAssetException.Kind.Failed, "offline", error))
                } catch (error: PluginAssetException) {
                    Result.failure(error)
                }
            }.await()
        return outcome.getOrThrow()
    }

    /** What the plugin view cards of `sessionId` need; null where the phone keeps no plugin files. */
    fun pluginViewSource(sessionId: String): PluginViewSource? {
        val assets = pluginAssets ?: return null
        return object : PluginViewSource {
            override val assets: PluginAssetCache = assets

            override suspend fun toolCall(toolCallId: String): RemoteToolCall =
                PluginViewApi.readToolCall(
                    requireLink().request(RemoteRequestMethod.ToolCall, PluginViewApi.toolCallPayload(toolCallId), _state.value.resolve(sessionId)),
                ) ?: throw IllegalStateException("tool.call returned no call")

            override suspend fun call(pluginId: String, method: PluginCallMethod, args: List<JsonElement>): JsonElement =
                PluginViewApi.readCallResult(requireLink().request(RemoteRequestMethod.PluginCall, PluginViewApi.callPayload(pluginId, method, args)))

            // The message goes out as the phone user's own, to the session the card is in.
            override suspend fun sendPrompt(text: String): Boolean = this@DesktopMirror.sendPrompt(_state.value.resolve(sessionId), text) != null

            override fun notify(message: String, variant: String?) {
                platform.logger.info("plugin view notice", mapOf("variant" to (variant ?: "info")))
            }
        }
    }

    /**
     * Fetches the skills a prompt in `cwd` may reference; the last list stays on screen
     * meanwhile. `cwd` is a project, or null or the conversation root for the global ones.
     */
    suspend fun loadSkills(cwd: String?) {
        val scope = _state.value.skillScope(cwd)
        if (_state.value.skillCatalogs[scope]?.loading == true) return
        mutate { it.copy(skillCatalogs = it.skillCatalogs + (scope to (it.skillCatalogs[scope] ?: SkillCatalog()).copy(loading = true, failed = false))) }
        try {
            val payload = if (scope.isEmpty()) null else buildJsonObject { put("cwd", scope) }
            val options = RemoteApi.readSkillOptions(requireLink().request(RemoteRequestMethod.SkillList, payload))
            mutate { it.copy(skillCatalogs = it.skillCatalogs + (scope to SkillCatalog(options))) }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            mutate { it.copy(skillCatalogs = it.skillCatalogs + (scope to (it.skillCatalogs[scope] ?: SkillCatalog()).copy(loading = false, failed = true))) }
            platform.logger.info("skill.list failed", mapOf("error" to error::class.simpleName))
        }
    }

    suspend fun loadModels(sessionId: String) {
        try {
            val options = RemoteApi.readModelOptions(requireLink().request(RemoteRequestMethod.ModelList, sessionId = sessionId))
            mutate { it.copy(models = it.models + (sessionId to options)) }
            // Every session reads the same registry, so any list also serves New Session.
            if (options.isNotEmpty()) keepNewSessionModels(options)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // An older desktop does not know `model.list`; the title then just shows the model.
            platform.logger.info("model.list unavailable", mapOf("error" to error::class.simpleName))
        }
    }

    /**
     * The desktop lists models per session and every session reads the same
     * registry, so a new session borrows another one's list. A session the desktop
     * already has open answers at once; any other one is loaded from disk first,
     * which takes seconds, so an open one is preferred and the last list is kept
     * for the next launch. Concurrent calls share one request.
     */
    suspend fun loadNewSessionModels() {
        newSessionModelsLoad?.let { return it.await() }
        val load =
            scope.async {
                val sessions = _state.value.sessions
                val donor = sessions.filter { it.live }.maxByOrNull { it.updatedAt } ?: sessions.maxByOrNull { it.updatedAt }
                if (donor != null) loadModels(donor.id)
            }
        newSessionModelsLoad = load
        try {
            load.await()
        } finally {
            if (newSessionModelsLoad === load) newSessionModelsLoad = null
        }
    }

    private fun keepNewSessionModels(options: List<RemoteModelOption>) {
        if (options == _state.value.newSessionModels) return
        mutate { it.copy(newSessionModels = options) }
        desktopKey?.let { saveList(MODELS_KEY_PREFIX + it, RemoteModelOption.serializer(), options) }
    }

    private fun rememberModel(choice: ModelChoice) {
        if (choice == _state.value.lastModelChoice) return
        mutate { it.copy(lastModelChoice = choice) }
        desktopKey?.let { platform.settings[LAST_MODEL_KEY_PREFIX + it] = json.encodeToString(ModelChoice.serializer(), choice) }
    }

    /**
     * Switches the session's model and/or thinking level on the desktop, and remembers
     * where it landed for the next New Session.
     */
    suspend fun configure(sessionId: String, modelKey: String? = null, thinkingLevel: String? = null): Boolean {
        if (modelKey == null && thinkingLevel == null) return false
        val payload =
            buildJsonObject {
                modelKey?.let { put("modelKey", it) }
                thinkingLevel?.let { put("thinkingLevel", it) }
            }
        return try {
            val result = requireLink().request(RemoteRequestMethod.SessionConfigure, payload, sessionId)
            val state = RemoteApi.readSessionState((result as? JsonObject)?.get("state"))
            dispatch(sessionId, TranscriptAction.State(state))
            rememberModel(ModelChoice(state.modelKey ?: modelKey, state.thinkingLevel ?: thinkingLevel))
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    /**
     * Sends a prompt; with no session a new one is created first, at `place`:
     * a project, or a workspace's conversations. Attachments finish uploading before sending. Returns the session that received it, or null when nothing was sent.
     */
    suspend fun sendPrompt(
        sessionId: String?,
        text: String,
        place: ProjectScope.Target = ProjectScope.Conversations(),
        modelKey: String? = null,
        thinkingLevel: String? = null,
        attachments: List<PromptAttachment> = emptyList(),
        references: List<ProjectReference> = emptyList(),
        materials: RecalledMaterials? = null,
    ): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return try {
            if (materials != null && sessionId == null) throw RecalledDraftUnavailable()
            checkUploadSupport(attachments)
            if (sessionId == null) rememberModel(ModelChoice(modelKey, thinkingLevel))
            val target =
                sessionId ?: createSession(place).also { created ->
                    // A failed switch is reported; the prompt still goes out on the default model.
                    configure(created, modelKey, thinkingLevel)
                }
            deliver(target, trimmed, attachments, references, echo = true, materials = materials)
            target
        } catch (error: Throwable) {
            reportError(error)
            null
        }
    }

    suspend fun sessionAgents(): List<RemoteAgentProfileSummary>? {
        val current = link ?: return null
        if (!state.value.online || state.value.link.desktop?.sessionAgents != true) return null
        return try {
            val result = current.request(RemoteRequestMethod.SessionAgents)
            if (current === link && state.value.online) RemoteWorkspaceFeaturesApi.readSessionAgents(result) else null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
    }

    /**
     * Starts a session without waiting on the desktop. The chat opens on the
     * returned local id with the prompt already in it, while the session is
     * created, switched to `modelKey` and `thinkingLevel` and sent the attachments
     * and the prompt in the background; [MirrorState.resolve] then maps the local id
     * to the desktop's. `onFailure` runs when the prompt did not go out. Null when
     * there is no text.
     */
    fun startSession(
        text: String,
        place: ProjectScope.Target = ProjectScope.Conversations(),
        modelKey: String? = null,
        thinkingLevel: String? = null,
        attachments: List<PromptAttachment> = emptyList(),
        references: List<ProjectReference> = emptyList(),
        asGoal: Boolean = false,
        agentProfileId: String? = null,
        onFailure: () -> Unit = {},
    ): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        if (asGoal && (!state.value.online || state.value.link.desktop?.goalMode != true ||
                attachments.isNotEmpty() || references.isNotEmpty() || trimmed.length > GoalAction.MAX_LENGTH)
        ) return null
        val localId = "local-session-${Random.nextLong().toULong().toString(36)}"
        // Assigned rather than dispatched: a local id has nothing to cache.
        val status = if (asGoal) RemoteSessionStatus.Idle else RemoteSessionStatus.Running
        var transcript = reducer.reduce(TranscriptState.Empty, TranscriptAction.History(emptyList(), RemoteSessionState(status)))
        if (!asGoal) {
            val echo = attachments.map { it.toTranscript() } + references.map { TranscriptAttachment(AttachmentKind.File, it.path) }
            transcript = reducer.reduce(transcript, TranscriptAction.LocalUser(trimmed, platform.now(), echo))
        }
        mutate { it.copy(transcripts = it.transcripts + (localId to transcript), startingSessions = it.startingSessions + localId) }
        rememberModel(ModelChoice(modelKey, thinkingLevel))
        scope.launch {
            try {
                checkUploadSupport(attachments)
                val target = createSession(place, agentProfileId)
                // Hand the chat over before anything is sent, so the desktop's events land in it.
                mutate { state ->
                    val moved = state.transcripts[localId]
                    state.copy(
                        transcripts = (state.transcripts - localId).let { if (moved != null) it + (target to moved) else it },
                        startedSessions = state.startedSessions + (localId to target),
                    )
                }
                configure(target, modelKey, thinkingLevel)
                if (asGoal) {
                    check(sessionGoal(target, GoalAction.Start(trimmed)) == GoalResult.Ok)
                } else {
                    deliver(target, trimmed, attachments, references, echo = false)
                }
                freshSessions += target
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                mutate { it.copy(transcripts = it.transcripts - localId) }
                reportError(error)
                onFailure()
            } finally {
                mutate { it.copy(startingSessions = it.startingSessions - localId) }
            }
        }
        return localId
    }

    private fun checkUploadSupport(attachments: List<PromptAttachment>) {
        if (_state.value.link.desktop?.chunkedUploads != true && attachments.any { it.data.size > RemoteApi.MAX_UPLOAD_BYTES }) {
            throw DesktopUpdateRequired()
        }
    }

    private class SessionAgentUnavailable : Exception()

    private suspend fun createSession(place: ProjectScope.Target, agentProfileId: String? = null): String {
        val current = requireLink()
        if (agentProfileId != null && (agentProfileId.isBlank() || state.value.link.desktop?.sessionAgents != true)) {
            throw SessionAgentUnavailable()
        }
        val payload = buildJsonObject {
            when (place) {
                is ProjectScope.Project -> put("projectCwd", place.cwd)
                is ProjectScope.Conversations -> if (place.spaceId != MAIN_SPACE_ID) put("spaceId", place.spaceId)
            }
            if (agentProfileId != null) put("agentProfileId", agentProfileId)
        }
        val method = if (agentProfileId == null) RemoteRequestMethod.SessionCreate else RemoteRequestMethod.SessionAgentCreate
        val result = try {
            current.request(method, payload.takeIf { it.isNotEmpty() }) as? JsonObject
        } catch (error: RemoteRequestException) {
            if (agentProfileId != null && error.remoteError.code == RemoteErrorCode.NotFound) throw SessionAgentUnavailable()
            throw error
        }
        if (link !== current) throw LinkOfflineException()
        val session = RemoteApi.readSessionSummary(result?.get("session"))
            ?: throw IllegalStateException("Session creation returned no session")
        if (agentProfileId != null && (result?.get("agentProfileId") != JsonPrimitive(agentProfileId) ||
                place is ProjectScope.Project && place.cwd != session.projectCwd)
        ) throw SessionAgentUnavailable()
        mutate { state -> state.copy(sessions = listOf(session) + state.sessions.filterNot { it.id == session.id }) }
        dispatch(session.id, TranscriptAction.History(emptyList(), RemoteSessionState(RemoteSessionStatus.Idle)))
        return session.id
    }

    /**
     * Uploads the attachments, then sends the prompt; `echo` shows it in the chat first.
     * The chat shows the prompt and a running turn at once, before any upload, so a slow
     * link does not look like a send that did nothing; when the prompt does not go out,
     * both are taken back.
     */
    private suspend fun deliver(
        target: String,
        text: String,
        attachments: List<PromptAttachment>,
        references: List<ProjectReference>,
        echo: Boolean,
        materials: RecalledMaterials? = null,
    ) {
        val current = requireLink()
        val now = platform.now()
        val before = _state.value.transcript(target).sessionState
        val summary = _state.value.session(target)
        if (echo) {
            val files = materials?.files.orEmpty() + attachments.map { it.toTranscript() } + references.map { TranscriptAttachment(AttachmentKind.File, it.path) }
            dispatch(target, TranscriptAction.LocalUser(text, now, files))
        }
        dispatch(target, TranscriptAction.State(RemoteSessionState(RemoteSessionStatus.Running)))
        val title = currentTitle(target, fallback = text)
        patchSession(target) { it.copy(status = RemoteSessionStatus.Running, preview = text, updatedAt = now, title = title) }
        try {
            val payload = promptPayload(current, target, text, attachments, references, followUp = false)
            val result = submitPrompt(current, target, payload, materials)
            if (references.isNotEmpty() || materials != null) check((result as? JsonObject)?.get("accepted") == JsonPrimitive(true))
        } catch (error: Throwable) {
            if (echo) {
                dispatch(target, TranscriptAction.WithdrawLocalUser(text, now, before))
            } else {
                dispatch(target, TranscriptAction.State(before))
            }
            if (summary != null) patchSession(target) { summary }
            throw error
        }
    }

    private suspend fun submitPrompt(
        current: DesktopLink,
        target: String,
        payload: JsonObject,
        materials: RecalledMaterials?,
    ): JsonElement? {
        if (materials == null) return current.request(RemoteRequestMethod.SessionPrompt, payload, target)
        if (state.value.link.desktop?.queueAttachments != true) throw RecalledDraftUnavailable()
        val recalled = JsonObject(payload + ("draftId" to JsonPrimitive(materials.id)))
        return try {
            current.request(RemoteRequestMethod.SessionPromptRecalled, recalled, target)
        } catch (error: RemoteRequestException) {
            if (error.remoteError.code == RemoteErrorCode.NotFound) throw RecalledDraftUnavailable()
            throw error
        }
    }

    private suspend fun uploadAttachments(
        current: DesktopLink,
        target: String,
        attachments: List<PromptAttachment>,
        method: RemoteRequestMethod,
    ): List<String> {
        val uploadIds = attachments.map { attachment ->
            val uploaded = RemoteUpload.send(
                attachment.data, attachment.uploadFields(), _state.value.link.desktop?.chunkedUploads == true, { _state.value.link.channel },
            ) { current.request(method, it, target) }
            (uploaded as? JsonObject)?.string("uploadId") ?: throw IllegalStateException("session.upload returned no uploadId")
        }
        if (current !== link) throw LinkOfflineException()
        return uploadIds
    }

    private suspend fun promptPayload(
        current: DesktopLink,
        target: String,
        text: String,
        attachments: List<PromptAttachment>,
        references: List<ProjectReference>,
        followUp: Boolean,
    ): JsonObject {
        val uploadIds = uploadAttachments(current, target, attachments, RemoteRequestMethod.SessionUpload)
        return buildJsonObject {
            put("text", text)
            if (uploadIds.isNotEmpty()) put("attachments", JsonArray(uploadIds.map(::JsonPrimitive)))
            if (references.isNotEmpty()) {
                check(state.value.link.desktop?.fileReferences == true)
                put("references", JsonArray(references.map { it.payload() }))
            }
            if (followUp) put("streamingBehavior", "followUp")
        }
    }

    /** Queuing must never create a user bubble until the runtime actually consumes the message. */
    suspend fun followUp(sessionId: String, draft: PromptDraft): Boolean {
        if (!draft.canSend || !_state.value.canFollowUp(sessionId)) return false
        val connection = link ?: return false
        var readBack: Long? = null
        val accepted = updateQueue(sessionId) { current ->
            checkUploadSupport(draft.attachments)
            val payload = promptPayload(current, sessionId, draft.promptText, draft.attachments, draft.references, followUp = true)
            if (current !== link || !_state.value.canSubmitFollowUp(sessionId)) return@updateQueue false
            val revision = _state.value.transcript(sessionId).queueRevision
            val result = checkNotNull(submitPrompt(current, sessionId, payload, draft.materials) as? JsonObject)
            if (current !== link) return@updateQueue false
            check(result["accepted"] == JsonPrimitive(true))
            val queue = RemoteApi.readSessionQueue(result["queue"])
            if (queue != null) {
                acceptQueue(sessionId, revision, queue)
            } else if (result["queued"] == JsonPrimitive(true)) {
                readBack = revision
            }
            true
        }
        // Release the pending flag before requesting the list, even on an immediate dispatcher.
        readBack?.let { revision ->
            scope.launch {
                if (connection === link && revision == _state.value.transcript(sessionId).queueRevision) {
                    changeQueue(sessionId, QueueAction.List)
                }
            }
        }
        return accepted
    }

    suspend fun projectRequest(request: ProjectRequest): ProjectResult {
        val unavailable = ProjectResult.Problem(ProjectIssue.Unavailable)
        val current = link ?: return unavailable
        if (!state.value.online || state.value.link.desktop?.projectManagement != true) return unavailable
        return try {
            val response = current.request(request.method, request.payload())
            if (link !== current || state.value.link.desktop?.projectManagement != true) return unavailable
            val result = request.read(response)
            if (result is ProjectResult.Session) {
                val session = result.value
                mutate { it.copy(sessions = listOf(session) + it.sessions.filterNot { row -> row.id == session.id }) }
            } else if (result == ProjectResult.Saved &&
                (request is ProjectRequest.Manage || request is ProjectRequest.Change && request.action is GitChange.Restore)
            ) {
                refreshSessions(reloadOlder = true)
            }
            result
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ProjectResult.Problem(ProjectIssue.Failed)
        }
    }

    suspend fun fileReferences(scope: ProjectReferenceScope, query: String): ProjectReferencePage? {
        val current = link ?: return null
        if (!state.value.online || state.value.link.desktop?.fileReferences != true || query.length > 200) return null
        val target = (scope as? ProjectReferenceScope.Session)?.let { state.value.resolve(it.id) }
        val payload = buildJsonObject {
            put("query", query)
            if (scope is ProjectReferenceScope.Project) put("projectCwd", scope.cwd)
        }
        return try {
            val result = current.request(RemoteRequestMethod.FileReferences, payload, target)
            if (link === current && state.value.link.desktop?.fileReferences == true) readProjectReferences(result) else null
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            null
        }
    }

    private fun updateGoal(sessionId: String, snapshot: GoalSnapshot, changed: Boolean) {
        mutate { current ->
            val old = current.transcript(sessionId)
            val next = old.copy(goalSnapshot = snapshot, goalRevision = if (changed) old.goalRevision + 1 else old.goalRevision)
            current.copy(transcripts = current.transcripts + (sessionId to next))
        }
    }

    suspend fun sessionGoal(sessionId: String, action: GoalAction): GoalResult {
        val current = link ?: return GoalResult.Failed
        if (!state.value.online || state.value.link.desktop?.goalMode != true) return GoalResult.Failed
        val payload = action.request() ?: return GoalResult.Failed
        val target = state.value.resolve(sessionId)
        val revision = state.value.transcript(target).goalRevision
        return try {
            val result = current.request(RemoteRequestMethod.SessionGoal, payload, target) as? JsonObject ?: return GoalResult.Failed
            if (link !== current || state.value.link.desktop?.goalMode != true) return GoalResult.Failed
            val outcome = when (result["status"]) {
                JsonPrimitive("busy") -> return GoalResult.Busy
                JsonPrimitive("conflict") -> GoalResult.Conflict
                JsonPrimitive("ok") -> GoalResult.Ok
                else -> return GoalResult.Failed
            }
            val snapshot = readGoalSnapshot(result["goal"]) ?: return GoalResult.Failed
            if (revision == state.value.transcript(target).goalRevision) {
                updateGoal(target, snapshot, changed = action != GoalAction.Read)
            }
            outcome
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            GoalResult.Failed
        }
    }

    suspend fun timeline(sessionId: String, query: String, after: TimelinePage?): TimelinePage? {
        val current = link ?: return null
        if (!state.value.online || state.value.link.desktop?.sessionTimeline != true || query.length > 200) return null
        if (after != null && (!after.hasMore || after.query != query || after.hits.isEmpty())) return null
        val payload = buildJsonObject {
            put("query", query)
            if (after != null) put("before", after.hits.last().id)
        }
        return try {
            val reply = current.request(RemoteRequestMethod.SessionTimeline, payload, sessionId)
            if (current !== link || !state.value.online) return null
            RemoteApi.timeline(reply, query, after)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    suspend fun locateMessage(sessionId: String, hit: TimelineHit): Boolean {
        val current = link ?: return false
        if (!state.value.online || state.value.link.desktop?.sessionTimeline != true) return false
        val initial = state.value.transcript(sessionId)
        // Live events have local IDs. Read the saved IDs before paging into earlier history.
        if (initial.stale || initial.items.none(hit::matches)) openSession(sessionId)
        while (current === link && state.value.online) {
            val chat = state.value.transcript(sessionId)
            if (chat.stale) return false
            if (chat.items.any(hit::matches)) return true
            val before = chat.olderBefore ?: return false
            loadOlderHistory(sessionId)
            if (state.value.transcript(sessionId).olderBefore == before) return false
        }
        return false
    }

    suspend fun messageVersions(sessionId: String, after: MessageVersions?): MessageVersionResult {
        val cursor = if (after == null) null else after.cursor() ?: return MessageVersionResult.Failed
        return versionRequest { current ->
            val value = current.request(RemoteRequestMethod.SessionVersions, cursor, sessionId)
            RemoteApi.versionPage(value, after)
        }
    }

    suspend fun changeMessageVersion(
        sessionId: String,
        page: MessageVersions,
        item: MessageVersion,
        action: MessageVersionAction,
    ): MessageVersionResult {
        if (action == MessageVersionAction.Delete && state.value.link.desktop?.messageDeletion != true) {
            return MessageVersionResult.Failed
        }
        val payload = action.request(item, page) ?: return MessageVersionResult.Failed
        return versionRequest { current ->
            val request = if (action is MessageVersionAction.Revise && action.adding.isNotEmpty()) {
                checkUploadSupport(action.adding)
                val uploads = uploadAttachments(current, sessionId, action.adding, RemoteRequestMethod.SessionUpload)
                JsonObject(payload + ("attachments" to JsonArray(uploads.map(::JsonPrimitive))))
            } else payload
            val value = current.request(RemoteRequestMethod.SessionVersionsChange, request, sessionId) as? JsonObject
            when (value?.string("status")) {
                "changed" -> if (action != MessageVersionAction.Fork) MessageVersionResult.Changed else MessageVersionResult.Failed
                "busy" -> MessageVersionResult.Busy
                "conflict" -> MessageVersionResult.Conflict
                "forked" -> {
                    val session = RemoteApi.readSessionSummary(value["session"]) ?: return@versionRequest MessageVersionResult.Failed
                    if (action != MessageVersionAction.Fork) return@versionRequest MessageVersionResult.Failed
                    MessageVersionResult.Forked(session)
                }
                else -> MessageVersionResult.Failed
            }
        }
    }

    private suspend fun versionRequest(send: suspend (DesktopLink) -> MessageVersionResult): MessageVersionResult {
        val current = link ?: return MessageVersionResult.Failed
        if (!state.value.online || state.value.link.desktop?.messageVersions != true) return MessageVersionResult.Failed
        return try {
            val result = send(current)
            if (link !== current) return MessageVersionResult.Failed
            if (result is MessageVersionResult.Forked) {
                val session = result.session
                mutate { it.copy(sessions = listOf(session) + it.sessions.filterNot { row -> row.id == session.id }) }
            }
            result
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            MessageVersionResult.Failed
        }
    }

    suspend fun changeQueue(sessionId: String, action: QueueAction, itemId: String? = null): Boolean {
        val payload = action.request(state.value.transcript(sessionId).sessionState.queue, itemId) ?: return false
        return updateQueue(sessionId) { sendQueueAction(it, sessionId, payload) }
    }

    suspend fun swapQueued(sessionId: String, first: String, second: String): Boolean {
        val current = state.value
        if (current.link.desktop?.queueEditing != true ||
            current.transcript(sessionId).sessionState.queue?.canSwap(first, second) != true
        ) return false
        val payload = buildJsonObject {
            put("action", "swap")
            put("firstId", first)
            put("secondId", second)
        }
        return updateQueue(sessionId) { sendQueueAction(it, sessionId, payload) }
    }

    suspend fun recallFollowUp(sessionId: String, itemId: String, restore: (PromptDraft) -> Boolean): QueueRecall {
        val initial = state.value
        if (initial.link.desktop?.queueEditing != true) return QueueRecall.Failed
        val entry = initial.transcript(sessionId).sessionState.queue?.entries?.find { it.id == itemId && !it.compaction }
            ?: return QueueRecall.Failed
        var outcome = QueueRecall.Failed
        updateQueue(sessionId) { current ->
            val includesMaterials = initial.link.desktop?.queueAttachments == true
            val payload = buildJsonObject {
                put("itemId", itemId)
                if (includesMaterials) put("includeAttachments", true)
            }
            val draft = current.request(RemoteRequestMethod.SessionQueueDraft, payload, sessionId) as? JsonObject
                ?: return@updateQueue false
            val latest = state.value
            val queue = latest.transcript(sessionId).sessionState.queue
            if (link !== current || !latest.canManageQueue(sessionId) || latest.link.desktop?.queueEditing != true ||
                draft["itemId"] != JsonPrimitive(itemId) || queue?.entries?.contains(entry) != true
            ) return@updateQueue false
            if (draft["desktopOnly"] == JsonPrimitive(true)) {
                outcome = QueueRecall.DesktopOnly
                return@updateQueue false
            }
            val text = (draft["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: return@updateQueue false
            val materials = draft["materials"]?.let {
                if (!includesMaterials || latest.link.desktop?.queueAttachments != true) return@updateQueue false
                RecalledMaterials.read(it) ?: return@updateQueue false
            }
            if (text.isBlank() && (text.isNotEmpty() || materials == null)) return@updateQueue false
            val remove = QueueAction.Remove.request(queue, itemId) ?: return@updateQueue false
            if (!restore(PromptDraft(text, materials = materials))) {
                outcome = QueueRecall.Occupied
                return@updateQueue false
            }
            // Keep the original text in the composer even if the removal response never arrives.
            outcome = QueueRecall.Uncertain
            val receipt = if (materials == null) remove else JsonObject(remove + ("draftId" to JsonPrimitive(materials.id)))
            if (!sendQueueAction(current, sessionId, receipt)) return@updateQueue false
            outcome = QueueRecall.Restored
            true
        }
        return outcome
    }

    private suspend fun sendQueueAction(current: DesktopLink, sessionId: String, payload: JsonObject): Boolean {
        val revision = state.value.transcript(sessionId).queueRevision
        val queue = checkNotNull(RemoteApi.readSessionQueue(current.request(RemoteRequestMethod.SessionQueue, payload, sessionId)))
        if (current !== link) return false
        acceptQueue(sessionId, revision, queue)
        return true
    }

    private fun acceptQueue(sessionId: String, revision: Long, queue: RemoteSessionQueue) {
        // A newer session.state may have consumed or removed this entry before the response arrived.
        val state = _state.value
        val chat = state.transcripts[sessionId] ?: return
        if (!chat.stale && state.link.desktop?.sessionQueue == true && chat.queueRevision == revision) {
            dispatch(sessionId, TranscriptAction.Queue(queue))
        }
    }

    private suspend fun updateQueue(sessionId: String, send: suspend (DesktopLink) -> Boolean): Boolean {
        val current = link ?: return false
        val state = _state.value
        if (!state.canManageQueue(sessionId) || sessionId in state.updatingQueues) return false
        mutate { it.copy(updatingQueues = it.updatingQueues + sessionId) }
        return try {
            send(current)
        } catch (error: Throwable) {
            if (current === link) reportError(error)
            false
        } finally {
            if (current === link) mutate { it.copy(updatingQueues = it.updatingQueues - sessionId) }
        }
    }

    /** Answers the desktop's question; false when it could not be delivered. */
    suspend fun respond(sessionId: String, requestId: String, answers: List<RemoteQuestionAnswer>, cancelled: Boolean = false): Boolean {
        return try {
            val payload =
                buildJsonObject {
                    put("requestId", requestId)
                    put("cancelled", cancelled)
                    put("answers", JsonArray(answers.map { it.toJson() }))
                }
            requireLink().request(RemoteRequestMethod.SessionRespond, payload, sessionId)
            dispatch(sessionId, TranscriptAction.QuestionResolved(requestId))
            // The desktop's next state may already be in, such as the end of the turn.
            patchSession(sessionId) { if (it.status == RemoteSessionStatus.WaitingInput) it.copy(status = RemoteSessionStatus.Running) else it }
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun abort(sessionId: String) {
        try {
            requireLink().request(RemoteRequestMethod.SessionAbort, sessionId = sessionId)
        } catch (error: Throwable) {
            reportError(error)
        }
    }

    suspend fun resync(sessionId: String) {
        dispatch(sessionId, TranscriptAction.Resync)
        openSession(sessionId)
        refreshSessions()
    }

    /** Renames the session on the desktop; the sidebar there shows the new title too. */
    suspend fun rename(sessionId: String, title: String): Boolean {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val result = requireLink().request(RemoteRequestMethod.SessionRename, buildJsonObject { put("title", trimmed) }, sessionId)
            adopt((result as? JsonObject)?.get("session"))
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    /**
     * Pins or unpins the session, the same pin as the desktop sidebar's. The list
     * moves at once; the desktop's pin time replaces the phone's when it answers.
     */
    suspend fun setPinned(sessionId: String, pinned: Boolean): Boolean {
        val before = _state.value.session(sessionId)?.pinnedAt
        patchSession(sessionId) { it.copy(pinnedAt = if (pinned) platform.now() else null) }
        return try {
            val result = requireLink().request(RemoteRequestMethod.SessionPin, buildJsonObject { put("pinned", pinned) }, sessionId)
            adopt((result as? JsonObject)?.get("session"))
            true
        } catch (error: Throwable) {
            patchSession(sessionId) { it.copy(pinnedAt = before) }
            reportError(error)
            false
        }
    }

    /** Deletes the session on the desktop, and with it everything kept here. */
    suspend fun deleteSession(sessionId: String): Boolean =
        try {
            requireLink().request(RemoteRequestMethod.SessionDelete, sessionId = sessionId)
            mutate {
                it.withoutSession(sessionId).copy(
                    transcripts = it.transcripts - sessionId,
                    models = it.models - sessionId,
                )
            }
            // Saving the list without it drops its cached transcript too.
            desktopKey?.let { platform.cache.saveSessions(it, _state.value.sessions) }
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }

    /** Takes the title and pin from a summary the desktop just returned; the status stays as the live events left it. */
    private fun adopt(value: JsonElement?) {
        val summary = RemoteApi.readSessionSummary(value) ?: return
        patchSession(summary.id) { it.copy(title = summary.title, pinnedAt = summary.pinnedAt) }
        desktopKey?.let { platform.cache.saveSessions(it, _state.value.sessions) }
    }

    private fun sessionListPayload(before: String?) = buildJsonObject {
        put("limit", SESSION_LIST_LIMIT)
        if (before != null) put("before", before)
    }

    private fun keepSessions(list: List<RemoteSessionSummary>, hasMore: Boolean, preserveOlder: Boolean = true) {
        mutate { it.withSessionHead(list, hasMore, preserveOlder) }
        desktopKey?.let { platform.cache.saveSessions(it, _state.value.sessions) }
    }

    suspend fun loadMoreSessions() {
        val current = link ?: return
        val state = _state.value
        val before = state.nextSessionsBefore ?: return
        if (!state.online || state.loadingMoreSessions) return
        mutate { it.copy(loadingMoreSessions = true) }
        try {
            val result = current.request(RemoteRequestMethod.SessionList, sessionListPayload(before))
            if (current !== link || _state.value.nextSessionsBefore != before) return
            val page = RemoteApi.readSessionSummaries(result)
            mutate { it.withSessionTail(page, RemoteApi.hasMore(result)) }
            desktopKey?.let { platform.cache.saveSessions(it, _state.value.sessions) }
        } catch (error: Throwable) {
            if (current === link) reportError(error)
        } finally {
            if (current === link) mutate { it.copy(loadingMoreSessions = false) }
        }
    }

    fun setPreferences(update: (MirrorPreferences) -> MirrorPreferences) {
        val next = update(_state.value.preferences)
        mutate { it.copy(preferences = next) }
        platform.settings[PREFERENCES_KEY] = json.encodeToString(MirrorPreferences.serializer(), next)
    }

    fun clearError() {
        mutate { it.copy(lastError = null) }
    }

    suspend fun toolOutput(sessionId: String, tool: ToolCard): ToolOutput {
        if (tool.status != ToolCardStatus.Done && tool.status != ToolCardStatus.Failed) throw ToolOutputException(ToolOutputProblem.Unavailable)
        return readOutput({ state.value.link.desktop?.toolResult == true }) { current ->
            val payload = buildJsonObject { put("toolCallId", tool.toolCallId) }
            val value = current.request(RemoteRequestMethod.ToolResult, payload, sessionId)
            ToolOutput.read(value, tool) ?: throw ToolOutputException(ToolOutputProblem.Unavailable)
        }
    }

    suspend fun exportChat(sessionId: String): ChatExport {
        val source = exportSource(sessionId, html = false)
        return withContext(Dispatchers.Default) { ChatExport.read(source) }
    }

    suspend fun exportHtml(sessionId: String): HtmlChatExport {
        val source = exportSource(sessionId, html = true)
        return withContext(Dispatchers.Default) { HtmlChatExport(source) }
    }

    private suspend fun exportSource(sessionId: String, html: Boolean): String {
        val id = state.value.resolve(sessionId)
        fun supported(): Boolean {
            val desktop = state.value.link.desktop
            return desktop?.sessionExport == true && (!html || desktop.sessionExportHtml == true)
        }
        return readOutput(::supported) { current ->
            readPagedText { payload ->
                if (current !== link || !supported()) throw ToolOutputException(ToolOutputProblem.Unavailable)
                val request = if (html) JsonObject(payload + ("format" to JsonPrimitive("html"))) else payload
                current.request(RemoteRequestMethod.SessionExport, request, id)
            }
        }
    }

    suspend fun taskOutput(sessionId: String, taskId: String): ToolOutput {
        val id = state.value.resolve(sessionId)
        return readOutput({ state.value.link.desktop?.taskOutput == true }) { current ->
            ToolOutput.command(taskId) { payload ->
                if (current !== link || state.value.link.desktop?.taskOutput != true) throw ToolOutputException(ToolOutputProblem.Unavailable)
                current.request(RemoteRequestMethod.SessionTaskOutput, payload, id)
            }
        }
    }

    private suspend fun <T> readOutput(supported: () -> Boolean, load: suspend (DesktopLink) -> T): T {
        val current = link
        if (current == null || !state.value.online || !supported()) throw ToolOutputException(ToolOutputProblem.Unavailable)
        val output = try {
            load(current)
        } catch (error: RemoteRequestException) {
            throw ToolOutputException(
                when (error.remoteError.code) {
                    RemoteErrorCode.TooLarge -> ToolOutputProblem.TooLarge
                    RemoteErrorCode.NotFound -> ToolOutputProblem.Missing
                    else -> ToolOutputProblem.Unavailable
                },
            )
        }
        if (current !== link || !state.value.online || !supported()) throw ToolOutputException(ToolOutputProblem.Unavailable)
        return output
    }

    suspend fun configurePush(route: String, enabled: Boolean) {
        val current = requireLink()
        check(state.value.online && state.value.link.desktop?.pushRoute == route)
        val payload = buildJsonObject {
            put("enabled", enabled)
            if (enabled) {
                put("platform", "android")
                put("language", if (java.util.Locale.getDefault().language == "zh") "zh" else "en")
            }
        }
        val result = current.request(RemoteRequestMethod.PushConfigure, payload) as? JsonObject
        check(link === current && state.value.online && state.value.link.desktop?.pushRoute == route && result?.get("enabled") == JsonPrimitive(enabled))
    }

    private fun signalAutomationChange() {
        mutate { it.copy(automationChanges = it.automationChanges + 1) }
    }

    suspend fun refreshAutomations() {
        val current = link ?: return
        if (!_state.value.online || _state.value.link.desktop?.automations != true) return
        val revision = ++automationRevision
        mutate { it.copy(automationLoad = AutomationListLoad.Loading) }
        try {
            val watch = if (_state.value.link.desktop?.automationEvents == true) buildJsonObject { put("watch", true) } else null
            val tasks = RemoteApi.readAutomationTasks(current.request(RemoteRequestMethod.AutomationList, watch))
            if (current !== link || automationRevision != revision) return
            mutate {
                if (tasks == null) it.copy(automationLoad = AutomationListLoad.Failed)
                else it.copy(automations = tasks, automationLoad = AutomationListLoad.Ready)
            }
        } catch (error: CancellationException) {
            if (current === link && automationRevision == revision) mutate { it.copy(automationLoad = AutomationListLoad.Idle) }
            throw error
        } catch (error: Exception) {
            if (current !== link || automationRevision != revision) return
            mutate { it.copy(automationLoad = AutomationListLoad.Failed) }
            reportError(error)
        }
    }

    suspend fun toggleAutomation(id: String, enabled: Boolean): Boolean {
        return try {
            val payload =
                buildJsonObject {
                    put("id", id)
                    put("enabled", enabled)
                }
            val current = requireLink()
            val result = current.request(RemoteRequestMethod.AutomationToggle, payload)
            if (current !== link) return false
            val updated = RemoteApi.readAutomationTask((result as? JsonObject)?.get("task"), expectingEnabled = enabled)
            if (updated == null || updated.id != id) {
                mutate { it.copy(lastError = MirrorError.Unknown) }
                return false
            }
            mutate { state ->
                state.copy(automations = state.automations.map { if (it.id == id) updated else it })
            }
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun runAutomation(reviewed: RemoteAutomationTask): Boolean {
        val current = link ?: return false
        val state = _state.value
        if (!state.online || state.link.desktop?.automations != true || reviewed.running ||
            reviewed !in state.automations || reviewed.id in state.startingAutomations
        ) return false
        mutate { it.copy(startingAutomations = it.startingAutomations + reviewed.id) }
        try {
            val payload = buildJsonObject {
                put("id", reviewed.id)
                reviewed.updatedAt?.let { put("updatedAt", it) }
            }
            val accepted = try {
                val reply = current.request(RemoteRequestMethod.AutomationRun, payload) as? JsonObject
                reply?.get("accepted") == JsonPrimitive(true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (current !== link) return false
                reportError(error)
                false
            }
            if (current !== link) return false
            refreshAutomations()
            return accepted && current === link
        } finally {
            if (current === link) mutate { it.copy(startingAutomations = it.startingAutomations - reviewed.id) }
        }
    }

    suspend fun latestAutomationSession(task: RemoteAutomationTask): AutomationChatResult {
        val current = link ?: return AutomationChatResult.Failed
        val state = _state.value
        if (!state.online || state.link.desktop?.automations != true || state.link.desktop.automationLatest != true) {
            return AutomationChatResult.Failed
        }
        return try {
            val payload = buildJsonObject { put("id", task.id) }
            val reply = current.request(RemoteRequestMethod.AutomationLatest, payload) as? JsonObject
            if (current !== link || !_state.value.online) return AutomationChatResult.Failed
            val value = reply?.get("session") ?: return AutomationChatResult.Failed
            if (value == JsonNull) return AutomationChatResult.Unavailable
            val chat = RemoteApi.readSessionSummary(value) ?: return AutomationChatResult.Failed
            if (chat.worktree?.removed == true || task.boundSessionId != null && task.boundSessionId != chat.id) {
                return AutomationChatResult.Unavailable
            }
            AutomationChatResult.Available(chat.id)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            AutomationChatResult.Failed
        }
    }

    suspend fun stopAutomation(task: RemoteAutomationTask): AutomationStopResult {
        val current = link ?: return AutomationStopResult.Failed
        val state = _state.value
        if (!state.online || state.link.desktop?.automations != true || state.link.desktop.automationAbort != true) {
            return AutomationStopResult.Failed
        }
        val runId = task.runId ?: return AutomationStopResult.Failed
        if (state.automations.none { it.id == task.id && it.running && it.runId == runId }) return AutomationStopResult.Changed
        val outcome = try {
            val payload = buildJsonObject {
                put("id", task.id)
                put("runId", runId)
            }
            val reply = current.request(RemoteRequestMethod.AutomationAbort, payload) as? JsonObject
            when (reply?.get("accepted")) {
                JsonPrimitive(true) -> AutomationStopResult.Requested
                JsonPrimitive(false) -> AutomationStopResult.Changed
                else -> AutomationStopResult.Failed
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AutomationStopResult.Failed
        }
        if (current !== link) return AutomationStopResult.Failed
        refreshAutomations()
        return outcome
    }

    suspend fun automationPreview(request: RemoteAutomationCreateRequest): AutomationPreviewResult {
        val current = link ?: return AutomationPreviewResult.Unavailable
        val snapshot = state.value
        if (!snapshot.online || snapshot.link.desktop?.automations != true || snapshot.link.desktop.automationCalendar != true ||
            !request.canSendTiming(snapshot.link.desktop)
        ) return AutomationPreviewResult.Unavailable
        if (request.timing?.isCalendar != true) return AutomationPreviewResult.Invalid
        return try {
            val response = current.request(RemoteRequestMethod.AutomationPreview, request.timingJson())
            if (current !== link || !state.value.online) return AutomationPreviewResult.Unavailable
            val preview = AutomationPreview.read(response) ?: return AutomationPreviewResult.Unavailable
            AutomationPreviewResult.Ready(preview)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error is RemoteRequestException && error.remoteError.code == RemoteErrorCode.InvalidFrame) {
                AutomationPreviewResult.Invalid
            } else {
                AutomationPreviewResult.Unavailable
            }
        }
    }

    suspend fun automationModels(): List<RemoteModelOption>? {
        val current = link ?: return null
        val snapshot = state.value
        if (!snapshot.online || snapshot.link.desktop?.automations != true || snapshot.link.desktop.automationModels != true) return null
        return try {
            val response = current.request(RemoteRequestMethod.AutomationModels) as? JsonObject ?: return null
            if (current !== link || !state.value.online) return null
            val raw = response["models"] as? JsonArray ?: return null
            val options = RemoteApi.readModelOptions(response)
            options.takeIf { it.size == raw.size && it.distinctBy { option -> option.key }.size == it.size }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
    }

    suspend fun createAutomation(request: RemoteAutomationCreateRequest): Boolean {
        val current = link ?: return false
        val state = _state.value
        if (!state.online || state.link.desktop?.automations != true || !request.isValid(state.projects)) return false
        if (request.dedicated && state.link.desktop.automationDedicated != true) return false
        if (request.agentProfileId != null && state.link.desktop.automationAgents != true) return false
        if (request.model != null && state.link.desktop.automationModels != true) return false
        if (!request.canSendTiming(state.link.desktop)) return false
        val id = request.boundSessionId
        if (id != null && (state.link.desktop?.automationBinding != true ||
                state.session(id)?.allowsAutomation(request.projectCwd) != true)
        ) return false
        return try {
            val method = when {
                request.dedicated -> RemoteRequestMethod.AutomationDedicate
                id != null -> RemoteRequestMethod.AutomationBind
                else -> RemoteRequestMethod.AutomationCreate
            }
            val result = current.request(method, request.toJson(), id)
            if (current !== link) return false
            // A missing flag on a legacy read is not proof that a new task was saved paused.
            val created = RemoteApi.readAutomationTask(
                (result as? JsonObject)?.get("task"), expectingEnabled = if (request.enabled) null else false,
            )
            if (created == null) {
                if (!request.enabled) refreshAutomations()
                return false
            }
            if (created.model != request.model || created.agentProfileId != request.agentProfileId) return false
            if (!request.matchesTiming(created)) return false
            if (request.dedicated) {
                val project = request.projectCwd ?: state.conversationCwd
                if (!created.awaitingSession || created.projectCwd.isBlank() || project != null && created.projectCwd != project) return false
            }
            if (id != null && (created.boundSessionId != id || created.projectCwd != request.projectCwd)) return false
            mutate { it.copy(automations = listOf(created) + it.automations.filterNot { old -> old.id == created.id }) }
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            false
        }
    }

    suspend fun updateAutomation(original: RemoteAutomationTask, request: RemoteAutomationCreateRequest): WorkspaceSaveResult {
        val current = link ?: return WorkspaceSaveResult.Failed
        val state = _state.value
        if (!state.online || state.link.desktop?.automationManagement != true) return WorkspaceSaveResult.Failed
        if (request.retarget && state.link.desktop.automationRetarget != true) return WorkspaceSaveResult.Failed
        if (original.agentProfileId != request.savedAgent(original) && state.link.desktop.automationAgents != true) return WorkspaceSaveResult.Failed
        if (original.model != request.model && state.link.desktop.automationModels != true) return WorkspaceSaveResult.Failed
        if (!request.canSendTiming(state.link.desktop, original)) return WorkspaceSaveResult.Failed
        val patch = request.updatePayload(original, state.projects) ?: return WorkspaceSaveResult.Failed
        if (request.boundSessionId != null && state.sessions.none { it.id == request.boundSessionId && it.allowsAutomation(request.projectCwd) }) {
            return WorkspaceSaveResult.Failed
        }
        return try {
            val method = if (request.retarget) RemoteRequestMethod.AutomationRetarget else RemoteRequestMethod.AutomationUpdate
            val result = current.request(method, patch, request.boundSessionId) as? JsonObject ?: return WorkspaceSaveResult.Failed
            if (current !== link) return WorkspaceSaveResult.Failed
            if (result["conflict"] == JsonPrimitive(true)) return WorkspaceSaveResult.Conflict
            val saved = RemoteApi.readAutomationTask(result["task"]) ?: return WorkspaceSaveResult.Failed
            if (saved.id != original.id || saved.model != request.model ||
                saved.agentProfileId != request.savedAgent(original) || !request.matchesTarget(saved, original)
            ) {
                return WorkspaceSaveResult.Failed
            }
            if (!request.matchesTiming(saved, original)) return WorkspaceSaveResult.Failed
            mutate { it.copy(automations = it.automations.map { task -> if (task.id == saved.id) saved else task }) }
            WorkspaceSaveResult.Saved
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            WorkspaceSaveResult.Failed
        }
    }

    suspend fun automationHistory(id: String, before: String?) = automationHistory(AutomationHistorySource.Task(id), before)

    suspend fun automationHistory(source: AutomationHistorySource, before: String?): RemoteAutomationHistory? {
        val current = link ?: return null
        if (!_state.value.online || !source.supportedBy(_state.value.link.desktop)) return null
        val method = when (source) {
            is AutomationHistorySource.Task -> RemoteRequestMethod.AutomationHistory
            is AutomationHistorySource.Project -> RemoteRequestMethod.AutomationProjectHistory
        }
        val payload = buildJsonObject {
            when (source) {
                is AutomationHistorySource.Task -> put("id", source.id)
                is AutomationHistorySource.Project -> put("projectCwd", source.cwd)
            }
            if (before != null) put("before", before)
        }
        return try {
            val result = current.request(method, payload)
            if (current === link) RemoteApi.readAutomationHistory(result, project = source is AutomationHistorySource.Project) else null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            null
        }
    }

    suspend fun deleteAutomation(id: String): Boolean {
        return try {
            val payload = buildJsonObject { put("id", id) }
            requireLink().request(RemoteRequestMethod.AutomationDelete, payload)
            mutate { state -> state.copy(automations = state.automations.filterNot { it.id == id }) }
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun loadMemory(cwd: String? = null) {
        val revision = ++memoryRevision
        val current = link
        val state = _state.value
        val validProject = cwd == null || state.projects.any { !it.isConversation && it.cwd == cwd }
        val available = current != null && state.online && state.link.desktop?.memory == true && validProject
        mutate { it.copy(memory = null, memoryCwd = cwd, loadingMemory = available) }
        if (!available || current == null) return
        try {
            val payload = cwd?.let { buildJsonObject { put("cwd", it) } }
            val result = current.request(RemoteRequestMethod.MemoryRead, payload)
            if (current !== link || revision != memoryRevision) return
            val snapshot = RemoteApi.readMemorySnapshot(result)
            mutate { it.copy(memory = snapshot, loadingMemory = false) }
        } catch (error: Throwable) {
            if (revision == memoryRevision) {
                mutate { it.copy(loadingMemory = false) }
                reportError(error)
            }
        }
    }

    suspend fun saveMemory(scope: String, content: String, cwd: String? = null): Boolean {
        val current = link ?: return false
        val state = _state.value
        val snapshot = state.memory ?: return false
        if (state.loadingMemory || state.memoryCwd != cwd || !state.online || state.link.desktop?.memory != true) return false
        when (scope) {
            "user" -> if (cwd != null) return false
            "project" -> if (cwd.isNullOrBlank() || snapshot.project == null ||
                state.projects.none { !it.isConversation && it.cwd == cwd }
            ) return false
            else -> return false
        }
        val revision = memoryRevision
        return try {
            val payload = buildJsonObject {
                put("scope", scope)
                put("content", content)
                if (cwd != null) put("cwd", cwd)
            }
            current.request(RemoteRequestMethod.MemoryWrite, payload)
            // The editor may already have moved to another project by the time the write finishes.
            if (revision == memoryRevision && current === link) loadMemory(cwd)
            true
        } catch (error: Throwable) {
            if (revision == memoryRevision) reportError(error)
            false
        }
    }

    suspend fun refreshResources(sessionId: String? = null) {
        if (_state.value.link.desktop?.resources != true) {
            mutate { it.copy(loadingResources = false) }
            return
        }
        mutate { it.copy(loadingResources = true) }
        try {
            val payload =
                if (!sessionId.isNullOrBlank()) {
                    buildJsonObject { put("sessionId", sessionId) }
                } else {
                    null
                }
            val result = requireLink().request(RemoteRequestMethod.ResourceList, payload)
            val items = RemoteApi.readResourceItems(result)
            mutate { it.copy(resources = items, loadingResources = false) }
        } catch (error: Throwable) {
            mutate { it.copy(loadingResources = false) }
            reportError(error)
        }
    }

    // ---- Activity Panel ----

    suspend fun fetchSessionActivity(sessionId: String): RemoteSessionActivitySnapshot {
        if (_state.value.link.desktop?.activity != true) return RemoteSessionActivitySnapshot()
        return runCatching {
            val result = requireLink().request(RemoteRequestMethod.SessionActivity, sessionId = _state.value.resolve(sessionId))
            RemoteWorkspaceFeaturesApi.readSessionActivity(result)
        }.getOrDefault(RemoteSessionActivitySnapshot())
    }

    // ---- Knowledge Base ----

    suspend fun refreshKnowledge() {
        if (_state.value.link.desktop?.knowledge != true) {
            mutate { it.copy(loadingKnowledge = false) }
            return
        }
        mutate { it.copy(loadingKnowledge = true) }
        try {
            val parsed = RemoteWorkspaceFeaturesApi.readKnowledgeList(requireLink().request(RemoteRequestMethod.KnowledgeList))
            mutate { it.copy(knowledgeProcessing = parsed.processing, knowledgeBases = parsed.bases, loadingKnowledge = false) }
        } catch (error: Throwable) {
            mutate { it.copy(loadingKnowledge = false) }
            reportError(error)
        }
    }

    suspend fun knowledgeRecord(id: String?): KnowledgeRecordResult {
        val current = link ?: return KnowledgeRecordResult.Failed
        val status = state.value.link.desktop
        if (!state.value.online || status?.knowledge != true || status.knowledgeRecords != true) return KnowledgeRecordResult.Failed
        return try {
            val payload = buildJsonObject { if (id != null) put("id", id) }
            val result = current.request(RemoteRequestMethod.KnowledgeRecords, payload)
            if (current !== link || !state.value.online || state.value.link.desktop?.knowledgeRecords != true) return KnowledgeRecordResult.Failed
            RemoteWorkspaceFeaturesApi.readKnowledgeRecord(result, id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            KnowledgeRecordResult.Failed
        }
    }

    suspend fun listKnowledgeDir(kbId: String, relPath: String = ""): List<RemoteKnowledgeEntry>? {
        val current = link ?: return null
        if (!state.value.online || state.value.link.desktop?.knowledge != true) return null
        return try {
            val payload = buildJsonObject { put("kbId", kbId); put("relPath", relPath) }
            val response = current.request(RemoteRequestMethod.KnowledgeDir, payload)
            if (current !== link || !state.value.online) return null
            RemoteWorkspaceFeaturesApi.readKnowledgeDirectory(response, kbId, relPath)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    suspend fun applyKnowledgeBatch(batch: KnowledgeBatch): KnowledgeBatchResult {
        val current = link ?: return KnowledgeBatchResult.Uncertain
        val snapshot = state.value
        if (!snapshot.online || snapshot.desktop?.pairingId != batch.pairingId ||
            snapshot.link.desktop?.knowledge != true || snapshot.link.desktop.knowledgeBatch != true
        ) return KnowledgeBatchResult.Uncertain
        val payload = batch.payload() ?: return KnowledgeBatchResult.Uncertain
        return try {
            val reply = current.request(RemoteRequestMethod.KnowledgeBatch, payload)
            if (current !== link || !state.value.online) KnowledgeBatchResult.Uncertain else batch.receipt(reply)
        } catch (error: CancellationException) {
            throw error
        } catch (error: RemoteRequestException) {
            if (error.remoteError.code == RemoteErrorCode.Busy) KnowledgeBatchResult.Busy else KnowledgeBatchResult.Uncertain
        } catch (_: Exception) {
            KnowledgeBatchResult.Uncertain
        }
    }

    suspend fun scanKnowledge(): Boolean {
        if (_state.value.link.desktop?.knowledge != true) return false
        return try {
            requireLink().request(RemoteRequestMethod.KnowledgeScan)
            refreshKnowledge()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun createKnowledgeBase(name: String): Boolean {
        if (_state.value.link.desktop?.knowledge != true) return false
        return try {
            requireLink().request(RemoteRequestMethod.KnowledgeCreate, buildJsonObject { put("name", name) })
            refreshKnowledge()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun deleteKnowledge(kbId: String, relPath: String? = null): Boolean {
        if (_state.value.link.desktop?.knowledge != true) return false
        return try {
            val payload = buildJsonObject {
                put("kbId", kbId)
                if (!relPath.isNullOrBlank()) put("relPath", relPath)
            }
            requireLink().request(RemoteRequestMethod.KnowledgeDelete, payload)
            refreshKnowledge()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun readKnowledgeFile(kbId: String, relPath: String, wiki: Boolean = false): RemoteKnowledgeReadResponse? {
        if (_state.value.link.desktop?.knowledge != true) return null
        return runCatching {
            val payload = buildJsonObject {
                put("kbId", kbId)
                put("relPath", relPath)
                put("wiki", wiki)
            }
            val current = requireLink()
            if (_state.value.link.desktop?.chunkedUploads == true) {
                var name = relPath.substringAfterLast('/')
                val file = RemoteFileReader.read(relPath, { RemoteFileReader.chunkBytes(_state.value.link.channel) }) { range ->
                    val result = current.request(RemoteRequestMethod.KnowledgeRead, JsonObject((range - "path") + payload))
                    (result as? JsonObject)?.string("name")?.let { name = it }
                    result
                }
                RemoteKnowledgeReadResponse(name, file.mimeType, kotlin.io.encoding.Base64.encode(file.data), file.data.size, wiki)
            } else {
                RemoteWorkspaceFeaturesApi.readKnowledgeFile(current.request(RemoteRequestMethod.KnowledgeRead, payload))
            }
        }.getOrElse { reportError(it); null }
    }

    // ---- Agent Teams ----

    suspend fun refreshTeams() {
        val current = link ?: return
        if (_state.value.link.desktop?.teams != true) return
        mutate { it.copy(loadingTeams = true) }
        try {
            val catalog = RemoteWorkspaceFeaturesApi.readTeamCatalog(current.request(RemoteRequestMethod.TeamCatalog))
            if (current === link) mutate {
                it.copy(agentProfiles = catalog.agents, agentTeams = catalog.teams, teamSessions = catalog.sessions)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
        } finally {
            if (current === link) mutate { it.copy(loadingTeams = false) }
        }
    }

    suspend fun updateTeamMembers(draft: TeamMembersDraft): WorkspaceSaveResult {
        val state = _state.value
        val management = state.link.desktop?.teamManagement == true
        if (!management && state.link.desktop?.teamMembers != true) return WorkspaceSaveResult.Failed
        val payload = draft.payload(management) ?: return WorkspaceSaveResult.Failed
        if (draft.team != null && draft.team !in state.agentTeams) return WorkspaceSaveResult.Conflict
        return sendTeamChange(if (management) RemoteRequestMethod.TeamManage else RemoteRequestMethod.TeamMembersUpdate, payload)
    }

    suspend fun manageTeam(change: TeamChange): WorkspaceSaveResult {
        val state = _state.value
        if (state.link.desktop?.teamManagement != true) return WorkspaceSaveResult.Failed
        val payload = change.payload() ?: return WorkspaceSaveResult.Failed
        val agent = change.profile
        if (agent != null && agent !in state.agentProfiles) return WorkspaceSaveResult.Conflict
        if (change is TeamChange.DeleteTeam && change.team !in state.agentTeams) return WorkspaceSaveResult.Conflict
        return sendTeamChange(RemoteRequestMethod.TeamManage, payload)
    }

    private suspend fun sendTeamChange(method: RemoteRequestMethod, payload: JsonObject): WorkspaceSaveResult {
        val current = link ?: return WorkspaceSaveResult.Failed
        if (!_state.value.online || _state.value.link.desktop?.teams != true) return WorkspaceSaveResult.Failed
        return try {
            val result = current.request(method, payload) as? JsonObject
                ?: return WorkspaceSaveResult.Failed
            if (current !== link) return WorkspaceSaveResult.Failed
            val outcome = when {
                result["conflict"] == JsonPrimitive(true) -> WorkspaceSaveResult.Conflict
                result["saved"] == JsonPrimitive(true) -> WorkspaceSaveResult.Saved
                else -> return WorkspaceSaveResult.Failed
            }
            refreshTeams()
            outcome
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            WorkspaceSaveResult.Failed
        }
    }

    suspend fun getTeamSession(sessionId: String, coordinationSessionPath: String? = null): RemoteTeamSessionSnapshot? {
        if (_state.value.link.desktop?.teams != true) return null
        return runCatching {
            val payload = buildJsonObject {
                put("sessionId", sessionId)
                if (!coordinationSessionPath.isNullOrBlank()) put("coordinationSessionPath", coordinationSessionPath)
            }
            RemoteWorkspaceFeaturesApi.readTeamSessionSnapshot(requireLink().request(RemoteRequestMethod.TeamSessionGet, payload))
        }.getOrElse { reportError(it); null }
    }

    suspend fun createTeamSession(teamId: String): RemoteTeamSessionSnapshot? {
        if (_state.value.link.desktop?.teams != true) return null
        return runCatching {
            val snap =
                RemoteWorkspaceFeaturesApi.readTeamSessionSnapshot(
                    requireLink().request(RemoteRequestMethod.TeamSessionCreate, buildJsonObject { put("teamId", teamId) }),
                )
            refreshTeams()
            snap
        }.getOrElse { reportError(it); null }
    }

    suspend fun sendTeamMessage(
        sessionId: String,
        text: String,
        targetMemberIds: List<String> = emptyList(),
        attachments: List<PromptAttachment> = emptyList(),
        memberMentions: List<RemoteTeamMessageMention> = emptyList(),
    ): Boolean {
        val current = link ?: return false
        if (!_state.value.online || _state.value.link.desktop?.teams != true) return false
        if (attachments.isNotEmpty() && _state.value.link.desktop?.teamAttachments != true) return false
        return try {
            val ids = uploadAttachments(current, sessionId, attachments, RemoteRequestMethod.TeamSessionUpload)
            val payload = buildJsonObject {
                put("sessionId", sessionId)
                put("text", text)
                if (ids.isNotEmpty()) put("attachments", JsonArray(ids.map(::JsonPrimitive)))
                if (targetMemberIds.isNotEmpty()) {
                    put("targetMemberIds", buildJsonArray { targetMemberIds.forEach { add(JsonPrimitive(it)) } })
                }
                if (memberMentions.isNotEmpty()) {
                    put("memberMentions", buildJsonArray {
                        memberMentions.forEach { mention ->
                            add(buildJsonObject {
                                put("participantId", mention.participantId)
                                put("handle", mention.handle)
                                put("start", mention.start)
                                put("end", mention.end)
                            })
                        }
                    })
                }
            }
            val response = current.request(RemoteRequestMethod.TeamSessionSend, payload) as? JsonObject
            current === link && response?.get("accepted") == JsonPrimitive(true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            reportError(error)
            false
        }
    }

    suspend fun abortTeamSession(sessionId: String) {
        if (_state.value.link.desktop?.teams != true) return
        runCatching {
            requireLink().request(RemoteRequestMethod.TeamSessionAbort, buildJsonObject { put("sessionId", sessionId) })
        }
    }

    // ---- Batch Tasks ----

    suspend fun refreshBatchProjects() {
        val current = link ?: return
        if (_state.value.link.desktop?.batchTasks != true) return
        mutate { it.copy(loadingBatch = true) }
        try {
            val projects = RemoteWorkspaceFeaturesApi.readBatchProjects(current.request(RemoteRequestMethod.BatchList))
            if (current === link) mutate { it.copy(batchProjects = projects) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
        } finally {
            if (current === link) mutate { it.copy(loadingBatch = false) }
        }
    }

    suspend fun loadBatchOptions(project: RemoteBatchProjectSummary?): BatchOptions? {
        val current = link ?: return null
        val state = _state.value
        if (!state.online || state.link.desktop?.batchTasks != true || state.link.desktop.batchConfiguration != true) return null
        return try {
            val revision = project?.let {
                buildJsonObject {
                    put("projectId", it.id)
                    put("updatedAt", it.updatedAt)
                }
            }
            val result = current.request(RemoteRequestMethod.BatchOptions, revision)
            if (current === link) BatchOptions.read(result) else null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            null
        }
    }

    suspend fun updateBatchProject(project: RemoteBatchProjectSummary, request: RemoteBatchCreateRequest): Boolean {
        val current = link ?: return false
        val state = _state.value
        if (!state.online || state.link.desktop?.batchTasks != true || state.link.desktop.batchConfiguration != true ||
            !request.isValid(state.projects, editing = true) ||
            state.batchProjects.none { it.id == project.id && it.updatedAt == project.updatedAt }
        ) return false
        return try {
            val result = current.request(RemoteRequestMethod.BatchUpdate, request.toJson(project)) as? JsonObject ?: return false
            val revision = (result["updatedAt"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull ?: return false
            if (current !== link || result["projectId"] != JsonPrimitive(project.id) || revision <= project.updatedAt) return false
            refreshBatchProjects()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            false
        }
    }

    suspend fun recoverBatch(project: RemoteBatchProjectSummary, action: BatchRecovery): Boolean {
        val current = link ?: return false
        val state = _state.value
        val expected = action.targets(project)
        if (!state.online || state.link.desktop?.batchTasks != true || state.link.desktop.batchConfiguration != true ||
            expected.isEmpty() || state.batchProjects.none { it.id == project.id && it.updatedAt == project.updatedAt }
        ) return false
        return try {
            val result = current.request(RemoteRequestMethod.BatchRecover, action.toJson(project, expected))
            if (current !== link) return false
            refreshBatchProjects()
            action.accepts(result, expected)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            false
        }
    }

    suspend fun createBatchProject(request: RemoteBatchCreateRequest): BatchCreationResult {
        val current = link ?: return BatchCreationResult.Failed
        val state = _state.value
        if (!state.online || state.link.desktop?.batchTasks != true ||
            state.link.desktop.batchCreate != true || !request.isValid(state.projects) ||
            (request.configuration != null && state.link.desktop.batchConfiguration != true)
        ) return BatchCreationResult.Failed
        return try {
            val result = current.request(RemoteRequestMethod.BatchCreate, request.toJson()) as? JsonObject
                ?: return BatchCreationResult.Failed
            if (current !== link) return BatchCreationResult.Failed
            if (result["nameTaken"] == JsonPrimitive(true)) return BatchCreationResult.NameTaken
            if (result.string("projectId").isNullOrBlank()) return BatchCreationResult.Failed
            refreshBatchProjects()
            BatchCreationResult.Created
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (current === link) reportError(error)
            BatchCreationResult.Failed
        }
    }

    suspend fun runBatchAction(action: String, projectId: String, taskId: String? = null): Boolean {
        if (_state.value.link.desktop?.batchTasks != true) return false
        return try {
            val payload = buildJsonObject {
                put("action", action)
                put("projectId", projectId)
                if (!taskId.isNullOrBlank()) put("taskId", taskId)
            }
            requireLink().request(RemoteRequestMethod.BatchAction, payload)
            refreshBatchProjects()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    // ---- Workspace Admin ----

    suspend fun refreshArchivedSessions() {
        if (_state.value.link.desktop?.workspaceAdmin != true) {
            mutate { it.copy(loadingArchived = false) }
            return
        }
        mutate { it.copy(loadingArchived = true) }
        try {
            val list = RemoteWorkspaceFeaturesApi.readArchivedSessions(requireLink().request(RemoteRequestMethod.SessionArchivedList))
            mutate { it.copy(archivedSessions = list, loadingArchived = false) }
        } catch (error: Throwable) {
            mutate { it.copy(loadingArchived = false) }
            reportError(error)
        }
    }

    suspend fun archiveSession(sessionId: String, archived: Boolean): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.SessionArchive,
                buildJsonObject { put("archived", archived) },
                sessionId = _state.value.resolve(sessionId),
            )
            if (archived) mutate { it.withoutSession(it.resolve(sessionId)) }
            refreshSessions()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun unarchiveSession(path: String): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.SessionArchive,
                buildJsonObject { put("archived", false); put("path", path) },
            )
            refreshArchivedSessions()
            refreshSessions()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun moveSessionToSpace(sessionId: String, spaceId: String?): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.SessionSpace,
                buildJsonObject {
                    if (spaceId.isNullOrBlank()) put("spaceId", kotlinx.serialization.json.JsonNull)
                    else put("spaceId", spaceId)
                },
                sessionId = _state.value.resolve(sessionId),
            )
            refreshSessions()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun uninstallSkill(name: String): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(RemoteRequestMethod.SkillUninstall, buildJsonObject { put("name", name) })
            loadSkills(null)
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun toggleSkill(name: String): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(RemoteRequestMethod.SkillToggle, buildJsonObject { put("name", name) })
            loadSkills(null)
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun installMarketSkill(slug: String): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(RemoteRequestMethod.SkillInstall, buildJsonObject { put("slug", slug) })
            loadSkills(null)
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun respondToPlanReview(sessionId: String, requestId: String, decision: String, feedback: String? = null): Boolean {
        if (_state.value.link.desktop?.activity != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.SessionPlanRespond,
                buildJsonObject {
                    put("requestId", requestId)
                    put("decision", decision)
                    if (!feedback.isNullOrBlank()) put("feedback", feedback)
                },
                sessionId = _state.value.resolve(sessionId),
            )
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun runSessionActivityAction(
        sessionId: String,
        action: String,
        taskId: String? = null,
        permissionMode: String? = null,
    ): Boolean {
        if (_state.value.link.desktop?.activity != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.SessionActivityAction,
                buildJsonObject {
                    put("action", action)
                    if (!taskId.isNullOrBlank()) put("taskId", taskId)
                    if (!permissionMode.isNullOrBlank()) put("permissionMode", permissionMode)
                },
                sessionId = _state.value.resolve(sessionId),
            )
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun retrySession(sessionId: String): Boolean =
        try {
            requireLink().request(RemoteRequestMethod.SessionRetry, sessionId = _state.value.resolve(sessionId))
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }

    suspend fun compactSession(sessionId: String): Boolean =
        try {
            requireLink().request(RemoteRequestMethod.SessionCompact, sessionId = _state.value.resolve(sessionId))
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }

    suspend fun retryFailedKnowledge(): Boolean {
        if (_state.value.link.desktop?.knowledge != true) return false
        return try {
            requireLink().request(RemoteRequestMethod.KnowledgeRetry)
            refreshKnowledge()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun renameKnowledge(kbId: String, newName: String, relPath: String? = null): Boolean {
        if (_state.value.link.desktop?.knowledge != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.KnowledgeRename,
                buildJsonObject {
                    put("kbId", kbId)
                    put("newName", newName)
                    if (!relPath.isNullOrBlank()) put("relPath", relPath)
                },
            )
            refreshKnowledge()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    @kotlin.OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    suspend fun uploadKnowledgeFile(kbId: String, name: String, bytes: ByteArray): Boolean {
        if (_state.value.link.desktop?.knowledge != true) return false
        return try {
            val current = requireLink()
            val fields = buildJsonObject {
                put("kbId", kbId)
                put("name", name)
            }
            val response = RemoteUpload.send(bytes, fields, _state.value.link.desktop?.chunkedUploads == true, { _state.value.link.channel }) {
                current.request(RemoteRequestMethod.KnowledgeUpload, it)
            }
            check((response as? JsonObject)?.get("uploaded") == JsonPrimitive(true))
            refreshKnowledge()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun renameTeamSession(sessionId: String, title: String, coordinationSessionPath: String? = null): Boolean {
        if (_state.value.link.desktop?.teams != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.TeamSessionRename,
                buildJsonObject {
                    put("sessionId", sessionId)
                    put("title", title)
                    if (!coordinationSessionPath.isNullOrBlank()) put("coordinationSessionPath", coordinationSessionPath)
                },
            )
            refreshTeams()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun deleteTeamSession(sessionId: String, coordinationSessionPath: String? = null): Boolean {
        if (_state.value.link.desktop?.teams != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.TeamSessionDelete,
                buildJsonObject {
                    put("sessionId", sessionId)
                    if (!coordinationSessionPath.isNullOrBlank()) put("coordinationSessionPath", coordinationSessionPath)
                },
            )
            refreshTeams()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun createSpace(name: String): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(RemoteRequestMethod.SpaceCreate, buildJsonObject { put("name", name) })
            refreshProjects()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun renameSpace(id: String, name: String): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(
                RemoteRequestMethod.SpaceRename,
                buildJsonObject {
                    put("id", id)
                    put("name", name)
                },
            )
            refreshProjects()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun deleteSpace(id: String): Boolean {
        if (_state.value.link.desktop?.workspaceAdmin != true) return false
        return try {
            requireLink().request(RemoteRequestMethod.SpaceDelete, buildJsonObject { put("id", id) })
            refreshProjects()
            refreshSessions()
            true
        } catch (error: Throwable) {
            reportError(error)
            false
        }
    }

    suspend fun fetchGitStatus(sessionId: String): org.astravia.android.domain.remote.RemoteGitStatusResponse =
        try {
            val result =
                requireLink().request(
                    RemoteRequestMethod.ProjectGitStatus,
                    sessionId = _state.value.resolve(sessionId),
                )
            org.astravia.android.domain.remote.RemoteWorkspaceFeaturesApi.readGitStatus(result)
        } catch (_: Throwable) {
            org.astravia.android.domain.remote.RemoteGitStatusResponse()
        }

    private fun currentTitle(sessionId: String, fallback: String): String =
        _state.value.session(sessionId)?.title?.takeIf { it.isNotBlank() } ?: fallback.take(TITLE_FALLBACK_LENGTH)

    private fun <T> loadList(key: String, serializer: kotlinx.serialization.KSerializer<T>): List<T> =
        platform.settings.getStringOrNull(key)?.let { runCatching { json.decodeFromString(ListSerializer(serializer), it) }.getOrNull() }.orEmpty()

    private fun <T> saveList(key: String, serializer: kotlinx.serialization.KSerializer<T>, list: List<T>) {
        platform.settings[key] = json.encodeToString(ListSerializer(serializer), list)
    }

    companion object {
        const val PREFERENCES_KEY = "astravia.preferences"
        const val DEVICE_ID_KEY = "astravia.device.id"

        /** The computer the last unpairing left, whose sessions stay readable. */
        const val UNLINKED_KEY = "astravia.unlinkedDesktop"

        /** The computer whose plugin files are on this phone. */
        private const val PLUGIN_FILES_OWNER_KEY = "astravia.pluginFilesOwner"
        const val PROJECTS_KEY_PREFIX = "astravia.projects."
        const val SPACES_KEY_PREFIX = "astravia.spaces."
        const val MODELS_KEY_PREFIX = "astravia.models."

        /** Per desktop: each session's `updatedAt` when its chat was last synced to the phone. */
        const val SYNCED_KEY_PREFIX = "astravia.synced."
        const val LAST_MODEL_KEY_PREFIX = "astravia.lastModel."

        private const val SESSION_LIST_LIMIT = 80
        private const val HISTORY_LIMIT = 80

        /** How many of the most recent sessions keep their whole chat on the phone. */
        const val RECENT_SYNC_LIMIT = 20
        private val syncedSerializer = MapSerializer(String.serializer(), Long.serializer())
        private const val TRANSCRIPT_SAVE_DELAY_MS = 400L
        private const val SEQUENCE_SAVE_DELAY_MS = 2_000L
        private const val TITLE_FALLBACK_LENGTH = 60
        private val json = Json { ignoreUnknownKeys = true }

        private fun decodePreferences(raw: String?): MirrorPreferences =
            raw?.let { runCatching { json.decodeFromString(MirrorPreferences.serializer(), it) }.getOrNull() } ?: MirrorPreferences()

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.jsonPrimitive?.content
    }
}
