import Foundation

public enum CloudScheduleCycle: String, Sendable, CaseIterable {
	case once, daily, weekly
}

public struct CloudScheduleDraft: Sendable {
	public let name: String
	public let file: CloudProjectFile
	public let stdin: String
	public let files: [CloudProjectFile]
	public let cycle: CloudScheduleCycle
	public let nextAt: Int64

	public init(name: String, file: CloudProjectFile, stdin: String, files: [CloudProjectFile], cycle: CloudScheduleCycle, nextAt: Int64) {
		self.name = name.trimmingCharacters(in: .whitespacesAndNewlines)
		self.file = file
		self.stdin = stdin
		self.files = files
		self.cycle = cycle
		self.nextAt = nextAt
	}

	public static func validName(_ name: String) -> Bool {
		let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
		return (1...80).contains(trimmed.unicodeScalars.count) &&
			!trimmed.unicodeScalars.contains { $0.properties.generalCategory == .control }
	}

	public static func future(_ time: Int64) -> Bool { time > Int64(Date.now.timeIntervalSince1970 * 1000) }

	@MainActor public var valid: Bool {
		Self.validName(name) && Self.future(nextAt) && CloudScriptRunner.validInputs(file: file, stdin: stdin, files: files)
	}
}

private extension JSONValue {
	var integer: Int? { numberValue.flatMap(Int.init(exactly:)) }
	var millis: Int64? { numberValue.flatMap(Int64.init(exactly:)) }
}

public struct CloudScheduleReminders: Sendable {
	public let workspaceSchedules: Bool
	public let scheduleEnabled: Bool
	public let scheduleUnread: [String: Int]

	static func parse(_ data: JSONValue, fromDirectory: Bool = false) throws -> Self {
		let supported = data["workspace_schedules"]?.boolValue
		let enabled = data["schedule_enabled"]?.boolValue
		let unread = data["schedule_unread"]
		// Older directory responses may omit these fields. The dedicated endpoint always supplies all three.
		if !fromDirectory && (supported == nil || enabled == nil || unread?.objectValue == nil) { throw CloudFileIssue.failed }
		guard supported == true else { return Self(workspaceSchedules: false, scheduleEnabled: false, scheduleUnread: [:]) }
		guard let entries = (unread ?? .object([:])).objectValue else { throw CloudFileIssue.failed }
		let counts = try entries.mapValues { value in
			guard let count = value.integer, (1...400).contains(count) else { throw CloudFileIssue.failed }
			return count
		}
		return Self(workspaceSchedules: true, scheduleEnabled: enabled == true, scheduleUnread: counts)
	}
}

public struct CloudScriptSchedule: Identifiable, Sendable {
	public enum State: String, Sendable { case active, paused, running, completed }
	public struct Input: Identifiable, Sendable {
		public let id, path: String
		public let revision: Int
	}

	public let id, workspaceId, name, fileId, path: String
	public let fileRevision: Int
	public let stdin: String
	public let files: [Input]
	public let cycle: CloudScheduleCycle
	public let state: State
	public let nextAt, startedAt: Int64
	public let revision: Int
	public let createdAt: Int64
	public internal(set) var unread: Int

