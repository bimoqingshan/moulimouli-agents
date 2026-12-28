package org.astravia.android.domain.cloud

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readUTF8Line
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.astravia.android.core.net.platformHttpClientEngine

class CloudApiException(
    val statusCode: Int,
    val code: Int,
    override val message: String,
) : Exception(message)

interface CloudApi {
    suspend fun login(
        serverUrl: String,
        username: String,
        password: String,
        deviceId: String,
        deviceName: String,
    ): CloudAuthResult

    suspend fun login2FA(
        serverUrl: String,
        challenge: String,
        code: String,
        deviceId: String,
        deviceName: String,
    ): CloudAuthResult

    suspend fun register(
        serverUrl: String,
        username: String,
        password: String,
        nickname: String,
        deviceId: String,
        deviceName: String,
    ): CloudAuthResult

    suspend fun refresh(serverUrl: String, refreshToken: String): CloudAuthResult.Authenticated

    suspend fun logout(serverUrl: String, accessToken: String, refreshToken: String?)

    suspend fun fetchMe(serverUrl: String, accessToken: String): CloudUser

    suspend fun fetchSubscription(serverUrl: String, accessToken: String): CloudSubscription

    suspend fun fetchModels(serverUrl: String, accessToken: String): List<CloudModelOption>

    suspend fun listConversations(serverUrl: String, accessToken: String): List<CloudConversationSummary>

    suspend fun createConversation(
        serverUrl: String,
        accessToken: String,
        model: String,
        title: String = "",
        systemPrompt: String = "",
    ): CloudConversationSummary

    suspend fun getConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
    ): Pair<CloudConversationSummary, List<CloudMessage>>

    suspend fun updateConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        title: String? = null,
        model: String? = null,
        pinned: Boolean? = null,
    ): CloudConversationSummary

    suspend fun deleteConversation(serverUrl: String, accessToken: String, conversationId: String)

    suspend fun appendMessages(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        messages: List<CloudMessage>,
    ): Pair<CloudConversationSummary, List<CloudMessage>>

    suspend fun listOnlineDesktops(serverUrl: String, accessToken: String): List<CloudOnlineDesktop>

    suspend fun requestDesktopPair(
        serverUrl: String,
        accessToken: String,
        targetDeviceId: String,
        mobileDeviceId: String,
        mobileDeviceName: String,
        mobileIdentityKey: String,
    ): CloudPairRequestState

    suspend fun pollDesktopPairRequest(
        serverUrl: String,
        accessToken: String,
        requestId: String,
    ): CloudPairRequestState

    suspend fun streamChatCompletion(
        serverUrl: String,
        accessToken: String,
        model: String,
        messages: List<CloudMessage>,
        onDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
    )
}

class CloudApiClient : CloudApi {
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy { HttpClient(platformHttpClientEngine()) { expectSuccess = false } }

    override suspend fun login(
        serverUrl: String,
        username: String,
        password: String,
        deviceId: String,
        deviceName: String,
    ): CloudAuthResult {
        val body =
            buildJsonObject {
                put("username", username)
                put("password", password)
                put("device_id", deviceId)
                put("device_name", deviceName)
                put("platform", "android")
                put("client", "mobile")
            }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        return parseAuthResult(readEnvelopeData(response))
    }

    override suspend fun login2FA(
        serverUrl: String,
        challenge: String,
        code: String,
        deviceId: String,
        deviceName: String,
    ): CloudAuthResult {
        val body =
            buildJsonObject {
                put("challenge", challenge)
                put("code", code)
                put("device_id", deviceId)
                put("device_name", deviceName)
                put("platform", "android")
                put("client", "mobile")
            }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/auth/login/2fa") {
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        return parseAuthResult(readEnvelopeData(response))
    }

