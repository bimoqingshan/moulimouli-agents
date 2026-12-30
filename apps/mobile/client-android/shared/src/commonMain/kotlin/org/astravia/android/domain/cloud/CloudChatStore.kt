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
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.astravia.android.app.APP_VERSION
import org.astravia.android.core.nowEpochMs
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.pairing.SecretStore
import org.astravia.android.domain.work.IncomingShare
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
private fun PromptAttachment.historyBytes(): Int {
    val metadata = 4096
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

    private val _state =
        MutableStateFlow(
            CloudState(
                serverUrl = loadServerUrl(),
                pushRoute = settings.getStringOrNull(KEY_PUSH_ROUTE)?.takeIf(RemotePush::validRoute),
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
        val assistantId: String,
        var messages: List<CloudMessage>,
        var job: Job? = null,
    )

    private val activeRuns = mutableMapOf<String, ActiveCloudRun>()
    private var modelRefresh: Job? = null
    private var draftTarget = 0L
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
        try {
            val user = withAuth { token -> api.fetchMe(_state.value.serverUrl, token) }
            _state.update { it.copy(ready = true, authenticated = true, user = user, error = null) }
            refreshWorkspace()
        } catch (_: CloudApiException) {
            clearSession()
            _state.update { it.copy(ready = true) }
        } catch (_: Throwable) {
            // Keep tokens on transient network errors so the next refresh succeeds.
            _state.update { it.copy(ready = true, authenticated = accessToken != null) }
        }
    }

    suspend fun login(username: String, password: String, serverUrl: String? = null): CloudAuthResult {
        val targetUrl = CloudOAuthPkce.normalizeServerUrl(serverUrl?.takeIf { it.isNotBlank() } ?: _state.value.serverUrl)
        saveServerUrl(targetUrl)
        val result = api.login(targetUrl, username.trim(), password, deviceId, deviceName)
        if (result is CloudAuthResult.Authenticated) {
            applyAuth(result)
        }
        return result
    }

    suspend fun login2FA(challenge: String, code: String): CloudAuthResult {
        val result = api.login2FA(_state.value.serverUrl, challenge, code.trim(), deviceId, deviceName)
        if (result is CloudAuthResult.Authenticated) {
            applyAuth(result)
        }
        return result
    }

    suspend fun register(username: String, password: String, nickname: String = "", serverUrl: String? = null): CloudAuthResult {
        val targetUrl = CloudOAuthPkce.normalizeServerUrl(serverUrl?.takeIf { it.isNotBlank() } ?: _state.value.serverUrl)
        saveServerUrl(targetUrl)
        val result = api.register(targetUrl, username.trim(), password, nickname.trim(), deviceId, deviceName)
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
            val auth = api.exchangeOAuthCode(session.serverUrl, callback.code, session.codeVerifier)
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

    fun updateServerUrl(url: String) {
        saveServerUrl(url)
    }

    private suspend fun applyAuth(auth: CloudAuthResult.Authenticated) {
        accessToken = auth.accessToken
        refreshToken = auth.refreshToken
        val user = withAuth { token -> api.fetchMe(_state.value.serverUrl, token) }
        _state.update {
            it.copy(
                ready = true,
                authenticated = true,
                user = user,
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
        if (text.isEmpty()) settings.remove(KEY_DRAFT_TEXT) else settings[KEY_DRAFT_TEXT] = text
        _state.update { it.copy(draftText = text) }
    }

    fun refreshConversations(query: String = "") {
        if (!_state.value.authenticated) return
        scope.launch {
            _state.update { it.copy(loadingConversations = true) }
            try {
                val rows = withAuth { token -> api.listConversations(_state.value.serverUrl, token, query) }
                if (query.isBlank()) saveCachedConversations(rows)
                _state.update { it.copy(conversations = rows, loadingConversations = false) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _state.update { it.copy(loadingConversations = false) }
            }
        }
    }

    fun updateConversationSystemPrompt(conversationId: String, systemPrompt: String) {
        scope.launch {
            runCatching {
                val updated =
                    withAuth { token ->
                        api.updateConversation(_state.value.serverUrl, token, conversationId, systemPrompt = systemPrompt)
                    }
                _state.update { current ->
                    current.copy(conversations = current.conversations.map { if (it.id == updated.id) updated else it })
                }
            }
        }
    }

    fun exportConversationMarkdown(): String {
        val state = _state.value
        val activeConv = state.conversations.firstOrNull { it.id == state.activeConversationId }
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
    fun stageShareForCloud(share: IncomingShare): Int {
        if (share.text.isNotBlank()) {
            val draft = _state.value.draftText
            setDraftText(if (draft.isBlank()) share.text else "$draft\n${share.text}")
        }
        return share.skipped + addDraftAttachments(share.attachments)
    }

    fun addDraftAttachments(files: List<PromptAttachment>): Int {
        val accepted = files.filter { it.data.isNotEmpty() }
            .take((MAX_CLOUD_ATTACHMENTS - _state.value.draftAttachments.size).coerceAtLeast(0))
        _state.update { it.copy(draftAttachments = it.draftAttachments + accepted) }
        return files.size - accepted.size
    }

    fun removeDraftAttachment(id: String) {
        _state.update { draft -> draft.copy(draftAttachments = draft.draftAttachments.filterNot { it.id == id }) }
        draftAssets.remove(id)
    }

    /** Upload only on submission. Keep original files and completed uploads until the turn is accepted. */
    suspend fun sendDraft(): CloudDraftResult {
        val draft = _state.value
        if (!draft.authenticated || draft.streaming || draft.preparingDraft || draft.loadingMessages) return CloudDraftResult.Cancelled
        val generation = draftTarget
        fun stillCurrent(): Boolean {
            val current = _state.value
            return generation == draftTarget && current.authenticated && !current.streaming && current.user?.id == draft.user?.id &&
                current.serverUrl == draft.serverUrl && current.activeConversationId == draft.activeConversationId &&
                current.draftText == draft.draftText && current.draftAttachments == draft.draftAttachments
        }
        _state.update { it.copy(preparingDraft = true, error = null, lastErrorIsQuota = false) }
        try {
            val originalBytes = draft.draftAttachments.sumOf { it.historyBytes() }
            if (originalBytes > 2_000_000) return CloudDraftResult.TooLarge
            if (_state.value.activeModel == null) refreshModels().join()
            if (!stillCurrent()) return CloudDraftResult.Cancelled
            if (_state.value.activeModel == null) return CloudDraftResult.NoModel
            val prepared = mutableListOf<CloudAttachment>()
            for (file in draft.draftAttachments) {
                val ready = draftAssets[file.id] ?: inlineAttachment(file)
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
            _state.update { it.copy(draftAttachments = emptyList()) }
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
        draftAssets.clear()
        _state.update { it.copy(preparingDraft = false) }
    }

    fun newConversation() {
        invalidateDraftTarget()
        _state.update { current ->
            val restoredModel = current.defaultTextModelId.ifBlank { current.selectedModelId }
            current.copy(
                activeConversationId = null,
                messages = emptyList(),
                streaming = false,
                loadingMessages = false,
                selectedModelId = restoredModel,
                error = null,
            )
        }
    }

    fun selectConversation(conversationId: String) {
        if (conversationId == _state.value.activeConversationId && _state.value.messages.isNotEmpty()) return
        invalidateDraftTarget()
        val running = activeRuns[conversationId]
        if (running != null) {
            val convModel = _state.value.conversations.firstOrNull { it.id == conversationId }?.model.orEmpty()
            _state.update { current ->
                current.copy(
                    activeConversationId = conversationId,
                    loadingMessages = false,
                    messages = running.messages,
                    streaming = true,
                    selectedModelId = convModel.ifBlank { current.selectedModelId },
                    error = null,
                )
            }
            return
        }
        _state.update {
            it.copy(
                activeConversationId = conversationId,
                loadingMessages = true,
                messages = emptyList(),
                streaming = false,
                error = null,
            )
        }
        scope.launch {
            try {
                val (conv, msgs) = withAuth { token -> api.getConversation(_state.value.serverUrl, token, conversationId) }
                _state.update { current ->
                    if (current.activeConversationId != conversationId) return@update current
                    val activeRun = activeRuns[conversationId]
                    val nextModel = conv.model.ifBlank { current.selectedModelId }
                    current.copy(
                        messages = activeRun?.messages ?: msgs,
                        streaming = activeRun != null,
                        selectedModelId = nextModel,
                        loadingMessages = false,
                    )
                }
                resumePendingMediaTasks(conversationId)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _state.update { it.copy(loadingMessages = false, error = error.message) }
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

    fun sendMessage(rawText: String, attachments: List<CloudAttachment> = emptyList()): Boolean {
        val text = rawText.trim()
        if ((text.isEmpty() && attachments.isEmpty()) || _state.value.streaming) return false
        if (!_state.value.authenticated) return false
        val activeModel = _state.value.activeModel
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
        val historySnapshot = _state.value.messages.filter { !it.streaming && (it.content.isNotBlank() || it.attachments.isNotEmpty()) } + userMsg
        val activeConv = _state.value.conversations.firstOrNull { it.id == _state.value.activeConversationId }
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
        val run = ActiveCloudRun(convId = initialConvId, assistantId = assistantId, messages = initialMessages)
        var runKey = initialConvId ?: "pending_$assistantId"
        activeRuns[runKey] = run

        _state.update {
            it.copy(
                messages = initialMessages,
                streaming = true,
                error = null,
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
                fun isViewingThisRun(): Boolean =
                    if (convId != null) {
                        _state.value.activeConversationId == convId
                    } else {
                        _state.value.activeConversationId == null
                    }
                try {
                    if (convId == null) {
                        val created =
                            withAuth { token ->
                                api.createConversation(
                                    _state.value.serverUrl,
                                    token,
                                    modelId,
                                    systemPrompt = _state.value.defaultSystemPrompt,
                                )
                            }
                        val wasViewingPending = _state.value.activeConversationId == null
                        convId = created.id
                        activeRuns.remove(runKey)
                        runKey = created.id
                        run.convId = created.id
                        activeRuns[runKey] = run
                        _state.update { current ->
                            val nextList = listOf(created) + current.conversations.filterNot { it.id == created.id }
                            saveCachedConversations(nextList)
                            current.copy(
                                activeConversationId = if (wasViewingPending) created.id else current.activeConversationId,
                                conversations = nextList,
                            )
                        }
                    }
                    val resolvedConvId = convId
                    try {
                        withAuth { token ->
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
                                        is CloudAgentEvent.Error -> {
                                            if (isViewingThisRun()) {
                                                _state.update { it.copy(error = ev.message) }
                                            }
                                        }
                                        is CloudAgentEvent.Done -> Unit
                                    }
                                },
                            )
                        }
                        updateRunMessage(run, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
                    } catch (apiErr: CloudApiException) {
                        if (apiErr.statusCode != 404 || userMsg.attachments.any { it.assetId.isNotBlank() }) throw apiErr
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
                    if (targetConvId != null && (contentAcc.isNotBlank() || generatedAttachments.isNotEmpty() || toolCallsAcc.isNotEmpty())) {
                        withContext(NonCancellable) {
                            runCatching { persistTurn(targetConvId, userMsg, assistantId, contentAcc, reasoningAcc, modelId, generatedAttachments, toolCallsAcc) }
                        }
                    }
                } catch (error: Throwable) {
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
                    if (isViewingThisRun()) {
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
                    activeRuns.remove(runKey)
                    if (isViewingThisRun()) {
                        _state.update { it.copy(streaming = false) }
                    }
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
        if (_state.value.streaming) return
        val msgs = _state.value.messages
        val idx = msgs.indexOfFirst { it.id == userMessageId }
        if (idx < 0) return
        val original = msgs[idx]
        val kept = msgs.subList(0, idx)
        val convId = _state.value.activeConversationId
        _state.update { it.copy(messages = kept, error = null) }
        scope.launch {
            if (convId != null) {
                runCatching {
                    withAuth { token -> api.truncateConversation(_state.value.serverUrl, token, convId, userMessageId) }
                }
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
        _state.update { current ->
            val nextList =
                (listOf(updatedConv) + current.conversations.filterNot { it.id == updatedConv.id })
                    .sortedWith(compareByDescending<CloudConversationSummary> { it.pinned }.thenByDescending { it.updatedAt })
            saveCachedConversations(nextList)
            current.copy(conversations = nextList)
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
        val isViewing =
            if (run.convId != null) {
                _state.value.activeConversationId == run.convId
            } else {
                _state.value.activeConversationId == null
            }
        if (isViewing) {
            _state.update { current ->
                current.copy(messages = updatedMessages)
            }
        }
    }

    fun stopStreaming() {
        val activeId = _state.value.activeConversationId
        val target =
            if (activeId != null) {
                activeRuns[activeId]
            } else {
                activeRuns.values.firstOrNull { it.convId == null }
            }
        target?.job?.cancel()
    }

    fun stopAllStreaming() {
        val jobs = activeRuns.values.mapNotNull { it.job }
        activeRuns.clear()
        jobs.forEach { it.cancel() }
    }

    fun renameConversation(conversationId: String, title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        scope.launch {
            runCatching {
                val updated = withAuth { token -> api.updateConversation(_state.value.serverUrl, token, conversationId, title = clean) }
                _state.update { current ->
                    current.copy(conversations = current.conversations.map { if (it.id == updated.id) updated else it })
                }
            }
        }
    }

    fun pinConversation(conversationId: String, pinned: Boolean) {
        scope.launch {
            runCatching {
                val updated = withAuth { token -> api.updateConversation(_state.value.serverUrl, token, conversationId, pinned = pinned) }
                _state.update { current ->
                    val nextList =
                        current.conversations
                            .map { if (it.id == updated.id) updated else it }
                            .sortedWith(compareByDescending<CloudConversationSummary> { it.pinned }.thenByDescending { it.updatedAt })
                    current.copy(conversations = nextList)
                }
            }
        }
    }

    fun deleteConversation(conversationId: String) {
        scope.launch {
            runCatching {
                withAuth { token -> api.deleteConversation(_state.value.serverUrl, token, conversationId) }
                _state.update { current ->
                    val activeCleared = current.activeConversationId == conversationId
                    current.copy(
                        conversations = current.conversations.filterNot { it.id == conversationId },
                        activeConversationId = if (activeCleared) null else current.activeConversationId,
                        messages = if (activeCleared) emptyList() else current.messages,
                    )
                }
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
        _state.update { it.copy(error = null, lastErrorIsQuota = false) }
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
        _state.update { it.copy(pushRemovalFailed = false) }
    }

    fun signOut() {
        stopAllStreaming()
        val token = accessToken
        val refresh = refreshToken
        val url = _state.value.serverUrl
        val registration = state.value.pushRoute
        clearSession()
        if (token != null) {
            scope.launch {
                try {
                    if (registration != null) api.removePush(url, token, registration)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    _state.update { it.copy(pushRemovalFailed = true) }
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
        settings.remove(KEY_PUSH_ROUTE)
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

    private suspend fun <T> withAuth(block: suspend (accessToken: String) -> T): T {
        val token = accessToken ?: refreshAccessToken() ?: throw CloudApiException(401, 40100, "Unauthorized")
        return try {
            block(token)
        } catch (error: CloudApiException) {
            if (error.statusCode != 401) throw error
            val nextToken = refreshAccessToken() ?: run {
                clearSession()
                throw error
            }
            block(nextToken)
        }
    }

    private suspend fun refreshAccessToken(): String? {
        val currentRefresh = refreshToken ?: return null
        return try {
            val refreshed = api.refresh(_state.value.serverUrl, currentRefresh)
            accessToken = refreshed.accessToken
            refreshToken = refreshed.refreshToken
            refreshed.accessToken
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadServerUrl(): String =
        CloudOAuthPkce.normalizeServerUrl(settings.getStringOrNull(KEY_SERVER_URL).orEmpty())

    private fun saveServerUrl(url: String) {
        val clean = CloudOAuthPkce.normalizeServerUrl(url)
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

    private fun loadCachedConversations(): List<CloudConversationSummary> =
        settings.getStringOrNull(KEY_CACHED_CONVERSATIONS)?.let { raw ->
            runCatching { json.decodeFromString(ListSerializer(CloudConversationSummary.serializer()), raw) }.getOrNull()
        } ?: emptyList()

    private fun saveCachedConversations(rows: List<CloudConversationSummary>) {
        val trimmed = rows.take(50)
        runCatching {
            settings[KEY_CACHED_CONVERSATIONS] = json.encodeToString(ListSerializer(CloudConversationSummary.serializer()), trimmed)
        }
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
        const val KEY_PUSH_ROUTE = "moulimouli.cloud.push_route"
        private const val KEY_DEVICE_ID = "moulimouli.cloud.device_id"
        private const val KEY_PENDING_OAUTH = "moulimouli.cloud.pending_oauth"
        private const val KEY_DEFAULT_SYSTEM_PROMPT = "moulimouli.cloud.default_system_prompt"
        private const val KEY_REASONING_EFFORT = "moulimouli.cloud.reasoning_effort"
        private const val KEY_AUTO_EXPAND_THINKING = "moulimouli.cloud.auto_expand_thinking"
        private const val KEY_CACHED_CONVERSATIONS = "moulimouli.cloud.cached_conversations"
        private const val KEY_DRAFT_TEXT = "moulimouli.cloud.draft_text"
    }
}
