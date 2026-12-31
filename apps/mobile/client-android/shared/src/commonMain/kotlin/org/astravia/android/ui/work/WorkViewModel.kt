package org.astravia.android.ui.work

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.astravia.android.domain.pluginviews.PluginViewSource
import org.astravia.android.domain.remote.SessionTerminal
import org.astravia.android.domain.remote.SessionDiagnostics
import org.astravia.android.domain.remote.ToolCard
import org.astravia.android.domain.work.AutomationHistorySource
import org.astravia.android.domain.work.KnowledgeBatch
import org.astravia.android.domain.work.ProjectReferencePage
import org.astravia.android.domain.work.ProjectReferenceScope
import org.astravia.android.domain.work.ProjectRequest
import org.astravia.android.domain.work.ProjectResult
import org.astravia.android.domain.work.ChatExport
import org.astravia.android.domain.work.HtmlChatExport
import org.astravia.android.domain.work.ToolOutput
import org.astravia.android.domain.work.ToolOutputException
import org.astravia.android.domain.work.ToolOutputProblem
import org.astravia.android.domain.remote.GoalAction
import org.astravia.android.domain.remote.GoalResult
import org.astravia.android.domain.remote.RemoteAgentProfileSummary
import org.astravia.android.domain.remote.TimelineHit
import org.astravia.android.domain.remote.SearchFilters
import org.astravia.android.domain.remote.TagChange
import org.astravia.android.domain.remote.TagCatalog
import org.astravia.android.domain.remote.TimelinePage
import org.astravia.android.domain.remote.MessageVersion
import org.astravia.android.domain.remote.MessageVersions
import org.astravia.android.domain.remote.MessageVersionAction
import org.astravia.android.domain.remote.MessageVersionResult
import org.astravia.android.domain.remote.QueueAction
import org.astravia.android.domain.remote.QueueRecall
import org.astravia.android.domain.remote.BatchOptions
import org.astravia.android.domain.remote.BatchRecovery
import org.astravia.android.domain.remote.RemoteBatchProjectSummary
import org.astravia.android.domain.remote.BatchCreationResult
import org.astravia.android.domain.remote.RemoteBatchCreateRequest
import org.astravia.android.domain.remote.AutomationPreviewResult
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.remote.WorkspaceSaveResult
import org.astravia.android.domain.remote.TeamMembersDraft
import org.astravia.android.domain.remote.TeamChange
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.domain.remote.RemoteFileInfo
import org.astravia.android.domain.remote.RemoteQuestionAnswer
import org.astravia.android.domain.remote.RemoteSessionActivitySnapshot
import org.astravia.android.domain.remote.RemoteGitStatusResponse
import org.astravia.android.domain.remote.RemoteSessionState
import org.astravia.android.domain.work.DesktopMirror
import org.astravia.android.domain.work.FileCommand
import org.astravia.android.domain.work.FileManagementResult
import org.astravia.android.domain.work.FileEditSnapshot
import org.astravia.android.domain.work.IncomingShare
import org.astravia.android.domain.work.MirrorPreferences
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ModelChoice
import org.astravia.android.domain.work.ProjectScope
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.work.SessionFilter

/** New Session's choices, kept to put back if starting the session fails. */
data class NewSessionStart(
    val draft: PromptDraft,
    val target: ProjectScope.Target,
    val modelChoice: ModelChoice,
    val asGoal: Boolean = false,
    val agent: RemoteAgentProfileSummary? = null,
)

/** What the desktop screens can ask for; the view model runs each on the mirror. */
interface WorkActions {
    suspend fun sessionTags(desktopId: String, sessionId: String?, change: TagChange): TagCatalog? = null
    fun open(sessionId: String)

    fun loadOlderHistory(sessionId: String) {}

    suspend fun toolOutput(sessionId: String, tool: ToolCard): ToolOutput = throw ToolOutputException(ToolOutputProblem.Unavailable)

    fun followUp(sessionId: String, draft: PromptDraft) {}

    suspend fun fileReferences(scope: ProjectReferenceScope, query: String): ProjectReferencePage? = null

    suspend fun sessionGoal(sessionId: String, action: GoalAction): GoalResult = GoalResult.Failed

