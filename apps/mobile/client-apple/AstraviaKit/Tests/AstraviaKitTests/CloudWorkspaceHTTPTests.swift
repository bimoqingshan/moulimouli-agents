import Foundation
import Testing
@testable import AstraviaKit

/// Only the network is replaced. Mismatched paths, query fields and write bodies fail the request.
private nonisolated final class WorkspaceHTTP: URLProtocol, @unchecked Sendable {
	override class func canInit(with request: URLRequest) -> Bool { true }
	override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
	override func stopLoading() {}

	override func startLoading() {
		let workspace = #"{"id":"cws_1","name":"Review","instructions":"Keep it short","revision":3,"created_at":10,"updated_at":20}"#
		let chat = #"{"id":"c1","workspace_id":"cws_1","title":"Review changes"}"#
		let text = #"{"id":"note","workspace_id":"cws_1","path":"文档/a.custom","kind":"text","mime_type":"text/plain","size_bytes":5,"revision":1,"created_at":1,"updated_at":2}"#
		let asset = #"{"id":"ref","workspace_id":"cws_1","path":"docs/a.pdf","kind":"asset","asset_id":"casset_1","mime_type":"application/pdf","size_bytes":900,"revision":2,"created_at":1,"updated_at":2}"#
		let url = request.url!
		let values = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
		let params = Dictionary(uniqueKeysWithValues: values.map { ($0.name, $0.value ?? "") })
		let body = payload()
		if url.path.contains("/git") {
			gitRequest(url, params: params, body: body)
			return
		}
		let response: String
		switch (request.httpMethod, url.path) {
		case ("GET", "/api/v1/cloud-chats") where params == ["include_workspaces": "1", "workspace_id": "cws_1", "limit": "50", "offset": "50"]:
			response = #"{"workspaces":[\#(workspace)],"conversations":[\#(chat)],"workspace_files":true,"workspace_git":true,"workspace_run":true,"workspace_schedules":true,"schedule_enabled":false,"schedule_unread":{"cws_1":2},"workspace_schedule_push":true}"#
		case ("GET", "/api/v1/cloud-chats") where params["offset"] == "0" && params["workspace_id"] == nil:
			response = #"{"conversations":[{"id":"old"}]}"#
		case ("POST", "/api/v1/cloud-workspaces") where body["name"] as? String == "Review" && body["instructions"] as? String == "Keep it short" && body["revision"] == nil:
			response = workspace
		case ("PATCH", "/api/v1/cloud-workspaces/cws_1") where body["revision"] as? Int == 3 && body["name"] as? String == "Changed":
			response = workspace.replacingOccurrences(of: "Review", with: "Changed").replacingOccurrences(of: ":3,", with: ":4,")
		case ("POST", "/api/v1/cloud-chats") where body["workspace_id"] as? String == "cws_1":
			response = chat
		case ("POST", "/api/v1/cloud-agent/runs") where body["workspace_id"] as? String == "cws_1" && body["conversation_id"] as? String == "c1" && body["system_prompt"] == nil:
			finish("event: text\ndata: {\"delta\":\"Hello\"}\n\nevent: done\ndata: {}\n\n", type: "text/event-stream")
			return
		case ("PATCH", "/api/v1/cloud-chats/c1") where body["workspace_id"] as? String == "" && body["previous_workspace_id"] as? String == "cws_1":
			response = #"{"id":"c1","workspace_id":""}"#
		case ("PATCH", "/api/v1/cloud-chats/c1") where body["workspace_id"] as? String == "cws_1" && body["previous_workspace_id"] as? String == "":
			response = chat
		case ("DELETE", "/api/v1/cloud-workspaces/cws_1") where params == ["revision": "4"]:
			response = #"{"deleted":true}"#
		case ("DELETE", "/api/v1/cloud-workspaces/cws_1") where params == ["revision": "3", "delete_files": "true"]:
			response = #"{"deleted":true}"#
		case ("DELETE", "/api/v1/cloud-workspaces/cws_git") where params == ["revision": "3", "delete_files": "true", "delete_git": "true"]:
			response = #"{"deleted":true}"#
		case ("GET", "/api/v1/cloud-workspaces/cws_1/files"):
			response = #"{"files":[\#(text),\#(asset)]}"#
		case ("POST", "/api/v1/cloud-workspaces/cws_1/files/script/run")
			where request.value(forHTTPHeaderField: "Authorization") == "Bearer test" && params.isEmpty &&
			body.count == 3 && body["revision"] as? Int == 4 && body["stdin"] as? String == "  文字\n":
			guard let files = body["files"] as? [[String: Any]], files.count == 1,
			      files[0].count == 2, files[0]["id"] as? String == "note", files[0]["revision"] as? Int == 1 else {
				client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
				return
			}
			response = #"{"file_id":"script","revision":4,"status":"runtime_error","stdout":"  文字\n\u0000","stderr":"Oops\n","duration_ms":8,"truncated":true}"#
		case ("POST", "/api/v1/cloud-workspaces/cws_1/files") where body as? [String: String] == ["path": "文档/a.custom", "content": "\n中\n"]:
			response = text
		case ("POST", "/api/v1/cloud-workspaces/cws_1/files") where body as? [String: String] == ["path": "docs/a.pdf", "asset_id": "casset_1"]:
			response = asset
		case ("GET", "/api/v1/cloud-workspaces/cws_1/files/note"):
			response = #"{"file":\#(text),"content":"\n中\n"}"#
		case ("GET", "/api/v1/cloud-workspaces/cws_1/files/ref"):
			response = #"{"file":\#(asset),"attachment":{"asset_id":"casset_1","asset_url":"https://cloud.example.test/content","kind":"file","name":"docs/a.pdf","mime_type":"application/pdf","size_bytes":900,"text_content":"source","text_status":"partial"}}"#
		case ("PATCH", "/api/v1/cloud-workspaces/cws_1/files/note") where body["revision"] as? Int == 1 && body["content"] as? String == "" && body["path"] as? String == "copy" && body["asset_id"] == nil:
			response = text.replacingOccurrences(of: "文档/a.custom", with: "copy")
				.replacingOccurrences(of: #""size_bytes":5,"revision":1"#, with: #""size_bytes":0,"revision":2"#)
		case ("PATCH", "/api/v1/cloud-workspaces/cws_1/files/ref") where body["revision"] as? Int == 2 && body["path"] as? String == "moved/a.pdf" && body.count == 2:
			response = asset.replacingOccurrences(of: "docs/", with: "moved/").replacingOccurrences(of: #""revision":2"#, with: #""revision":3"#)
		case ("DELETE", "/api/v1/cloud-workspaces/cws_1/files/note") where params == ["revision": "2"]:
			response = #"{"deleted":true}"#
		default:
			client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
			return
		}
		finish(#"{"code":0,"data":\#(response)}"#, type: "application/json")
	}

	private func payload() -> [String: Any] {
		if let data = request.httpBody { return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:] }
		guard let stream = request.httpBodyStream else { return [:] }
		stream.open()
		defer { stream.close() }
		return (try? JSONSerialization.jsonObject(with: stream)) as? [String: Any] ?? [:]
	}

	private func gitRequest(_ url: URL, params: [String: String], body: [String: Any]) {
		guard request.value(forHTTPHeaderField: "Authorization") == "Bearer test" else {
			client?.urlProtocol(self, didFailWithError: URLError(.userAuthenticationRequired))
			return
		}
		let oid = String(repeating: "a", count: 40)
		let commit = #"{"oid":"\#(oid)","parent":"","message":"Add notes","changed":1,"created_at":100,"sequence":1}"#
		let change = #"{"path":"资料/a + #.txt","status":"added"}"#
		let response: String
		switch (request.httpMethod, url.path) {
		case ("GET", "/api/v1/cloud-workspaces/cws_1/git"):
			response = #"{"head":"","snapshot":"s+/#","changes":[\#(change)],"excluded_assets":2,"history":[]}"#
		case ("GET", "/api/v1/cloud-workspaces/cws_blocked/git"):
			response = #"{"head":"\#(oid)","snapshot":"","changes":[],"excluded_assets":2,"history":[\#(commit)],"blocked_reason":"invalid_path","blocked_path":".git/config"}"#
		case ("GET", "/api/v1/cloud-workspaces/cws_large/git"):
			response = #"{"head":"\#(oid)","snapshot":"","changes":[],"excluded_assets":2,"history":[\#(commit)],"blocked_reason":"too_large"}"#
		case ("GET", "/api/v1/cloud-workspaces/cws_1/git/change")
			where params == ["path": "资料/a + #.txt", "snapshot": "s+/#"] && !url.absoluteString.contains("+"):
			response = #"{"path":"资料/a + #.txt","status":"added","after":""}"#
		case ("POST", "/api/v1/cloud-workspaces/cws_1/git/commits")
			where body as? [String: String] == ["snapshot": "s+/#", "message": "Add notes"]:
			response = commit
		case ("GET", "/api/v1/cloud-workspaces/cws_1/git/commits/" + oid):
			response = #"{"commit":\#(commit),"changes":[\#(change)]}"#
		case ("GET", "/api/v1/cloud-workspaces/cws_1/git/change")
			where params == ["path": "资料/a + #.txt", "oid": oid]:
			response = #"{"path":"资料/a + #.txt","status":"added","after":""}"#
		case ("GET", _) where url.path.hasSuffix("/git/bundle") && params.count == 1 && params["head"] != nil:
			let bundle = Data("# v2 git bundle\n\(oid) refs/heads/main\n\(oid) HEAD\n\nPACK".utf8) + Data([0, 255, 1])
			finish(data: bundle, type: "application/x-git-bundle")
			return
		default:
			client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
			return
		}
		finish(#"{"code":0,"data":\#(response)}"#, type: "application/json")
	}

	private func finish(_ content: String, type: String) {
		finish(data: Data(content.utf8), type: type)
	}

	private func finish(data: Data, type: String) {
		let response = HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": type])!
		client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
		client?.urlProtocol(self, didLoad: data)
		client?.urlProtocolDidFinishLoading(self)
	}
}

struct CloudWorkspaceHTTPTests {
	@Test func onlySavedScriptAndInputRevisionsAreSentAndBinaryCharactersAreKept() async throws {
		let config = URLSessionConfiguration.ephemeral
		config.protocolClasses = [WorkspaceHTTP.self]
		let session = URLSession(configuration: config)
		defer { session.invalidateAndCancel() }
		let api = URLSessionCloudAPI(session: session)
		let server = "https://cloud.example.test"
		let docs = try await api.listProjectFiles(serverUrl: server, accessToken: "test", workspaceId: "cws_1")
		let input = try #require(docs.first)
		let script = CloudProjectFile(id: "script", workspaceId: "cws_1", path: "src/hello.js", kind: .text,
		                              sizeBytes: 20, revision: 4, createdAt: 1, updatedAt: 2, assetId: nil, mimeType: "text/plain")
		let other = CloudProjectFile(id: "elsewhere", workspaceId: "cws_2", path: "data.txt", kind: .text,
		                             sizeBytes: 20, revision: 1, createdAt: 1, updatedAt: 2, assetId: nil, mimeType: "text/plain")
		let result = try await api.runProjectScript(serverUrl: server, accessToken: "test", file: script, stdin: "  文字\n", files: [input])
		#expect(result.status == .runtimeError && result.truncated && result.durationMs == 8)
		#expect(result.stdout == "  文字\n\0" && result.stderr == "Oops\n" && result.outputDraft() == nil)
		for invalid in [[input, input], [script], [other], docs] {
			await #expect(throws: CloudFileIssue.invalid) {
				try await api.runProjectScript(serverUrl: server, accessToken: "test", file: script, stdin: "", files: invalid)
			}
		}
	}

	@Test func gitReviewBothSourcesAndDownloadTheExpectedBranchWithoutReencodingBytes() async throws {
		let config = URLSessionConfiguration.ephemeral
		config.protocolClasses = [WorkspaceHTTP.self]
		let session = URLSession(configuration: config)
		defer { session.invalidateAndCancel() }
		let api = URLSessionCloudAPI(session: session)
		let server = "https://cloud.example.test"
		let id = "cws_1"
		let status = try await api.gitStatus(serverUrl: server, accessToken: "test", workspaceId: id)
		#expect(status.blockedReason == nil && status.head == "" && status.excludedAssets == 2)
		let path = try #require(status.changes.first?.path)
		let draft = try await api.gitChange(serverUrl: server, accessToken: "test", workspaceId: id, path: path, source: .snapshot(status.snapshot))
		#expect(draft.before == nil && draft.after == "")
		let commit = try await api.commitGit(serverUrl: server, accessToken: "test", workspaceId: id, snapshot: status.snapshot, message: " Add notes\n")
		let revision = try await api.gitCommit(serverUrl: server, accessToken: "test", workspaceId: id, oid: commit.oid)
		#expect(revision.changes.first?.path == path && revision.commit.message == "Add notes")
		let copy = try await api.gitChange(serverUrl: server, accessToken: "test", workspaceId: id, path: path, source: .oid(commit.oid))
		#expect(copy.after == "" && copy.path == path)
		let bytes = try await api.gitBundle(serverUrl: server, accessToken: "test", workspaceId: id, head: commit.oid)
		#expect(bytes.suffix(3) == Data([0, 255, 1]))
		await #expect(throws: CloudFileIssue.failed) {
			try await api.gitBundle(serverUrl: server, accessToken: "test", workspaceId: id, head: String(repeating: "b", count: 40))
		}
		let workspace = CloudWorkspace(id: "cws_git", name: "Review", instructions: "", revision: 3, createdAt: 10, updatedAt: 20)
		try await api.deleteWorkspace(serverUrl: server, accessToken: "test", workspace: workspace, deleteFiles: true, deleteGit: true)
	}

	@Test func blockedWorkingTreeStillReturnsExportableHistoryAndOnlyThenAcceptsAnEmptySnapshot() async throws {
		let config = URLSessionConfiguration.ephemeral
		config.protocolClasses = [WorkspaceHTTP.self]
		let session = URLSession(configuration: config)
		defer { session.invalidateAndCancel() }
		let api = URLSessionCloudAPI(session: session)
		let server = "https://cloud.example.test"
		for id in ["cws_blocked", "cws_large"] {
			let status = try await api.gitStatus(serverUrl: server, accessToken: "test", workspaceId: id)
			let expected: CloudGitStatus.BlockedReason = id == "cws_large" ? .tooLarge : .invalidPath(".git/config")
			#expect(status.blockedReason == expected && status.changes.isEmpty && status.snapshot.isEmpty)
			#expect(status.history.first?.oid == status.head && status.excludedAssets == 2)
			let bytes = try await api.gitBundle(serverUrl: server, accessToken: "test", workspaceId: id, head: status.head)
			#expect(!bytes.isEmpty)
		}
		let missing = try JSONValue.parse(Data(#"{"head":"","snapshot":"","changes":[],"excluded_assets":0,"history":[]}"#.utf8))
		#expect(throws: CloudFileIssue.failed) { try CloudGitStatus.parse(missing) }
	}

	@Test func projectFileTextAndAssetRequestsUseTheWorkspaceAndRevision() async throws {
		let config = URLSessionConfiguration.ephemeral
		config.protocolClasses = [WorkspaceHTTP.self]
		let session = URLSession(configuration: config)
		defer { session.invalidateAndCancel() }
		let api = URLSessionCloudAPI(session: session)
		let server = "https://cloud.example.test"
		let workspaceId = "cws_1"
		let list = try await api.listConversations(serverUrl: server, accessToken: "test", workspaceId: workspaceId, offset: 50)
		let workspace = try #require(list.workspaces?.first)
		#expect(list.workspaceFiles)
		let text = CloudProjectDraft(path: "文档/a.custom", text: "\n中\n")
		let file = try await api.saveProjectFile(serverUrl: server, accessToken: "test", workspaceId: workspaceId, write: text.write)
		let asset = try #require(CloudProjectDraft(resource: .init(id: "casset_1", name: "docs/a.pdf")))
		let ref = try await api.saveProjectFile(serverUrl: server, accessToken: "test", workspaceId: workspaceId, write: asset.write)
		let files = try await api.listProjectFiles(serverUrl: server, accessToken: "test", workspaceId: workspaceId)
		#expect(files == [file, ref])
		let note = try await api.readProjectFile(serverUrl: server, accessToken: "test", file: file)
		#expect(note.content == "\n中\n")
		let edit = CloudProjectDraft(editing: note)
		edit.path = "copy"
		edit.text = ""
		let revised = try await api.saveProjectFile(serverUrl: server, accessToken: "test", workspaceId: workspaceId, write: edit.write)
		#expect(revised.sizeBytes == 0 && revised.revision == 2)
		let detail = try await api.readProjectFile(serverUrl: server, accessToken: "test", file: ref)
		#expect(detail.attachment?.assetId == "casset_1" && detail.attachment?.textContent == "source")
		#expect(detail.attachment?.textStatus == "partial" && detail.content == nil)
		let rename = CloudProjectDraft(editing: detail)
		rename.path = "moved/a.pdf"
		let moved = try await api.saveProjectFile(serverUrl: server, accessToken: "test", workspaceId: workspaceId, write: rename.write)
		#expect(moved.path == rename.path && moved.revision == 3)
		try await api.deleteProjectFile(serverUrl: server, accessToken: "test", file: revised)
		try await api.deleteWorkspace(serverUrl: server, accessToken: "test", workspace: workspace, deleteFiles: true)
	}

	@Test func listManageAndSendAgainstWorkspaceEndpoints() async throws {
		let config = URLSessionConfiguration.ephemeral
		config.protocolClasses = [WorkspaceHTTP.self]
		let session = URLSession(configuration: config)
		defer { session.invalidateAndCancel() }
		let api = URLSessionCloudAPI(session: session)
		let server = "https://cloud.example.test"
		let legacy = try await api.listConversations(serverUrl: server, accessToken: "test", workspaceId: nil, offset: 0)
		#expect(legacy.workspaces == nil && !legacy.workspaceFiles && !legacy.workspaceGit && !legacy.workspaceRun && legacy.conversations.first?.workspaceId == nil)
		#expect(!legacy.workspaceSchedules && legacy.scheduleUnread.isEmpty && !legacy.workspaceSchedulePush)
		let created = try await api.saveWorkspace(serverUrl: server, accessToken: "test", workspace: nil, draft: .init(name: " Review ", instructions: "Keep it short"))
		let list = try await api.listConversations(serverUrl: server, accessToken: "test", workspaceId: created.id, offset: 50)
		#expect(list.workspaces == [created] && list.conversations.first?.workspaceId == created.id && list.workspaceGit && list.workspaceRun)
		#expect(list.workspaceSchedules && !list.scheduleEnabled && list.scheduleUnread == ["cws_1": 2] && list.workspaceSchedulePush)
		let updated = try await api.saveWorkspace(serverUrl: server, accessToken: "test", workspace: created, draft: .init(name: "Changed", instructions: created.instructions))
		#expect(updated.name == "Changed" && updated.revision == 4)
		let chat = try await api.createConversation(serverUrl: server, accessToken: "test", model: "test", title: "", systemPrompt: "", workspaceId: updated.id)
		var content = ""
		try await api.streamCloudAgentRun(
			serverUrl: server, accessToken: "test", conversationId: chat.id, workspaceId: chat.workspaceId,
			model: "test", mode: .agent, messages: [.init(id: "u", role: "user", content: "Hi")],
			systemPrompt: "", reasoningEffort: .auto, webSearchEnabled: false, mediaOptions: .init()
		) { event in if case let .text(text) = event { content += text } }
		#expect(content == "Hello")
		let ungrouped = try await api.moveConversation(serverUrl: server, accessToken: "test", conversation: chat, to: nil)
		#expect(ungrouped.workspaceId == nil)
		let moved = try await api.moveConversation(serverUrl: server, accessToken: "test", conversation: ungrouped, to: updated.id)
		#expect(moved.workspaceId == updated.id)
		try await api.deleteWorkspace(serverUrl: server, accessToken: "test", workspace: updated)
	}
}
