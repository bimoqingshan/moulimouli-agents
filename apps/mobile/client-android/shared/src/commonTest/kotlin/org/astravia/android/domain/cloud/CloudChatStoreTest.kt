package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.pairing.SettingsSecretStore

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

    override suspend fun logout(serverUrl: String, accessToken: String, refreshToken: String?) = Unit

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

    override suspend fun fetchModels(serverUrl: String, accessToken: String): List<CloudModelOption> =
        listOf(
            CloudModelOption(id = "gpt-4o-mini", modelId = "gpt-4o-mini", name = "GPT-4o mini"),
            CloudModelOption(id = "flux-1", modelId = "flux-1", name = "Flux", category = "image", mediaModes = listOf("text-to-image", "image-to-image")),
            CloudModelOption(id = "sora-2", modelId = "sora-2", name = "Sora 2", category = "video", mediaModes = listOf("text-to-video", "image-to-video")),
        )

    override suspend fun fetchMarketSkills(serverUrl: String, accessToken: String): List<CloudMarketSkill> =
        listOf(CloudMarketSkill(slug = "reviewer", name = "Reviewer", description = "Review code", prompt = "Review concisely."))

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
    var simulateAgent404: Boolean = false
    var agentEventsToEmit: List<CloudAgentEvent> = emptyList()

    override suspend fun listConversations(serverUrl: String, accessToken: String, query: String): List<CloudConversationSummary> =
        if (query.isBlank()) {
            createdConversations.toList()
        } else {
            createdConversations.filter { it.title.contains(query, ignoreCase = true) }
        }

    override suspend fun createConversation(serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String): CloudConversationSummary =
        CloudConversationSummary(id = "conv-1", title = title, model = model).also { createdConversations += it }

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
        onEvent: (CloudAgentEvent) -> Unit,
    ) {
        lastSystemPrompt = systemPrompt
        lastReasoningEffort = reasoningEffort
        lastAgentMode = mode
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

    override suspend fun downloadBytes(url: String): ByteArray = ByteArray(0)
}

@OptIn(ExperimentalCoroutinesApi::class)
class CloudChatStoreTest {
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
        assertEquals(firstUserId, api.lastTruncatedFromId)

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
}