    suspend fun exportChat(sessionId: String): ChatExport = throw ToolOutputException(ToolOutputProblem.Unavailable)

    fun terminal(sessionId: String): SessionTerminal? = null

    suspend fun diagnostics(sessionId: String): SessionDiagnostics? = null

    suspend fun exportHtml(sessionId: String): HtmlChatExport = throw ToolOutputException(ToolOutputProblem.Unavailable)

    suspend fun timeline(sessionId: String, query: String, after: TimelinePage? = null): TimelinePage? = null

    suspend fun locateMessage(sessionId: String, hit: TimelineHit): Boolean = false

    suspend fun messageVersions(sessionId: String, after: MessageVersions? = null): MessageVersionResult = MessageVersionResult.Failed

    suspend fun changeMessageVersion(
        sessionId: String,
        page: MessageVersions,
        item: MessageVersion,
        action: MessageVersionAction,
    ): MessageVersionResult = MessageVersionResult.Failed

    fun changeQueue(sessionId: String, action: QueueAction, itemId: String? = null) {}

    suspend fun swapQueued(sessionId: String, first: String, second: String): Boolean = false

    suspend fun recallFollowUp(sessionId: String, itemId: String): QueueRecall = QueueRecall.Failed

    fun send(sessionId: String, draft: PromptDraft)

    fun stop(sessionId: String)

    fun resync(sessionId: String)

    fun rename(sessionId: String, title: String)

    fun setPinned(sessionId: String, pinned: Boolean)

    fun delete(sessionId: String)

    /** Sends what changed between the session's state and the sheet's `next`. */
    fun configure(sessionId: String, next: ModelChoice, current: RemoteSessionState)

    fun setDraft(sessionId: String, draft: PromptDraft)

    /** Refreshes the skills a prompt in `cwd` may reference (ADR-0137). */
    fun loadSkills(cwd: String?) {}

    /** The session's files on the desktop (ADR-0139); null where they cannot be read. */
    fun files(sessionId: String): FileSource? = null

    /** What the session's plugin view cards need (ADR-0173); null where the phone keeps no plugin files. */
    fun pluginViewSource(sessionId: String): PluginViewSource? = null

    /** Answers the question the desktop is waiting on, or cancels it. */
    fun respond(sessionId: String, requestId: String, answers: List<RemoteQuestionAnswer>, cancelled: Boolean = false)

    fun clearError()
}

/** The same task editor can be opened from a session without leaving its draft. */
interface SessionAutomationActions : WorkActions {
    fun loadMoreSessions()
    suspend fun sessionAgents(): List<RemoteAgentProfileSummary>?
    suspend fun automationModels(): List<RemoteModelOption>?
    suspend fun automationPreview(request: RemoteAutomationCreateRequest): AutomationPreviewResult
    fun createAutomation(request: RemoteAutomationCreateRequest, onDone: (Boolean) -> Unit = {})
}

/** Session activity controls are only offered for a connected desktop with the activity capability. */
interface SessionActivityActions {
    suspend fun taskOutput(sessionId: String, taskId: String): ToolOutput = throw ToolOutputException(ToolOutputProblem.Unavailable)

    suspend fun fetchSessionActivity(sessionId: String): RemoteSessionActivitySnapshot

    suspend fun respondToPlanReview(sessionId: String, requestId: String, decision: String, feedback: String?): Boolean

    suspend fun runSessionActivityAction(sessionId: String, action: String, taskId: String?, permissionMode: String?): Boolean

    suspend fun fetchGitStatus(sessionId: String): RemoteGitStatusResponse
}

/**
 * The desktop screens' view of [DesktopMirror]: its state, the composer drafts
 * (kept per session, so leaving a chat does not lose what was typed), and the
 * actions, each run on the view model's main-thread scope like the mirror itself.
 */
class WorkViewModel(private val mirror: DesktopMirror) : ViewModel(), SessionAutomationActions, SessionActivityActions {
    val state: StateFlow<MirrorState> = mirror.state

    private val _drafts = MutableStateFlow<Map<String, PromptDraft>>(emptyMap())
    val drafts: StateFlow<Map<String, PromptDraft>> = _drafts.asStateFlow()

