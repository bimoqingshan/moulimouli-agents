package org.astravia.android.domain.cloud

import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.astravia.android.app.APP_VERSION
import org.astravia.android.core.nowEpochMs
import org.astravia.android.domain.remote.pairing.SecretStore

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
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _state =
        MutableStateFlow(
            CloudState(
                serverUrl = loadServerUrl(),
                selectedModelId = loadModelId(),
                conversations = loadCachedConversations(),
                defaultSystemPrompt = settings.getStringOrNull(KEY_DEFAULT_SYSTEM_PROMPT).orEmpty(),
                reasoningEffort = CloudReasoningEffort.fromStorage(settings.getStringOrNull(KEY_REASONING_EFFORT)),
                autoExpandThinking = settings.getBooleanOrNull(KEY_AUTO_EXPAND_THINKING) ?: false,
                draftText = settings.getStringOrNull(KEY_DRAFT_TEXT).orEmpty(),
            ),
        )
    val state: StateFlow<CloudState> = _state.asStateFlow()

    private var streamJob: Job? = null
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
    }

    fun refreshWorkspace() {
        if (!_state.value.authenticated) return
        scope.launch {
            runCatching {
                val sub = withAuth { token -> api.fetchSubscription(_state.value.serverUrl, token) }
                _state.update { it.copy(subscription = sub) }
            }
        }
        scope.launch {
            runCatching {
                val models = withAuth { token -> api.fetchModels(_state.value.serverUrl, token) }
                _state.update { current ->
                    val kept =
                        current.selectedModelId.takeIf { id ->
                            models.any { it.modelId == id || it.id == id }
                        } ?: models.firstOrNull { it.category == "text" }?.modelId
                            ?: models.firstOrNull()?.modelId.orEmpty()
                    if (kept.isNotBlank()) saveModelId(kept)
                    val nextMedia =
                        current.mediaOptions.copy(
                            imageModel =
                                current.mediaOptions.imageModel.ifBlank {
                                    models.firstOrNull { it.category == "image" }?.modelId.orEmpty()
                                },
                            videoModel =
                                current.mediaOptions.videoModel.ifBlank {
                                    models.firstOrNull { it.category == "video" }?.modelId.orEmpty()
                                },
                        )
                    current.copy(models = models, selectedModelId = kept, mediaOptions = nextMedia)
                }
            }
        }
        refreshConversations()
        refreshOnlineDesktops()
        scope.launch {
            runCatching {
                val skills = withAuth { token -> api.fetchMarketSkills(_state.value.serverUrl, token) }
                _state.update { it.copy(marketSkills = skills) }
            }
        }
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

    private val _pendingShare = MutableStateFlow<Pair<String, List<CloudAttachment>>?>(null)
    val pendingShare: StateFlow<Pair<String, List<CloudAttachment>>?> = _pendingShare.asStateFlow()

    fun stageShareForCloud(text: String, attachments: List<CloudAttachment> = emptyList()) {
        if (text.isBlank() && attachments.isEmpty()) return
        _pendingShare.value = text to attachments
    }

    fun consumePendingShare(): Pair<String, List<CloudAttachment>>? {
        val current = _pendingShare.value
        _pendingShare.value = null
        return current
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

    fun newConversation() {
        stopStreaming()
        _state.update { it.copy(activeConversationId = null, messages = emptyList(), error = null) }
    }

    fun selectConversation(conversationId: String) {
        if (conversationId == _state.value.activeConversationId && _state.value.messages.isNotEmpty()) return
        stopStreaming()
        _state.update { it.copy(activeConversationId = conversationId, loadingMessages = true, messages = emptyList(), error = null) }
        scope.launch {
            try {
                val (conv, msgs) = withAuth { token -> api.getConversation(_state.value.serverUrl, token, conversationId) }
                _state.update { current ->
                    if (current.activeConversationId != conversationId) return@update current
                    val nextModel = conv.model.ifBlank { current.selectedModelId }
                    current.copy(messages = msgs, selectedModelId = nextModel, loadingMessages = false)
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
        _state.update { it.copy(mediaOptions = next) }
    }

    fun setWebSearchEnabled(enabled: Boolean) {
        _state.update { it.copy(webSearchEnabled = enabled) }
    }

    suspend fun downloadAssetBytes(url: String): ByteArray = api.downloadBytes(url)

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

    fun sendMessage(rawText: String, attachments: List<CloudAttachment> = emptyList()) {
        val text = rawText.trim()
        if ((text.isEmpty() && attachments.isEmpty()) || _state.value.streaming) return
        if (!_state.value.authenticated) return
        val activeModel = _state.value.activeModel
        val modelId = activeModel?.modelId?.ifBlank { _state.value.selectedModelId }.orEmpty()
        if (modelId.isBlank()) {
            _state.update { it.copy(error = "No model available", lastErrorIsQuota = false) }
            return
        }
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

        _state.update {
            it.copy(
                messages = it.messages + userMsg + assistantPlaceholder,
                streaming = true,
                error = null,
                lastErrorIsQuota = false,
            )
        }

        streamJob =
            scope.launch {
                var convId = _state.value.activeConversationId
                var contentAcc = ""
                var reasoningAcc = ""
                var generatedAttachments: List<CloudAttachment> = emptyList()
                var toolCallsAcc: List<CloudToolCallRecord> = emptyList()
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
                        convId = created.id
                        _state.update { current ->
                            val nextList = listOf(created) + current.conversations.filterNot { it.id == created.id }
                            saveCachedConversations(nextList)
                            current.copy(
                                activeConversationId = created.id,
                                conversations = nextList,
                            )
                        }
                    }
                    try {
                        withAuth { token ->
                            api.streamCloudAgentRun(
                                serverUrl = _state.value.serverUrl,
                                accessToken = token,
                                conversationId = convId,
                                model = modelId,
                                mode = effectiveMode,
                                messages = historySnapshot,
                                systemPrompt = effectiveSystemPrompt,
                                reasoningEffort = effort,
                                webSearchEnabled = activeWebSearch,
                                mediaOptions = activeMedia,
                                onEvent = { ev ->
                                    when (ev) {
                                        is CloudAgentEvent.Thinking -> {
                                            reasoningAcc += ev.delta
                                            updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.Text -> {
                                            contentAcc += ev.delta
                                            updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.ToolCall -> {
                                            val idx = toolCallsAcc.indexOfFirst { it.id == ev.id }
                                            toolCallsAcc =
                                                if (idx >= 0) {
                                                    toolCallsAcc.toMutableList().apply { set(idx, get(idx).copy(status = "running")) }
                                                } else {
                                                    toolCallsAcc + CloudToolCallRecord(id = ev.id, name = ev.name, status = "running")
                                                }
                                            updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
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
                                            updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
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
                                            updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.Artifact -> {
                                            generatedAttachments = upsertAttachment(generatedAttachments, ev.attachment)
                                            updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                        }
                                        is CloudAgentEvent.Error -> {
                                            _state.update { it.copy(error = ev.message) }
                                        }
                                        is CloudAgentEvent.Done -> Unit
                                    }
                                },
                            )
                        }
                        updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
                    } catch (apiErr: CloudApiException) {
                        if (apiErr.statusCode != 404) throw apiErr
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
                            updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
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
                                        updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                    },
                                    onReasoningDelta = { delta ->
                                        reasoningAcc += delta
                                        updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = true)
                                    },
                                )
                            }
                            updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
                        }
                    }
                    persistTurn(convId, userMsg, assistantId, contentAcc, reasoningAcc, modelId, generatedAttachments, toolCallsAcc)
                    if (generatedAttachments.any { it.kind == "video" && it.status == "running" && it.taskId.isNotBlank() }) {
                        resumePendingMediaTasks(convId)
                    }
                } catch (_: CancellationException) {
                    updateStreamingMessage(assistantId, contentAcc, reasoningAcc, generatedAttachments, toolCallsAcc, streaming = false)
                    if (convId != null && (contentAcc.isNotBlank() || generatedAttachments.isNotEmpty())) {
                        runCatching { persistTurn(convId, userMsg, assistantId, contentAcc, reasoningAcc, modelId, generatedAttachments, toolCallsAcc) }
                    }
                } catch (error: Throwable) {
                    val errMsg = error.message ?: "Request failed"
                    val isQuota = isQuotaError(error)
                    _state.update { current ->
                        current.copy(
                            streaming = false,
                            error = errMsg,
                            lastErrorIsQuota = isQuota,
                            messages =
                                current.messages.map { msg ->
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
                                },
                        )
                    }
                } finally {
                    _state.update { it.copy(streaming = false) }
                    streamJob = null
                }
            }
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

    private fun updateStreamingMessage(
        id: String,
        content: String,
        reasoning: String,
        attachments: List<CloudAttachment> = emptyList(),
        toolCalls: List<CloudToolCallRecord> = emptyList(),
        streaming: Boolean,
    ) {
        _state.update { current ->
            current.copy(
                messages =
                    current.messages.map { msg ->
                        if (msg.id == id) {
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
                    },
            )
        }
    }

    fun stopStreaming() {
        streamJob?.cancel()
        streamJob = null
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

    fun signOut() {
        stopStreaming()
        val token = accessToken
        val refresh = refreshToken
        val url = _state.value.serverUrl
        clearSession()
        if (token != null) {
            scope.launch { api.logout(url, token, refresh) }
        }
    }

    private fun clearSession() {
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
                defaultSystemPrompt = it.defaultSystemPrompt,
                reasoningEffort = it.reasoningEffort,
                autoExpandThinking = it.autoExpandThinking,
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
        private const val KEY_DEVICE_ID = "moulimouli.cloud.device_id"
        private const val KEY_PENDING_OAUTH = "moulimouli.cloud.pending_oauth"
        private const val KEY_DEFAULT_SYSTEM_PROMPT = "moulimouli.cloud.default_system_prompt"
        private const val KEY_REASONING_EFFORT = "moulimouli.cloud.reasoning_effort"
        private const val KEY_AUTO_EXPAND_THINKING = "moulimouli.cloud.auto_expand_thinking"
        private const val KEY_CACHED_CONVERSATIONS = "moulimouli.cloud.cached_conversations"
        private const val KEY_DRAFT_TEXT = "moulimouli.cloud.draft_text"
    }
}
