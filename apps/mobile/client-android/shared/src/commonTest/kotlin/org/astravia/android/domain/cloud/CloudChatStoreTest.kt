package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.domain.work.IncomingShare
import org.astravia.android.domain.work.PromptAttachment

internal class FakeCloudApi : CloudApi {
    var failFirstFetchMeWith401 = false
    var refreshCalls = 0
    val createdConversations = mutableListOf<CloudConversationSummary>()
    val appendedMessages = mutableListOf<CloudMessage>()

    override suspend fun login(serverUrl: String, username: String, password: String, deviceId: String, deviceName: String): CloudAuthResult =
        CloudAuthResult.Authenticated("access-1", "refresh-1")

    override suspend fun login2FA(serverUrl: String, challenge: String, code: String, deviceId: String, deviceName: String): CloudAuthResult =
        CloudAuthResult.Authenticated("access-2fa", "refresh-2fa")

    override suspend fun register(serverUrl: String, username: String, password: String, nickname: String, deviceId: String, deviceName: String): CloudAuthResult =
        CloudAuthResult.Authenticated("access-reg", "refresh-reg")

    override suspend fun refresh(serverUrl: String, refreshToken: String): CloudAuthResult.Authenticated {
        refreshCalls += 1
        return CloudAuthResult.Authenticated("access-refreshed", "refresh-2")
    }

    override suspend fun exchangeOAuthCode(serverUrl: String, code: String, codeVerifier: String): CloudAuthResult.Authenticated =
        CloudAuthResult.Authenticated("oauth-access", "oauth-refresh")

    override suspend fun createWebHandoffUrl(serverUrl: String, accessToken: String, next: String): String =
        "$serverUrl/auth/handoff?next=$next#token=test"

    val registrations = mutableListOf<String>()
    var delivery = true
    var removalFails = false

    override suspend fun registerPush(serverUrl: String, accessToken: String, route: String, token: String): Boolean {
        registrations.add("add $route")
        return delivery
    }

    override suspend fun removePush(serverUrl: String, accessToken: String, route: String) {
        registrations.add("remove $route")
        if (removalFails) error("Registration service unavailable")
    }

    override suspend fun logout(serverUrl: String, accessToken: String, refreshToken: String?) {
        registrations.add("logout")
    }

    override suspend fun fetchMe(serverUrl: String, accessToken: String): CloudUser {
        if (failFirstFetchMeWith401 && accessToken == "access-1") {
            failFirstFetchMeWith401 = false
            throw CloudApiException(401, 40100, "expired")
        }
        return CloudUser(id = 1, username = "alice", nickname = "Alice")
    }

    override suspend fun updateProfile(serverUrl: String, accessToken: String, nickname: String): CloudUser =
        CloudUser(id = 1, username = "alice", nickname = nickname)

    override suspend fun changePassword(serverUrl: String, accessToken: String, oldPassword: String, newPassword: String) = Unit

    override suspend fun redeemCode(serverUrl: String, accessToken: String, code: String): CloudRedeemResult =
        CloudRedeemResult(quotaTokens = 5000L, budgetCost = 0.01)

    override suspend fun fetchUsageSeries(serverUrl: String, accessToken: String, days: Int): CloudUsageSeries =
        CloudUsageSeries(
            points = listOf(CloudUsagePoint("2026-12-28", credits = 1.25, tokens = 1200, requests = 4)),
            totalCredits = 1.25,
            totalTokens = 1200,
            totalRequests = 4,
        )

    override suspend fun fetchAnnouncements(serverUrl: String, accessToken: String): List<CloudAnnouncement> = emptyList()

    override suspend fun markAnnouncementRead(serverUrl: String, accessToken: String, announcementId: String) = Unit

    override suspend fun fetchSubscription(serverUrl: String, accessToken: String): CloudSubscription =
        CloudSubscription(active = true, goEnabled = true, tierName = "Pro")

    var available = true
    var uploadFails = false
    val uploaded = mutableListOf<ByteArray>()
    var extractedText = ""
    var sentFiles: List<CloudAttachment> = emptyList()
    var beforeUpload: (suspend () -> Unit)? = null

    override suspend fun uploadCloudAsset(
        serverUrl: String,
        accessToken: String,
        conversationId: String?,
        kind: String,
        name: String,
        mimeType: String,
        bytes: ByteArray,
    ): CloudAttachment {
        beforeUpload?.invoke()
        if (uploadFails) throw CloudApiException(503, 503, "Offline")
        uploaded.add(bytes)
        return CloudAttachment(
            kind, name, mimeType, assetId = "asset-${uploaded.size}", sizeBytes = bytes.size.toLong(),
            textContent = extractedText, textStatus = if (extractedText.isEmpty()) "" else "partial",
        )
    }

    override suspend fun fetchModels(serverUrl: String, accessToken: String): List<CloudModelOption> =
        if (!available) emptyList() else listOf(
            CloudModelOption(id = "gpt-4o-mini", modelId = "gpt-4o-mini", name = "GPT-4o mini"),
            CloudModelOption(id = "flux-1", modelId = "flux-1", name = "Flux", category = "image", mediaModes = listOf("text-to-image", "image-to-image")),
            CloudModelOption(id = "sora-2", modelId = "sora-2", name = "Sora 2", category = "video", mediaModes = listOf("text-to-video", "image-to-video")),
        )

    override suspend fun fetchMarketSkills(serverUrl: String, accessToken: String): List<CloudMarketSkill> =
        listOf(CloudMarketSkill(slug = "reviewer", name = "Reviewer", description = "Review code", prompt = "Review concisely."))

    val storedResources = mutableListOf<CloudResourceAsset>()
    val deletedResourceIds = mutableListOf<String>()

    override suspend fun listCloudResources(
        serverUrl: String,
        accessToken: String,
        category: String,
        query: String,
        limit: Int,
        offset: Int,
    ): CloudResourceListResult =
        CloudResourceListResult(assets = storedResources.toList(), total = storedResources.size)

    override suspend fun deleteCloudResource(
        serverUrl: String,
        accessToken: String,
        assetId: String,
    ) {
        deletedResourceIds += assetId
        storedResources.removeAll { it.id == assetId }
    }

    var lastGeneratedImageModel: String = ""
    var lastGeneratedImageRatio: String = ""

    override suspend fun generateImage(
        serverUrl: String,
        accessToken: String,
        model: String,
        prompt: String,
        aspectRatio: String,
    ): CloudAttachment {
        lastGeneratedImageModel = model
        lastGeneratedImageRatio = aspectRatio
        return CloudAttachment(kind = "image", name = "generated.png", mimeType = "image/png", dataUrl = "data:image/png;base64,AA==")
    }

    var lastSystemPrompt: String = ""
    var lastReasoningEffort: CloudReasoningEffort = CloudReasoningEffort.Auto
    var lastAgentMode: CloudAgentMode? = null
    var lastTruncatedFromId: String? = null
    var lastForkedFromId: String? = null
    var beforeFork: (suspend () -> Unit)? = null
    var cancelFails = false
    val cancelledAssistantIds = mutableListOf<String>()
    var simulateAgent404: Boolean = false
    var agentEventsToEmit: List<CloudAgentEvent> = emptyList()

