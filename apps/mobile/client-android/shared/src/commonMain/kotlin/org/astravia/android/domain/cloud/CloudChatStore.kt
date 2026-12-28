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
    private val _state = MutableStateFlow(CloudState(serverUrl = loadServerUrl(), selectedModelId = loadModelId()))
    val state: StateFlow<CloudState> = _state.asStateFlow()

    private var streamJob: Job? = null
    private var started = false
    private val deviceId: String = loadOrCreateDeviceId()

    private var accessToken: String?
        get() = secrets.get(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() }
        set(value) {
            if (value.isNullOrBlank()) secrets.remove(KEY_ACCESS_TOKEN) else secrets.set(KEY_ACCESS_TOKEN, value)
        }

    private var refreshToken: String?
        get() = secrets.get(KEY_REFRESH_TOKEN)?.takeIf { it.isNotBlank() }
        set(value) {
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
        val targetUrl = serverUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: _state.value.serverUrl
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
        val targetUrl = serverUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: _state.value.serverUrl
        saveServerUrl(targetUrl)
        val result = api.register(targetUrl, username.trim(), password, nickname.trim(), deviceId, deviceName)
        if (result is CloudAuthResult.Authenticated) {
            applyAuth(result)
        }
        return result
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
                        } ?: models.firstOrNull()?.modelId.orEmpty()
                    if (kept.isNotBlank()) saveModelId(kept)
                    current.copy(models = models, selectedModelId = kept)
                }
            }
        }
        refreshConversations()
        refreshOnlineDesktops()
    }

    fun refreshConversations() {
        if (!_state.value.authenticated) return
        scope.launch {
            _state.update { it.copy(loadingConversations = true) }
            try {
                val rows = withAuth { token -> api.listConversations(_state.value.serverUrl, token) }
                _state.update { it.copy(conversations = rows, loadingConversations = false) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _state.update { it.copy(loadingConversations = false) }
            }
        }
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
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _state.update { it.copy(loadingMessages = false, error = error.message) }
            }
        }
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _state.value.streaming) return
        if (!_state.value.authenticated) return
        val modelId = _state.value.activeModel?.modelId?.ifBlank { _state.value.selectedModelId }.orEmpty()
        if (modelId.isBlank()) {
            _state.update { it.copy(error = "No model available") }
            return
        }

        val now = nowEpochMs()
        val userMsg = CloudMessage(id = localId("u"), role = "user", content = text, model = modelId, createdAt = now)
        val assistantId = localId("a")
        val assistantPlaceholder = CloudMessage(id = assistantId, role = "assistant", content = "", model = modelId, createdAt = now + 1, streaming = true)
        val historySnapshot = _state.value.messages.filter { !it.streaming && it.content.isNotBlank() } + userMsg

        _state.update {
            it.copy(
                messages = it.messages + userMsg + assistantPlaceholder,
                streaming = true,
                error = null,
            )
        }

        streamJob =
            scope.launch {
                var convId = _state.value.activeConversationId
                var contentAcc = ""
                var reasoningAcc = ""
                try {
                    if (convId == null) {
                        val created = withAuth { token -> api.createConversation(_state.value.serverUrl, token, modelId) }
                        convId = created.id
                        _state.update { current ->
                            current.copy(
                                activeConversationId = created.id,
                                conversations = listOf(created) + current.conversations.filterNot { it.id == created.id },
                            )
                        }
                    }
                    withAuth { token ->
                        api.streamChatCompletion(
                            serverUrl = _state.value.serverUrl,
                            accessToken = token,
                            model = modelId,
                            messages = historySnapshot,
                            onDelta = { delta ->
                                contentAcc += delta
                                updateStreamingMessage(assistantId, contentAcc, reasoningAcc, streaming = true)
                            },
                            onReasoningDelta = { delta ->
                                reasoningAcc += delta
                                updateStreamingMessage(assistantId, contentAcc, reasoningAcc, streaming = true)
                            },
                        )
                    }
                    updateStreamingMessage(assistantId, contentAcc, reasoningAcc, streaming = false)
                    persistTurn(convId, userMsg, assistantId, contentAcc, reasoningAcc, modelId)
                } catch (_: CancellationException) {
                    updateStreamingMessage(assistantId, contentAcc, reasoningAcc, streaming = false)
                    if (convId != null && contentAcc.isNotBlank()) {
                        runCatching { persistTurn(convId, userMsg, assistantId, contentAcc, reasoningAcc, modelId) }
                    }
                } catch (error: Throwable) {
                    val errMsg = error.message ?: "Request failed"
                    _state.update { current ->
                        current.copy(
                            streaming = false,
                            error = errMsg,
                            messages =
                                current.messages.map { msg ->
                                    if (msg.id == assistantId) {
                                        msg.copy(streaming = false, content = contentAcc, reasoning = reasoningAcc, error = errMsg)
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

    private suspend fun persistTurn(
        conversationId: String,
        userMsg: CloudMessage,
        assistantId: String,
        content: String,
        reasoning: String,
        modelId: String,
    ) {
        val assistantFinal =
            CloudMessage(
                id = assistantId,
                conversationId = conversationId,
                role = "assistant",
                content = content,
                reasoning = reasoning,
                model = modelId,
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
            current.copy(conversations = nextList)
        }
    }

    private fun updateStreamingMessage(id: String, content: String, reasoning: String, streaming: Boolean) {
        _state.update { current ->
            current.copy(
                messages =
                    current.messages.map { msg ->
                        if (msg.id == id) msg.copy(content = content, reasoning = reasoning, streaming = streaming) else msg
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
        _state.update { it.copy(error = null) }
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
        accessToken = null
        refreshToken = null
        _state.update {
            CloudState(
                ready = true,
                serverUrl = it.serverUrl,
                authenticated = false,
                selectedModelId = it.selectedModelId,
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
        settings.getStringOrNull(KEY_SERVER_URL)?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: DEFAULT_CLOUD_SERVER_URL

    private fun saveServerUrl(url: String) {
        val clean = url.trim().trimEnd('/').ifBlank { DEFAULT_CLOUD_SERVER_URL }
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

    private fun localId(prefix: String): String =
        "${prefix}_${nowEpochMs()}_${Random.nextInt(1000, 9999)}"

    companion object {
        private const val KEY_ACCESS_TOKEN = "moulimouli.cloud.access_token"
        private const val KEY_REFRESH_TOKEN = "moulimouli.cloud.refresh_token"
        private const val KEY_SERVER_URL = "moulimouli.cloud.server_url"
        private const val KEY_MODEL_ID = "moulimouli.cloud.model_id"
        private const val KEY_DEVICE_ID = "moulimouli.cloud.device_id"
    }
}
