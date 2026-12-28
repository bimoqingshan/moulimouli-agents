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
	var lastTruncatedFromId: String?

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
			CloudModelOption(id: "flux-1", modelId: "flux-1", name: "Flux", category: "image"),
		]
	}

	func fetchMarketSkills(serverUrl: String, accessToken: String) async throws -> [CloudMarketSkill] {
		[CloudMarketSkill(slug: "reviewer", name: "Reviewer", description: "Review code", prompt: "Review concisely.")]
	}

	func generateImage(serverUrl: String, accessToken: String, model: String, prompt: String) async throws -> CloudAttachment {
		CloudAttachment(kind: "image", name: "generated.png", mimeType: "image/png", dataUrl: "data:image/png;base64,AA==")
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
}