	@MainActor static func parse(_ data: JSONValue, workspaceId: String) throws -> Self {
		guard let id = data["id"]?.stringValue, !id.isEmpty, data["workspace_id"]?.stringValue == workspaceId,
		      let name = data["name"]?.stringValue, CloudScheduleDraft.validName(name),
		      let fileId = data["file_id"]?.stringValue, !fileId.isEmpty,
		      let path = data["path"]?.stringValue, CloudProjectFile.validPath(path),
		      let fileRevision = data["file_revision"]?.integer, fileRevision >= 1,
		      let stdin = data["stdin"]?.stringValue, CloudScriptRunner.validStdin(stdin),
		      let inputs = data["files"]?.arrayValue, inputs.count <= CloudScriptRunner.maxFiles,
		      let cycle = data["cycle"]?.stringValue.flatMap(CloudScheduleCycle.init(rawValue:)),
		      let state = data["state"]?.stringValue.flatMap(State.init(rawValue:)),
		      let nextAt = data["next_at"]?.millis, nextAt > 0,
		      let startedAt = data["started_at"]?.millis, startedAt >= 0,
		      let revision = data["revision"]?.integer, revision >= 1,
		      let createdAt = data["created_at"]?.millis,
		      let unread = data["unread"]?.integer, (0...20).contains(unread) else { throw CloudFileIssue.failed }
		var ids = Set([fileId])
		let files = try inputs.map { input -> Input in
			guard let key = input["id"]?.stringValue, !key.isEmpty, ids.insert(key).inserted,
			      let path = input["path"]?.stringValue, CloudProjectFile.validPath(path),
			      let revision = input["revision"]?.integer, revision >= 1 else { throw CloudFileIssue.failed }
			return Input(id: key, path: path, revision: revision)
		}
		return Self(id: id, workspaceId: workspaceId, name: name, fileId: fileId, path: path, fileRevision: fileRevision,
		            stdin: stdin, files: files, cycle: cycle, state: state, nextAt: nextAt, startedAt: startedAt,
		            revision: revision, createdAt: createdAt, unread: unread)
	}
}

public struct CloudScheduleRun: Identifiable, Sendable {
	public enum Status: String, Sendable {
		case ok, timeout, stale, unavailable, interrupted, busy
		case compileError = "compile_error"
		case runtimeError = "runtime_error"
		case memoryLimit = "memory_limit"
	}

	public let id, scheduleId, workspaceId: String
	public let status: Status
	public let stdout, stderr: String
	public let truncated: Bool
	public let durationMs: Int
	public let dueAt, startedAt: Int64
	public internal(set) var unread: Bool

	static func parse(_ data: JSONValue, schedule: CloudScriptSchedule) throws -> Self {
		guard let id = data["id"]?.stringValue, !id.isEmpty,
		      data["schedule_id"]?.stringValue == schedule.id, data["workspace_id"]?.stringValue == schedule.workspaceId,
		      let status = data["status"]?.stringValue.flatMap(Status.init(rawValue:)),
		      let stdout = data["stdout"]?.stringValue, let stderr = data["stderr"]?.stringValue,
		      stdout.utf8.count + stderr.utf8.count <= 65_536, let truncated = data["truncated"]?.boolValue,
		      let durationMs = data["duration_ms"]?.integer, durationMs >= 0,
		      let dueAt = data["due_at"]?.millis, let startedAt = data["started_at"]?.millis,
		      let unread = data["unread"]?.boolValue else { throw CloudFileIssue.failed }
		return Self(id: id, scheduleId: schedule.id, workspaceId: schedule.workspaceId, status: status, stdout: stdout,
		            stderr: stderr, truncated: truncated, durationMs: durationMs, dueAt: dueAt, startedAt: startedAt, unread: unread)
	}
}

extension URLSessionCloudAPI {
	public func fetchScheduleReminders(serverUrl: String, accessToken: String) async throws -> CloudScheduleReminders {
		let url = "\(normalize(serverUrl))/api/v1/cloud-schedule-reminders"
		let data = try await sendJSON(url: url, method: "GET", bearer: accessToken)
		return try CloudScheduleReminders.parse(data)
	}

	private func scheduleURL(_ server: String, _ workspace: String, _ schedule: String? = nil) throws -> String {
		var url = "\(normalize(server))/api/v1/cloud-workspaces/\(try encodedID(workspace))/schedules"
		if let schedule { url += "/\(try encodedID(schedule))" }
		return url
	}

	public func listSchedules(serverUrl: String, accessToken: String, workspaceId: String) async throws -> [CloudScriptSchedule] {
		let data = try await sendJSON(url: scheduleURL(serverUrl, workspaceId), method: "GET", bearer: accessToken)
		guard let rows = data["items"]?.arrayValue, rows.count <= 20 else { throw CloudFileIssue.failed }
		let items = try rows.map { try CloudScriptSchedule.parse($0, workspaceId: workspaceId) }
		guard Set(items.map(\.id)).count == items.count else { throw CloudFileIssue.failed }
		return items
	}

