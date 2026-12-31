import Foundation
import Testing
@testable import AstraviaKit

extension FakeCloudAPI {
	private var sampleChange: CloudGitChange { .init(path: "docs/notes.txt", status: .added) }

	func gitStatus(serverUrl: String, accessToken: String, workspaceId: String) async throws -> CloudGitStatus {
		await beforeFiles?()
		return CloudGitStatus(head: gitHistory.first?.oid ?? "", snapshot: gitSnapshot,
		                      changes: gitHistory.isEmpty ? [sampleChange] : [], excludedAssets: 1, history: gitHistory, blockedReason: nil)
	}

	func gitChange(serverUrl: String, accessToken: String, workspaceId: String, path: String, source: CloudGitSource) async throws -> CloudGitPreview {
		CloudGitPreview(path: path, status: .added, before: nil, after: "\nOriginal text\n")
	}

	func commitGit(serverUrl: String, accessToken: String, workspaceId: String, snapshot: String, message: String) async throws -> CloudGitCommit {
		guard snapshot == gitSnapshot else { throw CloudAPIError(statusCode: 409, code: 40900, message: "Stale") }
		let commit = CloudGitCommit(oid: String(repeating: "a", count: 40), parent: "", message: message,
		                            sequence: 1, changed: 1, createdAt: 100)
		gitHistory.insert(commit, at: 0)
		return commit
	}

	func gitCommit(serverUrl: String, accessToken: String, workspaceId: String, oid: String) async throws -> CloudGitRevision {
		guard let commit = gitHistory.first(where: { $0.oid == oid }) else { throw CloudFileIssue.missing }
		return CloudGitRevision(commit: commit, changes: [sampleChange])
	}

	func gitBundle(serverUrl: String, accessToken: String, workspaceId: String, head: String) async throws -> Data {
		await beforeFiles?()
		guard gitHistory.first?.oid == head else { throw CloudFileIssue.conflict }
		return Data(head.utf8)
	}
}

struct CloudGitTests {
	private func open(_ api: FakeCloudAPI, supported: Bool = true) async throws -> (CloudChatModel, CloudWorkspaceFiles) {
		api.workspaceFiles = true
		api.workspaceGit = supported
		api.workspaces = ["w1", "w2"].map { CloudWorkspace(id: $0, name: $0, instructions: "", revision: 1, createdAt: 1, updatedAt: 2) }
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "test")
		try #require(await eventually { !chat.loadingConversations })
		chat.selectWorkspace("w1")
		try #require(await eventually { !chat.loadingConversations })
		let files = try #require(chat.projectFiles("w1"))
		return (chat, files)
	}

	@Test func reviewCommitRestoreACopyShareAndConfirmWorkspaceDeletion() async throws {
		let api = FakeCloudAPI()
		let (chat, files) = try await open(api)
		let review = CloudGitReview(files: files)
		await review.refresh()
		let status = try #require(review.status)
		#expect(status.head.isEmpty && status.excludedAssets == 1 && !review.canCommit)
		let change = try #require(status.changes.first)
		let draft = try await files.gitChange(path: change.path, source: .snapshot(status.snapshot))
		#expect(draft.before == nil && draft.after == "\nOriginal text\n")
		review.message = "Add notes"
		#expect(review.canCommit)
		await review.submit()
		let commit = try #require(review.lastCommit)
		#expect(commit.message == "Add notes" && review.message.isEmpty && review.issue == nil)
		#expect(review.status?.changes.isEmpty == true && review.status?.history.first?.oid == commit.oid)
		let revision = try await files.gitCommit(oid: commit.oid)
		let path = try #require(revision.changes.first?.path)
		let preview = try await files.gitChange(path: path, source: .oid(commit.oid))
		let text = try #require(preview.after)
		try await files.save(CloudProjectDraft(path: path, text: "Newer text"))
		let copy = try await files.save(CloudProjectDraft(path: "restored/notes.txt", text: text))
		let details = try await files.read(copy)
		#expect(details.content == draft.after && files.rows.count == 2)
		#expect(api.projectDocuments.first?.content == "Newer text" && api.gitHistory.count == 1)
		await review.exportBundle()
		#expect(review.bundle == Data(commit.oid.utf8))
		#expect(await chat.deleteWorkspace(files.workspace, deleteFiles: true, deleteGit: true))
		#expect(api.deleteGitConfirmed && !files.supportsGit)
	}

	@Test func staleSnapshotKeepsTheMessageAndRequiresReviewBeforeSubmittingAgain() async throws {
		let api = FakeCloudAPI()
		let (_, files) = try await open(api)
		let review = CloudGitReview(files: files)
		await review.refresh()
		review.message = "  "
		#expect(!review.canCommit)
		review.message = "Review updates"
		api.gitSnapshot = "updated remotely"
		await review.submit()
		#expect(review.issue == .conflict && review.status == nil && !review.canCommit)
		#expect(review.message == "Review updates" && api.gitHistory.isEmpty)
		await review.refresh()
		#expect(review.status?.snapshot == api.gitSnapshot && review.canCommit && review.lastCommit == nil)
		await review.submit()
		#expect(review.lastCommit?.message == "Review updates" && api.gitHistory.count == 1)
	}

	@Test func olderServerOrLateRepliesDoNotExposeHistoryOrDownloads() async throws {
		let api = FakeCloudAPI()
		let (chat, files) = try await open(api, supported: false)
		#expect(!CloudConversationPage(conversations: [], workspaces: [], workspaceGit: true).workspaceGit)
		#expect(!files.supportsGit)
		await #expect(throws: CloudFileIssue.unavailable) { try await files.gitStatus() }
		api.workspaceGit = true
		chat.refreshConversations()
		try #require(await eventually { files.supportsGit })
		api.beforeFiles = { chat.selectWorkspace("w2") }
		await #expect(throws: CloudFileIssue.unavailable) { try await files.gitStatus() }
		api.beforeFiles = nil
		try #require(await eventually { !chat.loadingConversations })
		let next = try #require(chat.projectFiles("w2"))
		let review = CloudGitReview(files: next)
		await review.refresh()
		review.message = "Add notes"
		await review.submit()
		api.beforeFiles = { chat.signOut() }
		await review.exportBundle()
		#expect(review.issue == .unavailable && review.bundle == nil && review.status == nil && !next.supportsGit)
	}

	@Test func exactUnicodePathsMessagesAndEmptySides() throws {
		let message = String(repeating: "🌿", count: 200)
		#expect(CloudGitCommit.normalizedMessage("  " + message + "\n") == message)
		for invalid in ["", " \t ", "a\nb", "a\u{7f}b", message + "a"] {
			#expect(CloudGitCommit.normalizedMessage(invalid) == nil)
		}
		let paths = try JSONValue.parse(Data(#"{"changes":[{"path":"é","status":"added"},{"path":"e\u0301","status":"deleted"}]}"#.utf8))
		let list = try CloudGitChange.list(paths)
		#expect(list[0].id != list[1].id)
		let deleted = try JSONValue.parse(Data(#"{"path":"é","status":"deleted","before":""}"#.utf8))
		let preview = try CloudGitPreview.parse(deleted, path: "é")
		#expect(preview.after == nil && preview.before == "")
		#expect(throws: CloudFileIssue.failed) { try CloudGitPreview.parse(deleted, path: "e\u{301}") }
		let missing = try JSONValue.parse(Data(#"{"path":"x","status":"modified","after":""}"#.utf8))
		#expect(throws: CloudFileIssue.failed) { try CloudGitPreview.parse(missing, path: "x") }
	}
}

