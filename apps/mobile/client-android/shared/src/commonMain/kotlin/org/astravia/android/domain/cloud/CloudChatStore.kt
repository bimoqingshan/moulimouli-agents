package org.astravia.android.domain.cloud

import org.astravia.android.domain.remote.RemotePush
import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import org.astravia.android.app.APP_VERSION
import org.astravia.android.core.nowEpochMs
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.pairing.SecretStore
import org.astravia.android.domain.work.IncomingShare
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.work.PromptAttachment

private val TEXT_EXTENSIONS = setOf(
    "txt", "md", "markdown", "json", "yaml", "yml", "xml", "csv", "tsv",
    "swift", "kt", "kts", "java", "js", "jsx", "ts", "tsx", "py", "go",
    "rs", "c", "cpp", "h", "hpp", "html", "css", "scss", "sql", "sh", "toml", "ini", "log",
)

private fun PromptAttachment.cloudInlineText(): String? {
    if (data.size > 120_000 || data.contains(0.toByte())) return null
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext !in TEXT_EXTENSIONS && !(ext.isEmpty() && mimeType.startsWith("text/"))) return null
    return runCatching { data.decodeToString(throwOnInvalidSequence = true) }.getOrNull()?.takeIf { it.isNotBlank() }
}

internal val PromptAttachment.requiresCloudUpload: Boolean
    get() = kind != AttachmentKind.Image && cloudInlineText() == null

// History stores at most 2,000,000 JSON bytes. Allow 4 KiB per file for tags, names and asset URLs.
private const val ATTACHMENT_METADATA_BYTES = 4096
private fun PromptAttachment.historyBytes(): Int {
    val metadata = ATTACHMENT_METADATA_BYTES
    if (kind == AttachmentKind.Image) return metadata + 4 * ((data.size + 2) / 3)
    val text = cloudInlineText() ?: return metadata
    return metadata + text.historyBytes()
}

private fun String.historyBytes(): Int =
    fold(encodeToByteArray().size) { total, char ->
        total + when (char.code) {
            8, 9, 10, 12, 13, 34, 92 -> 1
            in 0..31, 38, 60, 62 -> 5
            0x2028, 0x2029 -> 3
            else -> 0
        }
    }

/** Derives a stable cache key from a cloud asset URL, ignoring rotating ?ticket= tokens. */
object CloudAssetCacheKey {
    private val assetIdRegex = Regex("""/cloud-assets/([A-Za-z0-9_-]+)/content""")

    fun fromUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        val match = assetIdRegex.find(trimmed)
        if (match != null) {
            return match.groupValues[1]
        }
        val clean = trimmed.substringBefore('?').substringBefore('#')
        var h1 = 0x811c9dc5u
        var h2 = 0x9e3779b9u
        for (ch in clean) {
            h1 = (h1 xor ch.code.toUInt()) * 0x01000193u
            h2 = ((h2 shl 5) or (h2 shr 27)) xor ch.code.toUInt()
        }
        return "url_${h1.toString(16).padStart(8, '0')}_${h2.toString(16).padStart(8, '0')}"
    }
}

private const val MAX_ASSET_MEMORY_BYTES = 24L * 1024L * 1024L

/** The account and server being left must still match the confirmation the user saw. */
class CloudServerChange(state: CloudState, input: String) {
    private val source = state.serverUrl
    private val authenticated = state.authenticated
    private val userId = state.user?.id
    val target = CloudOAuthPkce.normalizeServerUrl(input)
    val requiresSignOut = authenticated && source != target

    fun matches(state: CloudState) =
        state.serverUrl == source && state.authenticated == authenticated && state.user?.id == userId
}

/**
 * Holds authentication, models, cloud chat history, streaming turns, and same-account
 * online desktop discovery. Tokens live in [SecretStore] (Android Keystore in production).
 */