	public func createSchedule(serverUrl: String, accessToken: String, draft: CloudScheduleDraft) async throws -> CloudScriptSchedule {
		guard draft.valid else { throw CloudFileIssue.invalid }
		let url = try scheduleURL(serverUrl, draft.file.workspaceId)
		let refs: [[String: Any]] = draft.files.map { ["id": $0.id, "revision": $0.revision] }
		let body: [String: Any] = [
			"name": draft.name, "file_id": draft.file.id, "file_revision": draft.file.revision,
			"stdin": draft.stdin, "files": refs, "cycle": draft.cycle.rawValue, "next_at": draft.nextAt
		]
		let data = try await sendJSON(url: url, method: "POST", bearer: accessToken, body: body)
		let task = try CloudScriptSchedule.parse(data, workspaceId: draft.file.workspaceId)
		guard task.fileId == draft.file.id, task.fileRevision == draft.file.revision, task.cycle == draft.cycle,
		      task.nextAt == draft.nextAt, task.state == .active else { throw CloudFileIssue.failed }
		return task
	}

	public func updateSchedule(
		serverUrl: String, accessToken: String, schedule: CloudScriptSchedule, nextAt: Int64?
	) async throws -> CloudScriptSchedule {
		guard schedule.state != .running else { throw CloudFileIssue.conflict }
		let url = try scheduleURL(serverUrl, schedule.workspaceId, schedule.id)
		let state: CloudScriptSchedule.State = nextAt == nil ? .paused : .active
		var body: [String: Any] = ["revision": schedule.revision, "state": state.rawValue]
		if let nextAt {
			guard CloudScheduleDraft.future(nextAt) else { throw CloudFileIssue.invalid }
			body["next_at"] = nextAt
		}
		let data = try await sendJSON(url: url, method: "PATCH", bearer: accessToken, body: body)
		let result = try CloudScriptSchedule.parse(data, workspaceId: schedule.workspaceId)
		guard result.id == schedule.id, result.revision > schedule.revision, result.state == state,
		      nextAt == nil || nextAt == result.nextAt else { throw CloudFileIssue.failed }
		return result
	}

	public func deleteSchedule(serverUrl: String, accessToken: String, schedule: CloudScriptSchedule) async throws {
		guard schedule.state != .running else { throw CloudFileIssue.conflict }
		let url = try scheduleURL(serverUrl, schedule.workspaceId, schedule.id) + "?revision=\(schedule.revision)"
		let data = try await sendJSON(url: url, method: "DELETE", bearer: accessToken)
		guard data["deleted"]?.boolValue == true else { throw CloudFileIssue.failed }
	}

	public func listScheduleRuns(serverUrl: String, accessToken: String, schedule: CloudScriptSchedule) async throws -> [CloudScheduleRun] {
		let url = try scheduleURL(serverUrl, schedule.workspaceId, schedule.id) + "/runs"
		let data = try await sendJSON(url: url, method: "GET", bearer: accessToken)
		guard let rows = data["items"]?.arrayValue, rows.count <= 20 else { throw CloudFileIssue.failed }
		let items = try rows.map { try CloudScheduleRun.parse($0, schedule: schedule) }
		guard Set(items.map(\.id)).count == items.count else { throw CloudFileIssue.failed }
		return items
	}

	public func markScheduleRunRead(serverUrl: String, accessToken: String, run: CloudScheduleRun) async throws {
		let url = try scheduleURL(serverUrl, run.workspaceId, run.scheduleId) + "/runs/\(encodedID(run.id))/read"
		let data = try await sendJSON(url: url, method: "POST", bearer: accessToken, body: [:])
		guard data["read"]?.boolValue == true else { throw CloudFileIssue.failed }
	}
}