    override suspend fun register(
        serverUrl: String,
        username: String,
        password: String,
        nickname: String,
        deviceId: String,
        deviceName: String,
    ): CloudAuthResult {
        val body =
            buildJsonObject {
                put("username", username)
                put("password", password)
                if (nickname.isNotBlank()) put("nickname", nickname)
                put("device_id", deviceId)
                put("device_name", deviceName)
                put("platform", "android")
                put("client", "mobile")
            }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        return parseAuthResult(readEnvelopeData(response))
    }

    override suspend fun refresh(serverUrl: String, refreshToken: String): CloudAuthResult.Authenticated {
        val body = buildJsonObject { put("refresh_token", refreshToken) }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val data = readEnvelopeData(response)
        val access = data.str("access_token")
        val nextRefresh = data.str("refresh_token").ifBlank { refreshToken }
        if (access.isBlank()) throw CloudApiException(response.status.value, 40100, "Invalid refresh response")
        return CloudAuthResult.Authenticated(accessToken = access, refreshToken = nextRefresh)
    }

    override suspend fun logout(serverUrl: String, accessToken: String, refreshToken: String?) {
        runCatching {
            val body =
                buildJsonObject {
                    if (!refreshToken.isNullOrBlank()) put("refresh_token", refreshToken)
                }
            client.post("${normalize(serverUrl)}/api/v1/auth/logout") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        }
    }

