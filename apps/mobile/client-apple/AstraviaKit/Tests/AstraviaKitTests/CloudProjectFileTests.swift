import Foundation
import Testing
@testable import AstraviaKit

extension FakeCloudAPI {
	func listProjectFiles(serverUrl: String, accessToken: String, workspaceId: String) async throws -> [CloudProjectFile] {
		await beforeFiles?()
		return projectDocuments.map(\.file).filter { $0.workspaceId == workspaceId }
	}

	func readProjectFile(serverUrl: String, accessToken: String, file: CloudProjectFile) async throws -> CloudProjectDocument {
		await beforeFiles?()
		guard let document = projectDocuments.first(where: { $0.file.id == file.id }) else {
			throw CloudAPIError(statusCode: 404, code: 40400, message: "Missing")
		}
		return document
	}

	func saveProjectFile(serverUrl: String, accessToken: String, workspaceId: String, write: CloudProjectWrite) async throws -> CloudProjectFile {
		if let previous = write.original, projectDocuments.first(where: { $0.file.id == previous.id })?.file.revision != previous.revision {
			throw CloudAPIError(statusCode: 409, code: 40900, message: "Conflict")
		}
		if projectDocuments.contains(where: { $0.file.id != write.original?.id && $0.file.path == write.path }) {
			throw CloudAPIError(statusCode: 409, code: 40901, message: "Duplicate")
		}
		let file = CloudProjectFile(
			id: write.original?.id ?? UUID().uuidString, workspaceId: workspaceId, path: write.path,
			kind: write.assetId == nil ? .text : .asset, sizeBytes: Int64(write.content?.utf8.count ?? 4),
			revision: (write.original?.revision ?? 0) + 1, createdAt: 1, updatedAt: 2, assetId: write.assetId,
			mimeType: write.assetId == nil ? "text/plain" : "application/octet-stream"
		)
		let attachment = write.assetId.map { CloudAttachment(
			kind: "file", name: file.name, textContent: "Source", textStatus: "read", assetId: $0, assetUrl: "https://cloud.example.test/content"
		) }
		projectDocuments.removeAll { $0.file.id == file.id }
		projectDocuments.append(CloudProjectDocument(file: file, content: write.content, attachment: attachment))
		return file
	}

	func deleteProjectFile(serverUrl: String, accessToken: String, file: CloudProjectFile) async throws {
		projectDocuments.removeAll { $0.file == file }
	}

	func listCloudResources(serverUrl: String, accessToken: String, category: String, query: String, limit: Int, offset: Int) async throws -> CloudResourceListResult {
		CloudResourceListResult(assets: cloudAssets, total: cloudAssets.count)
	}
}

