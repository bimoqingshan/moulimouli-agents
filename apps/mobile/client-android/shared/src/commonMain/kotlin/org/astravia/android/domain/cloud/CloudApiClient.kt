package org.astravia.android.domain.cloud

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import org.astravia.android.domain.remote.RemotePush
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.preparePost
import io.ktor.client.request.request
import io.ktor.http.HttpMethod
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.contentLength
import io.ktor.http.encodeURLPathPart
import io.ktor.http.encodeURLQueryComponent
import io.ktor.utils.io.readUTF8Line
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.astravia.android.core.net.platformHttpClientEngine
import org.astravia.android.core.nowEpochMs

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

    suspend fun exchangeOAuthCode(
        serverUrl: String,
        code: String,
        codeVerifier: String,
    ): CloudAuthResult.Authenticated

    suspend fun createWebHandoffUrl(
        serverUrl: String,
        accessToken: String,
        next: String = "/wallet",
    ): String

    suspend fun logout(serverUrl: String, accessToken: String, refreshToken: String?)

    suspend fun fetchMe(serverUrl: String, accessToken: String): CloudUser

    suspend fun updateProfile(serverUrl: String, accessToken: String, nickname: String): CloudUser

    suspend fun changePassword(serverUrl: String, accessToken: String, oldPassword: String, newPassword: String)

    suspend fun fetchSubscription(serverUrl: String, accessToken: String): CloudSubscription

    suspend fun redeemCode(serverUrl: String, accessToken: String, code: String): CloudRedeemResult

    suspend fun fetchUsageSeries(serverUrl: String, accessToken: String, days: Int = 30): CloudUsageSeries

    suspend fun fetchAnnouncements(serverUrl: String, accessToken: String): List<CloudAnnouncement>

    suspend fun markAnnouncementRead(serverUrl: String, accessToken: String, announcementId: String)

    suspend fun fetchModels(serverUrl: String, accessToken: String): List<CloudModelOption>

    suspend fun fetchMarketSkills(serverUrl: String, accessToken: String): List<CloudMarketSkill>

    suspend fun generateImage(
        serverUrl: String,
        accessToken: String,
        model: String,
        prompt: String,
        aspectRatio: String = "",
    ): CloudAttachment

    suspend fun listConversations(
        serverUrl: String, accessToken: String, query: String = "", workspaceId: String = "", offset: Int = 0,
    ): CloudConversationPage

    suspend fun saveWorkspace(serverUrl: String, accessToken: String, change: CloudWorkspaceChange.Save): CloudWorkspace

    suspend fun deleteWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace,
        deleteFiles: Boolean = false, deleteGit: Boolean = false,
    ): Boolean

    suspend fun listWorkspaceFiles(serverUrl: String, accessToken: String, workspaceId: String): List<CloudWorkspaceFile>

    suspend fun readWorkspaceFile(serverUrl: String, accessToken: String, workspaceId: String, fileId: String): CloudWorkspaceFileDetail

    suspend fun saveWorkspaceFile(serverUrl: String, accessToken: String, workspaceId: String, change: CloudFileSave): CloudWorkspaceFile

    suspend fun deleteWorkspaceFile(serverUrl: String, accessToken: String, file: CloudWorkspaceFile): Boolean

    suspend fun runWorkspaceScript(
        serverUrl: String, accessToken: String, workspaceId: String, fileId: String, revision: Int,
        stdin: String = "", files: List<CloudRunInput> = emptyList(),
    ): CloudRunResult

    suspend fun scheduleReminders(serverUrl: String, accessToken: String): CloudScheduleReminders
    suspend fun listSchedules(serverUrl: String, accessToken: String, workspaceId: String): List<CloudSchedule>
    suspend fun createSchedule(
        serverUrl: String, accessToken: String, workspaceId: String, name: String, fileId: String, fileRevision: Int,
        stdin: String, files: List<CloudRunInput>, cycle: String, nextAt: Long,
    ): CloudSchedule
    suspend fun updateSchedule(
        serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, revision: Int, nextAt: Long? = null,
    ): CloudSchedule
    suspend fun deleteSchedule(serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, revision: Int): Boolean
    suspend fun listScheduleRuns(serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String): List<CloudScheduleRun>
    suspend fun markScheduleRead(serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, runId: String): Boolean

    suspend fun workspaceGit(serverUrl: String, accessToken: String, workspaceId: String): CloudGitStatus
    suspend fun workspaceGitCommit(serverUrl: String, accessToken: String, workspaceId: String, oid: String): CloudGitCommitDetail
    suspend fun workspaceGitChange(
        serverUrl: String, accessToken: String, workspaceId: String, path: String, snapshot: String? = null, oid: String? = null,
    ): CloudGitChangeDetail
    suspend fun commitWorkspaceGit(
        serverUrl: String, accessToken: String, workspaceId: String, snapshot: String, message: String,
    ): CloudGitCommit
    suspend fun workspaceGitBundle(serverUrl: String, accessToken: String, workspaceId: String, head: String): ByteArray

    suspend fun moveConversation(
        serverUrl: String, accessToken: String, change: CloudWorkspaceChange.Move,
    ): CloudConversationSummary

    suspend fun createConversation(
        serverUrl: String,
        accessToken: String,
        model: String,
        title: String = "",
        systemPrompt: String = "",
        workspaceId: String = "",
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
        systemPrompt: String? = null,
        pinned: Boolean? = null,
    ): CloudConversationSummary

    suspend fun deleteConversation(serverUrl: String, accessToken: String, conversationId: String)

    suspend fun appendMessages(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        messages: List<CloudMessage>,
    ): Pair<CloudConversationSummary, List<CloudMessage>>

    suspend fun forkConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        fromMessageId: String,
    ): Pair<CloudConversationSummary, List<CloudMessage>> =
        throw CloudApiException(0, -1, "Conversation branching unsupported")

    suspend fun truncateConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        fromMessageId: String,
    ): CloudConversationSummary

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
        systemPrompt: String = "",
        reasoningEffort: CloudReasoningEffort = CloudReasoningEffort.Auto,
        onDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
    )

    suspend fun streamCloudAgentRun(
        serverUrl: String,
        accessToken: String,
        conversationId: String?,
        model: String,
        mode: CloudAgentMode,
        messages: List<CloudMessage>,
        systemPrompt: String = "",
        reasoningEffort: CloudReasoningEffort = CloudReasoningEffort.Auto,
        webSearchEnabled: Boolean = true,
        mediaOptions: CloudMediaOptions = CloudMediaOptions(),
        userMessageId: String = "",
        assistantMessageId: String = "",
        workspaceId: String = "",
        onEvent: (CloudAgentEvent) -> Unit,
    )

    suspend fun cancelCloudAgentRun(
        serverUrl: String,
        accessToken: String,
        assistantMessageId: String,
    ): String = throw CloudApiException(0, -1, "Cloud agent cancellation unsupported")

    suspend fun pollMediaTask(
        serverUrl: String,
        accessToken: String,
        taskId: String,
        protocol: String = "openai",
        conversationId: String? = null,
    ): CloudMediaTaskPollResult

    suspend fun downloadBytes(url: String, bearerToken: String? = null): ByteArray

    suspend fun uploadCloudAsset(
        serverUrl: String,
        accessToken: String,
        conversationId: String?,
        kind: String,
        name: String,
        mimeType: String,
        bytes: ByteArray,
    ): CloudAttachment

    suspend fun listCloudResources(
        serverUrl: String,
        accessToken: String,
        category: String = "all",
        query: String = "",
        limit: Int = 100,
        offset: Int = 0,
    ): CloudResourceListResult = CloudResourceListResult()

    suspend fun deleteCloudResource(
        serverUrl: String,
        accessToken: String,
        assetId: String,
    ) = Unit

    suspend fun deleteAccount(
        serverUrl: String,
        accessToken: String,
        password: String,
    ) {
        throw CloudApiException(0, -1, "Account deletion unsupported")
    }

    suspend fun schedulePushStatus(serverUrl: String, accessToken: String, route: String): CloudSchedulePushStatus
    suspend fun registerSchedulePush(
        serverUrl: String, accessToken: String, route: String, token: String, language: String,
    ): CloudSchedulePushStatus
    suspend fun removeSchedulePush(serverUrl: String, accessToken: String, route: String): CloudSchedulePushStatus

    suspend fun registerPush(serverUrl: String, accessToken: String, route: String, token: String): Boolean =
        throw UnsupportedOperationException()

    suspend fun removePush(serverUrl: String, accessToken: String, route: String): Unit =
        throw UnsupportedOperationException()

    suspend fun fetchCloudMemory(
        serverUrl: String,
        accessToken: String,
    ): CloudMemoryState? = null

    suspend fun updateCloudMemory(
        serverUrl: String,
        accessToken: String,
        enabled: Boolean,
        content: String,
    ): CloudMemoryState = CloudMemoryState(enabled = enabled, content = content)

    suspend fun submitReport(
        serverUrl: String,
        accessToken: String,
        category: String,
        conversationId: String? = null,
        messageId: String? = null,
        reason: String,
        detail: String = "",
        platform: String = "android",
    ) = Unit
}

private fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.long(key: String): Long =
    (this[key] as? JsonPrimitive)?.longOrNull ?: 0L

internal class CloudAssetUpload(
    private val kind: String,
    private val name: String,
    private val mimeType: String,
    private val bytes: ByteArray,
) {
    @OptIn(ExperimentalEncodingApi::class)
    fun request(conversationId: String?): JsonObject =
        buildJsonObject {
            if (!conversationId.isNullOrBlank()) put("conversation_id", conversationId)
            put("kind", kind)
            put("name", name)
            put("mime_type", mimeType)
            put("data_base64", Base64.encode(bytes))
            if (kind == "file") put("extract_text", true)
        }

    fun attachment(data: JsonObject): CloudAttachment {
        val id = (data["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()
        if (id.isBlank()) throw CloudApiException(0, -1, "Upload returned empty asset id")
        return CloudAttachment(
            kind = data.str("kind").ifBlank { kind },
            name = data.str("name").ifBlank { name },
            mimeType = data.str("mime_type").ifBlank { mimeType },
            textContent = data.str("text_content"),
            textStatus = data.str("text_status"),
            assetId = id,
            assetUrl = data.str("asset_url"),
            sizeBytes = data.long("size_bytes").takeIf { it > 0 } ?: bytes.size.toLong(),
        )
    }
}

internal sealed interface CloudImageResponseStep {
    data class Ready(val attachment: CloudAttachment) : CloudImageResponseStep
    data class Pending(val taskId: String, val status: String) : CloudImageResponseStep
    data class Failed(val message: String) : CloudImageResponseStep
}

internal object CloudImageAsyncProtocol {
    fun aspectRatioToSize(aspectRatio: String): String =
        when (aspectRatio.trim()) {
            "1:1" -> "1024x1024"
            "16:9" -> "1536x1024"
            "9:16" -> "1024x1536"
            "4:3" -> "1024x768"
            "3:4" -> "768x1024"
            else -> ""
        }

    fun isSucceededStatus(status: String): Boolean =
        when (status.trim().lowercase()) {
            "succeeded", "success", "completed", "done" -> true
            else -> false
        }

    fun isFailedStatus(status: String): Boolean =
        when (status.trim().lowercase()) {
            "failed", "failure", "error", "cancelled", "canceled" -> true
            else -> false
        }

    fun resolveMediaUrl(baseUrl: String, rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val cleanBase = baseUrl.trimEnd('/')
        if (trimmed.startsWith("/llm/")) {
            return "$cleanBase$trimmed"
        }
        if (trimmed.startsWith("/v1/images/") || trimmed.startsWith("/v1/videos/")) {
            return "$cleanBase/llm$trimmed"
        }
        if (trimmed.startsWith("/")) {
            return "$cleanBase$trimmed"
        }
        if (trimmed.startsWith("$cleanBase/v1/images/") || trimmed.startsWith("$cleanBase/v1/videos/")) {
            val suffix = trimmed.removePrefix(cleanBase)
            return "$cleanBase/llm$suffix"
        }
        return trimmed
    }

    fun extractError(root: JsonObject?): String {
        if (root == null) return ""
        val errObj = root["error"] as? JsonObject
        val errObjMsg = (errObj?.get("message") as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        if (errObjMsg.isNotEmpty()) return errObjMsg
        val errStr = (root["error"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        if (errStr.isNotEmpty()) return errStr
        val failReason = (root["fail_reason"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        if (failReason.isNotEmpty()) return failReason
        val dataObj = root["data"] as? JsonObject
        val dataFail = (dataObj?.get("fail_reason") as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        if (dataFail.isNotEmpty()) return dataFail
        return (root["message"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
    }

    fun parseResponse(root: JsonObject?, baseUrl: String, fallbackTaskId: String = ""): CloudImageResponseStep? {
        if (root == null) return null
        val first = (root["data"] as? JsonArray)?.firstOrNull() as? JsonObject
        if (first != null) {
            val b64 = (first["b64_json"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            if (b64.isNotEmpty()) {
                val dataUrl = if (b64.startsWith("data:")) b64 else "data:image/png;base64,$b64"
                return CloudImageResponseStep.Ready(
                    CloudAttachment(
                        kind = "image",
                        name = "generated.png",
                        mimeType = "image/png",
                        dataUrl = dataUrl,
                    ),
                )
            }
            val url = (first["url"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            if (url.isNotEmpty()) {
                return CloudImageResponseStep.Ready(
                    CloudAttachment(
                        kind = "image",
                        name = "generated.png",
                        mimeType = "image/png",
                        dataUrl = resolveMediaUrl(baseUrl, url),
                    ),
                )
            }
        }
        val taskId =
            (root["id"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
                .ifBlank { (root["task_id"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim() }
                .ifBlank { fallbackTaskId.trim() }
        val status =
            (root["status"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
                .ifBlank {
                    ((root["data"] as? JsonObject)?.get("status") as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
                }
        if (isFailedStatus(status)) {
            return CloudImageResponseStep.Failed(extractError(root).ifBlank { "Image generation failed" })
        }
        if (taskId.isBlank()) return null
        return CloudImageResponseStep.Pending(taskId = taskId, status = status)
    }
}

class CloudApiClient : CloudApi {
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        HttpClient(platformHttpClientEngine()) {
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 30_000L
                socketTimeoutMillis = 240_000L
                requestTimeoutMillis = 300_000L
            }
        }
    }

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

    override suspend fun exchangeOAuthCode(
        serverUrl: String,
        code: String,
        codeVerifier: String,
    ): CloudAuthResult.Authenticated {
        val body =
            buildJsonObject {
                put("code", code)
                put("code_verifier", codeVerifier)
            }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/auth/token") {
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val data = readEnvelopeData(response)
        val access = data.str("access_token")
        val refresh = data.str("refresh_token")
        if (access.isBlank()) throw CloudApiException(response.status.value, 40100, "Invalid OAuth token response")
        return CloudAuthResult.Authenticated(accessToken = access, refreshToken = refresh)
    }

    override suspend fun createWebHandoffUrl(
        serverUrl: String,
        accessToken: String,
        next: String,
    ): String {
        val body = buildJsonObject { put("next", next) }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/auth/web-handoff") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val data = readEnvelopeData(response)
        val url = data.str("url")
        if (url.isBlank()) throw CloudApiException(response.status.value, 50000, "Missing web handoff URL")
        return url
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

    override suspend fun updateProfile(serverUrl: String, accessToken: String, nickname: String): CloudUser {
        val body = buildJsonObject { put("nickname", nickname) }
        val response =
            client.put("${normalize(serverUrl)}/api/v1/users/me") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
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

    override suspend fun changePassword(serverUrl: String, accessToken: String, oldPassword: String, newPassword: String) {
        val body =
            buildJsonObject {
                put("old_password", oldPassword)
                put("new_password", newPassword)
            }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/auth/password/change") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        readEnvelopeData(response)
    }

    override suspend fun redeemCode(serverUrl: String, accessToken: String, code: String): CloudRedeemResult {
        val body = buildJsonObject { put("code", code) }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/redeem") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val data = readEnvelopeData(response)
        val granted = data["granted"] as? JsonObject
        return CloudRedeemResult(
            quotaTokens = granted?.long("quotaTokens") ?: 0L,
            budgetCost = granted?.double("budgetCost") ?: 0.0,
            currency = data.parseCurrency(),
        )
    }

    override suspend fun fetchUsageSeries(serverUrl: String, accessToken: String, days: Int): CloudUsageSeries {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/usage/me/series?days=$days") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val points =
            (data["points"] as? JsonArray).orEmpty().mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                CloudUsagePoint(
                    date = obj.str("date"),
                    credits = obj.double("credits"),
                    tokens = obj.long("tokens"),
                    requests = obj.long("requests"),
                )
            }
        return CloudUsageSeries(
            points = points,
            totalCredits = points.sumOf { it.credits },
            totalTokens = points.sumOf { it.tokens },
            totalRequests = points.sumOf { it.requests },
            currency = data.parseCurrency(),
        )
    }

    override suspend fun fetchAnnouncements(serverUrl: String, accessToken: String): List<CloudAnnouncement> {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/announcements") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val rows = data["list"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id")
            if (id.isBlank()) return@mapNotNull null
            CloudAnnouncement(
                id = id,
                title = obj.str("title"),
                content = obj.str("content"),
                level = obj.str("level").ifBlank { "info" },
                createdAt = obj.str("created_at"),
                read = obj.bool("read", false),
            )
        }
    }

    override suspend fun markAnnouncementRead(serverUrl: String, accessToken: String, announcementId: String) {
        val response =
            client.post("${normalize(serverUrl)}/api/v1/announcements/$announcementId/read") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        readEnvelopeData(response)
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
            currency = data.parseCurrency(),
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
                if (category != "text" && category != "image" && category != "video") continue
                val modelId = obj.str("modelId").ifBlank { obj.str("id") }
                if (modelId.isBlank() || !seen.add(modelId)) continue
                val mediaModes =
                    (obj["mediaModes"] as? JsonArray).orEmpty().mapNotNull {
                        (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
                    }
                result +=
                    CloudModelOption(
                        id = obj.str("id").ifBlank { modelId },
                        modelId = modelId,
                        name = obj.str("name").ifBlank { modelId },
                        vendor = obj.str("vendor"),
                        category = category,
                        reasoning = obj.bool("reasoning", false),
                        contextWindow = obj.int("contextWindow"),
                        mediaModes = mediaModes,
                    )
            }
        }
        return result
    }

    override suspend fun fetchMarketSkills(serverUrl: String, accessToken: String): List<CloudMarketSkill> {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/abilities/market") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val raw = runCatching { response.bodyAsText() }.getOrDefault("")
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        val dataEl = root["data"]
        val rows =
            when (dataEl) {
                is JsonArray -> dataEl
                is JsonObject -> (dataEl["items"] as? JsonArray) ?: (dataEl["list"] as? JsonArray) ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
        return rows.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val slug = obj.str("slug")
            val name = obj.str("name").ifBlank { slug }
            if (slug.isBlank() && name.isBlank()) return@mapNotNull null
            val type = obj.str("type").ifBlank { "skill" }
            val description = obj.str("description")
            val detail = obj["detail"] as? JsonObject
            val config = obj["config"] as? JsonObject
            val prompt =
                detail?.str("prompt").orEmpty()
                    .ifBlank { config?.str("system_prompt").orEmpty() }
                    .ifBlank { description }
            val tags =
                (obj["tags"] as? JsonArray).orEmpty().mapNotNull {
                    (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
                }
            CloudMarketSkill(
                slug = slug.ifBlank { name },
                name = name,
                type = type,
                description = description,
                prompt = prompt,
                category = obj.str("category"),
                author = obj.str("author"),
                version = obj.str("version"),
                tags = tags,
                downloadCount = obj.int("download_count"),
            )
        }
    }

    override suspend fun uploadCloudAsset(
        serverUrl: String,
        accessToken: String,
        conversationId: String?,
        kind: String,
        name: String,
        mimeType: String,
        bytes: ByteArray,
    ): CloudAttachment {
        val upload = CloudAssetUpload(kind, name, mimeType, bytes)
        val body = withContext(Dispatchers.Default) { upload.request(conversationId).toString() }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/cloud-assets") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        return upload.attachment(readEnvelopeData(response))
    }

    override suspend fun listCloudResources(
        serverUrl: String,
        accessToken: String,
        category: String,
        query: String,
        limit: Int,
        offset: Int,
    ): CloudResourceListResult {
        val params = buildList {
            add("limit=$limit")
            add("offset=$offset")
            if (category.isNotBlank() && category != "all") {
                add("category=${category.encodeURLQueryComponent()}")
            }
            val trimmed = query.trim()
            if (trimmed.isNotEmpty()) {
                add("q=${trimmed.encodeURLQueryComponent()}")
            }
        }
        val url = "${normalize(serverUrl)}/api/v1/cloud-assets?${params.joinToString("&")}"
        val response =
            client.get(url) {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val rows = data["assets"] as? JsonArray ?: JsonArray(emptyList())
        val assets =
            rows.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id")
                val name = obj.str("name")
                if (id.isBlank() || name.isBlank()) return@mapNotNull null
                CloudResourceAsset(
                    id = id,
                    conversationId = obj.str("conversation_id"),
                    conversationTitle = obj.str("conversation_title"),
                    kind = obj.str("kind").ifBlank { "file" },
                    category = obj.str("category").ifBlank { "other" },
                    name = name,
                    title = obj.str("title"),
                    mimeType = obj.str("mime_type").ifBlank { "application/octet-stream" },
                    sizeBytes = obj.long("size_bytes"),
                    assetUrl = obj.str("asset_url"),
                    previewUrl = obj.str("preview_url"),
                    dataUrl = obj.str("data_url"),
                    textContent = obj.str("text_content"),
                    pageCount = obj.int("page_count"),
                    durationSeconds = obj.int("duration_seconds"),
                    createdAt = obj.long("created_at"),
                    deletable = obj.bool("deletable", false),
                )
            }
        val countsObj = data["counts"] as? JsonObject
        val counts =
            buildMap {
                countsObj?.forEach { (k, v) ->
                    val n = (v as? JsonPrimitive)?.intOrNull
                    if (n != null) put(k, n)
                }
            }
        val total = data.int("total").takeIf { it > 0 } ?: assets.size
        return CloudResourceListResult(assets = assets, total = total, counts = counts)
    }

    override suspend fun deleteCloudResource(
        serverUrl: String,
        accessToken: String,
        assetId: String,
    ) {
        val response =
            client.delete("${normalize(serverUrl)}/api/v1/cloud-assets/${assetId.encodeURLQueryComponent()}") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        readEnvelopeData(response)
    }

    override suspend fun deleteAccount(
        serverUrl: String,
        accessToken: String,
        password: String,
    ) {
        val response =
            client.post("${normalize(serverUrl)}/api/v1/users/me/delete") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(
                    buildJsonObject {
                        put("password", password)
                        put("confirm", "DELETE")
                    }.toString(),
                )
            }
        readEnvelopeData(response)
    }

    private fun schedulePushUrl(serverUrl: String, route: String): String {
        require(CloudSchedulePush.validRoute(route))
        return "${normalize(serverUrl)}/api/v1/cloud-schedule-push/$route/android"
    }

    override suspend fun schedulePushStatus(serverUrl: String, accessToken: String, route: String): CloudSchedulePushStatus {
        val response = client.get(schedulePushUrl(serverUrl, route)) {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        return json.decodeFromJsonElement<CloudSchedulePushStatus>(readEnvelopeData(response))
    }

    override suspend fun registerSchedulePush(
        serverUrl: String, accessToken: String, route: String, token: String, language: String,
    ): CloudSchedulePushStatus {
        require(token.isNotBlank() && language in setOf("zh", "en"))
        val response = client.request(schedulePushUrl(serverUrl, route)) {
            method = HttpMethod.Put
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("token", token)
                put("language", language)
            }.toString())
        }
        return json.decodeFromJsonElement<CloudSchedulePushStatus>(readEnvelopeData(response))
    }

    override suspend fun removeSchedulePush(serverUrl: String, accessToken: String, route: String): CloudSchedulePushStatus {
        val response = client.delete(schedulePushUrl(serverUrl, route)) {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        return json.decodeFromJsonElement<CloudSchedulePushStatus>(readEnvelopeData(response))
    }

    override suspend fun registerPush(serverUrl: String, accessToken: String, route: String, token: String): Boolean {
        require(RemotePush.validRoute(route) && token.isNotBlank())
        val response =
            client.post("${normalize(serverUrl)}/api/v1/push-tokens") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(
                    buildJsonObject {
                        put("device_id", route)
                        put("platform", "android")
                        put("provider", "fcm")
                        put("token", token)
                    }.toString(),
                )
            }
        val data = readEnvelopeData(response)
        return data.bool("delivery_enabled", false) && data.str("device_id") == route
    }

    override suspend fun removePush(serverUrl: String, accessToken: String, route: String) {
        require(RemotePush.validRoute(route))
        val response =
            client.delete("${normalize(serverUrl)}/api/v1/push-tokens?device_id=$route&platform=android") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        readEnvelopeData(response)
    }

    override suspend fun fetchCloudMemory(
        serverUrl: String,
        accessToken: String,
    ): CloudMemoryState? {
        val response =
            client.get("${normalize(serverUrl)}/api/v1/cloud-memory") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        return CloudMemoryState(
            enabled = data.bool("enabled", false),
            content = data.str("content"),
            updatedAt = data.long("updated_at"),
        )
    }

    override suspend fun updateCloudMemory(
        serverUrl: String,
        accessToken: String,
        enabled: Boolean,
        content: String,
    ): CloudMemoryState {
        val response =
            client.put("${normalize(serverUrl)}/api/v1/cloud-memory") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(
                    buildJsonObject {
                        put("enabled", enabled)
                        put("content", content)
                    }.toString(),
                )
            }
        val data = readEnvelopeData(response)
        return CloudMemoryState(
            enabled = data.bool("enabled", enabled),
            content = data.str("content").ifBlank { content },
            updatedAt = data.long("updated_at"),
        )
    }

    override suspend fun submitReport(
        serverUrl: String,
        accessToken: String,
        category: String,
        conversationId: String?,
        messageId: String?,
        reason: String,
        detail: String,
        platform: String,
    ) {
        val response =
            client.post("${normalize(serverUrl)}/api/v1/reports") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(
                    buildJsonObject {
                        put("category", category)
                        put("reason", reason)
                        put("detail", detail)
                        put("platform", platform)
                        if (!conversationId.isNullOrBlank()) put("conversation_id", conversationId)
                        if (!messageId.isNullOrBlank()) put("message_id", messageId)
                    }.toString(),
                )
            }
        readEnvelopeData(response)
    }

    @OptIn(ExperimentalEncodingApi::class)
    override suspend fun generateImage(
        serverUrl: String,
        accessToken: String,
        model: String,
        prompt: String,
        aspectRatio: String,
    ): CloudAttachment {
        val baseUrl = normalize(serverUrl)
        val trimmedRatio = aspectRatio.trim()
        val body =
            buildJsonObject {
                put("model", model)
                put("prompt", prompt)
                put("n", 1)
                if (trimmedRatio.isNotEmpty()) {
                    put("aspect_ratio", trimmedRatio)
                    val size = CloudImageAsyncProtocol.aspectRatioToSize(trimmedRatio)
                    if (size.isNotEmpty()) put("size", size)
                }
            }
        val response =
            client.post("$baseUrl/llm/v1/images/generations") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val raw = response.bodyAsText()
        if (response.status.value !in 200..299) {
            val msg = extractErrorMessage(raw).ifBlank { "HTTP ${response.status.value}" }
            throw CloudApiException(response.status.value, response.status.value, msg)
        }
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        val initialStep =
            CloudImageAsyncProtocol.parseResponse(root, baseUrl)
                ?: throw CloudApiException(response.status.value, 50000, "Empty image generation response")
        when (initialStep) {
            is CloudImageResponseStep.Ready -> {
                return resolveImageAttachmentPayload(initialStep.attachment, baseUrl, accessToken)
            }
            is CloudImageResponseStep.Failed -> {
                throw CloudApiException(response.status.value, 50000, initialStep.message)
            }
            is CloudImageResponseStep.Pending -> {
                val taskId = initialStep.taskId
                if (CloudImageAsyncProtocol.isSucceededStatus(initialStep.status)) {
                    return downloadImageContentAsDataUrl(
                        url = "$baseUrl/llm/v1/images/${taskId.encodeURLQueryComponent()}/content?index=0",
                        accessToken = accessToken,
                    )
                }
                repeat(80) {
                    delay(1_500L)
                    val pollResp =
                        client.get("$baseUrl/llm/v1/images/${taskId.encodeURLQueryComponent()}") {
                            header(HttpHeaders.Authorization, "Bearer $accessToken")
                        }
                    val pollRaw = pollResp.bodyAsText()
                    if (pollResp.status.value !in 200..299) {
                        val msg = extractErrorMessage(pollRaw).ifBlank { "HTTP ${pollResp.status.value}" }
                        throw CloudApiException(pollResp.status.value, pollResp.status.value, msg)
                    }
                    val pollRoot = runCatching { json.parseToJsonElement(pollRaw) as? JsonObject }.getOrNull()
                    when (val step = CloudImageAsyncProtocol.parseResponse(pollRoot, baseUrl, fallbackTaskId = taskId)) {
                        is CloudImageResponseStep.Ready -> {
                            return resolveImageAttachmentPayload(step.attachment, baseUrl, accessToken)
                        }
                        is CloudImageResponseStep.Failed -> {
                            throw CloudApiException(pollResp.status.value, 50000, step.message)
                        }
                        is CloudImageResponseStep.Pending -> {
                            if (CloudImageAsyncProtocol.isSucceededStatus(step.status)) {
                                return downloadImageContentAsDataUrl(
                                    url = "$baseUrl/llm/v1/images/${taskId.encodeURLQueryComponent()}/content?index=0",
                                    accessToken = accessToken,
                                )
                            }
                        }
                        null -> Unit
                    }
                }
                throw CloudApiException(504, 50400, "Image generation timed out")
            }
        }
    }

    private suspend fun resolveImageAttachmentPayload(
        attachment: CloudAttachment,
        baseUrl: String,
        accessToken: String,
    ): CloudAttachment {
        val rawUrl = attachment.dataUrl.trim()
        if (rawUrl.isEmpty() || rawUrl.startsWith("data:")) {
            return attachment
        }
        val needsAuth = rawUrl.startsWith("$baseUrl/llm/") || rawUrl.startsWith("$baseUrl/api/v1/")
        return if (needsAuth) {
            downloadImageContentAsDataUrl(rawUrl, accessToken)
        } else {
            attachment
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun downloadImageContentAsDataUrl(
        url: String,
        accessToken: String,
    ): CloudAttachment {
        val response =
            client.get(url) {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        if (response.status.value !in 200..299) {
            val rawErr = runCatching { response.bodyAsText() }.getOrDefault("")
            val msg = extractErrorMessage(rawErr).ifBlank { "HTTP ${response.status.value}" }
            throw CloudApiException(response.status.value, response.status.value, msg)
        }
        val bytes = response.readRawBytes()
        if (bytes.isEmpty()) {
            throw CloudApiException(response.status.value, 50000, "Empty image content response")
        }
        val mime =
            response.headers[HttpHeaders.ContentType]
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it.startsWith("image/") }
                ?: "image/png"
        val ext =
            when {
                mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
                mime.contains("webp") -> "webp"
                else -> "png"
            }
        return CloudAttachment(
            kind = "image",
            name = "generated.$ext",
            mimeType = mime,
            dataUrl = "data:$mime;base64,${Base64.encode(bytes)}",
        )
    }

    override suspend fun listConversations(
        serverUrl: String, accessToken: String, query: String, workspaceId: String, offset: Int,
    ): CloudConversationPage {
        val response = client.get("${normalize(serverUrl)}/api/v1/cloud-chats") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            url {
                parameters.append("include_workspaces", "1")
                parameters.append("limit", CLOUD_CHAT_PAGE_SIZE.toString())
                parameters.append("offset", offset.toString())
                if (query.isNotBlank()) parameters.append("q", query.trim())
                if (workspaceId.isNotEmpty()) parameters.append("workspace_id", workspaceId)
            }
        }
        val data = readEnvelopeData(response)
        val spaces = data["workspaces"]?.let { value ->
            require(value is JsonArray)
            value.map { workspace -> readWorkspace(workspace as JsonObject) }
                .also { require(it.distinctBy(CloudWorkspace::id).size == it.size) }
        }
        val rows = (data["conversations"] as JsonArray).map { (it as JsonObject).toConversationSummary() }
        val files = spaces != null && data["workspace_files"] == JsonPrimitive(true)
        val reminders = if (files && data["workspace_schedules"] == JsonPrimitive(true)) {
            json.decodeFromJsonElement<CloudScheduleReminders>(data)
        } else null
        return CloudConversationPage(
            rows, spaces, files,
            workspaceSchedules = reminders != null, scheduleEnabled = reminders?.scheduleEnabled == true,
            workspaceSchedulePush = data["workspace_schedule_push"] == JsonPrimitive(true),
            scheduleUnread = reminders?.scheduleUnread.orEmpty(),
            workspaceGit = files && data["workspace_git"] == JsonPrimitive(true),
            workspaceRun = files && data["workspace_run"] == JsonPrimitive(true),
        )
    }

    private fun readWorkspace(data: JsonObject): CloudWorkspace {
        val row = json.decodeFromJsonElement<CloudWorkspace>(data)
        require(row.id.isNotBlank() && row.id !in setOf(".", "..") && row.revision >= 1 && CloudWorkspaceChange.Save(row).valid)
        return row
    }

    override suspend fun saveWorkspace(serverUrl: String, accessToken: String, change: CloudWorkspaceChange.Save): CloudWorkspace {
        require(change.valid)
        val base = "${normalize(serverUrl)}/api/v1/cloud-workspaces"
        val body = buildJsonObject {
            put("name", change.name.trim())
            put("instructions", change.instructions.trim())
            change.original?.let { put("revision", it.revision) }
        }
        val response = client.request(base + (change.original?.let { "/" + it.id.encodeURLPathPart() } ?: "")) {
            method = if (change.original == null) HttpMethod.Post else HttpMethod.Patch
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        return readWorkspace(readEnvelopeData(response))
    }

    override suspend fun deleteWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace,
        deleteFiles: Boolean, deleteGit: Boolean,
    ): Boolean {
        val response = client.delete("${normalize(serverUrl)}/api/v1/cloud-workspaces/${workspace.id.encodeURLPathPart()}?revision=${workspace.revision}") {
            if (deleteFiles) url { parameters.append("delete_files", "true") }
            if (deleteFiles && deleteGit) url { parameters.append("delete_git", "true") }
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        return readEnvelopeData(response)["deleted"] == JsonPrimitive(true)
    }

    private fun segment(id: String): String {
        require(id.isNotBlank() && id != "." && id != "..")
        return id.encodeURLPathPart()
    }

    private fun fileUrl(serverUrl: String, workspaceId: String, fileId: String? = null): String {
        val base = "${normalize(serverUrl)}/api/v1/cloud-workspaces/${segment(workspaceId)}/files"
        return if (fileId == null) base else "$base/${segment(fileId)}"
    }

    private fun parseFile(row: JsonObject, workspaceId: String): CloudWorkspaceFile {
        val file = json.decodeFromJsonElement<CloudWorkspaceFile>(row)
        require(file.id.isNotBlank() && file.workspaceId == workspaceId && file.revision >= 1 && validWorkspacePath(file.path))
        require(file.mimeType.isNotBlank() && file.sizeBytes >= 0 && when (file.kind) {
            "text" -> file.assetId.isEmpty() && file.sizeBytes <= WORKSPACE_TEXT_BYTES
            "asset" -> file.assetId.isNotBlank()
            else -> false
        })
        return file
    }

    override suspend fun listWorkspaceFiles(serverUrl: String, accessToken: String, workspaceId: String): List<CloudWorkspaceFile> {
        val response = client.get(fileUrl(serverUrl, workspaceId)) { header(HttpHeaders.Authorization, "Bearer $accessToken") }
        val rows = readEnvelopeData(response)["files"] as JsonArray
        return rows.map { parseFile(it as JsonObject, workspaceId) }.also { files ->
            require(files.distinctBy { it.id }.size == files.size && files.distinctBy { it.path }.size == files.size)
        }
    }

    override suspend fun readWorkspaceFile(
        serverUrl: String, accessToken: String, workspaceId: String, fileId: String,
    ): CloudWorkspaceFileDetail {
        val response = client.get(fileUrl(serverUrl, workspaceId, fileId)) { header(HttpHeaders.Authorization, "Bearer $accessToken") }
        val data = readEnvelopeData(response)
        val file = parseFile(data["file"] as JsonObject, workspaceId)
        require(file.id == fileId)
        if (file.isText) {
            val text = data["content"] as? JsonPrimitive
            require(text != null && text.isString && validWorkspaceText(text.content))
            require(text.content.encodeToByteArray().size.toLong() == file.sizeBytes)
            return CloudWorkspaceFileDetail(file, content = text.content)
        }
        val row = data["attachment"] as JsonObject
        val attachment = requireNotNull(row.toCloudAttachment())
        require(attachment.assetId == file.assetId && attachment.assetUrl.isNotBlank() && attachment.sizeBytes == file.sizeBytes)
        require(row.str("mime_type").isNotBlank() && row.str("kind").isNotBlank())
        return CloudWorkspaceFileDetail(file, attachment = attachment)
    }

    override suspend fun saveWorkspaceFile(
        serverUrl: String, accessToken: String, workspaceId: String, change: CloudFileSave,
    ): CloudWorkspaceFile {
        val previous = change.original
        require(change.valid && (previous == null || previous.workspaceId == workspaceId))
        val response = client.request(fileUrl(serverUrl, workspaceId, previous?.id)) {
            method = if (previous == null) HttpMethod.Post else HttpMethod.Patch
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                if (change.path != previous?.path) put("path", change.path)
                previous?.let { put("revision", it.revision) }
                change.content?.let { put("content", it) }
                change.assetId?.let { put("asset_id", it) }
            }.toString())
        }
        val saved = parseFile(readEnvelopeData(response), workspaceId)
        require(saved.path == change.path && saved.assetId == (change.assetId ?: previous?.assetId.orEmpty()))
        if (previous != null) require(saved.id == previous.id && saved.revision > previous.revision)
        change.content?.let { require(saved.sizeBytes == it.encodeToByteArray().size.toLong()) }
        return saved
    }

    override suspend fun deleteWorkspaceFile(serverUrl: String, accessToken: String, file: CloudWorkspaceFile): Boolean {
        val response = client.delete(fileUrl(serverUrl, file.workspaceId, file.id)) {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            url { parameters.append("revision", file.revision.toString()) }
        }
        return readEnvelopeData(response)["deleted"] == JsonPrimitive(true)
    }

    override suspend fun runWorkspaceScript(
        serverUrl: String, accessToken: String, workspaceId: String, fileId: String, revision: Int,
        stdin: String, files: List<CloudRunInput>,
    ): CloudRunResult {
        val response = client.post(fileUrl(serverUrl, workspaceId, fileId) + "/run") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("revision", revision)
                scriptInputs(fileId, revision, stdin, files)
            }.toString())
        }
        val result = json.decodeFromJsonElement<CloudRunResult>(readEnvelopeData(response))
        require(result.fileId == fileId && result.revision == revision)
        return result
    }

    private fun JsonObjectBuilder.scriptInputs(fileId: String, revision: Int, stdin: String, files: List<CloudRunInput>) {
        require(fileId.isNotBlank() && revision > 0 && validWorkspaceStdin(stdin))
        require(files.size <= WORKSPACE_MAX_INPUTS && files.none { it.id == fileId } && files.distinctBy { it.id }.size == files.size)
        put("stdin", stdin)
        put("files", buildJsonArray {
            for (input in files) add(buildJsonObject {
                put("id", input.id)
                put("revision", input.revision)
            })
        })
    }

    private fun schedulesUrl(serverUrl: String, workspaceId: String, scheduleId: String? = null): String {
        val base = "${normalize(serverUrl)}/api/v1/cloud-workspaces/${segment(workspaceId)}/schedules"
        return if (scheduleId == null) base else "$base/${segment(scheduleId)}"
    }

    override suspend fun scheduleReminders(serverUrl: String, accessToken: String): CloudScheduleReminders {
        val response = client.get("${normalize(serverUrl)}/api/v1/cloud-schedule-reminders") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        return json.decodeFromJsonElement<CloudScheduleReminders>(readEnvelopeData(response))
    }

    override suspend fun listSchedules(serverUrl: String, accessToken: String, workspaceId: String): List<CloudSchedule> {
        val response = client.get(schedulesUrl(serverUrl, workspaceId)) { header(HttpHeaders.Authorization, "Bearer $accessToken") }
        return json.decodeFromJsonElement<List<CloudSchedule>>(readEnvelopeData(response).getValue("items")).also { rows ->
            require(rows.size <= 20 && rows.distinctBy { it.id }.size == rows.size && rows.all { it.workspaceId == workspaceId })
        }
    }

    override suspend fun createSchedule(
        serverUrl: String, accessToken: String, workspaceId: String, name: String, fileId: String, fileRevision: Int,
        stdin: String, files: List<CloudRunInput>, cycle: String, nextAt: Long,
    ): CloudSchedule {
        require(validScheduleName(name) && cycle in scheduleCycles && nextAt > nowEpochMs())
        val response = client.post(schedulesUrl(serverUrl, workspaceId)) {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("name", name.trim())
                put("file_id", fileId)
                put("file_revision", fileRevision)
                scriptInputs(fileId, fileRevision, stdin, files)
                put("cycle", cycle)
                put("next_at", nextAt)
            }.toString())
        }
        return json.decodeFromJsonElement<CloudSchedule>(readEnvelopeData(response)).also { row ->
            require(row.workspaceId == workspaceId && row.name == name.trim() && row.fileId == fileId && row.fileRevision == fileRevision)
            require(row.stdin == stdin && row.cycle == cycle && row.nextAt == nextAt && row.state == "active")
            require(row.files.associate { it.id to it.revision } == files.associate { it.id to it.revision })
        }
    }

    override suspend fun updateSchedule(
        serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, revision: Int, nextAt: Long?,
    ): CloudSchedule {
        require(revision > 0 && (nextAt == null || nextAt > nowEpochMs()))
        val state = if (nextAt == null) "paused" else "active"
        val response = client.request(schedulesUrl(serverUrl, workspaceId, scheduleId)) {
            method = HttpMethod.Patch
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("revision", revision)
                put("state", state)
                if (nextAt != null) put("next_at", nextAt)
            }.toString())
        }
        return json.decodeFromJsonElement<CloudSchedule>(readEnvelopeData(response)).also { row ->
            require(row.workspaceId == workspaceId && row.id == scheduleId && row.state == state && row.revision > revision)
            if (nextAt != null) require(row.nextAt == nextAt)
        }
    }

    override suspend fun deleteSchedule(
        serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, revision: Int,
    ): Boolean {
        require(revision > 0)
        val response = client.delete(schedulesUrl(serverUrl, workspaceId, scheduleId)) {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            url { parameters.append("revision", revision.toString()) }
        }
        return readEnvelopeData(response)["deleted"] == JsonPrimitive(true)
    }

    override suspend fun listScheduleRuns(
        serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String,
    ): List<CloudScheduleRun> {
        val response = client.get(schedulesUrl(serverUrl, workspaceId, scheduleId) + "/runs") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        return json.decodeFromJsonElement<List<CloudScheduleRun>>(readEnvelopeData(response).getValue("items")).also { rows ->
            require(rows.size <= 20 && rows.distinctBy { it.id }.size == rows.size)
            require(rows.all { it.workspaceId == workspaceId && it.scheduleId == scheduleId })
        }
    }

    override suspend fun markScheduleRead(
        serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, runId: String,
    ): Boolean {
        val path = schedulesUrl(serverUrl, workspaceId, scheduleId) + "/runs/${segment(runId)}/read"
        val response = client.post(path) {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        return readEnvelopeData(response)["read"] == JsonPrimitive(true)
    }

    private fun gitUrl(serverUrl: String, workspaceId: String): String {
        require(workspaceId.isNotBlank() && workspaceId != "." && workspaceId != "..")
        return "${normalize(serverUrl)}/api/v1/cloud-workspaces/${workspaceId.encodeURLPathPart()}/git"
    }

    override suspend fun workspaceGit(serverUrl: String, accessToken: String, workspaceId: String): CloudGitStatus {
        val response = client.get(gitUrl(serverUrl, workspaceId)) { header(HttpHeaders.Authorization, "Bearer $accessToken") }
        return json.decodeFromJsonElement(readEnvelopeData(response))
    }

    override suspend fun workspaceGitCommit(
        serverUrl: String, accessToken: String, workspaceId: String, oid: String,
    ): CloudGitCommitDetail {
        require(gitOid.matches(oid))
        val response = client.get(gitUrl(serverUrl, workspaceId) + "/commits/$oid") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        val detail = json.decodeFromJsonElement<CloudGitCommitDetail>(readEnvelopeData(response))
        require(detail.commit.oid == oid)
        return detail
    }

    override suspend fun workspaceGitChange(
        serverUrl: String, accessToken: String, workspaceId: String, path: String, snapshot: String?, oid: String?,
    ): CloudGitChangeDetail {
        require(validWorkspacePath(path))
        require(if (oid == null) !snapshot.isNullOrEmpty() else snapshot == null && gitOid.matches(oid))
        val response = client.get(gitUrl(serverUrl, workspaceId) + "/change") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            url {
                parameters.append("path", path)
                if (oid == null) parameters.append("snapshot", requireNotNull(snapshot)) else parameters.append("oid", oid)
            }
        }
        val detail = json.decodeFromJsonElement<CloudGitChangeDetail>(readEnvelopeData(response))
        require(detail.path == path)
        return detail
    }

    override suspend fun commitWorkspaceGit(
        serverUrl: String, accessToken: String, workspaceId: String, snapshot: String, message: String,
    ): CloudGitCommit {
        require(snapshot.isNotEmpty() && validCloudCommitMessage(message))
        val response = client.post(gitUrl(serverUrl, workspaceId) + "/commits") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("snapshot", snapshot)
                put("message", message.trim())
            }.toString())
        }
        val commit = json.decodeFromJsonElement<CloudGitCommit>(readEnvelopeData(response))
        require(commit.message == message.trim())
        return commit
    }

    override suspend fun workspaceGitBundle(
        serverUrl: String, accessToken: String, workspaceId: String, head: String,
    ): ByteArray {
        require(gitOid.matches(head))
        return client.prepareGet(gitUrl(serverUrl, workspaceId) + "/bundle") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            url { parameters.append("head", head) }
        }.execute { response ->
            if (response.status.value !in 200..299) readEnvelopeData(response)
            require(response.contentType()?.withoutParameters().toString() == CLOUD_GIT_BUNDLE_TYPE)
            val limit = CLOUD_GIT_BUNDLE_LIMIT.toLong()
            val length = response.contentLength()
            if (length != null && length > limit) throw CloudApiException(413, 41300, "Bundle too large")
            val bytes = response.bodyAsChannel().readRemaining(limit + 1).readByteArray()
            if (bytes.size > limit) throw CloudApiException(413, 41300, "Bundle too large")
            require(length == null || length == bytes.size.toLong())
            val start = bytes.decodeToString(endIndex = minOf(bytes.size, 256))
            val refs = start.substringBefore("\n\nPACK").lines()
            require("\n\nPACK" in start && refs.first() == "# v2 git bundle")
            val main = "$head refs/heads/main"
            require(main in refs && refs.drop(1).all { it == main || it == "$head HEAD" })
            bytes
        }
    }

    override suspend fun moveConversation(
        serverUrl: String, accessToken: String, change: CloudWorkspaceChange.Move,
    ): CloudConversationSummary {
        val response = client.patch("${normalize(serverUrl)}/api/v1/cloud-chats/${change.chat.id.encodeURLPathPart()}") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("workspace_id", change.workspaceId)
                put("previous_workspace_id", change.chat.workspaceId)
            }.toString())
        }
        return readEnvelopeData(response).toConversationSummary()
    }

    override suspend fun createConversation(
        serverUrl: String,
        accessToken: String,
        model: String,
        title: String,
        systemPrompt: String,
        workspaceId: String,
    ): CloudConversationSummary {
        val body =
            buildJsonObject {
                put("model", model)
                if (title.isNotBlank()) put("title", title)
                if (workspaceId.isNotEmpty()) put("workspace_id", workspaceId)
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
        systemPrompt: String?,
        pinned: Boolean?,
    ): CloudConversationSummary {
        val body =
            buildJsonObject {
                if (title != null) put("title", title)
                if (model != null) put("model", model)
                if (systemPrompt != null) put("system_prompt", systemPrompt)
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
                                    if (msg.attachments.isNotEmpty()) {
                                        put(
                                            "attachments",
                                            buildJsonArray {
                                                for (att in msg.attachments) {
                                                    add(
                                                        buildJsonObject {
                                                            put("kind", att.kind)
                                                            put("name", att.name)
                                                            put("mime_type", att.mimeType)
                                                            if (att.dataUrl.isNotBlank()) put("data_url", att.dataUrl)
                                                            if (att.textContent.isNotBlank()) put("text_content", att.textContent)
                                                            if (att.textStatus.isNotBlank()) put("text_status", att.textStatus)
                                                            if (att.assetId.isNotBlank()) put("asset_id", att.assetId)
                                                            if (att.assetUrl.isNotBlank()) put("asset_url", att.assetUrl)
                                                            if (att.title.isNotBlank()) put("title", att.title)
                                                            if (att.taskId.isNotBlank()) put("task_id", att.taskId)
                                                            if (att.protocol.isNotBlank()) put("protocol", att.protocol)
                                                            if (att.status.isNotBlank()) put("status", att.status)
                                                            if (att.durationSeconds > 0) put("duration_seconds", att.durationSeconds)
                                                            if (att.pageCount > 0) put("page_count", att.pageCount)
                                                            if (att.previewAssetId.isNotBlank()) put("preview_asset_id", att.previewAssetId)
                                                            if (att.previewUrl.isNotBlank()) put("preview_url", att.previewUrl)
                                                            if (att.sizeBytes > 0L) put("size_bytes", att.sizeBytes)
                                                        },
                                                    )
                                                }
                                            },
                                        )
                                    }
                                    if (msg.toolCalls.isNotEmpty()) {
                                        put(
                                            "tool_calls",
                                            buildJsonArray {
                                                for (tc in msg.toolCalls) {
                                                    add(
                                                        buildJsonObject {
                                                            put("id", tc.id)
                                                            put("name", tc.name)
                                                            put("status", tc.status)
                                                            if (tc.summary.isNotBlank()) put("summary", tc.summary)
                                                            if (tc.progress > 0.0) put("progress", tc.progress)
                                                            if (tc.taskId.isNotBlank()) put("task_id", tc.taskId)
                                                            if (tc.error.isNotBlank()) put("error", tc.error)
                                                        },
                                                    )
                                                }
                                            },
                                        )
                                    }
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

    override suspend fun truncateConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        fromMessageId: String,
    ): CloudConversationSummary {
        val body = buildJsonObject { put("from_message_id", fromMessageId) }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/cloud-chats/$conversationId/truncate") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val data = readEnvelopeData(response)
        return (data["conversation"] as? JsonObject)?.toConversationSummary()
            ?: throw CloudApiException(response.status.value, 50000, "Invalid truncate response")
    }

    override suspend fun forkConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        fromMessageId: String,
    ): Pair<CloudConversationSummary, List<CloudMessage>> {
        val body = buildJsonObject { put("from_message_id", fromMessageId) }
        val response =
            client.post("${normalize(serverUrl)}/api/v1/cloud-chats/$conversationId/fork") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val data = readEnvelopeData(response)
        val conv = (data["conversation"] as? JsonObject)?.toConversationSummary()
            ?: throw CloudApiException(response.status.value, 50000, "Invalid fork response")
        val rows = data["messages"] as? JsonArray
        require(conv.id.isNotBlank() && conv.id != conversationId && rows != null && rows.size == conv.messageCount)
        val messages = rows.map { row ->
            require(row is JsonObject && row.str("id").isNotBlank() && row.str("conversation_id") == conv.id)
            row.toCloudMessage()
        }
        return conv to messages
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
        systemPrompt: String,
        reasoningEffort: CloudReasoningEffort,
        onDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
    ) {
        val body =
            buildJsonObject {
                put("model", model)
                put("stream", true)
                if (reasoningEffort != CloudReasoningEffort.Auto) {
                    put("reasoning_effort", reasoningEffort.wire)
                }
                put(
                    "messages",
                    buildJsonArray {
                        if (systemPrompt.isNotBlank()) {
                            add(
                                buildJsonObject {
                                    put("role", "system")
                                    put("content", systemPrompt.trim())
                                },
                            )
                        }
                        for (msg in messages) {
                            val imageAttachments = msg.attachments.filter { it.dataUrl.startsWith("data:image/") }
                            val textAttachments = msg.attachments.filter { it.textContent.isNotBlank() }
                            val enrichedText =
                                if (textAttachments.isEmpty()) {
                                    msg.content
                                } else {
                                    buildString {
                                        if (msg.content.isNotBlank()) appendLine(msg.content)
                                        for (att in textAttachments) {
                                            appendLine()
                                            val label = if (att.textStatus == "partial") "Partial attachment text" else "Attachment"
                                            appendLine("[$label: ${att.name}]")
                                            appendLine(att.textContent)
                                        }
                                    }.trim()
                                }
                            add(
                                buildJsonObject {
                                    put("role", msg.role)
                                    if (msg.role == "user" && imageAttachments.isNotEmpty()) {
                                        put(
                                            "content",
                                            buildJsonArray {
                                                add(
                                                    buildJsonObject {
                                                        put("type", "text")
                                                        put("text", enrichedText.ifBlank { "Please inspect the attached image." })
                                                    },
                                                )
                                                for (img in imageAttachments) {
                                                    add(
                                                        buildJsonObject {
                                                            put("type", "image_url")
                                                            put(
                                                                "image_url",
                                                                buildJsonObject {
                                                                    put("url", img.dataUrl)
                                                                },
                                                            )
                                                        },
                                                    )
                                                }
                                            },
                                        )
                                    } else {
                                        put("content", enrichedText)
                                    }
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

    override suspend fun streamCloudAgentRun(
        serverUrl: String,
        accessToken: String,
        conversationId: String?,
        model: String,
        mode: CloudAgentMode,
        messages: List<CloudMessage>,
        systemPrompt: String,
        reasoningEffort: CloudReasoningEffort,
        webSearchEnabled: Boolean,
        mediaOptions: CloudMediaOptions,
        userMessageId: String,
        assistantMessageId: String,
        workspaceId: String,
        onEvent: (CloudAgentEvent) -> Unit,
    ) {
        val body =
            buildJsonObject {
                put("model", model)
                put("mode", mode.wire)
                put("web_search", webSearchEnabled)
                if (!conversationId.isNullOrBlank()) put("conversation_id", conversationId)
                if (workspaceId.isNotEmpty()) put("workspace_id", workspaceId)
                if (userMessageId.isNotBlank()) put("user_message_id", userMessageId)
                if (assistantMessageId.isNotBlank()) put("assistant_message_id", assistantMessageId)
                if (systemPrompt.isNotBlank()) put("system_prompt", systemPrompt.trim())
                if (reasoningEffort != CloudReasoningEffort.Auto) put("reasoning_effort", reasoningEffort.wire)
                put(
                    "media_options",
                    buildJsonObject {
                        if (mediaOptions.imageModel.isNotBlank()) put("image_model", mediaOptions.imageModel)
                        if (mediaOptions.videoModel.isNotBlank()) put("video_model", mediaOptions.videoModel)
                        if (mediaOptions.aspectRatio.isNotBlank()) put("aspect_ratio", mediaOptions.aspectRatio)
                        if (mediaOptions.durationSeconds > 0) put("duration_seconds", mediaOptions.durationSeconds)
                    },
                )
                put(
                    "messages",
                    buildJsonArray {
                        for (msg in messages) {
                            add(
                                buildJsonObject {
                                    put("role", msg.role)
                                    put("content", msg.content)
                                    if (msg.attachments.isNotEmpty()) {
                                        put(
                                            "attachments",
                                            buildJsonArray {
                                                for (att in msg.attachments) {
                                                    add(
                                                        buildJsonObject {
                                                            put("kind", att.kind)
                                                            put("name", att.name)
                                                            put("mime_type", att.mimeType)
                                                            if (att.dataUrl.isNotBlank()) put("data_url", att.dataUrl)
                                                            if (att.textContent.isNotBlank()) put("text_content", att.textContent)
                                                            if (att.textStatus.isNotBlank()) put("text_status", att.textStatus)
                                                            if (att.assetId.isNotBlank()) put("asset_id", att.assetId)
                                                            if (att.title.isNotBlank()) put("title", att.title)
                                                        },
                                                    )
                                                }
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    },
                )
            }
        client.preparePost("${normalize(serverUrl)}/api/v1/cloud-agent/runs") {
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
            var currentEvent = ""
            while (true) {
                val rawLine = channel.readUTF8Line() ?: break
                val line = rawLine.trim()
                if (line.isEmpty()) {
                    currentEvent = ""
                    continue
                }
                if (line.startsWith("event:")) {
                    currentEvent = line.removePrefix("event:").trim()
                    continue
                }
                if (line.startsWith("data:")) {
                    val ev = CloudSseParser.parseCloudAgentSseEvent(currentEvent, line) ?: continue
                    onEvent(ev)
                    if (ev is CloudAgentEvent.Done) break
                }
            }
        }
    }

    override suspend fun cancelCloudAgentRun(
        serverUrl: String,
        accessToken: String,
        assistantMessageId: String,
    ): String {
        val encoded = assistantMessageId.encodeURLPathPart()
        val response = client.post("${normalize(serverUrl)}/api/v1/cloud-agent/runs/$encoded/cancel") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
        }
        val status = readEnvelopeData(response).str("status")
        require(status == "cancelled" || status == "already_finished")
        return status
    }

    override suspend fun pollMediaTask(
        serverUrl: String,
        accessToken: String,
        taskId: String,
        protocol: String,
        conversationId: String?,
    ): CloudMediaTaskPollResult {
        val qs =
            buildString {
                append("?protocol=").append(protocol.ifBlank { "openai" }.encodeURLQueryComponent())
                if (!conversationId.isNullOrBlank()) {
                    append("&conversation_id=").append(conversationId.encodeURLQueryComponent())
                }
            }
        val response =
            client.get("${normalize(serverUrl)}/api/v1/cloud-agent/media-tasks/${taskId.encodeURLQueryComponent()}$qs") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        val data = readEnvelopeData(response)
        val attObj = data["attachment"] as? JsonObject
        val att =
            attObj?.let { obj ->
                val name = obj.str("name")
                if (name.isBlank()) {
                    null
                } else {
                    CloudAttachment(
                        kind = obj.str("kind").ifBlank { "video" },
                        name = name,
                        mimeType = obj.str("mime_type").ifBlank { "video/mp4" },
                        dataUrl = obj.str("data_url"),
                        textContent = obj.str("text_content"),
                        assetId = obj.str("asset_id"),
                        assetUrl = obj.str("asset_url"),
                        title = obj.str("title"),
                        taskId = obj.str("task_id").ifBlank { taskId },
                        protocol = obj.str("protocol").ifBlank { protocol },
                        status = obj.str("status").ifBlank { "succeeded" },
                        durationSeconds = obj.int("duration_seconds"),
                        pageCount = obj.int("page_count"),
                        previewAssetId = obj.str("preview_asset_id"),
                        previewUrl = obj.str("preview_url"),
                        sizeBytes = obj.long("size_bytes"),
                    )
                }
            }
        return CloudMediaTaskPollResult(
            status = data.str("status").ifBlank { "running" },
            progress = data.double("progress"),
            attachment = att,
            error = data.str("error"),
        )
    }

    override suspend fun downloadBytes(url: String, bearerToken: String?): ByteArray {
        val response =
            client.get(url) {
                if (!bearerToken.isNullOrBlank()) {
                    header(HttpHeaders.Authorization, "Bearer $bearerToken")
                }
            }
        if (response.status.value !in 200..299) {
            throw CloudApiException(response.status.value, response.status.value, "Failed to download asset (${response.status.value})")
        }
        return response.readRawBytes()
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
            workspaceId = this["workspace_id"]?.let {
                require(it is JsonPrimitive && it.isString)
                it.content
            }.orEmpty(),
            createdAt = long("created_at"),
            updatedAt = long("updated_at"),
        )

    private fun JsonObject.toCloudAttachment(): CloudAttachment? {
        val name = str("name")
        if (name.isBlank()) return null
        return CloudAttachment(
            kind = str("kind").ifBlank { "file" },
            name = name,
            mimeType = str("mime_type").ifBlank { "application/octet-stream" },
            dataUrl = str("data_url"),
            textContent = str("text_content"),
            textStatus = str("text_status"),
            assetId = str("asset_id"),
            assetUrl = str("asset_url"),
            title = str("title"),
            taskId = str("task_id"),
            protocol = str("protocol"),
            status = str("status"),
            durationSeconds = int("duration_seconds"),
            pageCount = int("page_count"),
            previewAssetId = str("preview_asset_id"),
            previewUrl = str("preview_url"),
            sizeBytes = long("size_bytes"),
        )
    }

    private fun JsonObject.toCloudMessage(): CloudMessage {
        val attachments = (this["attachments"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toCloudAttachment() }
        val toolCalls =
            (this["tool_calls"] as? JsonArray).orEmpty().mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val name = obj.str("name")
                if (name.isBlank()) return@mapNotNull null
                CloudToolCallRecord(
                    id = obj.str("id").ifBlank { name },
                    name = name,
                    status = obj.str("status").ifBlank { "succeeded" },
                    summary = obj.str("summary"),
                    progress = obj.double("progress"),
                    taskId = obj.str("task_id"),
                    error = obj.str("error"),
                )
            }
        val role = str("role")
        val createdAt = long("created_at")
        val msgId = str("id").ifBlank { "srv_${createdAt}_$role" }
        return CloudMessage(
            id = msgId,
            conversationId = str("conversation_id"),
            role = role,
            content = str("content"),
            reasoning = str("reasoning"),
            model = str("model"),
            attachments = attachments,
            toolCalls = toolCalls,
            createdAt = createdAt,
        )
    }

    private fun JsonObject.toPairRequestState(): CloudPairRequestState =
        CloudPairRequestState(
            requestId = str("request_id"),
            targetDeviceId = str("target_device_id"),
            status = str("status"),
            inviteUri = strOrNull("invite_uri"),
        )

    private fun normalize(url: String): String = CloudOAuthPkce.normalizeServerUrl(url)

    private fun JsonObject.parseCurrency(): CloudCurrencyConfig {
        val obj = this["currency"] as? JsonObject ?: return CloudCurrencyConfig()
        val displayType = obj.str("display_type").ifBlank { "USD" }
        val defaultSymbol = if (displayType.equals("CNY", ignoreCase = true)) "¥" else "$"
        val symbol = obj.str("symbol").ifBlank { defaultSymbol }
        val perUnit = obj.double("quota_per_unit").takeIf { it > 0.0 } ?: 500_000.0
        val rate = obj.double("usd_exchange_rate").takeIf { it > 0.0 } ?: 1.0
        return CloudCurrencyConfig(
            displayType = displayType,
            symbol = symbol,
            quotaPerUnit = perUnit,
            usdExchangeRate = rate,
        )
    }

    private fun JsonObject.strOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull ?: 0

    private fun JsonObject.double(key: String): Double =
        (this[key] as? JsonPrimitive)?.doubleOrNull ?: 0.0

    private fun JsonObject.bool(key: String, default: Boolean): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: default
}
