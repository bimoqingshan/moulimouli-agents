import Foundation
import Testing
@testable import AstraviaKit

@MainActor
private final class FakeCloudAPI: CloudAPI {
	var failFirstFetchMe = false
	var refreshCount = 0
	var appended: [CloudMessage] = []
	var created: [CloudConversationSummary] = []
	var lastSystemPrompt = ""
	var lastReasoningEffort: CloudReasoningEffort = .auto
	var lastAgentMode: CloudAgentMode?
	var lastTruncatedFromId: String?
	var simulateAgent404 = false
	var agentEventsToEmit: [CloudAgentEvent] = []
	var pollSequence: [CloudMediaTaskPollResult] = []
	private var pollIdx = 0

	func setFailFirstFetchMe(_ value: Bool) { failFirstFetchMe = value }
	func getRefreshCount() -> Int { refreshCount }
	func getAppendedCount() -> Int { appended.count }

	func login(serverUrl: String, username: String, password: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		.authenticated(accessToken: "a1", refreshToken: "r1")
	}

	func login2FA(serverUrl: String, challenge: String, code: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		.authenticated(accessToken: "a2fa", refreshToken: "r2fa")
	}

	func register(serverUrl: String, username: String, password: String, nickname: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		.authenticated(accessToken: "areg", refreshToken: "rreg")
	}

	func refresh(serverUrl: String, refreshToken: String) async throws -> (accessToken: String, refreshToken: String) {
		refreshCount += 1
		return ("arefreshed", "r2")
	}

	func exchangeOAuthCode(serverUrl: String, code: String, codeVerifier: String) async throws -> (accessToken: String, refreshToken: String) {
		("oauth-access", "oauth-refresh")
	}

	func createWebHandoffUrl(serverUrl: String, accessToken: String, next: String) async throws -> String {
		"\(serverUrl)/auth/handoff?next=\(next)#token=test"
	}

	func logout(serverUrl: String, accessToken: String, refreshToken: String?) async {}

	func fetchMe(serverUrl: String, accessToken: String) async throws -> CloudUser {
		if failFirstFetchMe && accessToken == "a1" {
			failFirstFetchMe = false
			throw CloudAPIError(statusCode: 401, code: 40100, message: "expired")
		}
		return CloudUser(id: 1, username: "alice", nickname: "Alice")
	}

	func updateProfile(serverUrl: String, accessToken: String, nickname: String) async throws -> CloudUser {
		CloudUser(id: 1, username: "alice", nickname: nickname)
	}

	func changePassword(serverUrl: String, accessToken: String, oldPassword: String, newPassword: String) async throws {}

	func redeemCode(serverUrl: String, accessToken: String, code: String) async throws -> CloudRedeemResult {
		CloudRedeemResult(quotaTokens: 5000, budgetCost: 0.01)
	}

	func fetchUsageSeries(serverUrl: String, accessToken: String, days: Int) async throws -> CloudUsageSeries {
		CloudUsageSeries(points: [CloudUsagePoint(date: "2026-12-28", credits: 1.25, tokens: 1200, requests: 4)], totalCredits: 1.25, totalTokens: 1200, totalRequests: 4)
	}

	func fetchAnnouncements(serverUrl: String, accessToken: String) async throws -> [CloudAnnouncement] { [] }

	func markAnnouncementRead(serverUrl: String, accessToken: String, announcementId: String) async throws {}

	func fetchSubscription(serverUrl: String, accessToken: String) async throws -> CloudSubscription {
		CloudSubscription(active: true, goEnabled: true, tierName: "Pro")
	}

	func fetchModels(serverUrl: String, accessToken: String) async throws -> [CloudModelOption] {
		[
			CloudModelOption(id: "gpt-4o-mini", modelId: "gpt-4o-mini", name: "GPT-4o mini"),
			CloudModelOption(id: "flux-1", modelId: "flux-1", name: "Flux", category: "image", mediaModes: ["text-to-image", "image-to-image"]),
			CloudModelOption(id: "sora-2", modelId: "sora-2", name: "Sora 2", category: "video", mediaModes: ["text-to-video", "image-to-video"]),
		]
	}