    override suspend fun cancelCloudAgentRun(serverUrl: String, accessToken: String, assistantMessageId: String): String {
        cancelledAssistantIds += assistantMessageId
        if (cancelFails) throw CloudApiException(503, 50300, "Offline")
        return "cancelled"
    }

    var spaces: MutableList<CloudWorkspace>? = null
    var workspaceFiles = false
    var workspaceGit = false
    var workspaceRun = false
    var deletedGit = false
    val pageQueries = mutableListOf<Pair<String, Int>>()
    var pageHandler: (suspend (String, Int) -> CloudConversationPage)? = null
    var createHandler: (suspend (String) -> CloudConversationSummary)? = null
    val agentSpaces = mutableListOf<String>()

    override suspend fun listConversations(
        serverUrl: String, accessToken: String, query: String, workspaceId: String, offset: Int,
    ): CloudConversationPage {
        pageQueries += workspaceId to offset
        pageHandler?.let { return it(workspaceId, offset) }
        val matches = createdConversations.filter {
            (workspaceId.isEmpty() || it.workspaceId == workspaceId) && it.title.contains(query, ignoreCase = true)
        }
        return CloudConversationPage(matches.drop(offset).take(CLOUD_CHAT_PAGE_SIZE), spaces?.toList(), workspaceFiles, workspaceGit, workspaceRun)
    }

    override suspend fun saveWorkspace(serverUrl: String, accessToken: String, change: CloudWorkspaceChange.Save): CloudWorkspace {
        val catalog = checkNotNull(spaces)
        val previous = change.original
        val old = catalog.firstOrNull { it.id == previous?.id }
        if (old != previous) throw CloudApiException(409, 40900, "changed")
        val row = CloudWorkspace(previous?.id ?: "space-" + catalog.size, change.name.trim(), change.instructions.trim(),
            (previous?.revision ?: 0) + 1, 1, 2)
        catalog.removeAll { it.id == row.id }
        catalog.add(row)
        return row
    }