    override suspend fun fetchMe(serverUrl: String, accessToken: String): CloudUser {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/users/me") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        return CloudUser(
            id = data.int("id"),
            username = data.str("username"),
            nickname = data.str("nickname"),
            email = data.str("email"),
            avatar = data.str("avatar"),
            isActive = data.bool("is_active", true),
            createdAt = data.str("created_at"),
        )
    }

    override suspend fun fetchSubscription(serverUrl: String, accessToken: String): CloudSubscription {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/subscription/me") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val windows =
            (data["windows"] as? JsonArray).orEmpty().mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                CloudSubscriptionWindow(
                    kind = obj.str("kind").ifBlank { "month" },
                    limit = obj.long("limit"),
                    consumed = obj.long("consumed"),
                    resetAt = obj.str("reset_at"),
                )
            }
        return CloudSubscription(
            active = data.bool("active", false),
            goEnabled = data.bool("go_enabled", false),
            tierId = data.str("tier_id"),
            tierName = data.str("tier_name"),
            badgeText = data.str("badge_text"),
            description = data.str("description"),
            windows = windows,
            expiresAt = data.strOrNull("expires_at"),
        )
    }

    override suspend fun fetchModels(serverUrl: String, accessToken: String): List<CloudModelOption> {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/providers/models.json") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val providers = data["providers"] as? JsonObject ?: return emptyList()
        val result = mutableListOf<CloudModelOption>()
        val seen = mutableSetOf<String>()
        for ((_, value) in providers) {
            val provider = value as? JsonObject ?: continue
            val models = provider["models"] as? JsonArray ?: continue
            for (item in models) {
                val obj = item as? JsonObject ?: continue
                val category = obj.str("category").ifBlank { "text" }
                if (category != "text") continue
                val modelId = obj.str("modelId").ifBlank { obj.str("id") }
                if (modelId.isBlank() || !seen.add(modelId)) continue
                result +=
                    CloudModelOption(
                        id = obj.str("id").ifBlank { modelId },
                        modelId = modelId,
                        name = obj.str("name").ifBlank { modelId },
                        vendor = obj.str("vendor"),
                        category = category,
                        reasoning = obj.bool("reasoning", false),
                        contextWindow = obj.int("contextWindow"),
                    )
            }
        }
        return result
    }

    override suspend fun listConversations(serverUrl: String, accessToken: String): List<CloudConversationSummary> {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/cloud-chats") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val rows = data["conversations"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { (it as? JsonObject)?.toConversationSummary() }
    }

    override suspend fun createConversation(
        serverUrl: String,
        accessToken: String,
        model: String,
        title: String,
        systemPrompt: String,
    ): CloudConversationSummary {
        val body =
            buildJsonObject {
                put("model", model)
                if (title.isNotBlank()) put("title", title)
                if (systemPrompt.isNotBlank()) put("system_prompt", systemPrompt)
            }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/cloud-chats") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        return readEnvelopeData(response).toConversationSummary()
    }

    override suspend fun getConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
    ): Pair<CloudConversationSummary, List<CloudMessage>> {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/cloud-chats/$conversationId") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val conv = (data["conversation"] as? JsonObject)?.toConversationSummary()
            ?: throw CloudApiException(response.status.value, 50000, "Invalid conversation response")
        val msgs =
            (data["messages"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toCloudMessage() }
        return conv to msgs
    }

    override suspend fun updateConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        title: String?,
        model: String?,
        pinned: Boolean?,
    ): CloudConversationSummary {
        val body =
            buildJsonObject {
                if (title != null) put("title", title)
                if (model != null) put("model", model)
                if (pinned != null) put("pinned", pinned)
            }
        val response =
            client.patch("${normalize(serverUrl)}/api/v1/cloud-chats/$conversationId") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        return readEnvelopeData(response).toConversationSummary()
    }

    override suspend fun deleteConversation(serverUrl: String, accessToken: String, conversationId: String) {
        val response =
            client.delete("${normalize(serverUrl)}/api/v1/cloud-chats/$conversationId") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        readEnvelopeData(response)
    }

    override suspend fun appendMessages(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        messages: List<CloudMessage>,
    ): Pair<CloudConversationSummary, List<CloudMessage>> {
        val body =
            buildJsonObject {
                put(
                    "messages",
                    buildJsonArray {
                        for (msg in messages) {
                            add(
                                buildJsonObject {
                                    if (msg.id.isNotBlank()) put("id", msg.id)
                                    put("role", msg.role)
                                    put("content", msg.content)
                                    if (msg.reasoning.isNotBlank()) put("reasoning", msg.reasoning)
                                    if (msg.model.isNotBlank()) put("model", msg.model)
                                },
                            )
                        }
                    },
                )
            }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/cloud-chats/$conversationId/messages") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val data = readEnvelopeData(response)
        val conv = (data["conversation"] as? JsonObject)?.toConversationSummary()
            ?: throw CloudApiException(response.status.value, 50000, "Invalid append response")
        val saved =
            (data["messages"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toCloudMessage() }
        return conv to saved
    }

    override suspend fun listOnlineDesktops(serverUrl: String, accessToken: String): List<CloudOnlineDesktop> {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/remote-devices") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val rows = data["devices"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val id = obj.str("device_id")
            if (id.isBlank()) return@mapNotNull null
            val lan =
                (obj["lan_endpoints"] as? JsonArray).orEmpty().mapNotNull {
                    (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
                }
            CloudOnlineDesktop(
                deviceId = id,
                deviceName = obj.str("device_name").ifBlank { id },
                osLabel = obj.str("os_label"),
                desktopIdentityKey = obj.str("desktop_identity_key"),
                lanEndpoints = lan,
                relayBaseUrl = obj.str("relay_base_url"),
                runningSessions = obj.int("running_sessions"),
                lastSeenAt = obj.long("last_seen_at"),
            )
        }
    }

    override suspend fun requestDesktopPair(
        serverUrl: String,
        accessToken: String,
        targetDeviceId: String,
        mobileDeviceId: String,
        mobileDeviceName: String,
        mobileIdentityKey: String,
    ): CloudPairRequestState {
        val body =
            buildJsonObject {
                put("mobile_device_id", mobileDeviceId)
                put("mobile_device_name", mobileDeviceName)
                if (mobileIdentityKey.isNotBlank()) put("mobile_identity_key", mobileIdentityKey)
            }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/remote-devices/$targetDeviceId/pair-request") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        return readEnvelopeData(response).toPairRequestState()
    }

    override suspend fun pollDesktopPairRequest(
        serverUrl: String,
        accessToken: String,
        requestId: String,
    ): CloudPairRequestState {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/remote-devices/pair-requests/$requestId") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        return readEnvelopeData(response).toPairRequestState()
    }

    override suspend fun streamChatCompletion(
        serverUrl: String,
        accessToken: String,
        model: String,
        messages: List<CloudMessage>,
        onDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
    ) {
        val body =
            buildJsonObject {
                put("model", model)
                put("stream", true)
                put(
                    "messages",
                    buildJsonArray {
                        for (msg in messages) {
                            add(
                                buildJsonObject {
                                    put("role", msg.role)
                                    put("content", msg.content)
                                },
                            )
                        }
                    },
                )
            }
        client.preparePost("${normalize(serverUrl)}/llm/v1/chat/completions") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            header(HttpHeaders.Accept, "text/event-stream")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }.execute { response ->
            if (response.status.value !in 200..299) {
                val rawErr = runCatching { response.bodyAsText() }.getOrDefault("")
                val msg = extractErrorMessage(rawErr).ifBlank { "HTTP ${response.status.value}" }
                throw CloudApiException(response.status.value, response.status.value, msg)
            }
            val channel = response.bodyAsChannel()
            while (true) {
                val line = channel.readUTF8Line() ?: break
                val chunk = CloudSseParser.parseOpenAiSseDataLine(line) ?: continue
                if (chunk.reasoningDelta.isNotEmpty()) onReasoningDelta(chunk.reasoningDelta)
                if (chunk.contentDelta.isNotEmpty()) onDelta(chunk.contentDelta)
                if (chunk.done) break
            }
        }
    }

    private suspend fun readEnvelopeData(response: HttpResponse): JsonObject {
        val raw = response.bodyAsText()
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        val status = response.status.value
        val code = root?.int("code") ?: status
        val message = root?.str("message").orEmpty().ifBlank { extractErrorMessage(raw) }
        if (status !in 200..299 || (root != null && root.containsKey("code") && code != 0)) {
            throw CloudApiException(status, code, message.ifBlank { "Request failed ($status)" })
        }
        return (root?.get("data") as? JsonObject) ?: JsonObject(emptyMap())
    }

    private fun extractErrorMessage(raw: String): String {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return ""
        val err = root["error"] as? JsonObject
        return err?.str("message").orEmpty().ifBlank { root.str("message") }
    }

    private fun parseAuthResult(data: JsonObject): CloudAuthResult {
        if (data.bool("two_factor_required", false)) {
            return CloudAuthResult.TwoFactorRequired(challenge = data.str("challenge"))
        }
        val access = data.str("access_token")
        val refresh = data.str("refresh_token")
        if (access.isBlank()) throw CloudApiException(500, 50000, "Missing access token")
        return CloudAuthResult.Authenticated(accessToken = access, refreshToken = refresh)
    }

    private fun JsonObject.toConversationSummary(): CloudConversationSummary =
        CloudConversationSummary(
            id = str("id"),
            title = str("title"),
            model = str("model"),
            systemPrompt = str("system_prompt"),
            pinned = bool("pinned", false),
            messageCount = int("message_count"),
            lastMessagePreview = str("last_message_preview"),
            createdAt = long("created_at"),
            updatedAt = long("updated_at"),
        )

    private fun JsonObject.toCloudMessage(): CloudMessage =
        CloudMessage(
            id = str("id"),
            conversationId = str("conversation_id"),
            role = str("role"),
            content = str("content"),
            reasoning = str("reasoning"),
            model = str("model"),
            createdAt = long("created_at"),
        )

    private fun JsonObject.toPairRequestState(): CloudPairRequestState =
        CloudPairRequestState(
            requestId = str("request_id"),
            targetDeviceId = str("target_device_id"),
            status = str("status"),
            inviteUri = strOrNull("invite_uri"),
        )

    private fun normalize(url: String): String = url.trim().trimEnd('/')

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.strOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull ?: 0

    private fun JsonObject.long(key: String): Long =
        (this[key] as? JsonPrimitive)?.longOrNull ?: 0L

    private fun JsonObject.bool(key: String, default: Boolean): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: default
}
