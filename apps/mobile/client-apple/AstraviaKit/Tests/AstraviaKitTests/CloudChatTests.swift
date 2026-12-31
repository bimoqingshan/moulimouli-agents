import Foundation
import Testing
@testable import AstraviaKit

@MainActor
final class FakeCloudAPI: CloudAPI {
	var failFirstFetchMe = false
	var refreshCount = 0
	var appended: [CloudMessage] = []
	var created: [CloudConversationSummary] = []
	var workspaces: [CloudWorkspace]?
	var workspaceFiles = false
	var workspaceGit = false
	var workspaceRun = false
	var workspaceSchedules = false
	var workspaceSchedulePush = false
	var schedulePushAPI: URLSessionCloudAPI?
	var beforeSchedulePushWrite: (() async -> Void)?
	var schedulePushEvents: [String] = []
	var schedulePushFailure: CloudAPIError?
	var scheduleDelivery = true
	var scheduleEnabled = false
	var scheduleUnread: [String: Int] = [:]
	var scheduleAPI: URLSessionCloudAPI?
	var beforeScheduleList: (() async -> Void)?
	var schedulesBlockRemoval = false
	var scriptHandler: ((CloudProjectFile, String, [CloudProjectFile]) async throws -> CloudScriptResult)?
	var gitHistory: [CloudGitCommit] = []
	var gitSnapshot = "first"
	var deleteGitConfirmed = false
	var projectDocuments: [CloudProjectDocument] = []
	var cloudAssets: [CloudResourceAsset] = []
	var beforeFiles: (() async -> Void)?
	var lastUploadChat: String?
	var lastRunWorkspaceId: String?
	var legacyRuns = 0
	var userId = 1
	var listHandler: ((String?, Int) async throws -> CloudConversationPage)?
	var beforeCreation: (() async -> Void)?
	var beforeDetail: (() async throws -> Void)?
	var submittedMessages: [CloudMessage] = []
	var lastSystemPrompt = ""
	var lastReasoningEffort: CloudReasoningEffort = .auto
	var lastAgentMode: CloudAgentMode?
	var lastTruncatedFromId: String?
	var lastForkedFromId: String?
	var beforeFork: (() async throws -> Void)?
	var cancelFails = false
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

	var pushEvents: [String] = []
	var deliveryAvailable = true
	func registerPush(serverUrl: String, accessToken: String, route: String, token: String) async throws -> Bool {
		pushEvents.append("add \(route)")
		return deliveryAvailable
	}

	func removePush(serverUrl: String, accessToken: String, route: String) async throws {
		pushEvents.append("remove \(route)")
	}

	var logoutServers: [String] = []
	func logout(serverUrl: String, accessToken: String, refreshToken: String?) async {
		logoutServers.append(serverUrl)
		pushEvents.append("logout")
	}