    private class DraftOwner(val desktopKey: String?) {
        val sending = mutableSetOf<String>()
        var newSessionRevision = 0L
        var failedStart: NewSessionStart? = null
    }

    private var owner = DraftOwner(state.value.desktop?.desktopIdentityKey)

    init {
        viewModelScope.launch {
            state.map { it.desktop?.desktopIdentityKey }.distinctUntilChanged().collect { currentOwner() }
        }
    }

    // Unpairing keeps the same desktop identity. A different computer must never
    // inherit its drafts, including callbacks still in flight for the old one.
    private fun currentOwner(): DraftOwner {
        val key = state.value.desktop?.desktopIdentityKey
        if (owner.desktopKey != key) {
            owner = DraftOwner(key)
            _drafts.value = emptyMap()
        }
        return owner
    }

    private val _filter = MutableStateFlow(SessionFilter())
    val filter: StateFlow<SessionFilter> = _filter.asStateFlow()

    fun setFilter(filter: SessionFilter) {
        _filter.value = filter
    }

    /** Pull to refresh: the session list, then the projects it is filtered by. */
    suspend fun refresh() {
        mirror.refreshSessions(reloadOlder = true)
    }

    /** The desktop's projects, including those the phone has no session for yet. */
    suspend fun refreshProjects() {
        mirror.refreshProjects()
    }

    fun reconnect() {
        mirror.refreshLink()
    }

    /** The remote screen opened or closed; the desktop captures only in between. */
    fun setScreenOpen(open: Boolean) {
        mirror.setScreenOpen(open)
    }

    fun setPreferences(update: (MirrorPreferences) -> MirrorPreferences) {
        mirror.setPreferences(update)
    }

    /** Stops a pairing that waits for the computer's approval. */
    fun cancelPairing() {
        mirror.cancelPairing()
    }

    /** Unpairs; what was being typed stays too, for when this computer is paired again. */
    fun unpair() = mirror.unpair()

    /** Restore the choices once. The current text and files already live in the composer. */
    fun takeFailedStart(): NewSessionStart? {
        val desktop = currentOwner()
        return desktop.failedStart.also { desktop.failedStart = null }
    }

    fun importShare(share: IncomingShare, expectedDesktop: String?): Boolean {
        val desktop = state.value
        if (!desktop.paired || !desktop.online || expectedDesktop == null || currentOwner().desktopKey != expectedDesktop) return false
        val merged = share.into(_drafts.value[NEW_SESSION_DRAFT] ?: PromptDraft()) ?: return false
        setDraft(NEW_SESSION_DRAFT, merged)
        return true
    }

    override suspend fun sessionAgents(): List<RemoteAgentProfileSummary>? = mirror.sessionAgents()

    /** Readies New Session: the projects to start in and the models to start with. */
    suspend fun prepareNewSession() {
        mirror.refreshProjects()
        mirror.loadNewSessionModels()
    }

    /**
     * Opens the chat at once on a local id while the desktop creates the session
     * behind it. Never open a temporary chat if the prompt was rejected immediately.
     */
    fun startSession(start: NewSessionStart, onFailure: () -> Unit): String? {
        if (start.asGoal && !start.draft.canStartGoal) return null
        val desktop = currentOwner()
        var revision = desktop.newSessionRevision
        val id =
            mirror.startSession(
                text = start.draft.promptText,
                place = start.target,
                modelKey = start.modelChoice.modelKey,
                thinkingLevel = start.modelChoice.thinkingLevel,
                attachments = start.draft.attachments,
                references = start.draft.references,
                asGoal = start.asGoal,
                agentProfileId = start.agent?.id,
                onFailure = {
                    if (desktop === currentOwner()) {
                        if (desktop.newSessionRevision == revision) {
                            setDraft(NEW_SESSION_DRAFT, start.draft)
                            desktop.failedStart = start
                        }
                        onFailure()
                    }
                },
            ) ?: return null
        // A local validation failure can run the callback synchronously on Main.immediate.
        if (desktop.newSessionRevision != revision) return null
        setDraft(NEW_SESSION_DRAFT, PromptDraft())
        revision = desktop.newSessionRevision
        return id
    }

