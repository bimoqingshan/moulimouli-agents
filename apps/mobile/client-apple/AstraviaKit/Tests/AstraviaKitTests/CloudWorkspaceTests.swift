import Foundation
import Testing
@testable import AstraviaKit

@Suite("Cloud workspaces")
struct CloudWorkspaceTests {
	private let research = CloudWorkspace(id: "w1", name: "Research", instructions: "Shared", revision: 3, createdAt: 12, updatedAt: 15)
	private let notes = CloudWorkspace(id: "w2", name: "Notes", instructions: "", revision: 1, createdAt: 14, updatedAt: 16)

	private func signIn(_ api: FakeCloudAPI) async throws -> CloudChatModel {
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "test")
		try #require(await eventually { !chat.loadingConversations })
		return chat
	}

	@Test func createSendEditMoveAndDeletePreservesTheChatAndScopesDrafts() async throws {
		let api = FakeCloudAPI()
		api.workspaces = []
		let chat = try await signIn(api)
		chat.setDraftText("Personal")
		#expect(chat.addDraftAttachment(name: "private.txt", mimeType: "text/plain", data: Data("note".utf8)))
		#expect(await chat.saveWorkspace(nil, draft: .init(name: " Research ", instructions: "Shared")))
		let original = try #require(chat.workspaces?.first)
		#expect(original.name == "Research" && chat.selectedWorkspaceId == original.id)
		#expect(chat.draftText.isEmpty && chat.draftAttachments.isEmpty)
		chat.setDefaultSystemPrompt("Personal prompt")
		chat.setDraftText("Question")
		await chat.sendDraft()
		try #require(await eventually { !chat.streaming })
		#expect(api.created.first?.workspaceId == original.id && api.lastRunWorkspaceId == original.id)
		#expect(api.lastSystemPrompt == "Personal prompt")
		#expect(chat.messages.last?.content == "Hello iOS")
		let first = try #require(chat.activeConversation)
		#expect(await chat.saveWorkspace(original, draft: .init(name: "Review", instructions: "Updated")))
		let edited = try #require(chat.workspace(original.id))
		#expect(edited.revision > original.revision && edited.instructions == "Updated")
		#expect(await !chat.saveWorkspace(original, draft: .init(name: "Stale")))
		#expect(chat.workspaceError == L10n.CloudWorkspace.conflict)
		chat.setDraftText("Research draft")
		#expect(await chat.moveConversation(first, to: nil))
		#expect(chat.activeWorkspaceId == nil && chat.activeConversationId == first.id)
		#expect(chat.draftText == "Personal" && chat.draftAttachments.first?.name == "private.txt")
		let moved = try #require(chat.activeConversation)
		#expect(await chat.moveConversation(moved, to: edited.id))
		#expect(chat.draftText == "Research draft" && chat.draftAttachments.isEmpty)
		#expect(await chat.deleteWorkspace(edited))
		try #require(await eventually { !chat.loadingConversations })
		#expect(chat.workspaces?.isEmpty == true && chat.conversations.first?.id == first.id)
		#expect(chat.activeWorkspaceId == nil && chat.activeConversation?.workspaceId == nil)
		#expect(chat.draftText == "Personal" && chat.messages.last?.content == "Hello iOS")
	}

	@Test func serverFilteringFindsChatsOutsideTheFirstPageAndKeepsTheOpenedChatOnRefresh() async throws {
		let api = FakeCloudAPI()
		api.workspaces = [research]
		api.created = (1...50).map { CloudConversationSummary(id: "personal-\($0)") }
		api.created += (1...51).map { CloudConversationSummary(id: "group-\($0)", workspaceId: research.id, systemPrompt: "Original") }
		let chat = try await signIn(api)
		#expect(chat.conversations.count == 50 && chat.conversations.allSatisfy { $0.workspaceId == nil })
		chat.selectWorkspace(research.id)
		try #require(await eventually { chat.conversations.count == 50 && chat.hasMoreConversations })
		chat.loadMoreConversations()
		try #require(await eventually { chat.conversations.count == 51 && !chat.hasMoreConversations })
		#expect(chat.conversations.allSatisfy { $0.workspaceId == research.id })
		chat.selectConversation("group-51")
		try #require(await eventually { !chat.loadingMessages })
		chat.refreshConversations()
		try #require(await eventually { !chat.loadingConversations })
		#expect(chat.conversations.count == 50 && chat.activeConversation?.id == "group-51")
		#expect(chat.sendMessage("Check"))
		try #require(await eventually { !chat.streaming })
		#expect(api.lastRunWorkspaceId == research.id && api.lastSystemPrompt == "Original")
	}

	@Test func ungroupedCanUseLegacyCompletionsButWorkspaceFailureCannotLoseItsInstructions() async throws {
		let api = FakeCloudAPI()
		api.simulateAgent404 = true
		let old = try await signIn(api)
		#expect(old.workspaces == nil)
		#expect(await !old.saveWorkspace(nil, draft: .init(name: "No API")))
		#expect(old.sendMessage("Legacy"))
		try #require(await eventually { !old.streaming })
		#expect(api.legacyRuns == 1 && old.messages.last?.content == "Hello iOS")
		api.workspaces = [research]
		old.refreshConversations()
		try #require(await eventually { old.workspaces != nil })
		old.selectWorkspace(research.id)
		#expect(old.sendMessage("Requires context"))
		try #require(await eventually { !old.streaming })
		#expect(api.lastRunWorkspaceId == research.id && api.legacyRuns == 1)
		#expect(old.messages.last?.error != nil && api.appended.count == 2)
		api.simulateAgent404 = false
		api.agentEventsToEmit = [.error(code: 40900, message: "Moved")]
		#expect(old.sendMessage("Try again"))
		try #require(await eventually { !old.streaming && !old.loadingMessages })
		#expect(old.error == L10n.CloudWorkspace.conflict)
		#expect(api.legacyRuns == 1 && api.appended.count == 2)
	}

	@Test func conflictLoadsTheMovedChatOutsideTheFilterWithoutResendingTheRejectedTurn() async throws {
		let api = FakeCloudAPI()
		api.workspaces = [research, notes]
		api.created = [.init(id: "chat", workspaceId: research.id)]
		api.appended = [.init(id: "saved", role: "assistant", content: "Earlier reply")]
		let chat = try await signIn(api)
		chat.selectWorkspace(notes.id)
		chat.setDraftText("Notes draft")
		chat.selectWorkspace(research.id)
		try #require(await eventually { !chat.loadingConversations })
		chat.selectConversation("chat")
		try #require(await eventually { !chat.loadingMessages })
		api.created[0].workspaceId = notes.id
		api.agentStreamHandler = { _, _, _, _ in throw CloudAPIError(statusCode: 409, code: 40900, message: "Moved") }
		chat.setDraftText("Rejected")
		await chat.sendDraft()
		chat.setDraftText("Research draft")
		#expect(chat.addDraftAttachment(name: "research.txt", mimeType: "text/plain", data: Data("A".utf8)))
		try #require(await eventually { !chat.streaming && !chat.loadingMessages && !chat.loadingConversations })
		#expect(chat.activeWorkspaceId == notes.id && chat.activeConversation?.workspaceId == notes.id)
		#expect(chat.selectedWorkspaceId == notes.id && chat.activeConversationId == "chat")
		#expect(chat.error == L10n.CloudWorkspace.conflict && chat.messages.map(\.id) == ["saved"])
		#expect(chat.draftText == "Notes draft" && chat.draftAttachments.isEmpty)
		#expect(api.lastRunWorkspaceId == research.id && api.appended.count == 1)
		api.agentStreamHandler = nil
		await chat.sendDraft()
		try #require(await eventually { !chat.streaming })
		#expect(api.lastRunWorkspaceId == notes.id)
		#expect(api.submittedMessages.map(\.content) == ["Earlier reply", "Notes draft"])
		chat.selectWorkspace(research.id)
		#expect(chat.draftText == "Research draft" && chat.draftAttachments.first?.name == "research.txt")
	}

	@Test func aLateConflictDetailCannotReplaceAnotherChatOrItsDraft() async throws {
		let api = FakeCloudAPI()
		api.workspaces = [research, notes]
		api.created = [.init(id: "chat", workspaceId: research.id), .init(id: "other", workspaceId: research.id)]
		let chat = try await signIn(api)
		chat.selectWorkspace(research.id)
		chat.selectConversation("chat")
		try #require(await eventually { !chat.loadingMessages })
		var release: CheckedContinuation<Void, Never>?
		var resumed = false
		api.beforeDetail = {
			await withCheckedContinuation { release = $0 }
			resumed = true
		}
		api.created[0].workspaceId = notes.id
		api.agentEventsToEmit = [.error(code: 40900, message: "Moved")]
		#expect(chat.sendMessage("Rejected"))
		try #require(await eventually { release != nil })
		api.beforeDetail = nil
		chat.selectConversation("other")
		try #require(await eventually { !chat.loadingMessages })
		chat.setDraftText("Keep this")
		release?.resume()
		try #require(await eventually { resumed })
		#expect(chat.activeConversation?.id == "other" && chat.activeWorkspaceId == research.id)
		#expect(chat.draftText == "Keep this" && chat.error == nil && !chat.loadingMessages)
	}

	@Test func failedConflictLookupBlocksUploadsUntilTheChatIsReopened() async throws {
		let api = FakeCloudAPI()
		api.workspaces = [research, notes]
		api.created = [.init(id: "chat", workspaceId: research.id)]
		let chat = try await signIn(api)
		chat.selectConversation("chat")
		try #require(await eventually { !chat.loadingMessages })
		api.created[0].workspaceId = notes.id
		api.beforeDetail = { throw URLError(.notConnectedToInternet) }
		api.agentEventsToEmit = [.error(code: 40900, message: "Moved")]
		#expect(chat.sendMessage("Rejected"))
		try #require(await eventually { !chat.streaming && !chat.loadingMessages })
		#expect(chat.error?.contains(L10n.CloudWorkspace.conflict) == true && chat.activeConversation == nil)
		#expect(chat.addDraftAttachment(name: "private.bin", mimeType: "application/octet-stream", data: Data([255])))
		await chat.sendDraft()
		#expect(api.uploaded.isEmpty && chat.draftAttachments.count == 1 && chat.error == L10n.CloudWorkspace.loadChat)
		api.beforeDetail = nil
		chat.selectConversation("chat")
		try #require(await eventually { !chat.loadingMessages })
		#expect(chat.activeWorkspaceId == notes.id && chat.draftAttachments.isEmpty)
	}

	@Test func lateListAndPendingNewConversationCannotTakeOverAnotherWorkspace() async throws {
		let api = FakeCloudAPI()
		api.workspaces = [research, notes]
		let chat = try await signIn(api)
		var page: CheckedContinuation<CloudConversationPage, Never>?
		var creation: CheckedContinuation<Void, Never>?
		let stale = CloudConversationPage(conversations: [.init(id: "stale", workspaceId: research.id)], workspaces: [research])
		api.listHandler = { id, _ in
			if id == research.id { return await withCheckedContinuation { page = $0 } }
			return CloudConversationPage(conversations: [], workspaces: [research, notes])
		}
		api.beforeCreation = { await withCheckedContinuation { creation = $0 } }
		chat.selectWorkspace(research.id)
		#expect(chat.sendMessage("Research"))
		try #require(await eventually { page != nil && creation != nil })
		chat.selectWorkspace(notes.id)
		chat.setDraftText("Notes draft")
		try #require(await eventually { !chat.loadingConversations })
		page?.resume(returning: stale)
		creation?.resume()
		try #require(await eventually { api.appended.count == 2 })
		#expect(chat.selectedWorkspaceId == notes.id && chat.workspace(notes.id) != nil)
		#expect(chat.activeConversationId == nil && !chat.streaming && chat.messages.isEmpty)
		#expect(chat.draftText == "Notes draft" && chat.conversations.isEmpty)
		#expect(api.lastRunWorkspaceId == research.id)
	}

	@Test func signOutWhileLoadingCannotRestoreTheOldWorkspaceList() async throws {
		let api = FakeCloudAPI()
		api.workspaces = [research]
		let chat = try await signIn(api)
		var page: CheckedContinuation<CloudConversationPage, Never>?
		var delivered = false
		api.listHandler = { _, _ in
			defer { delivered = true }
			return await withCheckedContinuation { page = $0 }
		}
		chat.selectWorkspace(research.id)
		chat.setDraftText("Old account")
		try #require(await eventually { page != nil })
		chat.signOut()
		api.listHandler = nil
		api.workspaces = [notes]
		_ = try await chat.login(username: "bob", password: "test")
		try #require(await eventually { chat.workspace(notes.id) != nil })
		page?.resume(returning: CloudConversationPage(conversations: [.init(id: "old", workspaceId: research.id)], workspaces: [research]))
		try #require(await eventually { delivered })
		#expect(chat.workspaces == [notes] && chat.conversations.isEmpty)
		#expect(chat.activeWorkspaceId == nil && chat.draftText.isEmpty)
	}

	@Test func workspaceDraftLimitsCountUnicodeScalars() {
		let name = String(repeating: "👍", count: 80)
		let prompt = String(repeating: "e\u{301}", count: 4_000)
		#expect(CloudWorkspaceDraft(name: " \(name) ", instructions: prompt).valid)
		#expect(!CloudWorkspaceDraft(name: " \n").valid)
		#expect(!CloudWorkspaceDraft(name: "a\nb").valid)
		#expect(!CloudWorkspaceDraft(name: name + "a").valid)
		#expect(!CloudWorkspaceDraft(name: name, instructions: prompt + "a").valid)
	}
}
