import Foundation
import Testing
@testable import AstraviaKit

@MainActor
private final class FakeCloudAPI: CloudAPI {
	var failFirstFetchMe = false
	var refreshCount = 0
	var appended: [CloudMessage] = []
	var created: [CloudConversationSummary] = []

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

	func logout(serverUrl: String, accessToken: String, refreshToken: String?) async {}

	func fetchMe(serverUrl: String, accessToken: String) async throws -> CloudUser {
		if failFirstFetchMe && accessToken == "a1" {
			failFirstFetchMe = false
			throw CloudAPIError(statusCode: 401, code: 40100, message: "expired")
		}
		return CloudUser(id: 1, username: "alice", nickname: "Alice")
	}

	func fetchSubscription(serverUrl: String, accessToken: String) async throws -> CloudSubscription {
		CloudSubscription(active: true, goEnabled: true, tierName: "Pro")
	}

	func fetchModels(serverUrl: String, accessToken: String) async throws -> [CloudModelOption] {
		[CloudModelOption(id: "gpt-4o-mini", modelId: "gpt-4o-mini", name: "GPT-4o mini")]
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

	func updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, pinned: Bool?) async throws -> CloudConversationSummary {
		var c = created.first!
		if let title { c.title = title }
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
		onDelta: @MainActor (String) -> Void,
		onReasoningDelta: @MainActor (String) -> Void
	) async throws {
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
}