class CloudChatStore(
    private val secrets: SecretStore,
    private val settings: Settings = Settings(),
    private val api: CloudApi = CloudApiClient(),
    private val scope: CoroutineScope,
    private val deviceName: String = "Android",
    private val assetCacheDir: File? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val assetCacheLock = Any()
    private val assetMemoryCache = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private var assetMemoryBytes = 0L
    private val inFlightAssets = mutableMapOf<String, Deferred<ByteArray>>()

    private val schedulePushLock = Mutex()
    private var registeringSchedule: String? = null
    private val restoredSchedule = loadScheduleBinding()

    private val _state =
        MutableStateFlow(
            CloudState(
                serverUrl = loadServerUrl(),
                pushRoute = settings.getStringOrNull(KEY_PUSH_ROUTE)?.takeIf(RemotePush::validRoute),
                schedulePushRoute = restoredSchedule?.route,
                schedulePushRemoving = restoredSchedule?.removing == true,
                selectedModelId = loadModelId().ifBlank { loadDefaultTextModelId() },
                defaultTextModelId = loadDefaultTextModelId(),
                conversations = loadCachedConversations(),
                defaultSystemPrompt = settings.getStringOrNull(KEY_DEFAULT_SYSTEM_PROMPT).orEmpty(),
                reasoningEffort = CloudReasoningEffort.fromStorage(settings.getStringOrNull(KEY_REASONING_EFFORT)),
                autoExpandThinking = settings.getBooleanOrNull(KEY_AUTO_EXPAND_THINKING) ?: false,
                draftText = settings.getStringOrNull(KEY_DRAFT_TEXT).orEmpty(),
                mediaOptions =
                    CloudMediaOptions(
                        imageModel = settings.getStringOrNull(KEY_DEFAULT_IMAGE_MODEL).orEmpty(),
                        videoModel = settings.getStringOrNull(KEY_DEFAULT_VIDEO_MODEL).orEmpty(),
                    ),
            ),
        )
    val state: StateFlow<CloudState> = _state.asStateFlow()

    private class ActiveCloudRun(
        var convId: String?,
        val epoch: Long,
        val target: Long,
        val workspaceId: String,
        var summary: CloudConversationSummary?,
        val assistantId: String,
        var messages: List<CloudMessage>,
        var job: Job? = null,
        var agentStreaming: Boolean = false,
    )

    private val activeRuns = mutableMapOf<String, ActiveCloudRun>()
    private var modelRefresh: Job? = null
    private var draftTarget = 0L
    internal var authEpoch = 0L
        private set
    private var listRequest = 0L
    private var reminderVersion = 0L
    private val workspaceDrafts = CloudWorkspaceDrafts()
    private val scriptJobs = mutableSetOf<Job>()
    private val draftAssets = mutableMapOf<String, CloudAttachment>()
    private var started = false
    private val deviceId: String = loadOrCreateDeviceId()
    private var pendingOAuth: PendingOAuthSession? = loadPendingOAuth()
    private var oauthCompleting = false
    private var lastCompletedOAuthCode: String? = null
    private var cachedAccessToken: String? = null
    private var cachedRefreshToken: String? = null
    private var memoryProvider: (() -> String?)? = null

    fun setMemoryProvider(provider: () -> String?) {
        memoryProvider = provider
    }

    private var accessToken: String?
        get() = cachedAccessToken?.takeIf { it.isNotBlank() } ?: secrets.get(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() }?.also { cachedAccessToken = it }
        set(value) {
            cachedAccessToken = value?.takeIf { it.isNotBlank() }
            if (value.isNullOrBlank()) secrets.remove(KEY_ACCESS_TOKEN) else secrets.set(KEY_ACCESS_TOKEN, value)
        }

    private var refreshToken: String?
        get() = cachedRefreshToken?.takeIf { it.isNotBlank() } ?: secrets.get(KEY_REFRESH_TOKEN)?.takeIf { it.isNotBlank() }?.also { cachedRefreshToken = it }
        set(value) {
            cachedRefreshToken = value?.takeIf { it.isNotBlank() }
            if (value.isNullOrBlank()) secrets.remove(KEY_REFRESH_TOKEN) else secrets.set(KEY_REFRESH_TOKEN, value)
        }

    fun start() {
        if (started) return
        started = true
        if (accessToken == null && refreshToken == null) {
            _state.update { it.copy(ready = true, authenticated = false) }
            return
        }
        scope.launch {
            restoreSession()
        }
    }

    private suspend fun restoreSession() {
        val epoch = authEpoch
        try {
            val user = withAuth { token -> api.fetchMe(_state.value.serverUrl, token) }
            if (restoredSchedule != null && restoredSchedule.userId != user.id) saveScheduleBinding(null)
            secrets.set(KEY_CACHE_USER, user.id.toString())
            _state.update { it.copy(ready = true, authenticated = true, user = user, conversations = loadCachedConversations(), error = null) }
            refreshWorkspace()
        } catch (_: CloudApiException) {
            if (epoch != authEpoch) return
            clearSession()
            _state.update { it.copy(ready = true) }
        } catch (_: Throwable) {
            if (epoch != authEpoch) return
            // Keep tokens on transient network errors so the next refresh succeeds.
            _state.update { it.copy(ready = true, authenticated = accessToken != null) }
        }
    }

    suspend fun login(username: String, password: String, serverUrl: String? = null): CloudAuthResult {
        val targetUrl = CloudOAuthPkce.normalizeServerUrl(serverUrl?.takeIf { it.isNotBlank() } ?: _state.value.serverUrl)
        saveServerUrl(targetUrl)
        val epoch = authEpoch
        val result = api.login(targetUrl, username.trim(), password, deviceId, deviceName)
        if (epoch != authEpoch) throw CancellationException("Cloud account changed")
        if (result is CloudAuthResult.Authenticated) {
            applyAuth(result)
        }
        return result
    }

    suspend fun login2FA(challenge: String, code: String): CloudAuthResult {
        val epoch = authEpoch
        val result = api.login2FA(_state.value.serverUrl, challenge, code.trim(), deviceId, deviceName)
        if (epoch != authEpoch) throw CancellationException("Cloud account changed")
        if (result is CloudAuthResult.Authenticated) {
            applyAuth(result)
        }
        return result
    }

    suspend fun register(username: String, password: String, nickname: String = "", serverUrl: String? = null): CloudAuthResult {
        val targetUrl = CloudOAuthPkce.normalizeServerUrl(serverUrl?.takeIf { it.isNotBlank() } ?: _state.value.serverUrl)
        saveServerUrl(targetUrl)
        val epoch = authEpoch
        val result = api.register(targetUrl, username.trim(), password, nickname.trim(), deviceId, deviceName)
        if (epoch != authEpoch) throw CancellationException("Cloud account changed")
        if (result is CloudAuthResult.Authenticated) {
            applyAuth(result)
        }
        return result
    }

    /** Creates and persists a PKCE S256 session, returning the browser authorization URL. */
    fun startBrowserOAuth(serverUrl: String? = null): String {
        val targetUrl = CloudOAuthPkce.normalizeServerUrl(serverUrl?.takeIf { it.isNotBlank() } ?: _state.value.serverUrl)
        saveServerUrl(targetUrl)
        val (session, authorizeUrl) =
            CloudOAuthPkce.createAuthorizeSession(
                serverUrl = targetUrl,
                clientVersion = APP_VERSION,
                deviceId = deviceId,
                deviceName = deviceName,
                nowMs = nowEpochMs(),
                platform = "android",
            )
        savePendingOAuth(session)
        return authorizeUrl
    }

    /** Validates the OAuth callback state against the pending PKCE session and exchanges the code. */
    suspend fun completeBrowserOAuth(callbackUri: String): Boolean {
        val callback = CloudOAuthPkce.parseCallbackUri(callbackUri) ?: return false
        if (callback.code == lastCompletedOAuthCode && _state.value.authenticated) return true
        if (oauthCompleting) return false
        val session = pendingOAuth ?: loadPendingOAuth() ?: return false
        if (nowEpochMs() - session.createdAtMs > CloudOAuthPkce.SESSION_TTL_MS) {
            clearPendingOAuth()
            return false
        }
        if (callback.state != session.state) return false
        oauthCompleting = true
        clearPendingOAuth()
        try {
            saveServerUrl(session.serverUrl)
            val epoch = authEpoch
            val auth = api.exchangeOAuthCode(session.serverUrl, callback.code, session.codeVerifier)
            if (epoch != authEpoch) return false
            applyAuth(auth)
            lastCompletedOAuthCode = callback.code
            return true
        } finally {
            oauthCompleting = false
        }
    }

    /** Requests a single-use web-handoff URL that opens the portal signed in as the current user. */
    suspend fun createWebHandoffUrl(next: String = "/wallet"): String =
        withAuth { token -> api.createWebHandoffUrl(_state.value.serverUrl, token, next) }

    suspend fun updateNickname(nickname: String): CloudUser {
        val clean = nickname.trim()
        val updated = withAuth { token -> api.updateProfile(_state.value.serverUrl, token, clean) }
        _state.update { it.copy(user = updated) }
        return updated
    }

    suspend fun changePassword(oldPassword: String, newPassword: String) {
        withAuth { token -> api.changePassword(_state.value.serverUrl, token, oldPassword, newPassword) }
    }

    suspend fun redeemCode(code: String): CloudRedeemResult {
        val result = withAuth { token -> api.redeemCode(_state.value.serverUrl, token, code.trim()) }
        runCatching {
            val sub = withAuth { token -> api.fetchSubscription(_state.value.serverUrl, token) }
            _state.update { it.copy(subscription = sub) }
        }
        return result
    }

    fun refreshUsage(days: Int = _state.value.usageDays) {
        if (!_state.value.authenticated) return
        _state.update { it.copy(usageDays = days, loadingUsage = true) }
        scope.launch {
            try {
                val series = withAuth { token -> api.fetchUsageSeries(_state.value.serverUrl, token, days) }
                _state.update { it.copy(usageSeries = series, loadingUsage = false) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _state.update { it.copy(loadingUsage = false) }
            }
        }
    }

    fun refreshAnnouncements() {
        if (!_state.value.authenticated) return
        scope.launch {
            runCatching {
                val list = withAuth { token -> api.fetchAnnouncements(_state.value.serverUrl, token) }
                _state.update { it.copy(announcements = list) }
            }
        }
    }

    fun markAnnouncementRead(id: String) {
        _state.update { current ->
            current.copy(announcements = current.announcements.map { if (it.id == id) it.copy(read = true) else it })
        }
        scope.launch {
            runCatching {
                withAuth { token -> api.markAnnouncementRead(_state.value.serverUrl, token, id) }
            }
        }
    }

    fun setDefaultSystemPrompt(prompt: String) {
        settings[KEY_DEFAULT_SYSTEM_PROMPT] = prompt
        _state.update { it.copy(defaultSystemPrompt = prompt) }
    }

    fun setReasoningEffort(effort: CloudReasoningEffort) {
        settings[KEY_REASONING_EFFORT] = effort.name
        _state.update { it.copy(reasoningEffort = effort) }
    }

    fun setAutoExpandThinking(enabled: Boolean) {
        settings[KEY_AUTO_EXPAND_THINKING] = enabled
        _state.update { it.copy(autoExpandThinking = enabled) }
    }

    fun updateServerUrl(change: CloudServerChange, confirmed: Boolean): Boolean {
        if (!change.matches(_state.value)) return false
        if (change.requiresSignOut) {
            if (!confirmed) return false
            signOut()
        }
        saveServerUrl(change.target)
        return true
    }

    private suspend fun applyAuth(auth: CloudAuthResult.Authenticated) {
        if (_state.value.authenticated) clearSession()
        authEpoch++
        listRequest++
        accessToken = auth.accessToken
        refreshToken = auth.refreshToken
        val user = withAuth { token -> api.fetchMe(_state.value.serverUrl, token) }
        secrets.set(KEY_CACHE_USER, user.id.toString())
        _state.update {
            it.copy(
                ready = true,
                authenticated = true,
                user = user,
                conversations = loadCachedConversations(),
                error = null,
            )
        }
        refreshWorkspace()
        // The first send after sign-in needs the model list, not the other workspace refreshes.
        modelRefresh?.join()
    }

    fun refreshWorkspace() {
        if (!_state.value.authenticated) return
        scope.launch {
            runCatching {
                val sub = withAuth { token -> api.fetchSubscription(_state.value.serverUrl, token) }
                _state.update { it.copy(subscription = sub) }
            }
        }
        refreshModels()
        refreshConversations()
        refreshOnlineDesktops()
        scope.launch {
            runCatching {
                val skills = withAuth { token -> api.fetchMarketSkills(_state.value.serverUrl, token) }
                _state.update { it.copy(marketSkills = skills) }
            }
        }
    }

    private fun refreshModels(): Job {
        modelRefresh?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            runCatching {
                val models = withAuth { token -> api.fetchModels(_state.value.serverUrl, token) }
                currentCoroutineContext().ensureActive()
                _state.update { current ->
                    val defaultText =
                        current.defaultTextModelId.takeIf { id ->
                            models.any { it.category == "text" && (it.modelId == id || it.id == id) }
                        } ?: models.firstOrNull { it.category == "text" }?.modelId
                            ?: models.firstOrNull()?.modelId.orEmpty()
                    if (defaultText.isNotBlank()) saveDefaultTextModelId(defaultText)
                    val kept =
                        current.selectedModelId.takeIf { id ->
                            models.any { it.modelId == id || it.id == id }
                        } ?: defaultText
                    if (kept.isNotBlank()) saveModelId(kept)
                    val defaultImage =
                        current.mediaOptions.imageModel.takeIf { id ->
                            id.isNotBlank() && models.any { it.category == "image" && (it.modelId == id || it.id == id) }
                        } ?: models.firstOrNull { it.category == "image" }?.modelId.orEmpty()
                    if (defaultImage.isNotBlank()) settings[KEY_DEFAULT_IMAGE_MODEL] = defaultImage
                    val defaultVideo =
                        current.mediaOptions.videoModel.takeIf { id ->
                            id.isNotBlank() && models.any { it.category == "video" && (it.modelId == id || it.id == id) }
                        } ?: models.firstOrNull { it.category == "video" }?.modelId.orEmpty()
                    if (defaultVideo.isNotBlank()) settings[KEY_DEFAULT_VIDEO_MODEL] = defaultVideo
                    val nextMedia =
                        current.mediaOptions.copy(
                            imageModel = defaultImage,
                            videoModel = defaultVideo,
                        )
                    current.copy(
                        models = models,
                        selectedModelId = kept,
                        defaultTextModelId = defaultText,
                        mediaOptions = nextMedia,
                    )
                }
            }
        }.also { modelRefresh = it }
    }

    fun setDraftText(text: String) {
        if (_state.value.draftText == text) return
        if (_state.value.activeWorkspaceId.isEmpty()) {
            if (text.isEmpty()) settings.remove(KEY_DRAFT_TEXT) else settings[KEY_DRAFT_TEXT] = text
        }
        _state.update { it.copy(draftText = text) }
    }

    fun refreshConversations() = loadConversations(0)

    fun loadMoreConversations() {
        val current = state.value
        if (!current.loadingConversations) current.conversationOffset?.let(::loadConversations)
    }

    private fun loadConversations(offset: Int, resolveChatId: String? = null) {
        val initial = state.value
        if (!initial.authenticated) return
        val filter = initial.workspaceFilterId
        val request = ++listRequest
        val reminders = ++reminderVersion
        fun resetMissingFilter() {
            val current = state.value
            updateWorkspaceState(current.copy(
                workspaceFilterId = "", conversations = emptyList(), conversationOffset = null,
                workspaces = current.workspaces?.filterNot { it.id == filter },
            ))
            workspaceDrafts.forget(filter)
            loadConversations(0, current.activeConversationId)
        }
        _state.update { it.copy(loadingConversations = true, conversationsFailed = false) }
        scope.launch {
            if (request != listRequest) return@launch
            try {
                val page = withAuth { token -> api.listConversations(initial.serverUrl, token, workspaceId = filter, offset = offset) }
                if (request != listRequest || state.value.workspaceFilterId != filter) return@launch
                val spaces = page.workspaces
                if (filter.isNotEmpty() && spaces?.none { it.id == filter } != false) {
                    resetMissingFilter()
                    return@launch
                }
                val current = state.value
                val visible = page.conversations.filter { filter.isEmpty() || it.workspaceId == filter }
                val rows = (if (offset == 0) visible else current.conversations + visible).distinctBy { it.id }
                val selected = visible.firstOrNull { it.id == current.activeConversationId && !current.loadingMessages }
                val more = page.conversations.size == CLOUD_CHAT_PAGE_SIZE && (offset == 0 || rows.size > current.conversations.size)
                val next = current.copy(
                    conversations = rows, workspaces = spaces, workspaceFiles = page.workspaceFiles,
                    workspaceGit = page.workspaceGit && page.workspaceFiles,
                    workspaceRun = page.workspaceRun && page.workspaceFiles, loadingConversations = false,
                    workspaceSchedules = page.workspaceSchedules && page.workspaceFiles,
                    workspaceSchedulePush = page.workspaceSchedulePush,
                    scheduleEnabled = page.scheduleEnabled && page.workspaceSchedules && page.workspaceFiles,
                    scheduleUnread = when {
                        !page.workspaceSchedules || !page.workspaceFiles -> emptyMap()
                        reminders == reminderVersion -> page.scheduleUnread
                        else -> current.scheduleUnread
                    },
                    scheduleRefreshFailed = false,
                    activeDetails = selected ?: current.activeDetails,
                    conversationOffset = if (more) offset + page.conversations.size else null,
                )
                updateWorkspaceState(next)
                if (filter.isEmpty()) saveCachedConversations(rows)
                // A conflict can move the current chat outside the visible filter or page.
                if (resolveChatId != null && selected == null && resolveChatId == current.activeConversationId && !current.loadingMessages) {
                    val (chat, _) = withAuth { token -> api.getConversation(initial.serverUrl, token, resolveChatId) }
                    if (request != listRequest || state.value.activeConversationId != resolveChatId || state.value.loadingMessages) return@launch
                    require(chat.id == resolveChatId)
                    updateWorkspaceState(state.value.withChat(chat, insert = false))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (request != listRequest) return@launch
                if (filter.isNotEmpty() && state.value.loadingConversations && (error as? CloudApiException)?.statusCode == 404) {
                    resetMissingFilter()
                } else _state.update { it.copy(loadingConversations = false, conversationsFailed = true) }
            }
        }
    }

    private fun updateWorkspaceState(next: CloudState, reset: Boolean = false) {
        val before = state.value
        if (!reset && before.activeWorkspaceId == next.activeWorkspaceId && before.activeConversationId == next.activeConversationId) {
            _state.value = next
            return
        }
        invalidateDraftTarget()
        _state.value = workspaceDrafts.switching(before, next).copy(preparingDraft = false)
    }

    fun selectWorkspace(id: String) {
        val current = state.value
        if (!current.authenticated || id.isNotEmpty() && current.workspaces?.any { it.id == id } != true) return
        updateWorkspaceState(current.newChat().copy(workspaceFilterId = id, conversations = emptyList(), conversationOffset = null), reset = true)
        refreshConversations()
    }

    suspend fun changeWorkspace(change: CloudWorkspaceChange): CloudWorkspaceResult {
        val initial = state.value
        val spaces = initial.workspaces ?: return CloudWorkspaceResult.Failed
        if (!initial.authenticated || initial.workspaceSaving || initial.preparingDraft) return CloudWorkspaceResult.Busy
        val epoch = authEpoch
        val target = draftTarget
        _state.update { it.copy(workspaceSaving = true) }
        try {
            when (change) {
                is CloudWorkspaceChange.Save -> {
                    if (!change.valid) return CloudWorkspaceResult.Failed
                    val original = change.original
                    if (original != null && original !in spaces) return CloudWorkspaceResult.Conflict
                    val row = withAuth { token -> api.saveWorkspace(initial.serverUrl, token, change) }
                    if (original != null && (row.id != original.id || row.revision <= original.revision)) return CloudWorkspaceResult.Failed
                    if (row.name != change.name.trim() || row.instructions != change.instructions.trim()) return CloudWorkspaceResult.Failed
                    _state.update { current ->
                        current.copy(workspaces = listOf(row) + current.workspaces.orEmpty().filterNot { it.id == row.id })
                    }
                    if (original == null && target == draftTarget) {
                        selectWorkspace(row.id)
                        return CloudWorkspaceResult.Applied
                    }
                }
                is CloudWorkspaceChange.Delete -> {
                    val row = change.workspace
                    if (row !in spaces) return CloudWorkspaceResult.Conflict
                    if (activeRuns.values.any { it.workspaceId == row.id } || initial.loadingMessages && initial.activeWorkspaceId == row.id) {
                        return CloudWorkspaceResult.Busy
                    }
                    val removed = withAuth { token ->
                        api.deleteWorkspace(initial.serverUrl, token, row, deleteFiles = initial.workspaceFiles, deleteGit = initial.workspaceGit)
                    }
                    if (!removed) return CloudWorkspaceResult.Failed
                    val current = state.value
                    fun ungroup(chat: CloudConversationSummary) = if (chat.workspaceId == row.id) chat.copy(workspaceId = "") else chat
                    updateWorkspaceState(current.copy(
                        workspaces = current.workspaces.orEmpty().filterNot { it.id == row.id },
                        workspaceFilterId = if (current.workspaceFilterId == row.id) "" else current.workspaceFilterId,
                        activeDetails = current.activeChat?.let(::ungroup), conversations = current.conversations.map(::ungroup),
                    ))
                    workspaceDrafts.forget(row.id)
                }
                is CloudWorkspaceChange.Move -> {
                    val chat = change.chat
                    if (chat.id in activeRuns || initial.loadingMessages && chat.id == initial.activeConversationId) return CloudWorkspaceResult.Busy
                    if (initial.conversations.none { it.id == chat.id && it.workspaceId == chat.workspaceId } ||
                        change.workspaceId.isNotEmpty() && spaces.none { it.id == change.workspaceId }) return CloudWorkspaceResult.Conflict
                    val row = withAuth { token -> api.moveConversation(initial.serverUrl, token, change) }
                    if (row.id != chat.id || row.workspaceId != change.workspaceId) return CloudWorkspaceResult.Failed
                    updateWorkspaceState(state.value.withChat(row, insert = false))
                }
            }
            settings.remove(KEY_CACHED_CONVERSATIONS)
            refreshConversations()
            return CloudWorkspaceResult.Applied
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (epoch != authEpoch) return CloudWorkspaceResult.Failed
            val code = (error as? CloudApiException)?.statusCode
            if (code == 404 || code == 409) loadConversations(0, (change as? CloudWorkspaceChange.Move)?.chat?.id)
            return when (code) {
                404 -> CloudWorkspaceResult.Missing
                409 -> if (error.code == 40905) CloudWorkspaceResult.HasSchedules else CloudWorkspaceResult.Conflict
                else -> CloudWorkspaceResult.Failed
            }
        } finally {
            if (epoch == authEpoch) _state.update { it.copy(workspaceSaving = false) }
        }
    }

    fun updateConversationSystemPrompt(conversationId: String, systemPrompt: String) {
        val epoch = authEpoch
        scope.launch {
            if (epoch != authEpoch) return@launch
            runCatching {
                val updated =
                    withAuth { token ->
                        api.updateConversation(_state.value.serverUrl, token, conversationId, systemPrompt = systemPrompt)
                    }
                updateWorkspaceState(state.value.withChat(updated, insert = false))
            }
        }
    }

    fun exportConversationMarkdown(): String {
        val state = _state.value
        val activeConv = state.activeChat
        val title = activeConv?.title?.ifBlank { "MouliMouli Chat" } ?: "MouliMouli Chat"
        return buildString {
            appendLine("# $title")
            for (msg in state.messages) {
                if (msg.streaming) continue
                appendLine()
                appendLine(if (msg.role == "user") "## User" else "## MouliMouli")
                if (msg.attachments.isNotEmpty()) {
                    appendLine()
                    appendLine("Attachments: ${msg.attachments.joinToString(", ") { it.name }}")
                }
                appendLine()
                appendLine(msg.content)
            }
        }.trim()
    }

    /** App shares must never pick up unsubmitted files from a computer-mode draft. */
    fun stageShareForCloud(share: IncomingShare): Boolean {
        val state = _state.value
        if (!state.authenticated || state.preparingDraft) return false
        val merged = share.into(PromptDraft(state.draftText, state.draftAttachments), MAX_CLOUD_ATTACHMENTS) ?: return false
        setDraftText(merged.text)
        _state.update { it.copy(draftAttachments = merged.attachments) }
        return true
    }

    // Poll only the inbox counters. Replacing the conversation list here would lose loaded pages.
    suspend fun refreshScheduleReminders() {
        val initial = state.value
        if (!initial.authenticated || !initial.workspaceSchedules || initial.loadingConversations) return
        val version = ++reminderVersion
        try {
            val page = withAuth { api.scheduleReminders(initial.serverUrl, it) }
            if (version == reminderVersion) _state.update {
                it.copy(
                    workspaceSchedules = page.workspaceSchedules, scheduleEnabled = page.scheduleEnabled,
                    scheduleUnread = page.scheduleUnread, scheduleRefreshFailed = false,
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (version == reminderVersion && state.value.authenticated) _state.update { it.copy(scheduleRefreshFailed = true) }
        }
    }

    private fun updateScheduleUnread(id: String, count: Int) {
        reminderVersion++
        _state.update {
            it.copy(scheduleUnread = if (count > 0) it.scheduleUnread + (id to count) else it.scheduleUnread - id)
        }
    }

    fun openWorkspaceFiles(id: String): CloudWorkspaceFiles? {
        val epoch = authEpoch
        val target = draftTarget
        val server = state.value.serverUrl
        val hasGit = state.value.workspaceGit
        val canRun = state.value.workspaceRun
        val schedulesAvailable = state.value.workspaceSchedules
        val schedulingEnabled = state.value.scheduleEnabled
        fun current(): Boolean {
            val now = state.value
            return authEpoch == epoch && draftTarget == target && now.serverUrl == server && now.authenticated &&
                now.workspaceFiles && now.workspaceGit == hasGit && now.workspaceRun == canRun &&
                (now.workspaceFilterId == id || now.activeWorkspaceId == id) && now.workspaces?.any { it.id == id } == true
        }
        if (!current()) return null
        return object : CloudWorkspaceFiles {
            override val workspaceId = id

            private suspend fun <T> request(
                scheduling: Boolean = false, retryUnauthorized: Boolean = !scheduling, call: suspend (String) -> T,
            ): T {
                fun checkTarget() {
                    if (!current()) throw CancellationException("Workspace changed")
                    if (scheduling && (!state.value.workspaceSchedules || state.value.scheduleEnabled != schedulingEnabled)) {
                        throw CancellationException("Scheduling changed")
                    }
                }
                checkTarget()
                return withAuth(retryUnauthorized) { token ->
                    checkTarget()
                    call(token).also { checkTarget() }
                }
            }

            override val runner = if (!canRun) null else CloudWorkspaceRunner { script, stdin, inputs ->
                require(script.workspaceId == id && script.runnable && inputs.all { it.workspaceId == id && it.isText })
                coroutineScope {
                    val task = checkNotNull(coroutineContext[Job])
                    scriptJobs.add(task)
                    try {
                        request(retryUnauthorized = false) { token ->
                            api.runWorkspaceScript(server, token, id, script.id, script.revision, stdin, inputs.map { CloudRunInput(it.id, it.revision) })
                        }
                    } finally {
                        scriptJobs.remove(task)
                    }
                }
            }

            override val schedules = if (!schedulesAvailable) null else object : CloudSchedules {
                override val enabled = schedulingEnabled

                override suspend fun list(): List<CloudSchedule> {
                    val version = reminderVersion
                    val items = request(scheduling = true) { api.listSchedules(server, it, id) }
                    if (version == reminderVersion) updateScheduleUnread(id, items.sumOf { it.unread })
                    return items
                }

                override suspend fun create(
                    name: String, script: CloudWorkspaceFile, stdin: String, inputs: List<CloudWorkspaceFile>,
                    cycle: String, nextAt: Long,
                ): CloudSchedule {
                    require(enabled && canRun && script.workspaceId == id && script.runnable)
                    require(inputs.all { it.workspaceId == id && it.isText })
                    return request(scheduling = true) {
                        api.createSchedule(server, it, id, name, script.id, script.revision, stdin,
                            inputs.map { input -> CloudRunInput(input.id, input.revision) }, cycle, nextAt)
                    }
                }

                override suspend fun update(schedule: CloudSchedule, nextAt: Long?): CloudSchedule {
                    require(schedule.workspaceId == id && schedule.state != "running")
                    require(if (nextAt != null) enabled else schedule.state == "active")
                    return request(scheduling = true) {
                        api.updateSchedule(server, it, id, schedule.id, schedule.revision, nextAt)
                    }
                }

                override suspend fun delete(schedule: CloudSchedule) {
                    require(schedule.workspaceId == id && schedule.state != "running")
                    check(request(scheduling = true) { api.deleteSchedule(server, it, id, schedule.id, schedule.revision) })
                    updateScheduleUnread(id, (state.value.scheduleUnread[id] ?: 0) - schedule.unread)
                }

                override suspend fun runs(scheduleId: String) = request(scheduling = true) { api.listScheduleRuns(server, it, id, scheduleId) }

                override suspend fun markRead(run: CloudScheduleRun) {
                    require(run.workspaceId == id)
                    if (!run.unread) return
                    check(request(scheduling = true) { api.markScheduleRead(server, it, id, run.scheduleId, run.id) })
                    updateScheduleUnread(id, (state.value.scheduleUnread[id] ?: 0) - 1)
                }
            }

            override val git = if (!hasGit) null else object : CloudWorkspaceGit {
                override suspend fun status() = request { api.workspaceGit(server, it, id) }
                override suspend fun history(oid: String) = request { api.workspaceGitCommit(server, it, id, oid) }
                override suspend fun change(path: String, snapshot: String?, oid: String?) =
                    request { api.workspaceGitChange(server, it, id, path, snapshot, oid) }
                override suspend fun commit(snapshot: String, message: String) =
                    request { api.commitWorkspaceGit(server, it, id, snapshot, message) }
                override suspend fun bundle(head: String) = request { api.workspaceGitBundle(server, it, id, head) }
            }

            override suspend fun list() = request { api.listWorkspaceFiles(server, it, id) }
            override suspend fun read(id: String) = request { api.readWorkspaceFile(server, it, workspaceId, id) }
            override suspend fun save(change: CloudFileSave) = request { api.saveWorkspaceFile(server, it, id, change) }
            override suspend fun delete(file: CloudWorkspaceFile) {
                require(file.workspaceId == id)
                check(request { api.deleteWorkspaceFile(server, it, file) })
            }

            override suspend fun resources(query: String, offset: Int) = request {
                api.listCloudResources(server, it, query = query, limit = 50, offset = offset)
            }

            override suspend fun upload(file: PromptAttachment): CloudAttachment {
                val kind = when {
                    file.mimeType.startsWith("image/") -> "image"
                    file.mimeType.startsWith("video/") -> "video"
                    else -> "file"
                }
                return request { api.uploadCloudAsset(server, it, null, kind, file.name, file.mimeType, file.data) }
            }

            override suspend fun download(file: CloudWorkspaceFile): ByteArray {
                require(file.workspaceId == id)
                val fresh = read(file.id)
                if (fresh.file.revision != file.revision) throw CloudApiException(409, 40900, "File changed")
                val bytes = api.downloadBytes(requireNotNull(fresh.attachment).assetUrl)
                if (!current()) throw CancellationException("Workspace changed")
                check(bytes.size.toLong() == file.sizeBytes)
                return bytes
            }

            override fun attach(detail: CloudWorkspaceFileDetail): FileDraftResult {
                val draft = state.value
                if (!current() || detail.file.workspaceId != id || draft.activeWorkspaceId != id ||
                    draft.loadingMessages || draft.preparingDraft || draft.workspaceSaving) return FileDraftResult.Unavailable
                if (draft.draftAttachments.size >= MAX_CLOUD_ATTACHMENTS) return FileDraftResult.Full
                val snapshot = if (detail.file.isText) {
                    if (detail.content.isNullOrBlank()) return FileDraftResult.Empty
                    CloudAttachment("file", detail.file.path, "text/plain", textContent = detail.content, sizeBytes = detail.file.sizeBytes)
                } else detail.attachment ?: return FileDraftResult.Unavailable
                val chip = PromptAttachment(AttachmentKind.File, detail.file.name, snapshot.mimeType, byteArrayOf())
                _state.value = draft.copy(
                    draftAttachments = draft.draftAttachments + chip,
                    workspaceAttachments = draft.workspaceAttachments + (chip.id to snapshot),
                )
                return FileDraftResult.Added
            }
        }
    }

    fun addDraftAttachments(files: List<PromptAttachment>): Int {
        val accepted = files.filter { it.data.isNotEmpty() }
            .take((MAX_CLOUD_ATTACHMENTS - _state.value.draftAttachments.size).coerceAtLeast(0))
        _state.update { it.copy(draftAttachments = it.draftAttachments + accepted) }
        return files.size - accepted.size
    }

    fun removeDraftAttachment(id: String) {
        _state.update { draft -> draft.copy(
            draftAttachments = draft.draftAttachments.filterNot { it.id == id },
            workspaceAttachments = draft.workspaceAttachments - id,
        ) }
        draftAssets.remove(id)
    }

    /** Upload only on submission. Keep original files and completed uploads until the turn is accepted. */
    suspend fun sendDraft(): CloudDraftResult {
        val draft = _state.value
        if (!draft.authenticated || draft.workspaceSaving || draft.streaming || draft.preparingDraft || draft.loadingMessages) return CloudDraftResult.Cancelled
        val generation = draftTarget
        fun stillCurrent(): Boolean {
            val current = _state.value
            return generation == draftTarget && current.authenticated && !current.streaming && current.user?.id == draft.user?.id &&
                current.serverUrl == draft.serverUrl && current.activeConversationId == draft.activeConversationId &&
                current.draftText == draft.draftText && current.draftAttachments == draft.draftAttachments
        }
        _state.update { it.copy(preparingDraft = true, error = null, lastErrorIsQuota = false) }
        try {
            val originalBytes = draft.draftAttachments.sumOf { file ->
                val snapshot = draft.workspaceAttachments[file.id]
                if (snapshot == null) file.historyBytes()
                else ATTACHMENT_METADATA_BYTES + if (snapshot.assetId.isEmpty()) snapshot.textContent.historyBytes() else 0
            }
            if (originalBytes > 2_000_000) return CloudDraftResult.TooLarge
            if (_state.value.activeModel == null) refreshModels().join()
            if (!stillCurrent()) return CloudDraftResult.Cancelled
            if (_state.value.activeModel == null) return CloudDraftResult.NoModel
            val prepared = mutableListOf<CloudAttachment>()
            for (file in draft.draftAttachments) {
                val ready = draft.workspaceAttachments[file.id] ?: draftAssets[file.id] ?: inlineAttachment(file)
                if (ready != null) {
                    prepared.add(ready)
                } else {
                    val kind = if (file.mimeType.startsWith("video/")) "video" else "file"
                    val uploaded = try {
                        withAuth { token ->
                            api.uploadCloudAsset(
                                draft.serverUrl, token, draft.activeConversationId, kind,
                                file.name, file.mimeType.ifBlank { "application/octet-stream" }, file.data,
                            )
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        return if (stillCurrent()) CloudDraftResult.UploadFailed else CloudDraftResult.Cancelled
                    }
                    currentCoroutineContext().ensureActive()
                    if (!stillCurrent()) return CloudDraftResult.Cancelled
                    draftAssets[file.id] = uploaded
                    prepared.add(uploaded)
                }
            }
            val extractedBytes = prepared.sumOf { if (it.assetId.isBlank()) 0 else it.textContent.historyBytes() }
            if (originalBytes + extractedBytes > 2_000_000) return CloudDraftResult.TooLarge
            if (!sendMessage(draft.draftText, prepared)) return CloudDraftResult.Cancelled
            setDraftText("")
            _state.update { it.copy(draftAttachments = emptyList(), workspaceAttachments = emptyMap()) }
            draftAssets.clear()
            return CloudDraftResult.Accepted
        } finally {
            if (generation == draftTarget) _state.update { it.copy(preparingDraft = false) }
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun inlineAttachment(file: PromptAttachment): CloudAttachment? {
        if (file.kind == AttachmentKind.Image) {
            val mime = file.mimeType.ifBlank { "image/jpeg" }
            return CloudAttachment("image", file.name, mime, dataUrl = "data:$mime;base64,${Base64.encode(file.data)}")
        }
        val text = file.cloudInlineText() ?: return null
        return CloudAttachment("file", file.name, file.mimeType.ifBlank { "text/plain" }, textContent = text)
    }

    fun refreshOnlineDesktops() {
        if (!_state.value.authenticated) return
        scope.launch {
            runCatching {
                val desktops = withAuth { token -> api.listOnlineDesktops(_state.value.serverUrl, token) }
                _state.update { it.copy(onlineDesktops = desktops) }
            }
        }
    }

    fun selectModel(modelId: String) {
        saveModelId(modelId)
        _state.update { it.copy(selectedModelId = modelId) }
        val activeId = _state.value.activeConversationId
        if (activeId != null) {
            scope.launch {
                runCatching {
                    withAuth { token -> api.updateConversation(_state.value.serverUrl, token, activeId, model = modelId) }
                }
            }
        }
    }

    fun setDefaultTextModel(modelId: String) {
        val clean = modelId.trim()
        saveDefaultTextModelId(clean)
        _state.update { current ->
            val nextSelected =
                if (current.activeConversationId == null || current.selectedModelId.isBlank()) {
                    saveModelId(clean)
                    clean
                } else {
                    current.selectedModelId
                }
            current.copy(defaultTextModelId = clean, selectedModelId = nextSelected)
        }
    }

    fun setDefaultImageModel(modelId: String) {
        val clean = modelId.trim()
        if (clean.isEmpty()) settings.remove(KEY_DEFAULT_IMAGE_MODEL) else settings[KEY_DEFAULT_IMAGE_MODEL] = clean
        _state.update { current ->
            current.copy(mediaOptions = current.mediaOptions.copy(imageModel = clean))
        }
    }

    fun setDefaultVideoModel(modelId: String) {
        val clean = modelId.trim()
        if (clean.isEmpty()) settings.remove(KEY_DEFAULT_VIDEO_MODEL) else settings[KEY_DEFAULT_VIDEO_MODEL] = clean
        _state.update { current ->
            current.copy(mediaOptions = current.mediaOptions.copy(videoModel = clean))
        }
    }

    private fun invalidateDraftTarget() {
        draftTarget++
        scriptJobs.toList().forEach { it.cancel() }
        draftAssets.clear()
        _state.update { it.copy(preparingDraft = false) }
    }

    private fun CloudState.newChat() = copy(
        activeConversationId = null, activeDetails = null, messages = emptyList(), streaming = false,
        loadingMessages = false, selectedModelId = defaultTextModelId.ifBlank { selectedModelId }, error = null, turnFailure = null,
    )

    fun newConversation() = updateWorkspaceState(state.value.newChat(), reset = true)

    fun selectConversation(conversationId: String) {
        val initial = state.value
        if (!initial.authenticated || conversationId == initial.activeConversationId && initial.messages.isNotEmpty()) return
        val running = activeRuns[conversationId]
        val summary = running?.summary ?: initial.conversations.firstOrNull { it.id == conversationId }
        updateWorkspaceState(initial.copy(
            activeConversationId = conversationId, activeDetails = summary,
            loadingMessages = running == null, messages = running?.messages.orEmpty(), streaming = running != null,
            selectedModelId = summary?.model.orEmpty().ifBlank { initial.selectedModelId }, error = null, turnFailure = null,
        ), reset = true)
        if (running != null) return
        val target = draftTarget
        scope.launch {
            if (target != draftTarget) return@launch
            try {
                val (conv, msgs) = withAuth { token -> api.getConversation(initial.serverUrl, token, conversationId) }
                if (target != draftTarget) return@launch
                require(conv.id == conversationId)
                val current = state.value
                val activeRun = activeRuns[conversationId]
                updateWorkspaceState(current.withChat(conv, insert = false).copy(
                    messages = activeRun?.messages ?: msgs, streaming = activeRun != null,
                    selectedModelId = conv.model.ifBlank { current.selectedModelId }, loadingMessages = false,
                ))
                resumePendingMediaTasks(conversationId)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (target == draftTarget) updateWorkspaceState(state.value.newChat().copy(error = error.message))
            }
        }
    }

    fun setAgentMode(next: CloudAgentMode) {
        _state.update { current ->
            val nextRatio =
                if (next == CloudAgentMode.Video && (current.mediaOptions.aspectRatio == "1:1" || current.mediaOptions.aspectRatio == "3:4")) {
                    "16:9"
                } else {
                    current.mediaOptions.aspectRatio
                }
            current.copy(agentMode = next, mediaOptions = current.mediaOptions.copy(aspectRatio = nextRatio))
        }
    }

    fun setMediaOptions(next: CloudMediaOptions) {
        if (next.imageModel.isNotBlank()) settings[KEY_DEFAULT_IMAGE_MODEL] = next.imageModel
        if (next.videoModel.isNotBlank()) settings[KEY_DEFAULT_VIDEO_MODEL] = next.videoModel
        _state.update { it.copy(mediaOptions = next) }
    }

    fun setWebSearchEnabled(enabled: Boolean) {
        _state.update { it.copy(webSearchEnabled = enabled) }
    }

    suspend fun downloadAssetBytes(url: String): ByteArray = downloadAssetBytes(url, forceRefresh = false)

    suspend fun downloadAssetBytes(url: String, forceRefresh: Boolean): ByteArray {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return ByteArray(0)
        val cacheKey = CloudAssetCacheKey.fromUrl(cleanUrl)
        if (!forceRefresh && cacheKey.isNotEmpty()) {
            synchronized(assetCacheLock) {
                assetMemoryCache[cacheKey]?.let { return it }
            }
            if (assetCacheDir != null) {
                val diskBytes =
                    withContext(Dispatchers.IO) {
                        val f = File(assetCacheDir, "$cacheKey.bin")
                        if (f.isFile && f.length() > 0L) runCatching { f.readBytes() }.getOrNull() else null
                    }
                if (diskBytes != null && diskBytes.isNotEmpty()) {
                    putAssetInMemory(cacheKey, diskBytes)
                    return diskBytes
                }
            }
        }
        val deferred =
            synchronized(assetCacheLock) {
                if (!forceRefresh) {
                    inFlightAssets[cacheKey]?.let { existing ->
                        if (existing.isActive) return@synchronized existing
                    }
                }
                val created =
                    scope.async(Dispatchers.IO) {
                        try {
                            val bytes =
                                try {
                                    api.downloadBytes(cleanUrl)
                                } catch (e: CloudApiException) {
                                    val sameOrigin = cleanUrl.startsWith(_state.value.serverUrl.trimEnd('/'))
                                    val token = accessToken
                                    if (e.statusCode == 401 && sameOrigin && !token.isNullOrBlank()) {
                                        api.downloadBytes(cleanUrl, bearerToken = token)
                                    } else {
                                        throw e
                                    }
                                }
                            if (bytes.isNotEmpty() && cacheKey.isNotEmpty()) {
                                putAssetInMemory(cacheKey, bytes)
                                if (assetCacheDir != null) {
                                    runCatching {
                                        assetCacheDir.mkdirs()
                                        val tmp = File(assetCacheDir, "$cacheKey.tmp")
                                        val target = File(assetCacheDir, "$cacheKey.bin")
                                        tmp.writeBytes(bytes)
                                        if (!tmp.renameTo(target)) {
                                            target.writeBytes(bytes)
                                            tmp.delete()
                                        }
                                    }
                                }
                            }
                            bytes
                        } finally {
                            synchronized(assetCacheLock) {
                                inFlightAssets.remove(cacheKey)
                            }
                        }
                    }
                inFlightAssets[cacheKey] = created
                created
            }
        return deferred.await()
    }

    private fun putAssetInMemory(key: String, bytes: ByteArray) {
        if (bytes.size.toLong() > MAX_ASSET_MEMORY_BYTES) return
        synchronized(assetCacheLock) {
            assetMemoryCache.remove(key)?.let { assetMemoryBytes -= it.size.toLong() }
            assetMemoryCache[key] = bytes
            assetMemoryBytes += bytes.size.toLong()
            val iter = assetMemoryCache.entries.iterator()
            while (assetMemoryBytes > MAX_ASSET_MEMORY_BYTES && iter.hasNext()) {
                val eldest = iter.next()
                assetMemoryBytes -= eldest.value.size.toLong()
                iter.remove()
            }
        }
    }

    fun resumePendingMediaTasks(conversationId: String) {
        val pending =
            _state.value.messages.flatMap { msg ->
                msg.attachments.mapNotNull { att ->
                    if (att.kind == "video" && att.status == "running" && att.taskId.isNotBlank()) {
                        Triple(msg.id, att.taskId, att.protocol.ifBlank { "openai" })
                    } else {
                        null
                    }
                }
            }
        if (pending.isEmpty()) return
        for ((msgId, taskId, proto) in pending) {
            scope.launch {
                repeat(60) {
                    if (_state.value.activeConversationId != conversationId) return@launch
                    val polled =
                        runCatching {
                            withAuth { token ->
                                api.pollMediaTask(_state.value.serverUrl, token, taskId, proto, conversationId)
                            }
                        }.getOrNull()
                    if (polled != null && polled.status == "succeeded" && polled.attachment != null) {
                        _state.update { current ->
                            current.copy(
                                messages =
                                    current.messages.map { msg ->
                                        if (msg.id == msgId) {
                                            msg.copy(
                                                attachments = upsertAttachment(msg.attachments, polled.attachment),
                                                toolCalls =
                                                    msg.toolCalls.map { tc ->
                                                        if (tc.taskId == taskId || tc.name == "generate_video") {
                                                            tc.copy(status = "succeeded", progress = 1.0)
                                                        } else {
                                                            tc
                                                        }
                                                    },
                                            )
                                        } else {
                                            msg
                                        }
                                    },
                            )
                        }
                        return@launch
                    }
                    if (polled != null && polled.status == "failed") {
                        _state.update { current ->
                            current.copy(
                                messages =
                                    current.messages.map { msg ->
                                        if (msg.id == msgId) {
                                            msg.copy(
                                                attachments =
                                                    msg.attachments.map { att ->
                                                        if (att.taskId == taskId) att.copy(status = "failed") else att
                                                    },
                                            )
                                        } else {
                                            msg
                                        }
                                    },
                            )
                        }
                        return@launch
                    }
                    delay(3_000)
                }
            }
        }
    }

    private fun upsertAttachment(list: List<CloudAttachment>, next: CloudAttachment): List<CloudAttachment> {
        if (next.taskId.isNotBlank()) {
            val idx = list.indexOfFirst { it.taskId == next.taskId }
            if (idx >= 0) return list.toMutableList().apply { set(idx, next) }
        }
        if (next.assetId.isNotBlank()) {
            val idx = list.indexOfFirst { it.assetId == next.assetId }
            if (idx >= 0) return list.toMutableList().apply { set(idx, next) }
        }
        return list + next
    }

    private fun viewing(run: ActiveCloudRun): Boolean {
        if (authEpoch != run.epoch || state.value.activeConversationId != run.convId) return false
        return (run.convId != null || draftTarget == run.target) &&
            activeRuns[run.convId ?: "pending_${run.assistantId}"] === run
    }

    fun sendMessage(rawText: String, attachments: List<CloudAttachment> = emptyList()): Boolean {
        val text = rawText.trim()
        if ((text.isEmpty() && attachments.isEmpty()) || _state.value.streaming) return false
        val initial = state.value
        if (!initial.authenticated || initial.loadingMessages || initial.workspaceSaving) return false
        val activeModel = initial.activeModel
        val modelId = activeModel?.modelId?.ifBlank { _state.value.selectedModelId }.orEmpty()
        if (modelId.isBlank()) return false
        val isImageModel = activeModel?.category == "image"
        val isVideoModel = activeModel?.category == "video"
        val effectiveMode =
            when {
                isImageModel && _state.value.agentMode == CloudAgentMode.Agent -> CloudAgentMode.Image
                isVideoModel && _state.value.agentMode == CloudAgentMode.Agent -> CloudAgentMode.Video
                else -> _state.value.agentMode
            }
        val activeWebSearch = _state.value.webSearchEnabled
        val activeMedia = _state.value.mediaOptions

        val now = nowEpochMs()
        val userMsg =
            CloudMessage(
                id = localId("u"),
                role = "user",
                content = text,
                model = modelId,
                attachments = attachments,
                createdAt = now,
            )
        val assistantId = localId("a")
        val assistantPlaceholder =
            CloudMessage(id = assistantId, role = "assistant", content = "", model = modelId, createdAt = now + 1, streaming = true)
        // A rejected turn is local feedback, never context for another workspace.
        val historySnapshot = initial.messages.filterIndexed { index, message ->
            val rejectedPrompt = message.role == "user" && initial.messages.getOrNull(index + 1)?.error != null
            !rejectedPrompt && message.error == null && !message.streaming &&
                (message.content.isNotBlank() || message.attachments.isNotEmpty())
        } + userMsg
        val activeConv = initial.activeChat
        val baseSystemPrompt = activeConv?.systemPrompt?.ifBlank { _state.value.defaultSystemPrompt } ?: _state.value.defaultSystemPrompt
        val userMemory = memoryProvider?.invoke()?.trim().orEmpty()
        val effectiveSystemPrompt =
            when {
                userMemory.isEmpty() -> baseSystemPrompt
                baseSystemPrompt.isBlank() -> "User memory:\n$userMemory"
                else -> "$baseSystemPrompt\n\nUser memory:\n$userMemory"
            }
        val effort = _state.value.reasoningEffort

        val initialConvId = _state.value.activeConversationId
        val initialMessages = _state.value.messages + userMsg + assistantPlaceholder
        val run = ActiveCloudRun(
            convId = initialConvId, epoch = authEpoch, target = draftTarget, workspaceId = initial.activeWorkspaceId,
            summary = activeConv, assistantId = assistantId, messages = initialMessages,
        )
        var runKey = initialConvId ?: "pending_$assistantId"
        activeRuns[runKey] = run

        _state.update {
            it.copy(
                messages = initialMessages,
                streaming = true,
                error = null,
                turnFailure = null,
                lastErrorIsQuota = false,
            )
        }

        val job =
            scope.launch {
                var convId = initialConvId
                var contentAcc = ""
                var reasoningAcc = ""
                var generatedAttachments: List<CloudAttachment> = emptyList()
                var toolCallsAcc: List<CloudToolCallRecord> = emptyList()
                try {
                    if (authEpoch != run.epoch) return@launch
                    if (convId == null) {
                        val created = withAuth { token ->
                            api.createConversation(
                                initial.serverUrl, token, modelId, systemPrompt = initial.defaultSystemPrompt,
                                workspaceId = run.workspaceId,
                            )
                        }
                        currentCoroutineContext().ensureActive()
                        require(created.id.isNotEmpty() && created.workspaceId == run.workspaceId)
                        val wasViewingPending = viewing(run)
                        convId = created.id
                        activeRuns.remove(runKey)
                        runKey = created.id
                        run.convId = created.id
                        run.summary = created
                        activeRuns[runKey] = run
                        val current = state.value.withChat(created, insert = true)
                        _state.value = if (wasViewingPending) current.copy(activeConversationId = created.id, activeDetails = created) else current
                        saveCachedConversations(current.conversations)
                    }
                    val resolvedConvId = convId
                    try {
                        withAuth { token ->
                            currentCoroutineContext().ensureActive()
                            run.agentStreaming = true
                            api.streamCloudAgentRun(
                                serverUrl = _state.value.serverUrl,
                                accessToken = token,
                                conversationId = resolvedConvId,
                                model = modelId,
                                mode = effectiveMode,
                                messages = historySnapshot,
                                systemPrompt = effectiveSystemPrompt,
                                reasoningEffort = effort,
                                webSearchEnabled = activeWebSearch,
                                mediaOptions = activeMedia,
                                userMessageId = userMsg.id,
                                assistantMessageId = assistantId,
                                workspaceId = run.workspaceId,
                                onEvent = { ev ->
                                    when (ev) {
                                        is CloudAgentEvent.Thinking -> {
                                            reasoningAcc += ev.delta
                                            updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.Text -> {
                                            contentAcc += ev.delta
                                            updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.ToolCall -> {
                                            val idx = toolCallsAcc.indexOfFirst { it.id == ev.id }
                                            toolCallsAcc =
                                                if (idx >= 0) {
                                                    toolCallsAcc.toMutableList().apply { set(idx, get(idx).copy(status = "running")) }
                                                } else {
                                                    toolCallsAcc + CloudToolCallRecord(id = ev.id, name = ev.name, status = "running")
                                                }
                                            updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.ToolProgress -> {
                                            val idx = toolCallsAcc.indexOfFirst { it.id == ev.id }
                                            toolCallsAcc =
                                                if (idx >= 0) {
                                                    toolCallsAcc.toMutableList().apply {
                                                        set(
                                                            idx,
                                                            get(idx).copy(
                                                                status = ev.status,
                                                                progress = ev.progress,
                                                                taskId = ev.taskId.ifBlank { get(idx).taskId },
                                                                summary = ev.detail.ifBlank { get(idx).summary },
                                                            ),
                                                        )
                                                    }
                                                } else {
                                                    toolCallsAcc + CloudToolCallRecord(id = ev.id, name = ev.name, status = ev.status, summary = ev.detail, progress = ev.progress, taskId = ev.taskId)
                                                }
                                            updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.ToolResult -> {
                                            val idx = toolCallsAcc.indexOfFirst { it.id == ev.id }
                                            val status = if (ev.ok) "succeeded" else "failed"
                                            toolCallsAcc =
                                                if (idx >= 0) {
                                                    toolCallsAcc.toMutableList().apply {
                                                        set(
                                                            idx,
                                                            get(idx).copy(
                                                                status = status,
                                                                summary = ev.summary,
                                                                error = ev.error,
                                                                progress = if (ev.ok) 1.0 else get(idx).progress,
                                                            ),
                                                        )
                                                    }
                                                } else {
                                                    toolCallsAcc + CloudToolCallRecord(id = ev.id, name = ev.name, status = status, summary = ev.summary, progress = if (ev.ok) 1.0 else 0.0, error = ev.error)
                                                }
                                            updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.Artifact -> {
                                            generatedAttachments = upsertAttachment(generatedAttachments, ev.attachment)
                                            updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.Error -> throw CloudApiException(200, ev.code, ev.message)
                                        is CloudAgentEvent.Done -> Unit
                                    }
                                },
                            )
                        }
                        currentCoroutineContext().ensureActive()
                        run.agentStreaming = false
                        updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
                    } catch (apiErr: CloudApiException) {
                        currentCoroutineContext().ensureActive()
                        run.agentStreaming = false
                        if (run.workspaceId.isNotEmpty() || apiErr.statusCode != 404 || userMsg.attachments.any { it.assetId.isNotBlank() }) throw apiErr
                        if (isImageModel || effectiveMode == CloudAgentMode.Image) {
                            val imgModel =
                                activeMedia.imageModel
                                    .ifBlank { _state.value.imageModels.firstOrNull()?.modelId.orEmpty() }
                                    .ifBlank { modelId }
                            val imageAtt =
                                withAuth { token ->
                                    api.generateImage(
                                        serverUrl = _state.value.serverUrl,
                                        accessToken = token,
                                        model = imgModel,
                                        prompt = text.ifBlank { "Generate an image" },
                                        aspectRatio = activeMedia.aspectRatio,
                                    )
                                }
                            generatedAttachments = listOf(imageAtt)
                            updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
                        } else {
                            withAuth { token ->
                                api.streamChatCompletion(
                                    serverUrl = _state.value.serverUrl,
                                    accessToken = token,
                                    model = modelId,
                                    messages = historySnapshot,
                                    systemPrompt = effectiveSystemPrompt,
                                    reasoningEffort = effort,
                                    onDelta = { delta ->
                                        contentAcc += delta
                                        updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                    },
                                    onReasoningDelta = { delta ->
                                        reasoningAcc += delta
                                        updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                    },
                                )
                            }
                            updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
                        }
                    }
                    persistTurn(resolvedConvId, userMsg, assistantId, contentAcc, reasoningAcc, modelId, generatedAttachments, toolCallsAcc)
                    if (generatedAttachments.any { it.kind == "video" && it.status == "running" && it.taskId.isNotBlank() }) {
                        resumePendingMediaTasks(resolvedConvId)
                    }
                } catch (_: CancellationException) {
                    updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
                    val targetConvId = convId
                    // A detached agent persists its final snapshot. A local prefix could overwrite it.
                    if (!run.agentStreaming && authEpoch == run.epoch && targetConvId != null && (contentAcc.isNotBlank() || generatedAttachments.isNotEmpty() || toolCallsAcc.isNotEmpty())) {
                        withContext(NonCancellable) {
                            runCatching { persistTurn(targetConvId, userMsg, assistantId, contentAcc, reasoningAcc, modelId, generatedAttachments, toolCallsAcc) }
                        }
                    }
                } catch (error: Throwable) {
                    if (error is CloudApiException && (error.statusCode == 409 || error.statusCode == 404 && run.workspaceId.isNotEmpty()) &&
                        authEpoch == run.epoch) loadConversations(0, run.convId)
                    val errMsg = error.message ?: "Request failed"
                    val isQuota = isQuotaError(error)
                    run.messages =
                        run.messages.map { msg ->
                            if (msg.id == assistantId) {
                                msg.copy(
                                    streaming = false,
                                    content = contentAcc,
                                    reasoning = reasoningAcc,
                                    attachments = generatedAttachments,
                                    toolCalls = toolCallsAcc,
                                    error = errMsg,
                                )
                            } else {
                                msg
                            }
                        }
                    if (viewing(run)) {
                        _state.update { current ->
                            current.copy(
                                streaming = false,
                                error = errMsg,
                                lastErrorIsQuota = isQuota,
                                messages = run.messages,
                            )
                        }
                    }
                } finally {
                    if (viewing(run)) {
                        _state.update { it.copy(streaming = false) }
                    }
                    if (activeRuns[runKey] === run) activeRuns.remove(runKey)
                }
            }
        run.job = job
        return true
    }

    fun regenerateFrom(assistantMessageId: String) {
        if (_state.value.streaming) return
        val msgs = _state.value.messages
        val assistantIdx = msgs.indexOfFirst { it.id == assistantMessageId }
        if (assistantIdx <= 0) return
        val userMsg = msgs.subList(0, assistantIdx).lastOrNull { it.role == "user" } ?: return
        editAndResend(userMsg.id, userMsg.content)
    }

    fun editAndResend(userMessageId: String, newText: String) {
        val initial = state.value
        if (initial.streaming || initial.workspaceSaving || initial.preparingDraft || initial.loadingMessages) return
        val msgs = initial.messages
        val idx = msgs.indexOfFirst { it.id == userMessageId && it.role == "user" }
        if (idx < 0) return
        val original = msgs[idx]
        if (newText.isBlank() && original.attachments.isEmpty()) return
        val convId = initial.activeConversationId
        val target = draftTarget
        _state.update { it.copy(loadingMessages = true, error = null, lastErrorIsQuota = false, turnFailure = null) }
        scope.launch {
            if (target != draftTarget) return@launch
            if (convId != null) {
                try {
                    val (fork, branchMessages) = withAuth { token ->
                        api.forkConversation(_state.value.serverUrl, token, convId, userMessageId)
                    }
                    if (target != draftTarget) return@launch
                    updateWorkspaceState(
                        state.value.withChat(fork, insert = true).copy(
                            activeConversationId = fork.id,
                            activeDetails = fork,
                            messages = branchMessages,
                            streaming = false,
                            loadingMessages = false,
                            selectedModelId = fork.model.ifBlank { state.value.selectedModelId },
                        ),
                        reset = true,
                    )
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    if (target == draftTarget) _state.update { it.copy(loadingMessages = false, turnFailure = CloudTurnFailure.Fork) }
                    return@launch
                }
            } else {
                _state.update { it.copy(messages = msgs.subList(0, idx), loadingMessages = false) }
            }
            sendMessage(newText, original.attachments)
        }
    }

    private suspend fun persistTurn(
        conversationId: String,
        userMsg: CloudMessage,
        assistantId: String,
        content: String,
        reasoning: String,
        modelId: String,
        attachments: List<CloudAttachment> = emptyList(),
        toolCalls: List<CloudToolCallRecord> = emptyList(),
    ) {
        val assistantFinal =
            CloudMessage(
                id = assistantId,
                conversationId = conversationId,
                role = "assistant",
                content = content,
                reasoning = reasoning,
                model = modelId,
                attachments = attachments,
                toolCalls = toolCalls,
                createdAt = nowEpochMs(),
            )
        val (updatedConv, _) =
            withAuth { token ->
                api.appendMessages(
                    _state.value.serverUrl,
                    token,
                    conversationId,
                    listOf(userMsg.copy(conversationId = conversationId), assistantFinal),
                )
            }
        if (updatedConv.id == conversationId) {
            updateWorkspaceState(state.value.withChat(updatedConv, insert = true))
            saveCachedConversations(state.value.conversations)
        }
    }

    private fun updateRunMessage(
        run: ActiveCloudRun,
        content: String,
        reasoning: String,
        attachments: List<CloudAttachment> = emptyList(),
        toolCalls: List<CloudToolCallRecord> = emptyList(),
        streaming: Boolean,
    ) {
        val updatedMessages =
            run.messages.map { msg ->
                if (msg.id == run.assistantId) {
                    msg.copy(
                        content = content,
                        reasoning = reasoning,
                        attachments = if (attachments.isNotEmpty()) attachments else msg.attachments,
                        toolCalls = if (toolCalls.isNotEmpty()) toolCalls else msg.toolCalls,
                        streaming = streaming,
                    )
                } else {
                    msg
                }
            }
        run.messages = updatedMessages
        if (viewing(run)) {
            _state.update { current ->
                current.copy(messages = updatedMessages)
            }
        }
    }

    fun stopStreaming() {
        val run = activeRuns.values.firstOrNull(::viewing) ?: return
        activeRuns.remove(run.convId ?: "pending_${run.assistantId}")
        run.job?.cancel()
        _state.update { current ->
            current.copy(streaming = false, messages = current.messages.map {
                if (it.id == run.assistantId) it.copy(streaming = false) else it
            })
        }
        if (!run.agentStreaming) return
        scope.launch {
            if (authEpoch != run.epoch) return@launch
            try {
                withAuth { token -> api.cancelCloudAgentRun(state.value.serverUrl, token, run.assistantId) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (authEpoch == run.epoch && state.value.messages.lastOrNull()?.id == run.assistantId) {
                    _state.update { it.copy(turnFailure = CloudTurnFailure.Stop) }
                }
            }
        }
    }

    fun stopAllStreaming() {
        val jobs = activeRuns.values.mapNotNull { it.job }
        activeRuns.clear()
        jobs.forEach { it.cancel() }
    }

    fun renameConversation(conversationId: String, title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        val epoch = authEpoch
        scope.launch {
            if (epoch != authEpoch) return@launch
            runCatching {
                val updated = withAuth { token -> api.updateConversation(_state.value.serverUrl, token, conversationId, title = clean) }
                updateWorkspaceState(state.value.withChat(updated, insert = false))
            }
        }
    }

    fun pinConversation(conversationId: String, pinned: Boolean) {
        val epoch = authEpoch
        scope.launch {
            if (epoch != authEpoch) return@launch
            runCatching {
                val updated = withAuth { token -> api.updateConversation(_state.value.serverUrl, token, conversationId, pinned = pinned) }
                updateWorkspaceState(state.value.withChat(updated, insert = false))
            }
        }
    }

    fun deleteConversation(conversationId: String) {
        val epoch = authEpoch
        scope.launch {
            if (epoch != authEpoch) return@launch
            runCatching {
                withAuth { token -> api.deleteConversation(_state.value.serverUrl, token, conversationId) }
                val current = state.value
                val target = if (current.activeConversationId == conversationId) current.newChat() else current
                updateWorkspaceState(target.copy(conversations = target.conversations.filterNot { it.id == conversationId }))
                settings.remove(KEY_CACHED_CONVERSATIONS)
            }
        }
    }

    /** Requests same-account pairing approval from an online desktop and polls until resolved. */
    suspend fun pairWithOnlineDesktop(
        targetDeviceId: String,
        mobileIdentityKey: String = "",
        pollAttempts: Int = 30,
        pollIntervalMs: Long = 1_500L,
    ): String? {
        _state.update { it.copy(pairingDesktopId = targetDeviceId, error = null) }
        return try {
            val req =
                withAuth { token ->
                    api.requestDesktopPair(
                        _state.value.serverUrl,
                        token,
                        targetDeviceId,
                        deviceId,
                        deviceName,
                        mobileIdentityKey,
                    )
                }
            repeat(pollAttempts) {
                val polled = withAuth { token -> api.pollDesktopPairRequest(_state.value.serverUrl, token, req.requestId) }
                when (polled.status) {
                    "approved" -> return polled.inviteUri
                    "rejected" -> return null
                }
                delay(pollIntervalMs)
            }
            null
        } finally {
            _state.update { it.copy(pairingDesktopId = null) }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null, lastErrorIsQuota = false, turnFailure = null) }
    }

    private fun loadScheduleBinding(): SchedulePushBinding? {
        val raw = settings.getStringOrNull(KEY_SCHEDULE_PUSH) ?: return null
        val saved = runCatching { json.decodeFromString<SchedulePushBinding>(raw) }.getOrNull()
        if (saved != null && CloudSchedulePush.validRoute(saved.route) && saved.server == loadServerUrl() &&
            saved.userId.toString() == secrets.get(KEY_CACHE_USER) &&
            (secrets.get(KEY_ACCESS_TOKEN) != null || secrets.get(KEY_REFRESH_TOKEN) != null)) return saved
        settings.remove(KEY_SCHEDULE_PUSH)
        return null
    }

    private fun saveScheduleBinding(binding: SchedulePushBinding?) {
        if (binding != null) settings[KEY_SCHEDULE_PUSH] = json.encodeToString(binding)
        else settings.remove(KEY_SCHEDULE_PUSH)
        _state.update { it.copy(schedulePushRoute = binding?.route, schedulePushRemoving = binding?.removing == true) }
    }

    internal suspend fun verifySchedulePush(route: String): CloudSchedulePushStatus {
        val snapshot = state.value
        check(snapshot.authenticated && snapshot.schedulePushRoute == route && !snapshot.schedulePushRemoving)
        val status = withAuth { api.schedulePushStatus(snapshot.serverUrl, it, route) }
        currentCoroutineContext().ensureActive()
        if (!status.registered && state.value.schedulePushRoute == route && !state.value.schedulePushRemoving) {
            saveScheduleBinding(null)
        }
        return status
    }

    internal suspend fun enableSchedulePush(epoch: Long, token: String, language: String) = schedulePushLock.withLock {
        val snapshot = state.value
        val user = checkNotNull(snapshot.user)
        check(epoch == authEpoch && snapshot.authenticated && snapshot.workspaceSchedulePush && !snapshot.schedulePushRemoving)
        val route = snapshot.schedulePushRoute ?: CloudSchedulePush.newRoute()
        registeringSchedule = route
        try {
            val result = withAuth { api.registerSchedulePush(snapshot.serverUrl, it, route, token, language) }
            check(result.registered)
            if (!state.value.schedulePushRemoving) saveScheduleBinding(SchedulePushBinding(snapshot.serverUrl, user.id, route))
            if (!result.deliveryEnabled) throw UnsupportedOperationException()
        } finally {
            registeringSchedule = null
        }
    }

    internal suspend fun disableSchedulePush() {
        val snapshot = state.value
        val route = snapshot.schedulePushRoute ?: return
        val epoch = authEpoch
        val user = checkNotNull(snapshot.user)
        // Stop local delivery immediately, even if the server cannot remove the route until a retry.
        saveScheduleBinding(SchedulePushBinding(snapshot.serverUrl, user.id, route, removing = true))
        schedulePushLock.withLock {
            if (epoch != authEpoch) return
            check(!withAuth { api.removeSchedulePush(snapshot.serverUrl, it, route) }.registered)
            saveScheduleBinding(null)
        }
    }

    suspend fun openSchedulePush(push: CloudSchedulePush): SchedulePushResult? {
        val snapshot = state.value
        fun checkOwner() {
            if (!push.matches(state.value)) throw CancellationException("Schedule alerts changed")
        }
        checkOwner()
        check(snapshot.authenticated)
        if (snapshot.user == null) {
            val user = withAuth { api.fetchMe(snapshot.serverUrl, it) }
            check(user.id.toString() == secrets.get(KEY_CACHE_USER))
            checkOwner()
        }
        // A cold tap can arrive before the startup sync. An earlier enrollment is not proof it still exists.
        if (!verifySchedulePush(push.route).registered) return null
        checkOwner()
        val history = withAuth { api.listScheduleRuns(snapshot.serverUrl, it, push.workspaceId, push.scheduleId) }
        currentCoroutineContext().ensureActive()
        checkOwner()
        val run = history.find { it.id == push.runId && it.workspaceId == push.workspaceId && it.scheduleId == push.scheduleId }
            ?.takeIf { (it.status == "ok") == push.completed } ?: return null
        if (!run.unread) return SchedulePushResult(run, false)
        val read = try {
            withAuth(retryUnauthorized = false) { api.markScheduleRead(snapshot.serverUrl, it, run.workspaceId, run.scheduleId, run.id) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            false
        }
        checkOwner()
        if (read) updateScheduleUnread(run.workspaceId, (state.value.scheduleUnread[run.workspaceId] ?: 0) - 1)
        return SchedulePushResult(run.copy(unread = !read), markFailed = !read)
    }

    suspend fun enablePush(route: String, token: String, confirm: suspend () -> Unit) {
        val snapshot = state.value
        val user = checkNotNull(snapshot.user)
        require(snapshot.authenticated && RemotePush.validRoute(route) && token.isNotBlank())
        if (snapshot.pushRoute != null && snapshot.pushRoute != route) removePush()
        val enabled = withAuth { access -> api.registerPush(snapshot.serverUrl, access, route, token) }
        check(state.value.user?.id == user.id && state.value.serverUrl == snapshot.serverUrl)
        settings[KEY_PUSH_ROUTE] = route
        _state.update { it.copy(pushRoute = route) }
        try {
            if (!enabled) throw UnsupportedOperationException()
            confirm()
        } catch (error: Exception) {
            // Undo only a new activation. Reconnecting may race a temporary desktop disconnect.
            if (snapshot.pushRoute != route && state.value.user?.id == user.id && state.value.pushRoute == route) removePush()
            throw error
        }
    }

    suspend fun removePush() {
        val route = state.value.pushRoute ?: return
        withAuth { access -> api.removePush(state.value.serverUrl, access, route) }
        if (state.value.pushRoute == route) {
            settings.remove(KEY_PUSH_ROUTE)
            _state.update { it.copy(pushRoute = null) }
        }
    }

    fun acknowledgePushRemovalFailure() {
        _state.update { it.copy(pushRemovalFailed = false, scheduleRemovalFailed = false) }
    }

    fun signOut() {
        val token = accessToken
        val refresh = refreshToken
        val url = _state.value.serverUrl
        val registration = state.value.pushRoute
        val scheduleRoute = state.value.schedulePushRoute ?: registeringSchedule
        clearSession()
        if (token != null) {
            scope.launch {
                try {
                    suspend fun remove(schedule: Boolean, block: suspend () -> Unit) {
                        try {
                            block()
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            _state.update { if (schedule) it.copy(scheduleRemovalFailed = true) else it.copy(pushRemovalFailed = true) }
                        }
                    }
                    if (scheduleRoute != null) remove(schedule = true) {
                        schedulePushLock.withLock {
                            check(!api.removeSchedulePush(url, token, scheduleRoute).registered)
                        }
                    }
                    if (registration != null) remove(schedule = false) { api.removePush(url, token, registration) }
                } finally {
                    api.logout(url, token, refresh)
                }
            }
        }
    }

    suspend fun deleteAccount(password: String) {
        withAuth { token ->
            api.deleteAccount(_state.value.serverUrl, token, password)
        }
        stopAllStreaming()
        clearSession()
    }

    suspend fun fetchCloudMemory(): CloudMemoryState? {
        if (!_state.value.authenticated) return null
        return runCatching {
            withAuth { token ->
                api.fetchCloudMemory(_state.value.serverUrl, token)
            }
        }.getOrNull()
    }

    fun syncCloudMemory(enabled: Boolean, content: String) {
        if (!_state.value.authenticated) return
        scope.launch {
            runCatching {
                withAuth { token ->
                    api.updateCloudMemory(_state.value.serverUrl, token, enabled, content)
                }
            }
        }
    }

    suspend fun submitReport(
        category: String,
        conversationId: String? = null,
        messageId: String? = null,
        reason: String,
        detail: String = "",
    ) {
        withAuth { token ->
            api.submitReport(
                serverUrl = _state.value.serverUrl,
                accessToken = token,
                category = category,
                conversationId = conversationId,
                messageId = messageId,
                reason = reason,
                detail = detail,
                platform = "android",
            )
        }
    }

    fun refreshCloudResources() {
        if (!_state.value.authenticated) {
            _state.update { it.copy(cloudResources = emptyList(), loadingResources = false, resourcesError = null) }
            return
        }
        _state.update { it.copy(loadingResources = true, resourcesError = null) }
        scope.launch {
            try {
                val result =
                    withAuth { token ->
                        api.listCloudResources(
                            serverUrl = _state.value.serverUrl,
                            accessToken = token,
                            category = "all",
                            query = "",
                            limit = 200,
                            offset = 0,
                        )
                    }
                _state.update { it.copy(cloudResources = result.assets, loadingResources = false, resourcesError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(loadingResources = false, resourcesError = e.message) }
            }
        }
    }

    suspend fun deleteCloudResource(assetId: String): Boolean {
        if (!_state.value.authenticated || assetId.isBlank()) return false
        return try {
            withAuth { token ->
                api.deleteCloudResource(
                    serverUrl = _state.value.serverUrl,
                    accessToken = token,
                    assetId = assetId,
                )
            }
            _state.update { state ->
                state.copy(cloudResources = state.cloudResources.filterNot { it.id == assetId })
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(resourcesError = e.message) }
            false
        }
    }

    private fun clearSession() {
        authEpoch++
        listRequest++
        workspaceDrafts.clear()
        stopAllStreaming()
        secrets.remove(KEY_CACHE_USER)
        settings.remove(KEY_PUSH_ROUTE)
        settings.remove(KEY_SCHEDULE_PUSH)
        registeringSchedule = null
        modelRefresh?.cancel()
        modelRefresh = null
        invalidateDraftTarget()
        lastCompletedOAuthCode = null
        accessToken = null
        refreshToken = null
        settings.remove(KEY_CACHED_CONVERSATIONS)
        settings.remove(KEY_DRAFT_TEXT)
        _state.update {
            CloudState(
                ready = true,
                serverUrl = it.serverUrl,
                authenticated = false,
                selectedModelId = it.selectedModelId,
                defaultTextModelId = it.defaultTextModelId,
                defaultSystemPrompt = it.defaultSystemPrompt,
                reasoningEffort = it.reasoningEffort,
                autoExpandThinking = it.autoExpandThinking,
                mediaOptions =
                    CloudMediaOptions(
                        imageModel = it.mediaOptions.imageModel,
                        videoModel = it.mediaOptions.videoModel,
                    ),
            )
        }
    }

    private suspend fun <T> withAuth(retryUnauthorized: Boolean = true, block: suspend (accessToken: String) -> T): T {
        val epoch = authEpoch
        fun checkOwner() {
            if (epoch != authEpoch) throw CancellationException("Cloud account changed")
        }
        val token = accessToken ?: refreshAccessToken() ?: throw CloudApiException(401, 40100, "Unauthorized")
        return try {
            block(token).also { checkOwner() }
        } catch (error: CloudApiException) {
            checkOwner()
            if (error.statusCode != 401 || !retryUnauthorized) throw error
            val nextToken = refreshAccessToken() ?: run {
                clearSession()
                throw error
            }
            block(nextToken).also { checkOwner() }
        }
    }

    private suspend fun refreshAccessToken(): String? {
        val currentRefresh = refreshToken ?: return null
        val epoch = authEpoch
        val refreshed = try {
            api.refresh(_state.value.serverUrl, currentRefresh)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
        if (epoch != authEpoch) throw CancellationException("Cloud account changed")
        if (refreshed == null) return null
        accessToken = refreshed.accessToken
        refreshToken = refreshed.refreshToken
        return refreshed.accessToken
    }

    private fun loadServerUrl(): String =
        CloudOAuthPkce.normalizeServerUrl(settings.getStringOrNull(KEY_SERVER_URL).orEmpty())

    private fun saveServerUrl(url: String) {
        val clean = CloudOAuthPkce.normalizeServerUrl(url)
        if (clean != state.value.serverUrl) {
            if (state.value.authenticated || accessToken != null || refreshToken != null) clearSession()
            authEpoch++
            listRequest++
        }
        settings[KEY_SERVER_URL] = clean
        _state.update { it.copy(serverUrl = clean) }
    }

    private fun loadModelId(): String = settings.getStringOrNull(KEY_MODEL_ID).orEmpty()

    private fun saveModelId(modelId: String) {
        settings[KEY_MODEL_ID] = modelId
    }

    private fun loadDefaultTextModelId(): String =
        settings.getStringOrNull(KEY_DEFAULT_TEXT_MODEL)?.takeIf { it.isNotBlank() } ?: loadModelId()

    private fun saveDefaultTextModelId(modelId: String) {
        if (modelId.isBlank()) settings.remove(KEY_DEFAULT_TEXT_MODEL) else settings[KEY_DEFAULT_TEXT_MODEL] = modelId
    }

    private fun loadOrCreateDeviceId(): String {
        settings.getStringOrNull(KEY_DEVICE_ID)?.takeIf { it.isNotBlank() }?.let { return it }
        val created = "mob_${Random.nextLong().toULong().toString(16)}"
        settings[KEY_DEVICE_ID] = created
        return created
    }

    private fun savePendingOAuth(session: PendingOAuthSession) {
        pendingOAuth = session
        runCatching {
            settings[KEY_PENDING_OAUTH] = json.encodeToString(PendingOAuthSession.serializer(), session)
        }
    }

    private fun loadPendingOAuth(): PendingOAuthSession? =
        settings.getStringOrNull(KEY_PENDING_OAUTH)?.let { raw ->
            runCatching { json.decodeFromString(PendingOAuthSession.serializer(), raw) }.getOrNull()
        }

    private fun clearPendingOAuth() {
        pendingOAuth = null
        settings.remove(KEY_PENDING_OAUTH)
    }

    private fun loadCachedConversations(): List<CloudConversationSummary> {
        val owner = secrets.get(KEY_CACHE_USER)?.toIntOrNull() ?: return emptyList()
        val raw = settings.getStringOrNull(KEY_CACHED_CONVERSATIONS) ?: return emptyList()
        val cached = runCatching { json.decodeFromString(CloudChatCache.serializer(), raw) }.getOrNull()
        return cached?.takeIf { it.server == loadServerUrl() && it.userId == owner }?.rows.orEmpty()
    }

    private fun saveCachedConversations(rows: List<CloudConversationSummary>) {
        val current = _state.value
        val user = current.user ?: return
        if (current.workspaceFilterId.isNotEmpty()) return
        val cached = CloudChatCache(current.serverUrl, user.id, rows.take(CLOUD_CHAT_PAGE_SIZE))
        settings[KEY_CACHED_CONVERSATIONS] = json.encodeToString(CloudChatCache.serializer(), cached)
    }

    private fun isQuotaError(error: Throwable): Boolean {
        if (error is CloudApiException && (error.statusCode == 402 || error.statusCode == 429)) return true
        val msg = error.message.orEmpty().lowercase()
        return msg.contains("quota") || msg.contains("balance") || msg.contains("credit") ||
            msg.contains("insufficient") || msg.contains("余额") || msg.contains("配额") || msg.contains("额度")
    }

    private fun localId(prefix: String): String =
        "${prefix}_${nowEpochMs()}_${Random.nextInt(1000, 9999)}"

    companion object {
        private const val KEY_ACCESS_TOKEN = "moulimouli.cloud.access_token"
        private const val KEY_REFRESH_TOKEN = "moulimouli.cloud.refresh_token"
        private const val KEY_SERVER_URL = "moulimouli.cloud.server_url"
        private const val KEY_MODEL_ID = "moulimouli.cloud.model_id"
        private const val KEY_DEFAULT_TEXT_MODEL = "moulimouli.cloud.default_text_model"
        private const val KEY_DEFAULT_IMAGE_MODEL = "moulimouli.cloud.default_image_model"
        private const val KEY_DEFAULT_VIDEO_MODEL = "moulimouli.cloud.default_video_model"
        const val KEY_SCHEDULE_PUSH = "moulimouli.cloud.schedule_push"
        const val KEY_PUSH_ROUTE = "moulimouli.cloud.push_route"
        private const val KEY_DEVICE_ID = "moulimouli.cloud.device_id"
        private const val KEY_PENDING_OAUTH = "moulimouli.cloud.pending_oauth"
        private const val KEY_DEFAULT_SYSTEM_PROMPT = "moulimouli.cloud.default_system_prompt"
        private const val KEY_REASONING_EFFORT = "moulimouli.cloud.reasoning_effort"
        private const val KEY_AUTO_EXPAND_THINKING = "moulimouli.cloud.auto_expand_thinking"
        private const val KEY_CACHE_USER = "moulimouli.cloud.cache_user"
        private const val KEY_CACHED_CONVERSATIONS = "moulimouli.cloud.cached_conversations"
        private const val KEY_DRAFT_TEXT = "moulimouli.cloud.draft_text"
    }
}