	func fetchMe(serverUrl: String, accessToken: String) async throws -> CloudUser {
		if failFirstFetchMe && accessToken == "a1" {
			failFirstFetchMe = false
			throw CloudAPIError(statusCode: 401, code: 40100, message: "expired")
		}
		return CloudUser(id: userId, username: "alice", nickname: "Alice")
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

	var available = true
	var uploadFails = false
	var uploaded: [Data] = []
	var extractedText = ""
	var sentFiles: [CloudAttachment] = []
	var beforeUpload: (() async -> Void)?

	func uploadCloudAsset(serverUrl: String, accessToken: String, conversationId: String?, kind: String, name: String, mimeType: String, data: Data) async throws -> CloudUploadedAsset {
		lastUploadChat = conversationId
		await beforeUpload?()
		if uploadFails { throw CloudAPIError(statusCode: 503, code: 503, message: "Offline") }
		uploaded.append(data)
		return CloudUploadedAsset(id: workspaceFiles ? "casset_\(uploaded.count)" : "asset-\(uploaded.count)", kind: kind, name: name, mimeType: mimeType, sizeBytes: Int64(data.count), assetUrl: "",
			textContent: extractedText, textStatus: extractedText.isEmpty ? "" : "partial")
	}

	func fetchModels(serverUrl: String, accessToken: String) async throws -> [CloudModelOption] {
		guard available else { return [] }
		return [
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

	func listConversations(serverUrl: String, accessToken: String, workspaceId: String?, offset: Int) async throws -> CloudConversationPage {
		if let listHandler { return try await listHandler(workspaceId, offset) }
		let rows = created.filter { workspaceId == nil || $0.workspaceId == workspaceId }
		return CloudConversationPage(conversations: Array(rows.dropFirst(offset).prefix(50)), workspaces: workspaces,
		                             workspaceFiles: workspaceFiles, workspaceGit: workspaceGit, workspaceRun: workspaceRun,
		                             workspaceSchedules: workspaceSchedules, scheduleEnabled: scheduleEnabled,
		                             scheduleUnread: scheduleUnread, workspaceSchedulePush: workspaceSchedulePush)
	}

	func saveWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace?, draft: CloudWorkspaceDraft) async throws -> CloudWorkspace {
		let id = workspace?.id ?? "w\((workspaces?.count ?? 0) + 1)"
		let saved = CloudWorkspace(id: id, name: draft.normalizedName, instructions: draft.instructions, revision: (workspace?.revision ?? 0) + 1, createdAt: 1, updatedAt: 2)
		workspaces?.removeAll { $0.id == id }
		workspaces?.append(saved)
		return saved
	}

	func deleteWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace, deleteFiles: Bool, deleteGit: Bool) async throws {
		if schedulesBlockRemoval { throw CloudAPIError(statusCode: 409, code: 40905, message: "Conflict") }
		deleteGitConfirmed = deleteGit && deleteFiles
		workspaces?.removeAll { $0.id == workspace.id }
		for idx in created.indices where created[idx].workspaceId == workspace.id { created[idx].workspaceId = nil }
	}

	func moveConversation(serverUrl: String, accessToken: String, conversation: CloudConversationSummary, to workspaceId: String?) async throws -> CloudConversationSummary {
		guard let idx = created.firstIndex(where: { $0.id == conversation.id }), created[idx].workspaceId == conversation.workspaceId else {
			throw CloudAPIError(statusCode: 409, code: 40900, message: "moved")
		}
		created[idx].workspaceId = workspaceId
		return created[idx]
	}

	func createConversation(serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String, workspaceId: String?) async throws -> CloudConversationSummary {
		await beforeCreation?()
		let c = CloudConversationSummary(id: "c\(created.count + 1)", workspaceId: workspaceId, title: title, model: model, systemPrompt: systemPrompt)
		created.append(c)
		return c
	}

	func getConversation(serverUrl: String, accessToken: String, conversationId: String) async throws -> (CloudConversationSummary, [CloudMessage]) {
		try await beforeDetail?()
		return (created.first(where: { $0.id == conversationId })!, appended)
	}

	func updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, systemPrompt: String?, pinned: Bool?) async throws -> CloudConversationSummary {
		var c = created.first(where: { $0.id == conversationId })!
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
		var c = created.first(where: { $0.id == conversationId })!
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

	func forkConversation(serverUrl: String, accessToken: String, conversationId: String, fromMessageId: String) async throws -> (CloudConversationSummary, [CloudMessage]) {
		lastForkedFromId = fromMessageId
		try await beforeFork?()
		let history = appended.filter { $0.conversationId == conversationId }
		guard let source = created.first(where: { $0.id == conversationId }),
		      let index = history.firstIndex(where: { $0.id == fromMessageId }) else { throw CloudWorkspaceIssue.invalidResponse }
		let branch = CloudConversationSummary(id: "fork-\(created.count + 1)", workspaceId: source.workspaceId, title: source.title, model: source.model, systemPrompt: source.systemPrompt)
		created.append(branch)
		let messages = history[..<index].enumerated().map { offset, message in
			var copy = message
			copy.id = "\(branch.id)-\(offset)"
			copy.conversationId = branch.id
			return copy
		}
		return (branch, Array(messages))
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
		legacyRuns += 1
		lastSystemPrompt = systemPrompt
		lastReasoningEffort = reasoningEffort
		onReasoningDelta("think")
		onDelta("Hello ")
		onDelta("iOS")
	}

	var agentStreamHandler: ((_ conversationId: String?, _ userMessageId: String, _ assistantMessageId: String, _ onEvent: @MainActor (CloudAgentEvent) -> Void) async throws -> Void)?
	var lastUserMessageId: String = ""
	var lastAssistantMessageId: String = ""
	var cancelledAssistantIds: [String] = []

	func cancelCloudAgentRun(serverUrl: String, accessToken: String, assistantMessageId: String) async throws -> String {
		cancelledAssistantIds.append(assistantMessageId)
		if cancelFails { throw URLError(.notConnectedToInternet) }
		return "cancelled"
	}

	func streamCloudAgentRun(
		serverUrl: String,
		accessToken: String,
		conversationId: String?,
		workspaceId: String?,
		model: String,
		mode: CloudAgentMode,
		messages: [CloudMessage],
		systemPrompt: String,
		reasoningEffort: CloudReasoningEffort,
		webSearchEnabled: Bool,
		mediaOptions: CloudMediaOptions,
		userMessageId: String,
		assistantMessageId: String,
		onEvent: @MainActor (CloudAgentEvent) -> Void
	) async throws {
		lastSystemPrompt = systemPrompt
		lastReasoningEffort = reasoningEffort
		sentFiles = messages.last?.attachments ?? []
		submittedMessages = messages
		lastRunWorkspaceId = workspaceId
		lastAgentMode = mode
		lastUserMessageId = userMessageId
		lastAssistantMessageId = assistantMessageId
		if let agentStreamHandler {
			try await agentStreamHandler(conversationId, userMessageId, assistantMessageId, onEvent)
			return
		}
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

	@Test func changingServerAfterImportOnlyClearsTheSharedDraftOnConfirmation() async throws {
		let api = FakeCloudAPI()
		let settings = MemoryKeyValueStore()
		let secrets = MemoryKeyValueStore()
		let chat = CloudChatModel(settings: settings, secrets: secrets, api: api)
		let original = "https://chat.example.test"
		#expect(chat.updateServerUrl(original + "/") == nil)
		#expect(chat.serverUrl == original)
		_ = try await chat.login(username: "alice", password: "test")
		let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: root) }
		let inbox = SharedDraftInbox(root: root)
		let writer = try SharedDraftInbox.Writer(inbox: inbox)
		try writer.append(text: "Shared")
		try writer.append(data: Data([1]), name: "report.txt", mimeType: "text/plain", kind: .file)
		try writer.save()
		let entry = try #require(try inbox.next())
		let shared = try await inbox.load(entry)
		chat.setDraftText("Keep")
		try chat.mergeSharedDraft(shared)
		try inbox.remove(entry)

		#expect(chat.updateServerUrl("  \(original)/// ") == nil)
		// Cancel Reset by dismissing the review, just as the settings sheet does.
		do {
			let reset = try #require(chat.updateServerUrl(defaultCloudServerUrl))
			#expect(reset.destination == defaultCloudServerUrl)
		}
		#expect(chat.authenticated && chat.serverUrl == original)
		#expect(settings.get(CloudChatModel.serverUrlKey) == original)
		#expect(chat.draftText == "Keep\nShared" && chat.draftAttachments.map(\.name) == ["report.txt"])
		#expect(api.logoutServers.isEmpty)

		let change = try #require(chat.updateServerUrl("https://other.example.test/"))
		#expect(chat.confirmServerChange(change))
		#expect(!chat.authenticated && chat.user == nil)
		#expect(chat.draftText.isEmpty && chat.draftAttachments.isEmpty)
		#expect(settings.get(CloudChatModel.draftTextKey) == nil)
		#expect(secrets.get(CloudChatModel.accessTokenKey) == nil)
		#expect(secrets.get(CloudChatModel.refreshTokenKey) == nil)
		#expect(chat.serverUrl == "https://other.example.test")
		#expect(settings.get(CloudChatModel.serverUrlKey) == chat.serverUrl)
		await waitUntil { !api.logoutServers.isEmpty }
		#expect(api.logoutServers == [original])
	}