    companion object {
        /** New Session's composer draft, kept like a chat's. */
        const val NEW_SESSION_DRAFT = "new-session"
    }

    fun desktopSettings() = mirror.desktopSettings()

    suspend fun searchSessions(query: String, desktopId: String, filters: SearchFilters, before: String?) =
        mirror.searchSessions(query, desktopId, filters, before)

    override suspend fun sessionTags(desktopId: String, sessionId: String?, change: TagChange) =
        mirror.sessionTags(desktopId, sessionId, change)

    override fun loadMoreSessions() {
        viewModelScope.launch { mirror.loadMoreSessions() }
    }

    override fun loadOlderHistory(sessionId: String) {
        viewModelScope.launch { mirror.loadOlderHistory(sessionId) }
    }

    override fun open(sessionId: String) {
        viewModelScope.launch {
            mirror.openSession(sessionId)
            mirror.loadModels(sessionId)
        }
    }

    /**
     * `sessionId` is the chat's own id, the one its draft is kept under; a chat opened
     * on a local id is sent to the desktop session it became.
     */
    override fun send(sessionId: String, draft: PromptDraft) {
        val desktop = currentOwner()
        if (!draft.canSend || !desktop.sending.add(sessionId)) return
        if (draft.materials == null) setDraft(sessionId, PromptDraft())
        viewModelScope.launch {
            try {
                if (desktop !== currentOwner()) return@launch
                val target = mirror.state.value.resolve(sessionId)
                val sent = mirror.sendPrompt(
                    target, draft.promptText, attachments = draft.attachments, references = draft.references, materials = draft.materials,
                ) != null
                if (desktop !== currentOwner()) return@launch
                val current = _drafts.value[sessionId]
                if (sent && draft.materials != null) {
                    clearAccepted(sessionId, draft)
                } else if (!sent && current == null && draft.materials == null) {
                    setDraft(sessionId, draft)
                }
            } finally {
                desktop.sending.remove(sessionId)
            }
        }
    }

    private fun clearAccepted(sessionId: String, sent: PromptDraft) {
        val current = _drafts.value[sessionId] ?: return
        if (current == sent) setDraft(sessionId, PromptDraft())
        else if (sent.materials != null && current.materials == sent.materials) setDraft(sessionId, current.copy(materials = null))
    }

    override fun followUp(sessionId: String, draft: PromptDraft) {
        val desktop = currentOwner()
        if (!draft.canSend || !desktop.sending.add(sessionId)) return
        val target = mirror.state.value.resolve(sessionId)
        viewModelScope.launch {
            try {
                // Keep the draft until acceptance. Never clear the next draft typed during upload.
                if (desktop !== currentOwner()) return@launch
                if (mirror.followUp(target, draft) && desktop === currentOwner()) clearAccepted(sessionId, draft)
            } finally {
                desktop.sending.remove(sessionId)
            }
        }
    }

    suspend fun projectRequest(request: ProjectRequest): ProjectResult = mirror.projectRequest(request)

    override suspend fun fileReferences(scope: ProjectReferenceScope, query: String): ProjectReferencePage? =
        mirror.fileReferences(scope, query)

    override suspend fun sessionGoal(sessionId: String, action: GoalAction): GoalResult = mirror.sessionGoal(sessionId, action)

    override suspend fun exportChat(sessionId: String): ChatExport = mirror.exportChat(sessionId)

    override fun terminal(sessionId: String) = mirror.terminal(sessionId)

    override suspend fun diagnostics(sessionId: String) = mirror.diagnostics(sessionId)

    override suspend fun exportHtml(sessionId: String): HtmlChatExport = mirror.exportHtml(sessionId)

    override suspend fun timeline(sessionId: String, query: String, after: TimelinePage?): TimelinePage? =
        mirror.timeline(state.value.resolve(sessionId), query, after)

    override suspend fun locateMessage(sessionId: String, hit: TimelineHit): Boolean =
        mirror.locateMessage(state.value.resolve(sessionId), hit)

    override suspend fun messageVersions(sessionId: String, after: MessageVersions?): MessageVersionResult =
        mirror.messageVersions(state.value.resolve(sessionId), after)