	func fetchMarketSkills(serverUrl: String, accessToken: String) async throws -> [CloudMarketSkill] {
		[CloudMarketSkill(slug: "reviewer", name: "Reviewer", description: "Review code", prompt: "Review concisely.")]
	}

	var lastGeneratedImageModel = ""
	var lastGeneratedImageRatio = ""

	func generateImage(serverUrl: String, accessToken: String, model: String, prompt: String, aspectRatio: String) async throws -> CloudAttachment {
		lastGeneratedImageModel = model
		lastGeneratedImageRatio = aspectRatio
		return CloudAttachment(kind: "image", name: "generated.png", mimeType: "image/png", dataUrl: "data:image/png;base64,AA==")
	}

	func listConversations(serverUrl: String, accessToken: String) async throws -> [CloudConversationSummary] { created }

	func createConversation(serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String) async throws -> CloudConversationSummary {
		let c = CloudConversationSummary(id: "c1", title: title, model: model)
		created.append(c)
		return c
	}

	func getConversation(serverUrl: String, accessToken: String, conversationId: String) async throws -> (CloudConversationSummary, [CloudMessage]) {
		(created.first!, appended)
	}

	func updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, systemPrompt: String?, pinned: Bool?) async throws -> CloudConversationSummary {
		var c = created.first!
		if let title { c.title = title }
		if let model { c.model = model }
		if let systemPrompt { c.systemPrompt = systemPrompt }
		if let pinned { c.pinned = pinned }
		return c
	}

	func deleteConversation(serverUrl: String, accessToken: String, conversationId: String) async throws {
		created.removeAll { $0.id == conversationId }
	}

	func appendMessages(serverUrl: String, accessToken: String, conversationId: String, messages: [CloudMessage]) async throws -> (CloudConversationSummary, [CloudMessage]) {
		appended.append(contentsOf: messages)
		var c = created.first!
		c.messageCount = appended.count
		return (c, messages)
	}

	func truncateConversation(serverUrl: String, accessToken: String, conversationId: String, fromMessageId: String) async throws -> CloudConversationSummary {
		lastTruncatedFromId = fromMessageId
		if let idx = appended.firstIndex(where: { $0.id == fromMessageId }) {
			appended.removeSubrange(idx...)
		}
		var c = created.first!
		c.messageCount = appended.count
		return c
	}

	func listOnlineDesktops(serverUrl: String, accessToken: String) async throws -> [CloudOnlineDesktop] { [] }

	func requestDesktopPair(serverUrl: String, accessToken: String, targetDeviceId: String, mobileDeviceId: String, mobileDeviceName: String, mobileIdentityKey: String) async throws -> CloudPairRequestState {
		CloudPairRequestState(requestId: "prq-1", targetDeviceId: targetDeviceId, status: "pending")
	}

	func pollDesktopPairRequest(serverUrl: String, accessToken: String, requestId: String) async throws -> CloudPairRequestState {
		CloudPairRequestState(requestId: requestId, targetDeviceId: "mac-1", status: "approved", inviteUri: "astravia://pair?v=2")
	}

	func streamChatCompletion(
		serverUrl: String,
		accessToken: String,
		model: String,
		messages: [CloudMessage],
		systemPrompt: String,
		reasoningEffort: CloudReasoningEffort,
		onDelta: @MainActor (String) -> Void,
		onReasoningDelta: @MainActor (String) -> Void
	) async throws {
		lastSystemPrompt = systemPrompt
		lastReasoningEffort = reasoningEffort
		onReasoningDelta("think")
		onDelta("Hello ")
		onDelta("iOS")
	}

	func streamCloudAgentRun(
		serverUrl: String,
		accessToken: String,
		conversationId: String?,
		model: String,
		mode: CloudAgentMode,
		messages: [CloudMessage],
		systemPrompt: String,
		reasoningEffort: CloudReasoningEffort,
		webSearchEnabled: Bool,
		mediaOptions: CloudMediaOptions,
		onEvent: @MainActor (CloudAgentEvent) -> Void
	) async throws {
		lastSystemPrompt = systemPrompt
		lastReasoningEffort = reasoningEffort
		lastAgentMode = mode
		if simulateAgent404 {
			throw CloudAPIError(statusCode: 404, code: 40400, message: "not found")
		}
		if !agentEventsToEmit.isEmpty {
			for ev in agentEventsToEmit { onEvent(ev) }
			return
		}
		if mode == .image {
			onEvent(.toolCall(id: "tc-img", name: "generate_image", label: "Generating image"))
			onEvent(.artifact(CloudAttachment(kind: "image", name: "generated.png", mimeType: "image/png", assetId: "a1", assetUrl: "https://api.example.com/api/v1/cloud-assets/a1/content?ticket=t", status: "succeeded")))
			onEvent(.toolResult(id: "tc-img", name: "generate_image", ok: true, summary: "Done", error: ""))
			onEvent(.done(finishReason: "stop"))
			return
		}
		onEvent(.thinking("think"))
		onEvent(.text("Hello "))
		onEvent(.text("iOS"))
		onEvent(.done(finishReason: "stop"))
	}

	func pollMediaTask(
		serverUrl: String,
		accessToken: String,
		taskId: String,
		protocolName: String,
		conversationId: String?
	) async throws -> CloudMediaTaskPollResult {
		if pollSequence.isEmpty {
			return CloudMediaTaskPollResult(status: "succeeded", progress: 1.0, attachment: CloudAttachment(kind: "video", name: "out.mp4", mimeType: "video/mp4", assetId: "v1", assetUrl: "https://api.example.com/api/v1/cloud-assets/v1/content?ticket=t", taskId: taskId, protocolName: protocolName, status: "succeeded"))
		}
		let item = pollSequence[min(pollIdx, pollSequence.count - 1)]
		pollIdx += 1
		return item
	}
}