    override suspend fun deleteWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace, deleteFiles: Boolean, deleteGit: Boolean): Boolean {
        deletedGit = deleteGit && deleteFiles
        if (spaces?.remove(workspace) != true) return false
        createdConversations.indices.forEach { i ->
            val row = createdConversations[i]
            if (row.workspaceId == workspace.id) createdConversations[i] = row.copy(workspaceId = "")
        }
        return true
    }

    var fileList: suspend () -> List<CloudWorkspaceFile> = { emptyList() }
    override suspend fun listWorkspaceFiles(serverUrl: String, accessToken: String, workspaceId: String) = fileList()
    override suspend fun readWorkspaceFile(serverUrl: String, accessToken: String, workspaceId: String, fileId: String): CloudWorkspaceFileDetail =
        error("Unexpected file read")
    override suspend fun saveWorkspaceFile(serverUrl: String, accessToken: String, workspaceId: String, change: CloudFileSave): CloudWorkspaceFile =
        error("Unexpected file write")
    override suspend fun deleteWorkspaceFile(serverUrl: String, accessToken: String, file: CloudWorkspaceFile): Boolean =
        error("Unexpected file deletion")

    override suspend fun runWorkspaceScript(
        serverUrl: String, accessToken: String, workspaceId: String, fileId: String, revision: Int,
        stdin: String, files: List<CloudRunInput>,
    ): CloudRunResult = error("Unexpected script execution")

    override suspend fun schedulePushStatus(serverUrl: String, accessToken: String, route: String): CloudSchedulePushStatus =
        error("Unexpected schedule registration lookup")
    override suspend fun registerSchedulePush(
        serverUrl: String, accessToken: String, route: String, token: String, language: String,
    ): CloudSchedulePushStatus = error("Unexpected schedule registration")
    override suspend fun removeSchedulePush(serverUrl: String, accessToken: String, route: String): CloudSchedulePushStatus =
        error("Unexpected schedule notification removal")

    var reminders: suspend () -> CloudScheduleReminders = { error("Unexpected reminder request") }
    override suspend fun scheduleReminders(serverUrl: String, accessToken: String) = reminders()

    override suspend fun listSchedules(serverUrl: String, accessToken: String, workspaceId: String): List<CloudSchedule> = error("Unexpected schedule call")
    override suspend fun createSchedule(
        serverUrl: String, accessToken: String, workspaceId: String, name: String, fileId: String, fileRevision: Int,
        stdin: String, files: List<CloudRunInput>, cycle: String, nextAt: Long,
    ): CloudSchedule = error("Unexpected schedule call")
    override suspend fun updateSchedule(
        serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, revision: Int, nextAt: Long?,
    ): CloudSchedule = error("Unexpected schedule call")
    override suspend fun deleteSchedule(serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, revision: Int): Boolean = error("Unexpected schedule call")
    override suspend fun listScheduleRuns(serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String): List<CloudScheduleRun> = error("Unexpected schedule call")
    override suspend fun markScheduleRead(serverUrl: String, accessToken: String, workspaceId: String, scheduleId: String, runId: String): Boolean = error("Unexpected schedule call")

    override suspend fun workspaceGit(serverUrl: String, accessToken: String, workspaceId: String): CloudGitStatus =
        error("Unexpected Git status")
    override suspend fun workspaceGitCommit(serverUrl: String, accessToken: String, workspaceId: String, oid: String): CloudGitCommitDetail =
        error("Unexpected Git history")
    override suspend fun workspaceGitChange(
        serverUrl: String, accessToken: String, workspaceId: String, path: String, snapshot: String?, oid: String?,
    ): CloudGitChangeDetail = error("Unexpected Git change")
    override suspend fun commitWorkspaceGit(
        serverUrl: String, accessToken: String, workspaceId: String, snapshot: String, message: String,
    ): CloudGitCommit = error("Unexpected Git commit")
    override suspend fun workspaceGitBundle(serverUrl: String, accessToken: String, workspaceId: String, head: String): ByteArray =
        error("Unexpected Git export")

    override suspend fun moveConversation(
        serverUrl: String, accessToken: String, change: CloudWorkspaceChange.Move,
    ): CloudConversationSummary {
        val idx = createdConversations.indexOfFirst { it.id == change.chat.id }
        val row = createdConversations[idx]
        if (row.workspaceId != change.chat.workspaceId) throw CloudApiException(409, 40900, "changed")
        return row.copy(workspaceId = change.workspaceId).also { createdConversations[idx] = it }
    }

    override suspend fun createConversation(
        serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String, workspaceId: String,
    ): CloudConversationSummary =
        (createHandler?.invoke(workspaceId) ?: CloudConversationSummary(id = "conv-${createdConversations.size + 1}",
            title = title, model = model, workspaceId = workspaceId)).also { createdConversations += it }

    override suspend fun getConversation(serverUrl: String, accessToken: String, conversationId: String): Pair<CloudConversationSummary, List<CloudMessage>> =
        createdConversations.first { it.id == conversationId } to appendedMessages.toList()

    override suspend fun updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, systemPrompt: String?, pinned: Boolean?): CloudConversationSummary =
        createdConversations.first { it.id == conversationId }.let { existing ->
            existing.copy(
                title = title ?: existing.title,
                model = model ?: existing.model,
                systemPrompt = systemPrompt ?: existing.systemPrompt,
                pinned = pinned ?: existing.pinned,
            )
        }

    override suspend fun deleteConversation(serverUrl: String, accessToken: String, conversationId: String) {
        createdConversations.removeAll { it.id == conversationId }
    }

    override suspend fun appendMessages(serverUrl: String, accessToken: String, conversationId: String, messages: List<CloudMessage>): Pair<CloudConversationSummary, List<CloudMessage>> {
        appendedMessages += messages
        val conv = createdConversations.first { it.id == conversationId }.copy(
            title = messages.firstOrNull { it.role == "user" }?.content.orEmpty(),
            messageCount = appendedMessages.size,
            lastMessagePreview = messages.lastOrNull()?.content.orEmpty(),
        )
        return conv to messages
    }

    override suspend fun truncateConversation(serverUrl: String, accessToken: String, conversationId: String, fromMessageId: String): CloudConversationSummary {
        lastTruncatedFromId = fromMessageId
        val idx = appendedMessages.indexOfFirst { it.id == fromMessageId }
        if (idx >= 0) {
            appendedMessages.subList(idx, appendedMessages.size).clear()
        }
        return createdConversations.first { it.id == conversationId }.copy(messageCount = appendedMessages.size)
    }

    override suspend fun forkConversation(
        serverUrl: String,
        accessToken: String,
        conversationId: String,
        fromMessageId: String,
    ): Pair<CloudConversationSummary, List<CloudMessage>> {
        lastForkedFromId = fromMessageId
        beforeFork?.invoke()
        val source = createdConversations.first { it.id == conversationId }
        val branch = source.copy(id = "fork-${createdConversations.size + 1}", messageCount = 0, lastMessagePreview = "")
        createdConversations += branch
        val history = appendedMessages.filter { it.conversationId == conversationId }
        val index = history.indexOfFirst { it.id == fromMessageId }
        val messages = history.take(index).mapIndexed { offset, message ->
            message.copy(id = "${branch.id}-$offset", conversationId = branch.id)
        }
        return branch.copy(messageCount = messages.size, lastMessagePreview = messages.lastOrNull()?.content.orEmpty()) to messages
    }

    override suspend fun listOnlineDesktops(serverUrl: String, accessToken: String): List<CloudOnlineDesktop> = emptyList()

    override suspend fun requestDesktopPair(serverUrl: String, accessToken: String, targetDeviceId: String, mobileDeviceId: String, mobileDeviceName: String, mobileIdentityKey: String): CloudPairRequestState =
        CloudPairRequestState("prq-1", targetDeviceId, "pending")

    override suspend fun pollDesktopPairRequest(serverUrl: String, accessToken: String, requestId: String): CloudPairRequestState =
        CloudPairRequestState(requestId, "mac-1", "approved", "astravia://pair?v=2")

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
        lastSystemPrompt = systemPrompt
        lastReasoningEffort = reasoningEffort
        onReasoningDelta("thinking...")
        onDelta("Hello ")
        onDelta("world")
    }

    var agentStreamHandler: (suspend (conversationId: String?, userMessageId: String, assistantMessageId: String, onEvent: (CloudAgentEvent) -> Unit) -> Unit)? = null
    var agentHistory = emptyList<CloudMessage>()
    var lastUserMessageId: String = ""
    var lastAssistantMessageId: String = ""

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
        agentSpaces += workspaceId
        agentHistory = messages
        lastSystemPrompt = systemPrompt
        lastReasoningEffort = reasoningEffort
        sentFiles = messages.last().attachments
        lastAgentMode = mode
        lastUserMessageId = userMessageId
        lastAssistantMessageId = assistantMessageId
        agentStreamHandler?.let { handler ->
            handler(conversationId, userMessageId, assistantMessageId, onEvent)
            return
        }
        if (simulateAgent404) throw CloudApiException(404, 40400, "not found")
        if (agentEventsToEmit.isNotEmpty()) {
            agentEventsToEmit.forEach(onEvent)
            return
        }
        if (mode == CloudAgentMode.Image) {
            onEvent(CloudAgentEvent.ToolCall("tc-img", "generate_image", "Generating image"))
            onEvent(CloudAgentEvent.Artifact(CloudAttachment(kind = "image", name = "generated.png", mimeType = "image/png", assetId = "a1", assetUrl = "https://api.example.com/api/v1/cloud-assets/a1/content?ticket=t", status = "succeeded")))
            onEvent(CloudAgentEvent.ToolResult("tc-img", "generate_image", ok = true, summary = "Done", error = ""))
            onEvent(CloudAgentEvent.Done("stop"))
            return
        }
        onEvent(CloudAgentEvent.Thinking("thinking..."))
        onEvent(CloudAgentEvent.Text("Hello "))
        onEvent(CloudAgentEvent.Text("world"))
        onEvent(CloudAgentEvent.Done("stop"))
    }

    override suspend fun pollMediaTask(
        serverUrl: String,
        accessToken: String,
        taskId: String,
        protocol: String,
        conversationId: String?,
    ): CloudMediaTaskPollResult =
        CloudMediaTaskPollResult(
            status = "succeeded",
            progress = 1.0,
            attachment = CloudAttachment(kind = "video", name = "out.mp4", mimeType = "video/mp4", assetId = "v1", assetUrl = "https://api.example.com/api/v1/cloud-assets/v1/content?ticket=t", taskId = taskId, protocol = protocol, status = "succeeded"),
        )

    var downloadCalls = 0
    var downloadPayload: ByteArray = ByteArray(0)

    override suspend fun downloadBytes(url: String, bearerToken: String?): ByteArray {
        downloadCalls += 1
        return downloadPayload
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CloudChatStoreTest {
    @Test
    fun firstSendImmediatelyAfterLoginStartsTheTurn() = runTest {
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        store.sendMessage("First")
        advanceUntilIdle()
        assertEquals("First", api.appendedMessages.first().content)
    }

    @Test
    fun pickerAndShareKeepBinaryAndLongFilesIntactAcrossRetries() = runTest {
        val api = FakeCloudApi()
        api.available = false
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        val bytes = "%PDF-1.5".encodeToByteArray() + ByteArray(800_000) { 0xff.toByte() }
        val longText = "文".repeat(40_001).encodeToByteArray()
        val memoText = "文".repeat(16_001)
        val pdf = PromptAttachment(AttachmentKind.File, "report.pdf", "application/pdf", bytes)
        val notes = PromptAttachment(AttachmentKind.File, "notes.txt", "text/plain", longText)
        val memo = PromptAttachment(AttachmentKind.File, "memo.txt", "text/plain", memoText.encodeToByteArray())
        assertEquals(listOf(true, true, false), listOf(pdf, notes, memo).map { it.requiresCloudUpload })
        store.setDraftText("Review")
        assertEquals(0, store.addDraftAttachments(listOf(pdf)))
        assertTrue(store.stageShareForCloud(IncomingShare("also", listOf(notes, memo))))
        assertEquals(CloudDraftResult.NoModel, store.sendDraft())
        assertTrue(api.uploaded.isEmpty())
        api.available = true
        api.uploadFails = true
        assertEquals(CloudDraftResult.UploadFailed, store.sendDraft())
        assertEquals("Review\nalso", store.state.value.draftText)
        assertEquals(listOf(pdf, notes, memo), store.state.value.draftAttachments)
        assertTrue(store.state.value.messages.isEmpty())
        api.uploadFails = false
        assertEquals(CloudDraftResult.Accepted, store.sendDraft())
        advanceUntilIdle()
        assertTrue(store.state.value.draftText.isEmpty() && store.state.value.draftAttachments.isEmpty())
        assertTrue(bytes.contentEquals(api.uploaded[0]) && longText.contentEquals(api.uploaded[1]))
        val sent = api.appendedMessages.first().attachments
        assertEquals(listOf("asset-1", "asset-2", ""), sent.map { it.assetId })
        assertEquals(listOf("", "", memoText), sent.map { it.textContent })
    }

    @Test
    fun changingTheConversationDuringUploadKeepsTheDraftUnsent() = runTest {
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        val file = PromptAttachment(AttachmentKind.File, "report.docx", "application/octet-stream", "PK".encodeToByteArray())
        store.setDraftText("Review")
        store.addDraftAttachments(listOf(file))
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        api.beforeUpload = {
            started.complete(Unit)
            resume.await()
        }
        val sending = async { store.sendDraft() }
        started.await()
        assertTrue(store.state.value.preparingDraft)
        store.newConversation()
        resume.complete(Unit)
        assertEquals(CloudDraftResult.Cancelled, sending.await())
        assertTrue(!store.state.value.preparingDraft && store.state.value.messages.isEmpty() && api.appendedMessages.isEmpty())
        assertEquals("Review", store.state.value.draftText)
        assertEquals(listOf(file), store.state.value.draftAttachments)
    }

    @Test
    fun uploadPreservesBytesAndRequiresAnAssetReference() {
        val upload = CloudAssetUpload("file", "sample.pdf", "application/pdf", byteArrayOf(0, -1, 1))
        val json = kotlinx.serialization.json.Json
        val request = json.parseToJsonElement(
            """{"kind":"file","name":"sample.pdf","mime_type":"application/pdf","data_base64":"AP8B","conversation_id":"c1","extract_text":true}""",
        )
        assertEquals(request, upload.request("c1"))
        assertTrue("conversation_id" !in upload.request(null))
        val data = json.parseToJsonElement("""{"id":"f1","asset_url":"/file","size_bytes":3}""") as kotlinx.serialization.json.JsonObject
        val ref = upload.attachment(data)
        assertEquals("f1", ref.assetId)
        assertEquals("/file", ref.assetUrl)
        assertEquals("application/pdf", ref.mimeType)
        assertEquals(3L, ref.sizeBytes)
        assertTrue(ref.textContent.isEmpty() && ref.textStatus.isEmpty())
        val read = json.parseToJsonElement("""{"id":"f1","text_status":"read","text_content":"文📝"}""")
        val doc = upload.attachment(read as kotlinx.serialization.json.JsonObject)
        assertEquals("文📝", doc.textContent)
        assertEquals("read", doc.textStatus)
        val scan = json.parseToJsonElement("""{"id":"f2","text_status":"no_text"}""")
        assertEquals("no_text", upload.attachment(scan as kotlinx.serialization.json.JsonObject).textStatus)
        val failed = runCatching { upload.attachment(kotlinx.serialization.json.JsonObject(emptyMap())) }
        assertTrue(failed.exceptionOrNull() is CloudApiException)
    }

    @Test
    fun extractedDocumentKeepsItsRangeAndReferenceAcrossBudgetRetry() = runTest {
        val api = FakeCloudApi()
        api.extractedText = "&".repeat(32_768)
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        val pictures = (1..2).map { PromptAttachment(AttachmentKind.Image, "photo-$it.jpg", "image/jpeg", ByteArray(700_000)) }
        val file = PromptAttachment(AttachmentKind.File, "sales.xlsx", "application/octet-stream", "file".encodeToByteArray())
        store.addDraftAttachments(pictures + file)
        assertEquals(CloudDraftResult.TooLarge, store.sendDraft())
        assertTrue(store.state.value.messages.isEmpty() && store.state.value.draftAttachments.size == 3)
        store.removeDraftAttachment(pictures.first().id)
        assertEquals(CloudDraftResult.Accepted, store.sendDraft())
        advanceUntilIdle()
        assertEquals(1, api.uploaded.size)
        val doc = api.sentFiles.last()
        assertEquals(api.extractedText, doc.textContent)
        assertEquals("partial", doc.textStatus)
        assertEquals("asset-1", doc.assetId)
        assertEquals(doc, api.appendedMessages.first().attachments.last())
    }

    @Test
    fun oversizedInlinePicturesCanBeRemovedBeforeRetrying() = runTest {
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        val files = (1..3).map { PromptAttachment(AttachmentKind.Image, "photo-$it.jpg", "image/jpeg", ByteArray(700_000)) }
        store.addDraftAttachments(files)
        assertEquals(CloudDraftResult.TooLarge, store.sendDraft())
        assertTrue(store.state.value.messages.isEmpty() && store.state.value.draftAttachments.size == 3)
        store.removeDraftAttachment(files.first().id)
        assertEquals(CloudDraftResult.Accepted, store.sendDraft())
        advanceUntilIdle()
        assertEquals(2, api.appendedMessages.first().attachments.size)
        assertTrue(store.state.value.draftAttachments.isEmpty())
    }

    @Test
    fun failedRefreshKeepsTheConfirmedOptInAndLogoutRevokesLocalDeliveryEvenWhenCleanupFails() = runTest {
        val settings = MapSettings()
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = settings, api = api, scope = this)
        val route = "pr_" + "a".repeat(32)
        store.login("alice", "test")
        store.enablePush(route, "first") {}
        assertFailsWith<IllegalStateException> { store.enablePush(route, "new") { error("Disconnected") } }
        assertEquals(route, store.state.value.pushRoute)
        assertEquals(route, settings.getStringOrNull(CloudChatStore.KEY_PUSH_ROUTE))
        assertEquals(listOf("add $route", "add $route"), api.registrations)
        api.removalFails = true
        store.signOut()
        advanceUntilIdle()
        assertFalse(store.state.value.authenticated)
        assertEquals(null, settings.getStringOrNull(CloudChatStore.KEY_PUSH_ROUTE))
        assertEquals(listOf("remove $route", "logout"), api.registrations.takeLast(2))
        assertTrue(store.state.value.pushRemovalFailed)
        store.acknowledgePushRemovalFailure()
        assertFalse(store.state.value.pushRemovalFailed)
    }

    @Test
    fun registrationIsScopedToTheConfirmedPairingAndRevokedOnLogout() = runTest {
        val settings = MapSettings()
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = settings, api = api, scope = this)
        val route = "pr_" + "d".repeat(32)
        val second = "pr_" + "e".repeat(32)
        store.login("alice", "test")
        api.delivery = false
        assertFailsWith<UnsupportedOperationException> { store.enablePush(route, "first") { error("No delivery") } }
        assertEquals(null, store.state.value.pushRoute)
        assertEquals(listOf("add $route", "remove $route"), api.registrations)
        api.delivery = true
        assertFailsWith<IllegalStateException> { store.enablePush(route, "first") { error("Wrong computer") } }
        assertEquals(null, store.state.value.pushRoute)
        api.registrations.clear()
        store.enablePush(route, "first") {}
        store.enablePush(route, "rotated") {}
        store.enablePush(second, "rotated") {}
        assertEquals(second, store.state.value.pushRoute)
        store.signOut()
        advanceUntilIdle()
        assertEquals(null, settings.getStringOrNull(CloudChatStore.KEY_PUSH_ROUTE))
        assertEquals(listOf("add $route", "add $route", "remove $route", "add $second", "remove $second", "logout"), api.registrations)
    }

    @Test
    fun loginStreamsPersistsAndSignsOut() = runTest {
        val settings = MapSettings()
        val secrets = SettingsSecretStore(MapSettings())
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = secrets, settings = settings, api = api, scope = this)

        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()
        assertTrue(store.state.value.authenticated, "expected authenticated after login")
        assertEquals("gpt-4o-mini", store.state.value.selectedModelId, "expected model selected after refreshWorkspace")

        store.sendMessage("Hi MouliMouli")
        runCurrent()
        advanceUntilIdle()
        assertEquals(2, store.state.value.messages.size, "expected user and assistant messages")
        assertEquals("Hello world", store.state.value.messages.last().content, "expected streamed assistant content")
        assertEquals("thinking...", store.state.value.messages.last().reasoning, "expected streamed reasoning content")
        assertEquals(2, api.appendedMessages.size, "expected both turn messages persisted")

        store.signOut()
        assertFalse(store.state.value.authenticated, "expected unauthenticated after signOut")
    }

    @Test
    fun refreshesTokenOn401DuringRestore() = runTest {
        val secrets = SettingsSecretStore(MapSettings()).apply {
            set("moulimouli.cloud.access_token", "access-1")
            set("moulimouli.cloud.refresh_token", "refresh-1")
        }
        val api = FakeCloudApi().apply { failFirstFetchMeWith401 = true }
        val store = CloudChatStore(secrets = secrets, settings = MapSettings(), api = api, scope = this)

        store.start()
        runCurrent()
        advanceUntilIdle()
        assertEquals(1, api.refreshCalls, "expected token refresh once on 401")
        assertTrue(store.state.value.authenticated, "expected authenticated after token refresh")
        assertEquals("access-refreshed", secrets.get("moulimouli.cloud.access_token"), "expected refreshed access token saved")
    }

    @Test
    fun unpairedComputerModeFallsBackToCloudOnRelaunch() = runTest {
        val settings = MapSettings()
        val preferences = org.astravia.android.app.AppPreferences(settings)
        preferences.setAppMode(AppMode.Computer)
        val mirrorSettings = MapSettings()
        val mirrorSecrets = SettingsSecretStore(MapSettings())
        val mirror = org.astravia.android.domain.work.DesktopMirror(
            platform = org.astravia.android.domain.work.MirrorPlatform(
                settings = mirrorSettings,
                secrets = mirrorSecrets,
                cache = org.astravia.android.data.remote.MemorySessionCache(),
                createTransport = { _, _ -> error("should not connect") },
                deviceName = "Android",
                now = { 0L },
                onTurnEnd = {},
                legacyIdentitySecret = null,
                logger = org.astravia.android.domain.remote.connection.PlatformRemoteLogger,
            ),
            scope = backgroundScope,
        )
        val cloud = CloudChatStore(
            secrets = SettingsSecretStore(MapSettings()),
            settings = MapSettings(),
            api = FakeCloudApi(),
            scope = backgroundScope,
        )
        val container = org.astravia.android.app.AppContainer(
            preferences = preferences,
            scope = backgroundScope,
            mirror = mirror,
            cloud = cloud,
        )
        assertEquals(
            AppMode.Cloud,
            org.astravia.android.ui.AppViewModel.resolveInitialMode(container),
            "unpaired app must not boot trapped in Computer mode",
        )
    }

    @Test
    fun accountActionsAndAgentPreferencesPersist() = runTest {
        val settings = MapSettings()
        val secrets = SettingsSecretStore(MapSettings())
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = secrets, settings = settings, api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        val updated = store.updateNickname("Alice Pro")
        assertEquals("Alice Pro", updated.displayName)
        assertEquals("Alice Pro", store.state.value.user?.displayName)

        val redeemed = store.redeemCode("MM-TEST-1")
        assertEquals(5000L, redeemed.quotaTokens)

        store.refreshUsage(7)
        runCurrent()
        advanceUntilIdle()
        assertEquals(7, store.state.value.usageDays)
        assertEquals(4L, store.state.value.usageSeries?.totalRequests)

        store.setDefaultSystemPrompt("Be brief.")
        store.setReasoningEffort(CloudReasoningEffort.High)
        store.setAutoExpandThinking(true)

        val reloaded = CloudChatStore(secrets = secrets, settings = settings, api = api, scope = this)
        assertEquals("Be brief.", reloaded.state.value.defaultSystemPrompt)
        assertEquals(CloudReasoningEffort.High, reloaded.state.value.reasoningEffort)
        assertTrue(reloaded.state.value.autoExpandThinking)
    }

    @Test
    fun multimodalSendRegenerateEditAndExportWork() = runTest {
        val settings = MapSettings()
        val secrets = SettingsSecretStore(MapSettings())
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = secrets, settings = settings, api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        store.setDefaultSystemPrompt("System rule")
        store.setReasoningEffort(CloudReasoningEffort.Medium)
        val att = CloudAttachment(kind = "image", name = "pic.png", mimeType = "image/png", dataUrl = "data:image/png;base64,AA==")
        store.sendMessage("Describe", listOf(att))
        runCurrent()
        advanceUntilIdle()

        assertEquals("System rule", api.lastSystemPrompt)
        assertEquals(CloudReasoningEffort.Medium, api.lastReasoningEffort)
        assertEquals(1, store.state.value.messages.first().attachments.size)

        val assistantId = store.state.value.messages.last().id
        val firstUserId = store.state.value.messages.first().id
        store.regenerateFrom(assistantId)
        runCurrent()
        advanceUntilIdle()
        assertEquals(firstUserId, api.lastForkedFromId)
        assertEquals(null, api.lastTruncatedFromId)
        assertTrue(api.createdConversations.any { it.id.startsWith("fork-") })

        val md = store.exportConversationMarkdown()
        assertTrue(md.contains("## User"))
        assertTrue(md.contains("pic.png"))
        assertTrue(md.contains("Hello world"))
    }

    @Test
    fun cachesConversationsPersistsDraftAndGeneratesImages() = runTest {
        val settings = MapSettings()
        val secrets = SettingsSecretStore(MapSettings())
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = secrets, settings = settings, api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        store.setDraftText("half-written prompt")
        assertEquals(1, store.state.value.marketSkills.size)

        store.selectModel("flux-1")
        store.sendMessage("a cute cat")
        runCurrent()
        advanceUntilIdle()
        assertEquals(1, store.state.value.messages.last().attachments.size)
        assertEquals("image", store.state.value.messages.last().attachments.first().kind)

        val reloaded = CloudChatStore(secrets = secrets, settings = settings, api = api, scope = this)
        assertEquals("half-written prompt", reloaded.state.value.draftText)
        assertEquals(1, reloaded.state.value.conversations.size)
    }

    @Test
    fun currencyFormattingMatchesCnyWalletDisplay() {
        val cny = CloudCurrencyConfig(displayType = "CNY", symbol = "¥", quotaPerUnit = 500_000.0, usdExchangeRate = 7.0)
        assertEquals("¥88.34", cny.formatQuota(6_309_784L))
        assertEquals("¥1.66", cny.formatQuota(118_787L))
        assertEquals("¥90.00", cny.formatQuota(6_428_571L))
        assertEquals("¥1.66", cny.formatUsdCost(0.237574))

        val usd = CloudCurrencyConfig(displayType = "USD", symbol = "$", quotaPerUnit = 500_000.0, usdExchangeRate = 1.0)
        assertEquals("$10.00", usd.formatQuota(5_000_000L))

        val tokens = CloudCurrencyConfig(displayType = "TOKENS", symbol = "", quotaPerUnit = 500_000.0, usdExchangeRate = 1.0)
        assertEquals("6309784", tokens.formatQuota(6_309_784L))
    }

    @Test
    fun agentModeMergesToolsArtifactsAndFallsBackOn404() = runTest {
        val api = FakeCloudApi().apply {
            agentEventsToEmit =
                listOf(
                    CloudAgentEvent.ToolCall("c1", "web_search", "Searching"),
                    CloudAgentEvent.ToolResult("c1", "web_search", ok = true, summary = "5 results", error = ""),
                    CloudAgentEvent.Artifact(CloudAttachment(kind = "slides", name = "deck.html", mimeType = "text/html", textContent = "<html></html>", assetId = "s1", title = "Demo", status = "succeeded")),
                    CloudAgentEvent.Text("Created your slides."),
                    CloudAgentEvent.Done("stop"),
                )
        }
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()
        assertEquals(1, store.state.value.videoModels.size)
        assertEquals("sora-2", store.state.value.videoModels.first().modelId)

        store.setAgentMode(CloudAgentMode.Slides)
        store.sendMessage("Make a deck")
        runCurrent()
        advanceUntilIdle()
        assertEquals("succeeded", store.state.value.messages.last().toolCalls.first().status)
        assertEquals("slides", store.state.value.messages.last().attachments.first().kind)

        api.agentEventsToEmit = emptyList()
        api.simulateAgent404 = true
        store.setAgentMode(CloudAgentMode.Agent)
        store.sendMessage("Legacy hello")
        runCurrent()
        advanceUntilIdle()
        assertEquals("Hello world", store.state.value.messages.last().content)
    }

    @Test
    fun editingBranchesFromTheSelectedPromptAndPreservesTheOriginalAfterFailure() = runTest {
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()
        store.sendMessage("First")
        advanceUntilIdle()
        store.sendMessage("Second")
        advanceUntilIdle()
        val sourceId = store.state.value.activeConversationId
        val original = store.state.value.messages
        val second = original.last { it.role == "user" }
        api.beforeFork = { throw CloudApiException(503, 50300, "Offline") }
        store.editAndResend(second.id, "Edited")
        advanceUntilIdle()
        assertEquals(CloudTurnFailure.Fork, store.state.value.turnFailure)
        assertEquals(sourceId, store.state.value.activeConversationId)
        assertEquals(original, store.state.value.messages)
        api.beforeFork = null
        store.editAndResend(second.id, "Edited")
        store.editAndResend(second.id, "Duplicate")
        assertFalse(store.sendMessage("Concurrent"))
        advanceUntilIdle()
        assertEquals(2, api.createdConversations.size)
        assertTrue(sourceId != store.state.value.activeConversationId)
        assertEquals(listOf("First", "Edited"), store.state.value.messages.filter { it.role == "user" }.map { it.content })
        assertTrue(api.agentHistory.first().id != original.first().id)
        assertEquals(original.map { it.id }, api.appendedMessages.filter { it.conversationId == sourceId }.map { it.id })
    }

    @Test
    fun stoppingCloudAgentCancelsTheServerRun() = runTest {
        val api = FakeCloudApi().apply {
            agentStreamHandler = { _, _, _, emit ->
                emit(CloudAgentEvent.Text("Partial"))
                awaitCancellation()
            }
        }
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()
        store.sendMessage("Long task")
        runCurrent()
        val assistantId = api.lastAssistantMessageId
        assertTrue(assistantId.isNotBlank())
        store.stopStreaming()
        store.stopStreaming()
        assertFalse(store.state.value.streaming)
        assertFalse(store.state.value.messages.last().streaming)
        assertEquals("Partial", store.state.value.messages.last().content)
        advanceUntilIdle()
        assertEquals(listOf(assistantId), api.cancelledAssistantIds)
        assertTrue(api.appendedMessages.isEmpty())
    }

    @Test
    fun stoppingBeforeStartAllowsTheNextTurnAndSurfacesUnconfirmedCancellation() = runTest {
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()
        store.sendMessage("Stop before the task starts")
        store.stopStreaming()
        assertFalse(store.state.value.streaming)
        api.agentStreamHandler = { _, _, _, _ -> awaitCancellation() }
        api.cancelFails = true
        assertTrue(store.sendMessage("Next task"))
        runCurrent()
        store.stopStreaming()
        advanceUntilIdle()
        assertEquals(CloudTurnFailure.Stop, store.state.value.turnFailure)
        assertEquals(listOf(api.lastAssistantMessageId), api.cancelledAssistantIds)
        assertFalse(store.state.value.streaming)
    }

    @Test
    fun cancellationDoesNotUseCredentialsFromAnotherAccount() = runTest {
        val api = FakeCloudApi().apply {
            agentStreamHandler = { _, _, _, _ -> awaitCancellation() }
        }
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()
        store.sendMessage("Long task")
        runCurrent()
        store.stopStreaming()
        store.signOut()
        store.login("bob", "Pass123456!")
        advanceUntilIdle()
        assertTrue(api.cancelledAssistantIds.isEmpty())
        assertTrue(store.state.value.authenticated)
    }

    @Test
    fun conversationalAgentGeneratesImageAndVideoWithoutModeSwitch() = runTest {
        val api = FakeCloudApi().apply {
            agentEventsToEmit =
                listOf(
                    CloudAgentEvent.ToolCall("img1", "generate_image", "Generating image"),
                    CloudAgentEvent.Artifact(
                        CloudAttachment(kind = "image", name = "generated.png", mimeType = "image/png", assetId = "a1", assetUrl = "https://api.example.com/a1", status = "succeeded"),
                    ),
                    CloudAgentEvent.ToolResult("img1", "generate_image", ok = true, summary = "Image generated", error = ""),
                    CloudAgentEvent.Text("已为你生成动漫狗狗图片。"),
                    CloudAgentEvent.Done("stop"),
                )
        }
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        assertEquals(CloudAgentMode.Agent, store.state.value.agentMode)
        store.sendMessage("你能帮我生成一张动漫狗狗的图片吗")
        runCurrent()
        advanceUntilIdle()
        val msg = store.state.value.messages.last()
        assertEquals("image", msg.attachments.first().kind)
        assertEquals("succeeded", msg.toolCalls.first().status)
        assertEquals("已为你生成动漫狗狗图片。", msg.content)
    }

    @Test
    fun fallback404ImageUsesImageModelAndAspectRatio() = runTest {
        val api = FakeCloudApi().apply { simulateAgent404 = true }
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        store.setMediaOptions(store.state.value.mediaOptions.copy(imageModel = "", aspectRatio = "9:16"))
        store.setAgentMode(CloudAgentMode.Image)
        store.sendMessage("狗狗动漫")
        runCurrent()
        advanceUntilIdle()

        assertEquals("flux-1", api.lastGeneratedImageModel)
        assertEquals("9:16", api.lastGeneratedImageRatio)
        assertEquals("image", store.state.value.messages.last().attachments.first().kind)
    }

    @Test
    fun asyncImageProtocolParsesTaskReceiptFailureAndRewritesUrls() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val queued = json.parseToJsonElement("""{"id":"img_1","object":"image","status":"queued","progress":0}""") as kotlinx.serialization.json.JsonObject
        val pendingStep = CloudImageAsyncProtocol.parseResponse(queued, "https://api.moulimouli.com")
        assertEquals(CloudImageResponseStep.Pending("img_1", "queued"), pendingStep)

        val failed = json.parseToJsonElement("""{"id":"img_1","status":"failed","error":{"message":"quota exceeded"}}""") as kotlinx.serialization.json.JsonObject
        val failedStep = CloudImageAsyncProtocol.parseResponse(failed, "https://api.moulimouli.com")
        assertEquals(CloudImageResponseStep.Failed("quota exceeded"), failedStep)

        val completed = json.parseToJsonElement("""{"id":"img_1","status":"completed","data":[{"index":0,"url":"/v1/images/img_1/content?index=0"}]}""") as kotlinx.serialization.json.JsonObject
        val readyStep = CloudImageAsyncProtocol.parseResponse(completed, "https://api.moulimouli.com") as? CloudImageResponseStep.Ready
        assertTrue(readyStep != null)
        assertEquals("https://api.moulimouli.com/llm/v1/images/img_1/content?index=0", readyStep?.attachment?.dataUrl)

        assertEquals("https://api.moulimouli.com/llm/v1/images/img_1/content?index=0", CloudImageAsyncProtocol.resolveMediaUrl("https://api.moulimouli.com", "/llm/v1/images/img_1/content?index=0"))
        assertEquals("1024x1536", CloudImageAsyncProtocol.aspectRatioToSize("9:16"))
    }

    @Test
    fun pureAgentRoutesImageAndVideoAutomatically() = runTest {
        val api = FakeCloudApi().apply {
            agentEventsToEmit =
                listOf(
                    CloudAgentEvent.ToolCall("vid1", "generate_video", "Generating video"),
                    CloudAgentEvent.Artifact(
                        CloudAttachment(kind = "video", name = "clip.mp4", mimeType = "video/mp4", assetId = "v1", assetUrl = "https://api.example.com/v1", status = "succeeded"),
                    ),
                    CloudAgentEvent.ToolResult("vid1", "generate_video", ok = true, summary = "Video generated", error = ""),
                    CloudAgentEvent.Text("已生成视频。"),
                    CloudAgentEvent.Done("stop"),
                )
        }
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        // Text model stays in pure Agent mode and can emit video artifacts directly.
        store.selectModel("gpt-4o-mini")
        store.sendMessage("帮我生成一段小狗奔跑的视频")
        runCurrent()
        advanceUntilIdle()
        assertEquals(CloudAgentMode.Agent, api.lastAgentMode)
        assertEquals("video", store.state.value.messages.last().attachments.first().kind)

        // Dedicated video model auto-routes to Video mode without any button toggle.
        store.selectModel("sora-2")
        store.sendMessage("海浪拍打沙滩")
        runCurrent()
        advanceUntilIdle()
        assertEquals(CloudAgentMode.Video, api.lastAgentMode)
    }

    @Test
    fun defaultModelsPersistAndNewConversationRestoresDefaultText() = runTest {
        val settings = MapSettings()
        val api = FakeCloudApi()
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = settings, api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        store.setDefaultTextModel("gpt-4o-mini")
        store.setDefaultImageModel("flux-1")
        store.setDefaultVideoModel("sora-2")
        assertEquals("gpt-4o-mini", store.state.value.defaultTextModelId)
        assertEquals("flux-1", store.state.value.mediaOptions.imageModel)
        assertEquals("sora-2", store.state.value.mediaOptions.videoModel)

        // Switching chat text model temporarily should NOT overwrite defaultTextModelId.
        store.selectModel("claude-3-5-sonnet")
        assertEquals("claude-3-5-sonnet", store.state.value.selectedModelId)
        assertEquals("gpt-4o-mini", store.state.value.defaultTextModelId)

        // Starting a new conversation restores defaultTextModelId.
        store.newConversation()
        assertEquals("gpt-4o-mini", store.state.value.selectedModelId)

        // Reloading store preserves all three defaults.
        val reloaded = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = settings, api = api, scope = this)
        assertEquals("gpt-4o-mini", reloaded.state.value.defaultTextModelId)
        assertEquals("flux-1", reloaded.state.value.mediaOptions.imageModel)
        assertEquals("sora-2", reloaded.state.value.mediaOptions.videoModel)
    }

    @Test
    fun modelCatalogGrouperOrganizesByVendorAndFilters() {
        val models =
            listOf(
                CloudModelOption(id = "1", modelId = "minimax-h3-fast", name = "MiniMax Fast", category = "video"),
                CloudModelOption(id = "2", modelId = "minimax-h3-quality", name = "MiniMax Quality", category = "video"),
                CloudModelOption(id = "3", modelId = "seedance2.5-yx-count", name = "Seedance 2.5", category = "video"),
                CloudModelOption(id = "4", modelId = "custom-video-x", name = "Custom X", category = "video"),
                CloudModelOption(id = "5", modelId = "kling4.5-w", name = "Kling 4.5", vendor = "kling", category = "video"),
            )
        val groups = CloudModelCatalogGrouper.groupByVendor(models, query = "", otherVendorLabel = "其他")
        assertEquals(listOf("ByteDance", "Kling", "MiniMax", "其他"), groups.map { it.vendor })
        assertEquals(2, groups.first { it.vendor == "MiniMax" }.models.size)

        val filtered = CloudModelCatalogGrouper.groupByVendor(models, query = "minimax", otherVendorLabel = "其他")
        assertEquals(listOf("MiniMax"), filtered.map { it.vendor })
        assertEquals(2, filtered.first().models.size)
    }

    @Test
    fun assetCacheKeyNormalizesRotatingTickets() {
        val u1 = "https://api.moulimouli.com/api/v1/cloud-assets/casset_abc123/content?ticket=tok1.sig1"
        val u2 = "https://api.moulimouli.com/api/v1/cloud-assets/casset_abc123/content?ticket=tok2.sig2"
        assertEquals("casset_abc123", CloudAssetCacheKey.fromUrl(u1))
        assertEquals(CloudAssetCacheKey.fromUrl(u1), CloudAssetCacheKey.fromUrl(u2))
    }

    @Test
    fun downloadAssetBytesCachesInMemoryAndDisk() = runTest {
        val tmpDir = kotlin.io.path.createTempDirectory("cloud-asset-cache-test").toFile()
        try {
            val api = FakeCloudApi().apply { downloadPayload = byteArrayOf(1, 2, 3, 4, 5) }
            val u1 = "https://api.moulimouli.com/api/v1/cloud-assets/casset_img_1/content?ticket=t1"
            val u2 = "https://api.moulimouli.com/api/v1/cloud-assets/casset_img_1/content?ticket=t2"

            val store1 =
                CloudChatStore(
                    secrets = SettingsSecretStore(MapSettings()),
                    settings = MapSettings(),
                    api = api,
                    scope = this,
                    assetCacheDir = tmpDir,
                )
            val first = store1.downloadAssetBytes(u1)
            val second = store1.downloadAssetBytes(u2)
            assertEquals(listOf<Byte>(1, 2, 3, 4, 5), first.toList())
            assertEquals(listOf<Byte>(1, 2, 3, 4, 5), second.toList())
            assertEquals(1, api.downloadCalls)

            // New store instance reads from disk cache without hitting the network.
            val store2 =
                CloudChatStore(
                    secrets = SettingsSecretStore(MapSettings()),
                    settings = MapSettings(),
                    api = api,
                    scope = this,
                    assetCacheDir = tmpDir,
                )
            val fromDisk = store2.downloadAssetBytes(u2)
            assertEquals(listOf<Byte>(1, 2, 3, 4, 5), fromDisk.toList())
            assertEquals(1, api.downloadCalls)

            // forceRefresh bypasses both memory and disk caches.
            api.downloadPayload = byteArrayOf(9, 8, 7)
            val refreshed = store2.downloadAssetBytes(u2, forceRefresh = true)
            assertEquals(listOf<Byte>(9, 8, 7), refreshed.toList())
            assertEquals(2, api.downloadCalls)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun switchingConversationKeepsBackgroundRunAliveAndPersists() = runTest {
        val gateA = kotlinx.coroutines.CompletableDeferred<Unit>()
        val api = FakeCloudApi()
        api.agentStreamHandler = { convId, _, _, onEvent ->
            if (convId == "conv-1") {
                onEvent(
                    CloudAgentEvent.Artifact(
                        CloudAttachment(kind = "video", name = "generated.mp4", mimeType = "video/mp4", taskId = "vt_bg_1", status = "running"),
                    ),
                )
                gateA.await()
                onEvent(
                    CloudAgentEvent.Artifact(
                        CloudAttachment(kind = "video", name = "generated.mp4", mimeType = "video/mp4", assetId = "v_bg_1", assetUrl = "https://api.example.com/v_bg_1", taskId = "vt_bg_1", status = "succeeded"),
                    ),
                )
                onEvent(CloudAgentEvent.Text("视频已完成"))
                onEvent(CloudAgentEvent.Done("stop"))
            } else {
                onEvent(CloudAgentEvent.Text("B 回复"))
                onEvent(CloudAgentEvent.Done("stop"))
            }
        }
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        // Start long-running video generation in Conversation A (conv-1)
        store.sendMessage("用 minimax 生成视频")
        runCurrent()
        assertEquals("conv-1", store.state.value.activeConversationId)
        assertTrue(store.state.value.streaming)
        assertTrue(api.lastUserMessageId.isNotBlank())
        assertTrue(api.lastAssistantMessageId.isNotBlank())

        // Start a new conversation (B) and send a message while A is still running!
        store.newConversation()
        assertTrue(!store.state.value.streaming)
        store.sendMessage("你好 B")
        runCurrent()
        assertEquals("conv-2", store.state.value.activeConversationId)
        assertEquals("B 回复", store.state.value.messages.last().content)

        // Switch back to A before A finishes: live progress is still visible and streaming is true!
        store.selectConversation("conv-1")
        assertTrue(store.state.value.streaming)
        assertEquals("vt_bg_1", store.state.value.messages.last().attachments.first().taskId)

        // Let A complete and confirm succeeded video persists in A.
        gateA.complete(Unit)
        runCurrent()
        advanceUntilIdle()
        assertTrue(!store.state.value.streaming)
        assertEquals("succeeded", store.state.value.messages.last().attachments.first().status)
        assertEquals("视频已完成", store.state.value.messages.last().content)
    }

    @Test
    fun refreshesAndDeletesCloudResources() = runTest {
        val api = FakeCloudApi()
        api.storedResources +=
            CloudResourceAsset(
                id = "casset_1",
                conversationId = "conv-1",
                conversationTitle = "Design",
                kind = "image",
                category = "image",
                name = "hero.png",
                mimeType = "image/png",
                sizeBytes = 1024L,
                assetUrl = "https://api.example.com/api/v1/cloud-assets/casset_1/content",
                createdAt = 1000L,
                deletable = true,
            )
        val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = this)
        store.login("alice", "Pass123456!")
        runCurrent()
        advanceUntilIdle()

        store.refreshCloudResources()
        runCurrent()
        advanceUntilIdle()
        assertEquals(1, store.state.value.cloudResources.size)
        assertEquals("hero.png", store.state.value.cloudResources.first().name)

        val deleted = store.deleteCloudResource("casset_1")
        assertTrue(deleted)
        assertEquals(listOf("casset_1"), api.deletedResourceIds)
        assertTrue(store.state.value.cloudResources.isEmpty())
    }
}