    override suspend fun changeMessageVersion(
        sessionId: String,
        page: MessageVersions,
        item: MessageVersion,
        action: MessageVersionAction,
    ): MessageVersionResult = mirror.changeMessageVersion(state.value.resolve(sessionId), page, item, action)

    override fun changeQueue(sessionId: String, action: QueueAction, itemId: String?) {
        val target = mirror.state.value.resolve(sessionId)
        viewModelScope.launch { mirror.changeQueue(target, action, itemId) }
    }

    override suspend fun swapQueued(sessionId: String, first: String, second: String): Boolean =
        mirror.swapQueued(state.value.resolve(sessionId), first, second)

    override suspend fun recallFollowUp(sessionId: String, itemId: String): QueueRecall {
        val desktop = currentOwner()
        if (sessionId in _drafts.value) return QueueRecall.Occupied
        return mirror.recallFollowUp(state.value.resolve(sessionId), itemId) { draft ->
            if (desktop !== currentOwner() || sessionId in _drafts.value) false else {
                setDraft(sessionId, draft)
                true
            }
        }
    }

    override fun stop(sessionId: String) {
        viewModelScope.launch { mirror.abort(sessionId) }
    }

    override fun resync(sessionId: String) {
        viewModelScope.launch { mirror.resync(sessionId) }
    }

    override fun rename(sessionId: String, title: String) {
        viewModelScope.launch { mirror.rename(sessionId, title) }
    }

    override fun setPinned(sessionId: String, pinned: Boolean) {
        viewModelScope.launch { mirror.setPinned(sessionId, pinned) }
    }

    override fun delete(sessionId: String) {
        viewModelScope.launch { mirror.deleteSession(sessionId) }
    }

    /**
     * A new model is sent with the level the sheet kept for it, so the desktop
     * does not fall back to that model's default under the sheet.
     */
    override fun configure(sessionId: String, next: ModelChoice, current: RemoteSessionState) {
        val modelChanged = next.modelKey != current.modelKey
        val modelKey = if (modelChanged) next.modelKey else null
        val level = if (modelChanged || next.thinkingLevel != current.thinkingLevel) next.thinkingLevel else null
        if (modelKey == null && level == null) return
        viewModelScope.launch { mirror.configure(sessionId, modelKey, level) }
    }

    override fun setDraft(sessionId: String, draft: PromptDraft) {
        val desktop = currentOwner()
        val clear = draft.text.isEmpty() && draft.isEmpty
        if (sessionId == NEW_SESSION_DRAFT) {
            desktop.newSessionRevision++
            desktop.failedStart = if (clear) null else desktop.failedStart?.let {
                it.copy(draft = draft, asGoal = it.asGoal && draft.canStartGoal)
            }
        }
        _drafts.update { if (clear) it - sessionId else it + (sessionId to draft) }
    }

    override suspend fun toolOutput(sessionId: String, tool: ToolCard): ToolOutput = mirror.toolOutput(sessionId, tool)

    override fun files(sessionId: String): FileSource =
        object : FileSource {
            private val target: String
                get() = mirror.state.value.resolve(sessionId)

            private val pairing = mirror.state.value.desktop?.pairingId

            override suspend fun manage(command: FileCommand): FileManagementResult =
                if (pairing != null && mirror.state.value.desktop?.pairingId == pairing) mirror.manageFile(target, command)
                else FileManagementResult.Problem.Permission

            override suspend fun list(path: String) = mirror.listFiles(target, path)

            override suspend fun stat(href: String) = mirror.statFile(target, href)

            override suspend fun read(info: RemoteFileInfo) = mirror.readFile(target, info)

            override suspend fun edit(path: String) = mirror.editFile(target, path)

            override suspend fun save(snapshot: FileEditSnapshot, text: String) = mirror.saveFile(target, snapshot, text)

            override suspend fun diff(path: String) = mirror.fetchGitDiff(target, path)
        }

    override fun pluginViewSource(sessionId: String): PluginViewSource? = mirror.pluginViewSource(sessionId)

    override fun loadSkills(cwd: String?) {
        viewModelScope.launch { mirror.loadSkills(cwd) }
    }

    override fun respond(sessionId: String, requestId: String, answers: List<RemoteQuestionAnswer>, cancelled: Boolean) {
        viewModelScope.launch { mirror.respond(sessionId, requestId, answers, cancelled) }
    }

