import Foundation
import Testing
@testable import AstraviaKit

extension FakeCloudAPI {
	func runProjectScript(
		serverUrl: String, accessToken: String, file: CloudProjectFile, stdin: String, files: [CloudProjectFile]
	) async throws -> CloudScriptResult {
		guard let scriptHandler else { throw CloudFileIssue.failed }
		return try await scriptHandler(file, stdin, files)
	}
}

/// Hold the real URLSession request open until its caller cancels it.
private nonisolated final class PendingScriptHTTP: URLProtocol, @unchecked Sendable {
	@MainActor static var started = 0
	@MainActor static var stopped = 0

	override class func canInit(with request: URLRequest) -> Bool { true }
	override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
	override func startLoading() { Task { @MainActor in Self.started += 1 } }
	override func stopLoading() { Task { @MainActor in Self.stopped += 1 } }
}

struct CloudScriptTests {
	private func open(_ api: FakeCloudAPI, supported: Bool = true) async throws -> (CloudChatModel, CloudWorkspaceFiles, CloudProjectFile) {
		api.workspaceFiles = true
		api.workspaceRun = supported
		api.workspaces = ["w1", "w2"].map { CloudWorkspace(id: $0, name: $0, instructions: "", revision: 1, createdAt: 1, updatedAt: 2) }
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "test")
		try #require(await eventually { !chat.loadingConversations })
		chat.selectWorkspace("w1")
		try #require(await eventually { !chat.loadingConversations })
		let files = try #require(chat.projectFiles("w1"))
		let script = try await files.save(CloudProjectDraft(path: "src/hello.TS", text: #"console.log(stdin, files["data.txt"])"#))
		return (chat, files, script)
	}

	@Test func runSavedRevisionWithSelectedInputSaveANewFileAndRerun() async throws {
		let api = FakeCloudAPI()
		let (_, files, script) = try await open(api)
		let input = try await files.save(CloudProjectDraft(path: "data.txt", text: "world"))
		let selected = try await files.read(script)
		let runner = CloudScriptRunner(files: files, file: selected.file)
		try #require(files.canRun(selected.file))
		#expect(runner.candidates == [input])
		runner.toggle(input)
		runner.stdin = "Hello"
		var calls = 0
		api.scriptHandler = { file, stdin, files in
			#expect(file == script && files == [input])
			calls += 1
			return CloudScriptResult(fileId: file.id, revision: file.revision, status: .ok,
			                         stdout: stdin + " world\n", stderr: "warning\n", truncated: false, durationMs: 12)
		}
		#expect(calls == 0)
		runner.start()
		runner.start()
		#expect(runner.running && !runner.canStart)
		try #require(await eventually { !runner.running })
		guard case .finished(let result) = runner.phase else { Issue.record("Missing output"); return }
		#expect(calls == 1 && result.stdout == "Hello world\n" && result.stderr == "warning\n")
		let draft = try #require(result.outputDraft())
		#expect(draft.original == nil && draft.path.isEmpty)
		draft.path = input.path
		await #expect(throws: CloudFileIssue.duplicate) { try await files.save(draft) }
		#expect(draft.text == result.stdout)
		draft.path = "out/hello.txt"
		let saved = try await files.save(draft)
		let savedDocument = try await files.read(saved)
		#expect(savedDocument.content == result.stdout)
		runner.stdin = "Hello"
		runner.toggle(script)
		guard case .finished = runner.phase else { Issue.record("Unchanged inputs should keep the result"); return }
		runner.stdin = "Goodbye"
		guard case .idle = runner.phase else { Issue.record("Edited stdin kept stale output"); return }
		runner.start()
		try #require(await eventually { !runner.running })
		guard case .finished(let next) = runner.phase else { Issue.record("Missing rerun"); return }
		#expect(next.stdout == "Goodbye world\n" && calls == 2)
		runner.toggle(input)
		guard case .idle = runner.phase else { Issue.record("Deselected file kept stale output"); return }
		#expect(runner.selected.isEmpty && calls == 2)
	}

	@Test func eligibleScriptsAndExplicitReadOnlySelectionRespectEachLimit() async throws {
		let api = FakeCloudAPI()
		let (chat, files, file) = try await open(api, supported: false)
		#expect(!CloudConversationPage(conversations: [], workspaces: [], workspaceRun: true).workspaceRun)
		#expect(!files.canRun(file))
		api.workspaceRun = true
		chat.refreshConversations()
		try #require(await eventually { files.canRun(file) })
		let javascript = try await files.save(CloudProjectDraft(path: "demo.Js", text: ""))
		let declarations = try await files.save(CloudProjectDraft(path: "types.D.Ts", text: ""))
		let binary = try CloudProjectDraft(importing: Data([0, 1, 2]), name: "asset.js", mimeType: "application/octet-stream")
		let asset = try await files.save(binary)
		#expect(files.canRun(javascript) && !files.canRun(declarations) && !files.canRun(asset))
		for i in 1...3 { try await files.save(CloudProjectDraft(path: "doc/\(i)", text: "")) }
		let runner = CloudScriptRunner(files: files, file: file)
		runner.toggle(file)
		runner.toggle(asset)
		#expect(runner.selected.isEmpty && runner.candidates.count == 5)
		for candidate in runner.candidates { runner.toggle(candidate) }
		#expect(runner.selected.count == 4)
		runner.toggle(javascript)
		#expect(runner.selected.count == 3)
		runner.stdin = String(repeating: "🌿", count: 4096)
		#expect(runner.canStart)
		runner.stdin += "x"
		#expect(!runner.canStart)
		runner.stdin = "a\0b"
		#expect(!runner.canStart)
	}

	@Test func failedRequestsNeverRetryAndVersionConflictsRequireReopening() async throws {
		let api = FakeCloudAPI()
		let (_, files, script) = try await open(api)
		let input = try await files.save(CloudProjectDraft(path: "data.txt", text: "data"))
		let cases: [(Int, CloudFileIssue)] = [
			(429, .runnerBusy), (503, .runnerUnavailable), (401, .runnerAuth), (400, .runnerInvalid),
			(413, .runnerInvalid), (404, .missing), (409, .conflict)
		]
		for (status, expected) in cases {
			let runner = CloudScriptRunner(files: files, file: script)
			runner.stdin = "preserve"
			var calls = 0
			api.scriptHandler = { _, _, _ in
				calls += 1
				throw CloudAPIError(statusCode: status, code: status * 100, message: "Failed")
			}
			runner.start()
			try #require(await eventually { !runner.running })
			guard case .failed(let error) = runner.phase else { Issue.record("Missing error"); return }
			#expect(error == expected && calls == 1 && runner.stdin == "preserve")
			if status == 401 { #expect(error.message == L10n.CloudScript.auth) }
			if status == 400 || status == 413 { #expect(error.message == L10n.CloudScript.invalid) }
			if status == 404 || status == 409 {
				runner.stdin = "revised"
				runner.toggle(input)
				#expect(!runner.canStart)
				runner.start()
				#expect(calls == 1 && !runner.running)
			} else { #expect(runner.canStart) }
		}
	}

	@Test func stopWorkspaceAndSignOutCancelTheURLSessionRequest() async throws {
		let api = FakeCloudAPI()
		let (chat, files, script) = try await open(api)
		let config = URLSessionConfiguration.ephemeral
		config.protocolClasses = [PendingScriptHTTP.self]
		let session = URLSession(configuration: config)
		defer { session.invalidateAndCancel() }
		let http = URLSessionCloudAPI(session: session)
		api.scriptHandler = { file, stdin, inputs in
			try await http.runProjectScript(serverUrl: "https://cloud.example.test", accessToken: "test", file: file, stdin: stdin, files: inputs)
		}
		PendingScriptHTTP.started = 0
		PendingScriptHTTP.stopped = 0
		let runner = CloudScriptRunner(files: files, file: script)
		runner.start()
		try #require(await eventually { PendingScriptHTTP.started == 1 })
		runner.stop()
		try #require(await eventually { PendingScriptHTTP.stopped == 1 })
		#expect(!runner.running && runner.canStart)
		runner.start()
		try #require(await eventually { PendingScriptHTTP.started == 2 })
		chat.selectWorkspace("w2")
		try #require(await eventually { PendingScriptHTTP.stopped == 2 && !runner.running })
		#expect(!runner.canStart)
		let other = try #require(chat.projectFiles("w2"))
		let next = try await other.save(CloudProjectDraft(path: "echo.js", text: "console.log(stdin)"))
		let signedOut = CloudScriptRunner(files: other, file: next)
		signedOut.start()
		try #require(await eventually { PendingScriptHTTP.started == 3 })
		chat.signOut()
		try #require(await eventually { PendingScriptHTTP.stopped == 3 && !signedOut.running })
		#expect(!signedOut.canStart)
	}

	@Test func stoppedReplyCannotReplaceNewOutput() async throws {
		let api = FakeCloudAPI()
		let (_, files, script) = try await open(api)
		let runner = CloudScriptRunner(files: files, file: script)
		var delayed: CheckedContinuation<Void, Never>?
		var oldReturned = false
		api.scriptHandler = { file, stdin, _ in
			if stdin == "old" {
				await withCheckedContinuation { delayed = $0 }
				oldReturned = true
			}
			return CloudScriptResult(fileId: file.id, revision: file.revision, status: .ok, stdout: stdin,
			                         stderr: "", truncated: false, durationMs: 1)
		}
		runner.stdin = "old"
		runner.start()
		try #require(await eventually { delayed != nil })
		runner.stop()
		runner.stdin = "new"
		runner.start()
		try #require(await eventually { !runner.running })
		delayed?.resume()
		try #require(await eventually { oldReturned })
		guard case .finished(let latest) = runner.phase else { Issue.record("Missing rerun"); return }
		#expect(latest.stdout == "new")
	}

	@Test func scriptResultValidatesIdentityOutputBudgetAndTerminalStates() throws {
		let script = CloudProjectFile(id: "entry", workspaceId: "w", path: "run.ts", kind: .text,
		                              sizeBytes: 1, revision: 4, createdAt: 1, updatedAt: 2, assetId: nil, mimeType: "text/plain")
		for status in ["ok", "compile_error", "runtime_error", "timeout", "memory_limit"] {
			let payload = try JSONValue.parse(Data(#"{"file_id":"entry","revision":4,"status":"\#(status)","stdout":"","stderr":"","truncated":false,"duration_ms":0}"#.utf8))
			let result = try CloudScriptResult.parse(payload, file: script)
			#expect(result.status.rawValue == status && result.outputDraft() == nil)
		}
		let full = String(repeating: "🌿", count: 16_384)
		let input: [String: JSONValue] = [
			"file_id": "entry", "revision": 4, "status": "ok", "duration_ms": 1,
			"stdout": .string(full), "stderr": "", "truncated": true
		]
		let complete = try CloudScriptResult.parse(.object(input), file: script)
		#expect(complete.stdout.utf8.count == 65_536 && complete.outputDraft()?.text == full)
		let invalid: [String: JSONValue] = [
			"file_id": "other", "revision": 5, "status": "unknown", "duration_ms": -1, "stderr": "x", "truncated": "false"
		]
		for (key, value) in invalid {
			var payload = input
			payload[key] = value
			#expect(throws: CloudFileIssue.failed) { try CloudScriptResult.parse(.object(payload), file: script) }
		}
	}
}