	@Test func oldServerConfirmationCannotSignOutAReplacementSession() async throws {
		let api = FakeCloudAPI()
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "test")
		let original = chat.serverUrl
		let change = try #require(chat.updateServerUrl("https://other.example.test"))
		chat.signOut()
		_ = try await chat.login(username: "alice", password: "test")
		try chat.mergeSharedDraft(PromptDraft(text: "New account draft"))
		#expect(!chat.confirmServerChange(change))
		#expect(chat.authenticated && chat.serverUrl == original && chat.draftText == "New account draft")
	}

	@Test func mergeSharedDraftPreservesExistingContentAndNeverSends() async throws {
		let api = FakeCloudAPI()
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		let file = PromptAttachment(kind: .file, name: "report.txt", mimeType: "text/plain", data: Data([1]))
		let shared = PromptDraft(text: "hello", attachments: [file])
		#expect(throws: CocoaError.self) { try chat.mergeSharedDraft(shared) }
		_ = try await chat.login(username: "alice", password: "secret")
		chat.setDraftText("keep")
		try chat.mergeSharedDraft(shared)
		#expect(chat.draftText == "keep\nhello" && chat.draftAttachments.map(\.name) == ["report.txt"])
		let overflow = PromptDraft(text: "extra", attachments: Array(repeating: file, count: CloudDraftAttachment.maxCount))
		#expect(throws: PromptAttachmentError.tooMany) { try chat.mergeSharedDraft(overflow) }
		#expect(chat.draftText == "keep\nhello" && chat.draftAttachments.count == 1)
		#expect(chat.messages.isEmpty && api.uploaded.isEmpty)
	}

	@Test func firstSendKeepsDraftUntilModelsAndUploadsAreReady() async throws {
		let api = FakeCloudAPI()
		api.available = false
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "secret")
		chat.setDraftText("Review these")
		let pdf = Data("%PDF-1.5".utf8) + Data(repeating: 0xFF, count: 800_000)
		let longText = Data(String(repeating: "文", count: 40_001).utf8)
		let memo = String(repeating: "文", count: 16_001)
		#expect(chat.addDraftAttachment(name: "report.pdf", mimeType: "application/pdf", data: pdf))
		#expect(chat.addDraftAttachment(name: "notes.txt", mimeType: "text/plain", data: longText))
		#expect(chat.addDraftAttachment(name: "memo.txt", mimeType: "text/plain", data: Data(memo.utf8)))
		#expect(chat.draftAttachments.map(\.requiresUpload) == [true, true, false])
		await chat.sendDraft()
		#expect(chat.messages.isEmpty && api.uploaded.isEmpty)
		#expect(chat.draftText == "Review these" && chat.draftAttachments.count == 3)

		api.available = true
		api.uploadFails = true
		await chat.sendDraft()
		#expect(chat.messages.isEmpty && chat.draftAttachments.count == 3)
		#expect(chat.error != nil && chat.draftText == "Review these")

		api.uploadFails = false
		await chat.sendDraft()
		await waitUntil { !chat.streaming }
		#expect(chat.draftText.isEmpty && chat.draftAttachments.isEmpty)
		#expect(api.uploaded == [pdf, longText])
		let sent = try #require(api.appended.first)
		#expect(sent.attachments.map(\.assetId) == ["asset-1", "asset-2", ""])
		#expect(sent.attachments.map(\.textContent) == ["", "", memo])
		#expect(sent.attachments.first?.documentSummary == L10n.CloudDocument.unavailable)
	}

	@Test func extractedDocumentIsSentWithItsOriginalAndReadRange() async throws {
		let api = FakeCloudAPI()
		api.extractedText = "文📝"
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "secret")
		chat.setDraftText("Review")
		#expect(chat.addDraftAttachment(name: "sales.xlsx", mimeType: "application/octet-stream", data: Data("file".utf8)))
		await chat.sendDraft()
		await waitUntil { !chat.streaming }
		let file = try #require(api.sentFiles.first)
		#expect(file.assetId == "asset-1" && file.textContent == "文📝")
		#expect(file.documentSummary == L10n.CloudDocument.partial(2))
		#expect(api.appended.first?.attachments == [file])
		let scan = CloudAttachment(kind: "file", name: "scan.pdf", textStatus: "no_text", assetId: "scan")
		#expect(scan.documentSummary == L10n.CloudDocument.noText)
	}

	@Test func documentTextCanExceedHistoryBudgetWithoutLosingTheDraft() async throws {
		let api = FakeCloudAPI()
		api.extractedText = String(repeating: "&", count: 32_768)
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "secret")
		for i in 0..<2 {
			#expect(chat.addDraftAttachment(name: "\(i).jpg", mimeType: "image/jpeg", data: Data(repeating: 1, count: 700_000)))
		}
		#expect(chat.addDraftAttachment(name: "quote.docx", mimeType: "application/octet-stream", data: Data("file".utf8)))
		await chat.sendDraft()
		#expect(chat.error == L10n.MouliUI.cloudUploadBudget && chat.draftAttachments.count == 3)
		#expect(chat.messages.isEmpty && api.uploaded.count == 1)
		chat.removeDraftAttachment(chat.draftAttachments[0].id)
		await chat.sendDraft()
		await waitUntil { !chat.streaming }
		#expect(api.sentFiles.last?.textContent == api.extractedText && api.uploaded.count == 1)
	}

	@Test func changingTheConversationDuringUploadKeepsTheDraftUnsent() async throws {
		let api = FakeCloudAPI()
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "secret")
		chat.setDraftText("Review")
		#expect(chat.addDraftAttachment(name: "report.docx", mimeType: "application/octet-stream", data: Data("PK".utf8)))
		var release: CheckedContinuation<Void, Never>?
		api.beforeUpload = { await withCheckedContinuation { release = $0 } }
		let sending = Task { await chat.sendDraft() }
		await waitUntil { release != nil }
		let pause = try #require(release)
		#expect(chat.preparingDraft)
		chat.newConversation()
		pause.resume()
		await sending.value
		#expect(!chat.preparingDraft && chat.messages.isEmpty && api.appended.isEmpty)
		#expect(chat.draftText == "Review" && chat.draftAttachments.count == 1)
	}

	@Test func oversizedInlinePicturesCanBeRemovedBeforeRetrying() async throws {
		let api = FakeCloudAPI()
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "secret")
		for index in 1...3 {
			#expect(chat.addDraftAttachment(name: "photo-\(index).jpg", mimeType: "image/jpeg", data: Data(repeating: 7, count: 700_000)))
		}
		await chat.sendDraft()
		#expect(chat.messages.isEmpty && chat.error != nil && chat.draftAttachments.count == 3)
		let first = try #require(chat.draftAttachments.first)
		chat.removeDraftAttachment(first.id)
		await chat.sendDraft()
		await waitUntil { !chat.streaming }
		#expect(chat.draftAttachments.isEmpty && api.appended.first?.attachments.count == 2)
	}

	@Test func pushRegistrationRotationAndLogout() async throws {
		let api = FakeCloudAPI()
		let settings = MemoryKeyValueStore()
		let model = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		let route = "pr_" + String(repeating: "a", count: 32)
		let next = "pr_" + String(repeating: "c", count: 32)
		_ = try await model.login(username: "alice", password: "test")
		api.deliveryAvailable = false
		do {
			try await model.enablePush(route: route, token: "first") { Issue.record("Desktop was contacted too soon") }
			Issue.record("Missing provider must be visible")
		} catch PushProblem.unavailable {}
		#expect(model.pushRoute == nil)
		#expect(api.pushEvents == ["add \(route)", "remove \(route)"])
		api.deliveryAvailable = true
		do {
			try await model.enablePush(route: route, token: "first") { throw PushProblem.invalid }
			Issue.record("Activation failed")
		} catch PushProblem.invalid {}
		#expect(model.pushRoute == nil)
		api.pushEvents = []
		try await model.enablePush(route: route, token: "first") {}
		try await model.enablePush(route: route, token: "rotated") {}
		try await model.enablePush(route: next, token: "rotated") {}
		#expect(api.pushEvents == ["add \(route)", "add \(route)", "remove \(route)", "add \(next)"])
		#expect(settings.get(CloudChatModel.pushRouteKey) == next)
		model.signOut()
		await waitUntil { api.pushEvents.last == "logout" }
		#expect(model.pushRoute == nil)
		#expect(settings.get(CloudChatModel.pushRouteKey) == nil)
		#expect(api.pushEvents.suffix(2) == ["remove \(next)", "logout"])
	}

	@Test func temporaryDesktopDisconnectDuringPushRefreshDoesNotEraseTheOptIn() async throws {
		let api = FakeCloudAPI()
		let settings = MemoryKeyValueStore()
		let model = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		let route = "pr_" + String(repeating: "d", count: 32)
		_ = try await model.login(username: "alice", password: "test")
		try await model.enablePush(route: route, token: "first") {}
		do {
			try await model.enablePush(route: route, token: "new") { throw PushProblem.invalid }
			Issue.record("A failed refresh must surface the error")
		} catch PushProblem.invalid {}
		#expect(model.pushRoute == route)
		#expect(settings.get(CloudChatModel.pushRouteKey) == route)
		#expect(api.pushEvents == ["add \(route)", "add \(route)"])
		try await model.removePush()
		#expect(model.pushRoute == nil)
	}

	@Test func pushRequiresCurrentRouteAndApprovalPermission() throws {
		let route = "pr_" + String(repeating: "b", count: 32)
		let id = String(repeating: "a", count: 24)
		let status = RemoteAPI.readDeviceStatus(["deviceName": "Mac", "pushRoute": .string(route), "approvals": true])
		let ask = try #require(RemotePush(["route": route, "kind": "approval"]))
		#expect(ask.navigation(paired: true, registered: route, desktop: nil) == .waitForDesktop)
		#expect(ask.navigation(paired: true, registered: route, desktop: status) == .open)
		#expect(ask.navigation(paired: false, registered: route, desktop: nil) == .discard)
		#expect(ask.navigation(paired: true, registered: nil, desktop: nil) == .discard)
		#expect(ask.navigation(paired: true, registered: nil, desktop: status) == .discard)
		let other = RemoteAPI.readDeviceStatus(["deviceName": "PC", "pushRoute": .string("pr_" + String(repeating: "a", count: 32)), "approvals": true])
		#expect(ask.navigation(paired: true, registered: route, desktop: other) == .discard)
		let denied = RemoteAPI.readDeviceStatus(["deviceName": "Mac", "pushRoute": .string(route)])
		#expect(ask.navigation(paired: true, registered: route, desktop: denied) == .discard)
		#expect(RemotePush(["route": route, "kind": "waiting", "sessionId": id])?.sessionId == id)
		#expect(RemotePush(["route": "wrong", "kind": "waiting", "sessionId": id]) == nil)
		#expect(RemotePush(["route": route, "kind": "waiting", "sessionId": "/private/file"]) == nil)
		#expect(RemotePush(["route": route, "kind": "approve", "sessionId": id]) == nil)
	}

	@MainActor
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
		await waitUntil { api.lastForkedFromId == userId && !model.streaming }
		#expect(api.lastForkedFromId == userId)
		#expect(api.lastTruncatedFromId == nil)
		#expect(api.created.contains { $0.id.hasPrefix("fork-") })

		let md = model.exportConversationMarkdown()
		#expect(md.contains("## User"))
		#expect(md.contains("pic.jpg"))
		#expect(md.contains("Hello iOS"))
	}

	@Test func cachesConversationsPersistsDraftAndGeneratesImages() async throws {
		let settings = MemoryKeyValueStore()
		let secrets = MemoryKeyValueStore()
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: settings, secrets: secrets, api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.selectedModelId == "gpt-4o-mini" && !model.marketSkills.isEmpty }

		model.setDraftText("ios draft")
		model.selectModel("flux-1")
		model.sendMessage("a cute cat")
		await waitUntil { !model.streaming && api.getAppendedCount() == 2 }
		#expect(model.messages.last?.attachments.first?.kind == "image")

		api.listHandler = { _, _ in throw URLError(.notConnectedToInternet) }
		let reloaded = CloudChatModel(settings: settings, secrets: secrets, api: api)
		#expect(reloaded.conversations.isEmpty)
		reloaded.start()
		await waitUntil { reloaded.conversationListFailed }
		#expect(reloaded.draftText == "ios draft")
		#expect(reloaded.conversations.count == 1)
		api.userId = 2
		let other = CloudChatModel(settings: settings, secrets: secrets, api: api)
		other.start()
		await waitUntil { other.conversationListFailed }
		#expect(other.conversations.isEmpty)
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

	@Test func editingBranchesFromTheSelectedPromptAndPreservesTheOriginalAfterFailure() async throws {
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.videoModels.count == 1 }
		model.sendMessage("First")
		await waitUntil { !model.streaming }
		model.sendMessage("Second")
		await waitUntil { !model.streaming }
		let sourceId = try #require(model.activeConversationId)
		let original = model.messages
		let second = try #require(original.last(where: { $0.role == "user" }))
		api.beforeFork = { throw URLError(.notConnectedToInternet) }
		model.editAndResend(messageId: second.id, newText: "Edited")
		await waitUntil { !model.loadingMessages }
		#expect(model.error == L10n.Cloud.forkFailed)
		#expect(model.activeConversationId == sourceId)
		#expect(model.messages == original)
		api.beforeFork = nil
		model.editAndResend(messageId: second.id, newText: "Edited")
		model.editAndResend(messageId: second.id, newText: "Duplicate")
		#expect(!model.sendMessage("Concurrent"))
		await waitUntil { !model.loadingMessages && !model.streaming }
		#expect(api.created.count == 2)
		#expect(model.activeConversationId != sourceId)
		#expect(model.messages.filter { $0.role == "user" }.map(\.content) == ["First", "Edited"])
		#expect(api.submittedMessages.first?.id != original.first?.id)
		#expect(api.appended.filter { $0.conversationId == sourceId }.map(\.id) == original.map(\.id))
	}

	@Test func stoppingCloudAgentCancelsTheServerRun() async throws {
		let api = FakeCloudAPI()
		let pending = AsyncStream<Void>.makeStream()
		api.agentStreamHandler = { _, _, _, emit in
			emit(.text("Partial"))
			for await _ in pending.stream {}
			try Task.checkCancellation()
		}
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.videoModels.count == 1 }
		model.sendMessage("Long task")
		await waitUntil { model.messages.last?.content == "Partial" }
		let assistantID = try #require(model.messages.last?.id)
		model.stopStreaming()
		model.stopStreaming()
		#expect(!model.streaming)
		#expect(model.messages.last?.streaming == false)
		#expect(model.messages.last?.content == "Partial")
		await waitUntil { api.cancelledAssistantIds.contains(assistantID) }
		#expect(api.cancelledAssistantIds == [assistantID])
		#expect(api.appended.isEmpty)
	}

	@Test func stoppingBeforeStartAllowsTheNextTurnAndSurfacesUnconfirmedCancellation() async throws {
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.videoModels.count == 1 }
		model.sendMessage("Stop before the task starts")
		model.stopStreaming()
		#expect(!model.streaming)
		let pending = AsyncStream<Void>.makeStream()
		api.agentStreamHandler = { _, _, _, _ in
			for await _ in pending.stream {}
			try Task.checkCancellation()
		}
		api.cancelFails = true
		#expect(model.sendMessage("Next task"))
		await waitUntil { !api.lastAssistantMessageId.isEmpty }
		model.stopStreaming()
		await waitUntil { model.error != nil }
		#expect(model.error == L10n.Cloud.stopFailed)
		#expect(api.cancelledAssistantIds == [api.lastAssistantMessageId])
		#expect(!model.streaming)
	}

	@Test func cancellationDoesNotUseCredentialsFromAnotherAccount() async throws {
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "test")
		await waitUntil { model.videoModels.count == 1 }
		let pending = AsyncStream<Void>.makeStream()
		api.agentStreamHandler = { _, _, _, _ in
			for await _ in pending.stream {}
			try Task.checkCancellation()
		}
		model.sendMessage("Long task")
		await waitUntil { !api.lastAssistantMessageId.isEmpty }
		#expect(!api.lastAssistantMessageId.isEmpty)
		model.stopStreaming()
		model.signOut()
		api.userId = 2
		_ = try await model.login(username: "bob", password: "test")
		await waitUntil { model.videoModels.count == 1 }
		#expect(model.user?.id == 2)
		#expect(api.cancelledAssistantIds.isEmpty)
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

	@Test func defaultModelsPersistAndNewConversationRestoresDefaultText() async throws {
		let settings = MemoryKeyValueStore()
		let api = FakeCloudAPI()
		let model = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.imageModels.count == 1 }

		model.setDefaultTextModel("gpt-4o-mini")
		model.setDefaultImageModel("flux-1")
		model.setDefaultVideoModel("sora-2")
		#expect(model.defaultTextModelId == "gpt-4o-mini")
		#expect(model.mediaOptions.imageModel == "flux-1")
		#expect(model.mediaOptions.videoModel == "sora-2")

		// Switching chat brain model keeps defaultTextModelId intact.
		model.selectModel("deepseek-chat")
		#expect(model.selectedModelId == "deepseek-chat")
		#expect(model.defaultTextModelId == "gpt-4o-mini")

		// New conversation restores defaultTextModelId.
		model.newConversation()
		#expect(model.selectedModelId == "gpt-4o-mini")

		// Reload preserves all three defaults.
		let reloaded = CloudChatModel(settings: settings, secrets: MemoryKeyValueStore(), api: api)
		#expect(reloaded.defaultTextModelId == "gpt-4o-mini")
		#expect(reloaded.mediaOptions.imageModel == "flux-1")
		#expect(reloaded.mediaOptions.videoModel == "sora-2")
	}

	@Test func modelCatalogGrouperOrganizesByVendorAndFilters() {
		let items = [
			CloudModelOption(id: "1", modelId: "minimax-h3-fast", name: "MiniMax Fast", category: "video"),
			CloudModelOption(id: "2", modelId: "minimax-h3-quality", name: "MiniMax Quality", category: "video"),
			CloudModelOption(id: "3", modelId: "seedance2.5-yx-count", name: "Seedance 2.5", category: "video"),
			CloudModelOption(id: "4", modelId: "custom-video-x", name: "Custom X", category: "video"),
			CloudModelOption(id: "5", modelId: "kling4.5-w", name: "Kling 4.5", vendor: "kling", category: "video"),
		]
		let groups = CloudModelCatalogGrouper.groupByVendor(items, query: "", otherVendorLabel: "其他")
		#expect(groups.map(\.vendor) == ["ByteDance", "Kling", "MiniMax", "其他"])
		#expect(groups.first(where: { $0.vendor == "MiniMax" })?.models.count == 2)

		let filtered = CloudModelCatalogGrouper.groupByVendor(items, query: "minimax", otherVendorLabel: "其他")
		#expect(filtered.map(\.vendor) == ["MiniMax"])
		#expect(filtered.first?.models.count == 2)
	}

	@Test func switchingConversationKeepsBackgroundRunAlive() async throws {
		let api = FakeCloudAPI()
		var releaseA: CheckedContinuation<Void, Never>?
		api.agentStreamHandler = { convId, _, _, onEvent in
			if convId == "c1" {
				onEvent(.artifact(CloudAttachment(kind: "video", name: "generated.mp4", mimeType: "video/mp4", taskId: "vt_ios_1", status: "running")))
				await withCheckedContinuation { cont in releaseA = cont }
				onEvent(.artifact(CloudAttachment(kind: "video", name: "generated.mp4", mimeType: "video/mp4", assetId: "v_ios_1", assetUrl: "https://api.example.com/v_ios_1", taskId: "vt_ios_1", status: "succeeded")))
				onEvent(.text("视频已完成"))
				onEvent(.done(finishReason: "stop"))
			} else {
				onEvent(.text("B 回复"))
				onEvent(.done(finishReason: "stop"))
			}
		}
		let model = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await model.login(username: "alice", password: "secret")
		await waitUntil { model.authenticated }

		model.sendMessage("用 minimax 生成视频")
		await waitUntil { model.activeConversationId == "c1" && releaseA != nil }
		#expect(model.streaming)

		model.newConversation()
		#expect(!model.streaming)
		model.sendMessage("你好 B")
		await waitUntil { model.activeConversationId == "c2" && !model.streaming }
		#expect(model.messages.last?.content == "B 回复")

		model.selectConversation("c1")
		#expect(model.streaming)
		#expect(model.messages.last?.attachments.first?.taskId == "vt_ios_1")

		releaseA?.resume()
		await waitUntil { !model.streaming }
		#expect(model.messages.last?.attachments.first?.status == "succeeded")
		#expect(model.messages.last?.content == "视频已完成")
	}
}

private final class FailingKeyValueStore: KeyValueStore {
	func get(_ key: String) -> String? { nil }
	func set(_ key: String, _ value: String) {}
	func remove(_ key: String) {}
}