    override fun clearError() {
        mirror.clearError()
    }

    fun refreshAutomations() {
        viewModelScope.launch { mirror.refreshAutomations() }
    }

    fun toggleAutomation(id: String, enabled: Boolean) {
        viewModelScope.launch { mirror.toggleAutomation(id, enabled) }
    }

    fun runAutomation(reviewed: RemoteAutomationTask, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(mirror.runAutomation(reviewed)) }
    }

    suspend fun latestAutomationSession(task: RemoteAutomationTask) = mirror.latestAutomationSession(task)

    suspend fun stopAutomation(task: RemoteAutomationTask) = mirror.stopAutomation(task)

    override suspend fun automationPreview(request: RemoteAutomationCreateRequest) = mirror.automationPreview(request)

    override suspend fun automationModels() = mirror.automationModels()

    override fun createAutomation(request: RemoteAutomationCreateRequest, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(mirror.createAutomation(request)) }
    }

    fun updateAutomation(task: RemoteAutomationTask, request: RemoteAutomationCreateRequest, done: (WorkspaceSaveResult) -> Unit) {
        viewModelScope.launch { done(mirror.updateAutomation(task, request)) }
    }

    suspend fun automationHistory(source: AutomationHistorySource, before: String?) = mirror.automationHistory(source, before)

    fun deleteAutomation(id: String) {
        viewModelScope.launch { mirror.deleteAutomation(id) }
    }

    fun loadMemory(cwd: String? = null) {
        viewModelScope.launch { mirror.loadMemory(cwd) }
    }

    fun saveMemory(scope: String, content: String, cwd: String? = null, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch { onDone(mirror.saveMemory(scope, content, cwd)) }
    }

    fun refreshResources(sessionId: String? = null) {
        viewModelScope.launch { mirror.refreshResources(sessionId) }
    }

    override suspend fun taskOutput(sessionId: String, taskId: String): ToolOutput = mirror.taskOutput(sessionId, taskId)

    override suspend fun fetchSessionActivity(sessionId: String): RemoteSessionActivitySnapshot =
        mirror.fetchSessionActivity(sessionId)

    fun refreshKnowledge() { viewModelScope.launch { mirror.refreshKnowledge() } }
    suspend fun knowledgeRecord(id: String?) = mirror.knowledgeRecord(id)

    suspend fun listKnowledgeDir(kbId: String, relPath: String = "") = mirror.listKnowledgeDir(kbId, relPath)

    suspend fun applyKnowledgeBatch(batch: KnowledgeBatch) = mirror.applyKnowledgeBatch(batch)
    fun scanKnowledge() { viewModelScope.launch { mirror.scanKnowledge() } }
    fun createKnowledgeBase(name: String) { viewModelScope.launch { mirror.createKnowledgeBase(name) } }
    fun deleteKnowledge(kbId: String, relPath: String? = null, onDone: () -> Unit = {}) {
        viewModelScope.launch { if (mirror.deleteKnowledge(kbId, relPath)) onDone() }
    }
    suspend fun readKnowledgeFile(kbId: String, relPath: String, wiki: Boolean = false) = mirror.readKnowledgeFile(kbId, relPath, wiki)

    fun updateTeamMembers(draft: TeamMembersDraft, done: (WorkspaceSaveResult) -> Unit) {
        viewModelScope.launch { done(mirror.updateTeamMembers(draft)) }
    }
    fun manageTeam(change: TeamChange, done: (WorkspaceSaveResult) -> Unit) {
        viewModelScope.launch { done(mirror.manageTeam(change)) }
    }
    fun refreshTeams() { viewModelScope.launch { mirror.refreshTeams() } }
    suspend fun getTeamSession(sessionId: String, coordPath: String? = null) = mirror.getTeamSession(sessionId, coordPath)
    fun createTeamSession(teamId: String, onCreated: (org.astravia.android.domain.remote.RemoteTeamSessionSnapshot?) -> Unit) {
        viewModelScope.launch { onCreated(mirror.createTeamSession(teamId)) }
    }
    suspend fun sendTeamMessage(
        sessionId: String,
        text: String,
        targets: List<String>,
        mentions: List<org.astravia.android.domain.remote.RemoteTeamMessageMention>,
        attachments: List<PromptAttachment>,
    ) = mirror.sendTeamMessage(sessionId, text, targets, attachments, mentions)
    fun abortTeamSession(sessionId: String) { viewModelScope.launch { mirror.abortTeamSession(sessionId) } }

    fun refreshBatchProjects() { viewModelScope.launch { mirror.refreshBatchProjects() } }
    suspend fun loadBatchOptions(project: RemoteBatchProjectSummary?): BatchOptions? = mirror.loadBatchOptions(project)
    suspend fun updateBatchProject(project: RemoteBatchProjectSummary, request: RemoteBatchCreateRequest): Boolean =
        mirror.updateBatchProject(project, request)
    suspend fun recoverBatch(project: RemoteBatchProjectSummary, action: BatchRecovery): Boolean = mirror.recoverBatch(project, action)
    fun createBatchProject(request: RemoteBatchCreateRequest, done: (BatchCreationResult) -> Unit) {
        viewModelScope.launch { done(mirror.createBatchProject(request)) }
    }
    fun runBatchAction(action: String, projectId: String, taskId: String? = null) {
        viewModelScope.launch { mirror.runBatchAction(action, projectId, taskId) }
    }

    fun refreshArchivedSessions() { viewModelScope.launch { mirror.refreshArchivedSessions() } }
    fun archiveSession(sessionId: String, archived: Boolean) { viewModelScope.launch { mirror.archiveSession(sessionId, archived) } }
    fun unarchiveSession(path: String) { viewModelScope.launch { mirror.unarchiveSession(path) } }
    fun moveSessionToSpace(sessionId: String, spaceId: String?) { viewModelScope.launch { mirror.moveSessionToSpace(sessionId, spaceId) } }
    fun uninstallSkill(name: String) { viewModelScope.launch { mirror.uninstallSkill(name) } }
    fun toggleSkill(name: String) { viewModelScope.launch { mirror.toggleSkill(name) } }
    fun installMarketSkill(slug: String) { viewModelScope.launch { mirror.installMarketSkill(slug) } }
    override suspend fun respondToPlanReview(sessionId: String, requestId: String, decision: String, feedback: String?) =
        mirror.respondToPlanReview(sessionId, requestId, decision, feedback)
    override suspend fun runSessionActivityAction(sessionId: String, action: String, taskId: String?, permissionMode: String?) =
        mirror.runSessionActivityAction(sessionId, action, taskId, permissionMode)
    fun retrySession(sessionId: String) { viewModelScope.launch { mirror.retrySession(sessionId) } }
    fun compactSession(sessionId: String) { viewModelScope.launch { mirror.compactSession(sessionId) } }
    fun retryFailedKnowledge() { viewModelScope.launch { mirror.retryFailedKnowledge() } }
    fun renameKnowledge(kbId: String, newName: String, relPath: String? = null, onDone: () -> Unit = {}) {
        viewModelScope.launch { if (mirror.renameKnowledge(kbId, newName, relPath)) onDone() }
    }
    fun uploadKnowledgeFile(kbId: String, name: String, bytes: ByteArray, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val uploaded = mirror.uploadKnowledgeFile(kbId, name, bytes)
            if (!uploaded) mirror.clearError()
            onDone(uploaded)
        }
    }
    fun renameTeamSession(sessionId: String, title: String, coordPath: String? = null) {
        viewModelScope.launch { mirror.renameTeamSession(sessionId, title, coordPath) }
    }
    fun deleteTeamSession(sessionId: String, coordPath: String? = null) {
        viewModelScope.launch { mirror.deleteTeamSession(sessionId, coordPath) }
    }
    fun createSpace(name: String) { viewModelScope.launch { mirror.createSpace(name) } }
    fun renameSpace(id: String, name: String) { viewModelScope.launch { mirror.renameSpace(id, name) } }
    fun deleteSpace(id: String) { viewModelScope.launch { mirror.deleteSpace(id) } }
    override suspend fun fetchGitStatus(sessionId: String) = mirror.fetchGitStatus(sessionId)
}
