import Foundation
import Testing
@testable import AstraviaKit

extension FakeCloudAPI {
	private func schedules() throws -> URLSessionCloudAPI {
		guard let scheduleAPI else { throw CloudFileIssue.unavailable }
		return scheduleAPI
	}

	func fetchScheduleReminders(serverUrl: String, accessToken: String) async throws -> CloudScheduleReminders {
		try await schedules().fetchScheduleReminders(serverUrl: serverUrl, accessToken: accessToken)
	}

	func listSchedules(serverUrl: String, accessToken: String, workspaceId: String) async throws -> [CloudScriptSchedule] {
		let result = try await schedules().listSchedules(serverUrl: serverUrl, accessToken: accessToken, workspaceId: workspaceId)
		await beforeScheduleList?()
		return result
	}

	func createSchedule(serverUrl: String, accessToken: String, draft: CloudScheduleDraft) async throws -> CloudScriptSchedule {
		try await schedules().createSchedule(serverUrl: serverUrl, accessToken: accessToken, draft: draft)
	}

	func updateSchedule(serverUrl: String, accessToken: String, schedule: CloudScriptSchedule, nextAt: Int64?) async throws -> CloudScriptSchedule {
		try await schedules().updateSchedule(serverUrl: serverUrl, accessToken: accessToken, schedule: schedule, nextAt: nextAt)
	}

	func deleteSchedule(serverUrl: String, accessToken: String, schedule: CloudScriptSchedule) async throws {
		try await schedules().deleteSchedule(serverUrl: serverUrl, accessToken: accessToken, schedule: schedule)
	}

	func listScheduleRuns(serverUrl: String, accessToken: String, schedule: CloudScriptSchedule) async throws -> [CloudScheduleRun] {
		try await schedules().listScheduleRuns(serverUrl: serverUrl, accessToken: accessToken, schedule: schedule)
	}

	func markScheduleRunRead(serverUrl: String, accessToken: String, run: CloudScheduleRun) async throws {
		try await schedules().markScheduleRunRead(serverUrl: serverUrl, accessToken: accessToken, run: run)
	}
}