@Suite("CloudChat")
struct CloudChatTests {
	@Test func sseParserExtractsDeltasAndDone() {
		let r = CloudSseParser.parseOpenAiSseDataLine(#"data: {"choices":[{"delta":{"reasoning_content":"step 1"}}]}"#)
		#expect(r == CloudStreamChunk(reasoningDelta: "step 1"))
		let c = CloudSseParser.parseOpenAiSseDataLine(#"data: {"choices":[{"delta":{"content":"Hi"}}]}"#)
		#expect(c == CloudStreamChunk(contentDelta: "Hi"))
		let done = CloudSseParser.parseOpenAiSseDataLine("data: [DONE]")
		#expect(done == CloudStreamChunk(done: true))
		#expect(CloudSseParser.parseOpenAiSseDataLine("") == nil)
		#expect(CloudSseParser.parseOpenAiSseDataLine(": ping") == nil)
		#expect(CloudSseParser.parseOpenAiSseDataLine("data: {bad") == nil)
	}

	@MainActor
	private func waitUntil(timeoutMs: Int = 1_000, _ condition: @MainActor () -> Bool) async {
		var elapsed = 0
		while !condition() && elapsed < timeoutMs {
			try? await Task.sleep(for: .milliseconds(10))
			elapsed += 10
		}
	}

	@Test func loginStreamAndSignOut() async throws {
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.selectedModelId == "gpt-4o-mini" }
		#expect(model.authenticated)
		#expect(model.selectedModelId == "gpt-4o-mini")

		model.sendMessage("Hi")
		await waitUntil { !model.streaming && api.getAppendedCount() == 2 }
		#expect(model.messages.count == 2)
		#expect(model.messages.last?.content == "Hello iOS")
		#expect(model.messages.last?.reasoning == "think")
		#expect(api.getAppendedCount() == 2)

		model.signOut()
		#expect(!model.authenticated)
	}

	@Test func refreshesTokenOn401() async {
		let secrets = MemoryKeyValueStore()
		secrets.set(CloudChatModel.accessTokenKey, "a1")
		secrets.set(CloudChatModel.refreshTokenKey, "r1")
		let api = FakeCloudAPI()
		api.setFailFirstFetchMe(true)
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: secrets, api: api)
		model.start()
		await waitUntil { model.authenticated && api.getRefreshCount() == 1 }
		#expect(api.getRefreshCount() == 1)
		#expect(model.authenticated)
		#expect(secrets.get(CloudChatModel.accessTokenKey) == "arefreshed")
	}