struct CloudProjectFileTests {
	private func signedIn(_ api: FakeCloudAPI, supported: Bool = true) async throws -> CloudChatModel {
		api.workspaceFiles = supported
		api.workspaces = ["w1", "w2"].map { CloudWorkspace(id: $0, name: $0, instructions: "", revision: 1, createdAt: 1, updatedAt: 2) }
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "test")
		try #require(await eventually { !chat.loadingConversations })
		chat.selectWorkspace("w1")
		try #require(await eventually { !chat.loadingConversations })
		return chat
	}

	@Test func newTextMoveEditSearchAttachAndSendOnlyTheViewedSnapshot() async throws {
		let api = FakeCloudAPI()
		let chat = try await signedIn(api)
		let files = try #require(chat.projectFiles("w1"))
		let created = try await files.save(CloudProjectDraft(path: "notes/first.unknown", text: "\n最初\n"))
		let draft = CloudProjectDraft(editing: try await files.read(created))
		draft.path = "project/Final.custom"
		draft.text = "\n正文\r\n"
		let latest = try await files.save(draft)
		try await files.refresh()
		#expect(files.folders(matching: "final").first?.id == "project")
		let viewed = try await files.read(latest)
		#expect(viewed.content == "\n正文\r\n" && latest.revision == 2)
		try files.attach(viewed)
		#expect(chat.messages.isEmpty && chat.draftAttachments.count == 1)
		try await files.delete(latest)
		#expect(files.rows.isEmpty)
		chat.selectWorkspace("w2")
		#expect(chat.draftAttachments.isEmpty)
		#expect(throws: CloudFileIssue.wrongChat) { try files.attach(viewed) }
		chat.selectWorkspace("w1")
		await chat.sendDraft()
		try #require(await eventually { !chat.streaming })
		#expect(api.uploaded.isEmpty && api.lastRunWorkspaceId == "w1")
		#expect(api.sentFiles.first?.textContent == "\n正文\r\n")
		#expect(api.sentFiles.first?.name == "project/Final.custom")
	}

	@Test func uploadOnceAndReuseAssetAfterPathConflictAndChatSwitch() async throws {
		let api = FakeCloudAPI()
		let chat = try await signedIn(api)
		#expect(chat.sendMessage("Open a chat"))
		try #require(await eventually { !chat.streaming })
		let files = try #require(chat.projectFiles("w1"))
		try await files.save(CloudProjectDraft(path: "asset.bin", text: "Existing"))
		let draft = try CloudProjectDraft(importing: Data([0, 1, 2, 3]), name: "asset.bin", mimeType: "application/octet-stream")
		await #expect(throws: CloudFileIssue.duplicate) { try await files.save(draft) }
		#expect(api.lastUploadChat == nil && draft.upload == nil && draft.assetId == "casset_1")
		draft.path = "data/asset.bin"
		let saved = try await files.save(draft)
		let viewed = try await files.read(saved)
		try files.attach(viewed)
		chat.selectWorkspace("w2")
		chat.selectWorkspace("w1")
		await chat.sendDraft()
		try #require(await eventually { !chat.streaming })
		#expect(api.uploaded.count == 1 && api.sentFiles.first?.assetId == saved.assetId)
		#expect(api.sentFiles.first?.textContent == "Source")
	}

	@Test func referencedOriginalCanBeLinkedAgainButInlineHistoryIsNotAnAsset() async throws {
		let api = FakeCloudAPI()
		api.cloudAssets = [
			.init(id: "inline", name: "inline.txt"), .init(id: "casset_2", name: "original.pdf", deletable: false),
			.init(id: "legacy", name: "old.pdf", deletable: true),
		]
		let chat = try await signedIn(api)
		let files = try #require(chat.projectFiles("w1"))
		let library = try await files.resources(query: "", offset: 0)
		#expect(library.assets.map(\.id) == ["casset_2", "legacy"])
		let resource = try #require(library.assets.first)
		let draft = try #require(CloudProjectDraft(resource: resource))
		let reference = try await files.save(draft)
		let updated = CloudProjectDraft(editing: try await files.read(reference))
		updated.path = "docs/moved.pdf"
		let moved = try await files.save(updated)
		#expect(moved.assetId == "casset_2" && moved.path == updated.path && api.uploaded.isEmpty)
		try await files.delete(moved)
		#expect(api.cloudAssets.contains { $0.id == "casset_2" })
	}

	@Test func openingOriginalRefreshesTheSignedURLButRejectsChangesOrAccountSwitches() async throws {
		let api = FakeCloudAPI()
		let chat = try await signedIn(api)
		let files = try #require(chat.projectFiles("w1"))
		let draft = try #require(CloudProjectDraft(resource: .init(id: "casset_x", name: "original.pdf")))
		let file = try await files.save(draft)
		let viewed = try await files.read(file)
		var latest = try #require(viewed.attachment)
		latest.assetUrl = "https://cloud.example.test/renewed"
		api.projectDocuments[0] = CloudProjectDocument(file: file, content: nil, attachment: latest)
		let ready = try await files.previewOriginal(viewed)
		#expect(ready.cloudAssetUrl == latest.assetUrl && ready.cloudAssetUrl != viewed.attachment?.assetUrl)
		let edit = CloudProjectDraft(editing: viewed)
		edit.path = "renamed.pdf"
		let updated = try await files.save(edit)
		await #expect(throws: CloudFileIssue.conflict) { try await files.previewOriginal(viewed) }
		let reopened = try await files.read(updated)
		api.beforeFiles = { chat.signOut() }
		await #expect(throws: CloudFileIssue.unavailable) { try await files.previewOriginal(reopened) }
	}

	@Test func staleEditorKeepsTextAndCanSaveACopy() async throws {
		let api = FakeCloudAPI()
		let chat = try await signedIn(api)
		let files = try #require(chat.projectFiles("w1"))
		let file = try await files.save(CloudProjectDraft(path: "readme", text: "original"))
		let remote = CloudProjectDraft(editing: try await files.read(file))
		let local = CloudProjectDraft(editing: try await files.read(file))
		remote.text = "remote"
		local.text = "local"
		try await files.save(remote)
		await #expect(throws: CloudFileIssue.conflict) { try await files.save(local) }
		#expect(local.text == "local" && local.path == "readme")
		local.makeCopy()
		local.path = "copy"
		try await files.save(local)
		#expect(api.projectDocuments.compactMap(\.content) == ["remote", "local"])
	}

	@Test func noOldServerEntryAndNoLateFileOrUploadAfterWorkspaceOrAccountSwitch() async throws {
		let api = FakeCloudAPI()
		let chat = try await signedIn(api, supported: false)
		#expect(chat.projectFiles("w1") == nil)
		api.workspaceFiles = true
		chat.refreshConversations()
		try #require(await eventually { chat.supportsWorkspaceFiles })
		let files = try #require(chat.projectFiles("w1"))
		#expect(chat.projectFiles("w2") == nil)
		try await files.save(CloudProjectDraft(path: "readme", text: "saved"))
		let other = try #require(chat.projectFiles("w1"))
		var resume: CheckedContinuation<Void, Never>?
		api.beforeFiles = { await withCheckedContinuation { resume = $0 } }
		let loading = Task { try await other.refresh() }
		try #require(await eventually { resume != nil })
		chat.selectWorkspace("w2")
		resume?.resume()
		await #expect(throws: CloudFileIssue.unavailable) { try await loading.value }
		#expect(other.rows.isEmpty)
		let next = try #require(chat.projectFiles("w2"))
		api.beforeUpload = { chat.signOut() }
		let pending = try CloudProjectDraft(importing: Data([255]), name: "file", mimeType: "application/octet-stream")
		await #expect(throws: CloudFileIssue.unavailable) { try await next.save(pending) }
		#expect(api.projectDocuments.count == 1 && !next.available)
	}

	@Test func byteLimitsAndRelativePathComponents() throws {
		let part = String(repeating: "中", count: 40)
		#expect(CloudProjectFile.validPath(part + "/" + String(repeating: "x", count: 119)))
		for path in ["", "/", "/abs", "x/", "x//y", "x/.", "../x", "x/ y", "x /y", "a\\b", "a\nb", part + part, part + "/" + part] {
			#expect(!CloudProjectFile.validPath(path))
		}
		let bytes = Data(String(repeating: "中", count: 40_000).utf8)
		let exact = try CloudProjectDraft(importing: bytes, name: "a.weird", mimeType: "application/octet-stream")
		#expect(exact.isText && exact.valid && exact.text.utf8.count == 120_000)
		let larger = try CloudProjectDraft(importing: bytes + Data([65]), name: "a.txt", mimeType: "text/plain")
		#expect(!larger.isText && larger.upload != nil)
		#expect(!CloudProjectDraft(path: "notes", text: "bad\0text").valid)
	}

	@Test func emptyFileCanBeEditedButOnlyNonblankFilesFitIntoTheFourAttachmentDraft() async throws {
		let url = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: url) }
		try Data().write(to: url)
		let data = try AttachmentFile.read(url, maxBytes: CloudDraftAttachment.maxBytes, allowEmpty: true)
		let draft = try CloudProjectDraft(importing: data, name: "empty.txt", mimeType: "text/plain")
		let chat = try await signedIn(FakeCloudAPI())
		let files = try #require(chat.projectFiles("w1"))
		let file = try await files.save(draft)
		let empty = try await files.read(file)
		#expect(throws: CloudFileIssue.empty) { try files.attach(empty) }
		let edit = CloudProjectDraft(editing: empty)
		edit.text = "Updated"
		let changed = try await files.save(edit)
		let document = try await files.read(changed)
		for n in 1...CloudDraftAttachment.maxCount {
			#expect(chat.addDraftAttachment(name: "\(n).txt", mimeType: "text/plain", data: Data("note".utf8)))
		}
		#expect(throws: CloudFileIssue.full) { try files.attach(document) }
		#expect(chat.draftAttachments.count == 4)
	}
}