private nonisolated final class ScheduleHTTP: URLProtocol, @unchecked Sendable {
	override class func canInit(with request: URLRequest) -> Bool { true }
	override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
	override func stopLoading() {}

	override func startLoading() {
		let url = request.url!
		guard request.value(forHTTPHeaderField: "Authorization") == "Bearer a1" else {
			finish(code: 40100, status: 401)
			return
		}
		let base = "/api/v1/cloud-workspaces/w1/schedules"
		let body = payload()
		switch (request.httpMethod, url.path) {
		case ("GET", "/api/v1/cloud-schedule-reminders") where url.query == nil && body == nil:
			finish(#"{"workspace_schedules":true,"schedule_enabled":false,"schedule_unread":{"w2":3}}"#)
		case ("GET", base):
			finish(#"{"items":[\#(task("s", revision: 1, state: "active", unread: 1)),\#(task("live", revision: 7, state: "running")),\#(task("ended", revision: 3, state: "completed"))]}"#)
		case ("POST", base):
			guard let refs = body?["files"] as? [[String: Any]], refs.count == 1, refs[0].count == 2,
			      refs[0]["id"] as? String == "input", refs[0]["revision"] as? Int == 3,
			      body?.count == 7, body?["file_id"] as? String == "main",
			      body?["file_revision"] as? Int == 2, body?["stdin"] as? String == "\nApple\n",
			      body?["cycle"] as? String == "weekly", body?["next_at"] as? Int64 == 4_102_444_800_000 else {
				finish(code: 40000, status: 400)
				return
			}
			switch body?["name"] as? String {
			case "Weekly": finish(task("s", revision: 1, state: "active"))
			case "Stale": finish(code: 40900, status: 409)
			case "Full": finish(code: 40906, status: 409)
			case "Expired": finish(code: 40100, status: 401)
			case "Disabled": finish(code: 50300, status: 503)
			case "Busy": finish(code: 42900, status: 429)
			default: finish(code: 40000, status: 400)
			}
		case ("PATCH", base + "/s") where body?["state"] as? String == "paused" &&
			body?["revision"] as? Int == 1 && body?.count == 2:
			finish(task("s", revision: 2, state: "paused"))
		case ("PATCH", base + "/s") where body?["state"] as? String == "active" &&
			body?["revision"] as? Int == 2 && body?.count == 3 && body?["next_at"] as? Int64 == 4_102_444_860_000:
			finish(task("s", revision: 3, state: "active", next: 4_102_444_860_000))
		case ("PATCH", base + "/ended") where body?["state"] as? String == "active" &&
			body?["revision"] as? Int == 3 && body?["next_at"] as? Int64 == 4_102_444_860_000:
			finish(task("ended", revision: 4, state: "active", next: 4_102_444_860_000))
		case ("DELETE", base + "/s") where url.query == "revision=3" || url.query == "revision=2":
			finish(#"{"deleted":true}"#)
		case ("GET", base + "/s/runs"):
			finish(#"{"items":[{"id":"r","schedule_id":"s","workspace_id":"w1","status":"runtime_error","stdout":"输出\n","stderr":"error\n","truncated":true,"duration_ms":11,"due_at":100,"started_at":110,"unread":true},{"id":"r2","schedule_id":"s","workspace_id":"w1","status":"busy","stdout":"","stderr":"","truncated":false,"duration_ms":1,"due_at":50,"started_at":51,"unread":false}]}"#)
		case ("POST", base + "/s/runs/r/read") where body?.isEmpty == true:
			finish(#"{"read":true}"#)
		default: finish(code: 40400, status: 404)
		}
	}

	private func task(_ id: String, revision: Int, state: String, next: Int64 = 4_102_444_800_000, unread: Int = 0) -> String {
		#"{"id":"\#(id)","workspace_id":"w1","name":"Weekly","file_id":"main","path":"src/run.ts","file_revision":2,"stdin":"\nApple\n","files":[{"id":"input","path":"data/file.txt","revision":3}],"cycle":"weekly","state":"\#(state)","next_at":\#(next),"started_at":0,"created_at":1,"revision":\#(revision),"unread":\#(unread)}"#
	}

	private func payload() -> [String: Any]? {
		if let data = request.httpBody { return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] }
		guard let stream = request.httpBodyStream else { return nil }
		stream.open()
		defer { stream.close() }
		return (try? JSONSerialization.jsonObject(with: stream)) as? [String: Any]
	}

	private func finish(_ data: String = "{}", code: Int = 0, status: Int = 200) {
		let http = HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
		client?.urlProtocol(self, didReceive: http, cacheStoragePolicy: .notAllowed)
		client?.urlProtocol(self, didLoad: Data(#"{"code":\#(code),"data":\#(data)}"#.utf8))
		client?.urlProtocolDidFinishLoading(self)
	}
}

struct CloudScheduleTests {
	private let main = CloudProjectFile(id: "main", workspaceId: "w1", path: "src/run.ts", kind: .text, sizeBytes: 4,
	                                    revision: 2, createdAt: 1, updatedAt: 2, assetId: nil, mimeType: "text/plain")
	private let input = CloudProjectFile(id: "input", workspaceId: "w1", path: "data/file.txt", kind: .text, sizeBytes: 4,
	                                     revision: 3, createdAt: 1, updatedAt: 2, assetId: nil, mimeType: "text/plain")
	private let future: Int64 = 4_102_444_800_000

	private func open(_ api: FakeCloudAPI, enabled: Bool = true) async throws -> (CloudChatModel, CloudScriptSchedules) {
		let config = URLSessionConfiguration.ephemeral
		config.protocolClasses = [ScheduleHTTP.self]
		api.scheduleAPI = URLSessionCloudAPI(session: URLSession(configuration: config))
		api.workspaceFiles = true
		api.workspaceSchedules = true
		api.scheduleEnabled = enabled
		api.scheduleUnread = ["w1": 1]
		api.workspaces = ["w1", "w2"].map { CloudWorkspace(id: $0, name: $0, instructions: "", revision: 1, createdAt: 1, updatedAt: 2) }
		api.projectDocuments = [main, input].map { CloudProjectDocument(file: $0, content: "text", attachment: nil) }
		let chat = CloudChatModel(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), api: api)
		_ = try await chat.login(username: "alice", password: "test")
		try #require(await eventually { !chat.loadingConversations })
		chat.selectWorkspace("w1")
		try #require(await eventually { !chat.loadingConversations })
		let files = try #require(chat.projectFiles("w1"))
		try await files.refresh()
		return (chat, CloudScriptSchedules(files: files))
	}

	private func draft(_ name: String = "Weekly") -> CloudScheduleDraft {
		CloudScheduleDraft(name: name, file: main, stdin: "\nApple\n", files: [input], cycle: .weekly, nextAt: future)
	}

	@Test func scheduleSelectedVersionsPauseRescheduleAndDeleteOverHTTP() async throws {
		let api = FakeCloudAPI()
		let (_, book) = try await open(api)
		let runner = CloudScriptRunner(files: book.files, file: main)
		runner.stdin = "\nApple\n"
		runner.toggle(input)
		#expect(runner.available && runner.canSchedule && !runner.canStart)
		let draft = CloudScheduleDraft(name: "  Weekly  ", file: runner.file, stdin: runner.stdin,
		                               files: runner.selected, cycle: .weekly, nextAt: future)
		let original = try await book.create(draft)
		#expect(original.name == "Weekly" && original.fileRevision == 2 && original.state == .active)
		#expect(original.files.first?.path == input.path && original.stdin == runner.stdin)
		try await book.update(original, nextAt: nil)
		let paused = try #require(book.items.first)
		#expect(paused.revision == 2 && paused.state == .paused)
		await #expect(throws: CloudFileIssue.conflict) { try await book.remove(original) }
		try await book.update(paused, nextAt: future + 60_000)
		let resumed = try #require(book.items.first)
		#expect(resumed.state == .active && resumed.nextAt == future + 60_000)
		try await book.remove(resumed)
		#expect(book.items.isEmpty)
	}

	@Test func closedRunnerStillReadsPausesAndDeletesAndUpdatesUnreadOnlyOnOpeningAResult() async throws {
		let api = FakeCloudAPI()
		let (chat, book) = try await open(api, enabled: false)
		#expect(book.files.supportsSchedules && !book.files.canOpenScript(main) && book.files.scheduleUnread == 1)
		await #expect(throws: CloudFileIssue.unavailable) { try await book.create(draft()) }
		await book.refresh(scheduleId: "s")
		let task = try #require(book.items.first)
		let result = try #require(book.runs.first)
		#expect(task.unread == 1 && chat.scheduleUnread["w1"] == 1)
		#expect(result.unread && result.status == .runtimeError && result.truncated && result.durationMs == 11)
		#expect(result.stdout == "输出\n" && result.stderr == "error\n" && book.runs.last?.status == .busy)
		try await book.markRead(result)
		#expect(book.items.first?.unread == 0 && book.runs.first?.unread == false && chat.scheduleUnread.isEmpty)
		try await book.update(task, nextAt: nil)
		let paused = try #require(book.items.first)
		await #expect(throws: CloudFileIssue.unavailable) { try await book.update(paused, nextAt: future) }
		try await book.remove(paused)
		#expect(book.runs.isEmpty)
	}

	@Test func remindersUseOnlyTheDedicatedRouteAndKeepTheCurrentConversationPage() async throws {
		let api = FakeCloudAPI()
		api.created = (0..<51).map { CloudConversationSummary(id: "c\($0)", workspaceId: "w1") }
		let (chat, _) = try await open(api)
		chat.loadMoreConversations()
		try #require(await eventually { chat.conversations.count == 51 && !chat.loadingConversations })
		let current = chat.conversations
		#expect(chat.scheduleEnabled && chat.scheduleUnread == ["w1": 1])
		api.listHandler = { _, _ in throw CloudFileIssue.failed }
		try await chat.refreshScheduleUnread()
		#expect(chat.scheduleUnread == ["w2": 3] && !chat.scheduleEnabled)
		#expect(chat.selectedWorkspaceId == "w1" && chat.conversations == current)
		let disabled = try JSONValue.parse(#"{"workspace_schedules":false,"schedule_enabled":false,"schedule_unread":{}}"#)
		let none = try CloudScheduleReminders.parse(disabled)
		#expect(!none.workspaceSchedules && !none.scheduleEnabled && none.scheduleUnread.isEmpty)
		for text in [
			#"{"workspace_schedules":true,"schedule_enabled":true}"#,
			#"{"workspace_schedules":true,"schedule_unread":{}}"#,
			#"{"schedule_enabled":true,"schedule_unread":{}}"#,
			#"{"workspace_schedules":true,"schedule_enabled":true,"schedule_unread":{"w2":-1}}"#
		] {
			let data = try JSONValue.parse(text)
			#expect(throws: CloudFileIssue.failed) { try CloudScheduleReminders.parse(data) }
		}
	}

	@Test func runningCannotChangeCompletedCanBeScheduledAgainAndSpaceRemovalRequiresCleanup() async throws {
		let api = FakeCloudAPI()
		let (chat, book) = try await open(api)
		await book.refresh()
		let running = try #require(book.items.first { $0.state == .running })
		await #expect(throws: CloudFileIssue.conflict) { try await book.remove(running) }
		await #expect(throws: CloudFileIssue.conflict) { try await book.update(running, nextAt: nil) }
		let completed = try #require(book.items.first { $0.state == .completed })
		try await book.update(completed, nextAt: future + 60_000)
		#expect(book.items.last?.state == .active)
		api.schedulesBlockRemoval = true
		#expect(await !chat.deleteWorkspace(book.files.workspace, deleteFiles: true))
		#expect(chat.workspaceError == L10n.CloudSchedules.deleteConflict && chat.workspace("w1") != nil)
	}

	@Test func invalidNamesTimesAndServerConflictsDoNotReportSuccessOrRetry() async throws {
		let api = FakeCloudAPI()
		let (_, book) = try await open(api)
		#expect(!CloudConversationPage(conversations: [], workspaces: [], workspaceSchedules: true).workspaceSchedules)
		#expect(draft(String(repeating: "🌿", count: 80)).valid)
		for name in ["  ", "a\tb", String(repeating: "🌿", count: 81)] { #expect(!draft(name).valid) }
		#expect(!CloudScheduleDraft.future(0))
		let cases: [(String, CloudFileIssue)] = [
			("Stale", .conflict), ("Full", .scheduleLimit), ("Expired", .runnerAuth),
			("Disabled", .runnerUnavailable), ("Busy", .runnerBusy), ("Wrong", .runnerInvalid)
		]
		for (name, expected) in cases {
			await #expect(throws: expected) { try await book.create(draft(name)) }
		}
		#expect(book.items.isEmpty && !book.writing && api.refreshCount == 0)
	}

	@Test func lateListsCannotRestoreUnreadAfterReadOrCrossTheWorkspaceBoundary() async throws {
		let api = FakeCloudAPI()
		let (chat, book) = try await open(api)
		await book.refresh(scheduleId: "s")
		let result = try #require(book.runs.first)
		var waiting: CheckedContinuation<Void, Never>?
		api.beforeScheduleList = { await withCheckedContinuation { waiting = $0 } }
		let old = Task { await book.refresh() }
		try #require(await eventually { waiting != nil })
		try await book.markRead(result)
		waiting?.resume()
		await old.value
		#expect(chat.scheduleUnread.isEmpty && book.items.first?.unread == 0)
		waiting = nil
		let next = Task { await book.refresh() }
		try #require(await eventually { waiting != nil })
		api.scheduleUnread = [:]
		chat.selectWorkspace("w2")
		waiting?.resume()
		await next.value
		#expect(!book.files.supportsSchedules && book.items.first?.unread == 0 && chat.scheduleUnread.isEmpty)
		chat.signOut()
		await #expect(throws: CloudFileIssue.unavailable) { try await book.create(draft()) }
	}
}