	@Test func unpairedComputerModeDoesNotPersistAndFallsBackOnStartup() async throws {
		let settings = MemoryKeyValueStore()
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.authenticated }

		model.setMode(.computer, persist: false)
		#expect(model.mode == .computer)
		#expect(settings.get(CloudChatModel.appModeKey) == nil)

		model.ensureValidStartupMode(paired: false)
		#expect(model.mode == .cloud)

		settings.set(CloudChatModel.appModeKey, AppMode.computer.rawValue)
		let relaunched = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		_ = try await relaunched.login(username: "alice", password: "secret")
		relaunched.ensureValidStartupMode(paired: false)
		#expect(relaunched.mode == .cloud)
	}

	@Test func browserOAuthValidatesStateAndExchangesCode() async throws {
		let api = FakeCloudAPI()
		let secrets = MemoryKeyValueStore()
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: secrets, api: api)
		let authURL = model.startBrowserOAuth(serverUrl: "https://api.moulimouli.com")
		let items = URLComponents(url: authURL, resolvingAgainstBaseURL: false)?.queryItems ?? []
		#expect(items.first(where: { $0.name == "client" })?.value == "mobile")
		#expect(items.first(where: { $0.name == "state" }) == nil)

		let bad = try await model.completeBrowserOAuth(callbackURL: URL(string: "astravia://oauth/callback?code=c1&state=bad")!)
		#expect(!bad)

		let authURL2 = model.startBrowserOAuth(serverUrl: "https://api.moulimouli.com")
		let redirectRaw = URLComponents(url: authURL2, resolvingAgainstBaseURL: false)?.queryItems?.first(where: { $0.name == "client_redirect" })?.value ?? ""
		let state = URLComponents(string: redirectRaw)?.queryItems?.first(where: { $0.name == "state" })?.value ?? ""
		let ok = try await model.completeBrowserOAuth(callbackURL: URL(string: "astravia://oauth/callback?code=c2&state=\(state)")!)
		await waitUntil { model.authenticated }
		#expect(ok)
		#expect(model.authenticated)
		#expect(secrets.get(CloudChatModel.accessTokenKey) == "oauth-access")
	}

	@Test func accountActionsAndAgentPreferencesPersist() async throws {
		let settings = MemoryKeyValueStore()
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.authenticated }

		let updated = try await model.updateNickname("Alice iOS")
		#expect(updated.displayName == "Alice iOS")
		let redeemed = try await model.redeemCode("MM-IOS")
		#expect(redeemed.quotaTokens == 5000)

		model.refreshUsage(days: 7)
		await waitUntil { model.usageSeries != nil }
		#expect(model.usageSeries?.totalRequests == 4)

		model.setDefaultSystemPrompt("Be crisp.")
		model.setReasoningEffort(.high)
		model.setAutoExpandThinking(true)

		let reloaded = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		#expect(reloaded.defaultSystemPrompt == "Be crisp.")
		#expect(reloaded.reasoningEffort == .high)
		#expect(reloaded.autoExpandThinking)
	}

	@Test func multimodalSendRegenerateAndExportWork() async throws {
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.selectedModelId == "gpt-4o-mini" }

		model.setDefaultSystemPrompt("Sys iOS")
		model.setReasoningEffort(.medium)
		let att = CloudAttachment(kind: "image", name: "pic.jpg", mimeType: "image/jpeg", dataUrl: "data:image/jpeg;base64,AA==")
		model.sendMessage("Check", attachments: [att])
		await waitUntil { !model.streaming && api.getAppendedCount() == 2 }

		#expect(api.lastSystemPrompt == "Sys iOS")
		#expect(api.lastReasoningEffort == .medium)
		#expect(model.messages.first?.attachments.count == 1)

		let userId = model.messages.first!.id
		let assistantId = model.messages.last!.id
		model.regenerateFrom(assistantId)
		await waitUntil { api.lastTruncatedFromId == userId && !model.streaming }
		#expect(api.lastTruncatedFromId == userId)

		let md = model.exportConversationMarkdown()
		#expect(md.contains("## User"))
		#expect(md.contains("pic.jpg"))
		#expect(md.contains("Hello iOS"))
	}

	@Test func cachesConversationsPersistsDraftAndGeneratesImages() async throws {
		let settings = MemoryKeyValueStore()
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.selectedModelId == "gpt-4o-mini" && !model.marketSkills.isEmpty }

		model.setDraftText("ios draft")
		model.selectModel("flux-1")
		model.sendMessage("a cute cat")
		await waitUntil { !model.streaming && api.getAppendedCount() == 2 }
		#expect(model.messages.last?.attachments.first?.kind == "image")

		let reloaded = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		#expect(reloaded.draftText == "ios draft")
		#expect(reloaded.conversations.count == 1)
	}

	@Test func currencyFormattingMatchesCnyWalletDisplay() {
		let cny = CloudCurrencyConfig(displayType: "CNY", symbol: "¥", quotaPerUnit: 500_000, usdExchangeRate: 7)
		#expect(cny.formatQuota(6_309_784) == "¥88.34")
		#expect(cny.formatQuota(118_787) == "¥1.66")
		#expect(cny.formatQuota(6_428_571) == "¥90.00")
		#expect(cny.formatUsdCost(0.237574) == "¥1.66")

		let usd = CloudCurrencyConfig(displayType: "USD", symbol: "$", quotaPerUnit: 500_000, usdExchangeRate: 1)
		#expect(usd.formatQuota(5_000_000) == "$10.00")

		let tokens = CloudCurrencyConfig(displayType: "TOKENS", symbol: "", quotaPerUnit: 500_000, usdExchangeRate: 1)
		#expect(tokens.formatQuota(6_309_784) == "6309784")
	}

	@Test func parsesCloudAgentSseEvents() {
		let ev1 = CloudSseParser.parseCloudAgentSseEvent(eventName: "thinking", dataLine: #"data: {"delta":"plan"}"#)
		#expect(ev1 == .thinking("plan"))
		let ev2 = CloudSseParser.parseCloudAgentSseEvent(eventName: "tool_progress", dataLine: #"data: {"id":"t1","name":"generate_video","status":"running","progress":0.5,"task_id":"vt1","detail":"rendering"}"#)
		#expect(ev2 == .toolProgress(id: "t1", name: "generate_video", status: "running", progress: 0.5, taskId: "vt1", detail: "rendering"))
		let ev3 = CloudSseParser.parseCloudAgentSseEvent(eventName: "artifact", dataLine: #"data: {"kind":"pptx","name":"presentation.pptx","mime_type":"application/vnd.openxmlformats-officedocument.presentationml.presentation","asset_id":"s1","preview_asset_id":"p1","preview_url":"https://api.example.com/p1","title":"Q4 Deck","status":"succeeded","page_count":8,"size_bytes":42000}"#)
		if case let .artifact(att) = ev3 {
			#expect(att.kind == "pptx")
			#expect(att.assetId == "s1")
			#expect(att.previewAssetId == "p1")
			#expect(att.pageCount == 8)
			#expect(att.sizeBytes == 42000)
			#expect(att.title == "Q4 Deck")
		} else {
			Issue.record("expected artifact event")
		}
	}

	@Test func agentModeMergesToolsArtifactsAndFallsBackOn404() async throws {
		let api = FakeCloudAPI()
		api.agentEventsToEmit = [
			.toolCall(id: "c1", name: "web_search", label: "Searching"),
			.toolResult(id: "c1", name: "web_search", ok: true, summary: "5 results", error: ""),
			.artifact(CloudAttachment(kind: "slides", name: "deck.html", mimeType: "text/html", textContent: "<html></html>", assetId: "s1", title: "Demo", status: "succeeded")),
			.text("Created your slides."),
			.done(finishReason: "stop"),
		]
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.videoModels.count == 1 }
		#expect(model.videoModels.first?.modelId == "sora-2")

		model.setAgentMode(.slides)
		model.sendMessage("Make a deck")
		await waitUntil { !model.streaming && api.getAppendedCount() == 2 }
		#expect(model.messages.last?.toolCalls.first?.status == "succeeded")
		#expect(model.messages.last?.attachments.first?.kind == "slides")

		// 404 fallback to legacy streamChatCompletion
		api.agentEventsToEmit = []
		api.simulateAgent404 = true
		model.setAgentMode(.agent)
		model.sendMessage("Legacy hello")
		await waitUntil { !model.streaming && api.getAppendedCount() == 4 }
		#expect(model.messages.last?.content == "Hello iOS")
	}

	@Test func oauthPkceNormalizesInvalidServerUrlWithoutCrashing() async throws {
		#expect(CloudOAuthPKCE.normalizeServerURL("api.moulimouli.com/") == "https://api.moulimouli.com")
		#expect(CloudOAuthPKCE.normalizeServerURL("   ") == defaultCloudServerUrl)
		#expect(CloudOAuthPKCE.normalizeServerURL("not a valid url ://") == defaultCloudServerUrl)

		let schemeLess = CloudOAuthPKCE.createAuthorizeSession(
			serverUrl: "api.moulimouli.com/",
			clientVersion: "1.0.0",
			deviceId: "ios-1",
			deviceName: "iPhone",
			nowMs: 1_000
		)
		#expect(schemeLess.session.serverUrl == "https://api.moulimouli.com")
		#expect(schemeLess.authorizeURL.scheme == "https")

		let invalid = CloudOAuthPKCE.createAuthorizeSession(
			serverUrl: "ftp://invalid host with spaces",
			clientVersion: "1.0.0",
			deviceId: "ios-1",
			deviceName: "iPhone",
			nowMs: 1_000
		)
		#expect(invalid.session.serverUrl == defaultCloudServerUrl)
		#expect(invalid.authorizeURL.path == "/auth/deep-link")

		let api = FakeCloudAPI()
		let failingSecrets = FailingKeyValueStore()
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: failingSecrets, api: api)
		let authURL = model.startBrowserOAuth(serverUrl: "api.moulimouli.com/")
		let redirectRaw = URLComponents(url: authURL, resolvingAgainstBaseURL: false)?.queryItems?.first(where: { $0.name == "client_redirect" })?.value
		let state = redirectRaw.flatMap { URLComponents(string: $0)?.queryItems?.first(where: { $0.name == "state" })?.value } ?? ""
		let callback = try #require(URL(string: "astravia://oauth/callback?code=ios-dup&state=\(state)"))

		let first = try await model.completeBrowserOAuth(callbackURL: callback)
		#expect(first == true)
		#expect(model.authenticated == true)

		let second = try await model.completeBrowserOAuth(callbackURL: callback)
		#expect(second == true)
		#expect(model.authenticated == true)
	}

	@Test func conversationalAgentGeneratesImageAndParsesAsyncReceipt() async throws {
		let queued = try JSONValue.parse(Data(#"{"id":"img_1","object":"image","status":"queued","progress":0}"#.utf8))
		#expect(CloudImageAsyncProtocol.parseResponse(queued, baseUrl: "https://api.moulimouli.com") == .pending(taskId: "img_1", status: "queued"))

		let failed = try JSONValue.parse(Data(#"{"id":"img_1","status":"failed","error":{"message":"blocked"}}"#.utf8))
		#expect(CloudImageAsyncProtocol.parseResponse(failed, baseUrl: "https://api.moulimouli.com") == .failed("blocked"))

		let done = try JSONValue.parse(Data(#"{"id":"img_1","status":"completed","data":[{"index":0,"url":"/v1/images/img_1/content?index=0"}]}"#.utf8))
		if case let .ready(att)? = CloudImageAsyncProtocol.parseResponse(done, baseUrl: "https://api.moulimouli.com") {
			#expect(att.dataUrl == "https://api.moulimouli.com/llm/v1/images/img_1/content?index=0")
		} else {
			Issue.record("expected ready attachment")
		}

		let api = FakeCloudAPI()
		api.agentEventsToEmit = [
			.toolCall(id: "img1", name: "generate_image", label: "Generating image"),
			.artifact(CloudAttachment(kind: "image", name: "generated.png", mimeType: "image/png", assetId: "a1", assetUrl: "https://api.example.com/a1", status: "succeeded")),
			.toolResult(id: "img1", name: "generate_image", ok: true, summary: "Image generated", error: ""),
			.text("已生成"),
			.done(finishReason: "stop"),
		]
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.imageModels.count == 1 }
		#expect(model.agentMode == .agent)
		model.sendMessage("画一只动漫狗狗")
		await waitUntil { !model.streaming && api.getAppendedCount() == 2 }
		#expect(model.messages.last?.attachments.first?.kind == "image")

		// 404 fallback uses imageModels and forwards aspectRatio
		api.agentEventsToEmit = []
		api.simulateAgent404 = true
		var opts = model.mediaOptions
		opts.imageModel = ""
		opts.aspectRatio = "9:16"
		model.setMediaOptions(opts)
		model.setAgentMode(.image)
		model.sendMessage("狗狗动漫")
		await waitUntil { !model.streaming && api.getAppendedCount() == 4 }
		#expect(api.lastGeneratedImageModel == "flux-1")
		#expect(api.lastGeneratedImageRatio == "9:16")

		// Reset to pure Agent mode: text model stays .agent for video generation; dedicated video model auto-routes .video.
		api.simulateAgent404 = false
		api.agentEventsToEmit = [
			.toolCall(id: "vid1", name: "generate_video", label: "Generating video"),
			.artifact(CloudAttachment(kind: "video", name: "clip.mp4", mimeType: "video/mp4", assetId: "v1", assetUrl: "https://api.example.com/v1", status: "succeeded")),
			.toolResult(id: "vid1", name: "generate_video", ok: true, summary: "Video generated", error: ""),
			.text("已生成视频"),
			.done(finishReason: "stop"),
		]
		model.setAgentMode(.agent)
		model.selectModel("gpt-4o-mini")
		model.sendMessage("帮我生成一段小狗奔跑的视频")
		await waitUntil { !model.streaming && api.getAppendedCount() == 6 }
		#expect(api.lastAgentMode == .agent)
		#expect(model.messages.last?.attachments.first?.kind == "video")

		model.selectModel("sora-2")
		model.sendMessage("海浪拍打沙滩")
		await waitUntil { !model.streaming && api.getAppendedCount() == 8 }
		#expect(api.lastAgentMode == .video)
	}
}

private final class FailingKeyValueStore: KeyValueStore {
	func get(_ key: String) -> String? { nil }
	func set(_ key: String, _ value: String) {}
	func remove(_ key: String) {}
}
