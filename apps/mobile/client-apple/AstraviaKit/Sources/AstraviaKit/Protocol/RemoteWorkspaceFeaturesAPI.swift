import Foundation

// MARK: - Session Activity (Plan / Todo / Background Tasks)

public struct RemotePlanSnapshot: Equatable, Sendable {
	public var content: String
	public var status: String
	public var pendingRequestId: String?
	public var permissionMode: String?

	public init(content: String, status: String = "pending-review", pendingRequestId: String? = nil, permissionMode: String? = nil) {
		self.content = content
		self.status = status
		self.pendingRequestId = pendingRequestId
		self.permissionMode = permissionMode
	}
}

public struct RemoteGitStatusEntry: Equatable, Sendable, Identifiable {
	public var id: String { "\(status):\(path)" }
	public var path: String
	public var status: String

	public init(path: String, status: String) {
		self.path = path
		self.status = status
	}
}

public struct RemoteGitStatusResponse: Equatable, Sendable {
	public var isRepo: Bool
	public var branch: String?
	public var entries: [RemoteGitStatusEntry]
	public var truncated: Bool

	public static let empty = RemoteGitStatusResponse(isRepo: false, branch: nil, entries: [])

	public init(isRepo: Bool = false, branch: String? = nil, entries: [RemoteGitStatusEntry] = [], truncated: Bool = false) {
		self.isRepo = isRepo
		self.branch = branch
		self.entries = entries
		self.truncated = truncated
	}
}

public struct RemoteTodoItem: Equatable, Sendable, Identifiable {
	public var id: String
	public var content: String
	public var status: String
	public var activeForm: String?

	public init(id: String, content: String, status: String = "pending", activeForm: String? = nil) {
		self.id = id
		self.content = content
		self.status = status
		self.activeForm = activeForm
	}
}

public struct RemoteBackgroundTask: Equatable, Sendable, Identifiable {
	public var id: String
	public var kind: String
	public var title: String
	public var status: String
	public var detail: String?

	public init(id: String, kind: String = "bash", title: String, status: String = "running", detail: String? = nil) {
		self.id = id
		self.kind = kind
		self.title = title
		self.status = status
		self.detail = detail
	}
}

public struct RemoteSessionActivitySnapshot: Equatable, Sendable {
	public var plan: RemotePlanSnapshot?
	public var permissionMode: String?
	public var todos: [RemoteTodoItem]
	public var backgroundTasks: [RemoteBackgroundTask]

	public static let empty = RemoteSessionActivitySnapshot(plan: nil, permissionMode: nil, todos: [], backgroundTasks: [])

	public init(plan: RemotePlanSnapshot? = nil, permissionMode: String? = nil, todos: [RemoteTodoItem] = [], backgroundTasks: [RemoteBackgroundTask] = []) {
		self.plan = plan
		self.permissionMode = permissionMode
		self.todos = todos
		self.backgroundTasks = backgroundTasks
	}
}

// MARK: - Knowledge Base

public struct RemoteKnowledgeRecord: Equatable, Sendable, Identifiable {
	public struct Item: Equatable, Sendable {
		public enum Kind: String, Sendable {
			case reply, tool, auth, billing, rate, context, model, network, timeout, aborted, error
		}
		public let kind: Kind
		public let text: String
	}

	public let id: String
	public let updatedAt: Double
	public let olderId: String?
	public let newerId: String?
	public let truncated: Bool
	public let items: [Item]
}

public enum KnowledgeRecordResult: Equatable, Sendable {
	case empty, failed, loaded(RemoteKnowledgeRecord)

	init(_ value: JSONValue?, requested: String?) {
		func valid(_ id: String) -> Bool {
			id.utf8.count == 24 && id.utf8.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
		}
		guard let record = value?["record"] else { self = .failed; return }
		if record == .null && requested == nil { self = .empty; return }
		guard let id = record["id"]?.stringValue, valid(id), requested == nil || requested == id,
		      let time = record["updatedAt"]?.numberValue, time.rounded() == time, (0...8_640_000_000_000_000).contains(time),
		      let truncated = record["truncated"]?.boolValue,
		      let entries = record["items"]?.arrayValue, entries.count <= 64 else { self = .failed; return }
		for key in ["olderId", "newerId"] {
			if let cursor = record[key], cursor.stringValue.map(valid) != true { self = .failed; return }
		}
		var items: [RemoteKnowledgeRecord.Item] = []
		for entry in entries {
			guard let kind = entry["kind"]?.stringValue.flatMap(RemoteKnowledgeRecord.Item.Kind.init(rawValue:)),
			      let text = entry["text"]?.stringValue, text.utf16.count <= 2001 else { self = .failed; return }
			items.append(.init(kind: kind, text: text))
		}
		self = .loaded(RemoteKnowledgeRecord(
			id: id, updatedAt: time, olderId: record["olderId"]?.stringValue, newerId: record["newerId"]?.stringValue,
			truncated: truncated, items: items
		))
	}
}

public struct RemoteKnowledgeBase: Equatable, Sendable, Identifiable {
	public var id: String
	public var name: String
	public var isDefault: Bool
	public var updatedAt: Double
	public var fileCount: Int

	public init(id: String, name: String, isDefault: Bool = false, updatedAt: Double = 0, fileCount: Int = 0) {
		self.id = id
		self.name = name
		self.isDefault = isDefault
		self.updatedAt = updatedAt
		self.fileCount = fileCount
	}
}

public struct RemoteKnowledgeEntry: Equatable, Sendable, Identifiable, Hashable {
	public var id: String
	public var name: String
	public var type: String
	public var size: Double
	public var childCount: Int
	public var status: String?
	public var hasWiki: Bool
	public var revision: String?

	public var isDirectory: Bool { type == "directory" }

	public init(
		id: String,
		name: String,
		type: String = "file",
		size: Double = 0,
		childCount: Int = 0,
		status: String? = nil,
		hasWiki: Bool = false,
		revision: String? = nil
	) {
		self.id = id
		self.name = name
		self.type = type
		self.size = size
		self.childCount = childCount
		self.status = status
		self.hasWiki = hasWiki
		self.revision = revision
	}
}

public struct RemoteKnowledgeReadResponse: Equatable, Sendable {
	public var name: String
	public var mimeType: String
	public var dataBase64: String
	public var size: Int
	public var isWiki: Bool

	public var data: Data? { Data(base64Encoded: dataBase64) }

	public init(name: String, mimeType: String, dataBase64: String, size: Int, isWiki: Bool) {
		self.name = name
		self.mimeType = mimeType
		self.dataBase64 = dataBase64
		self.size = size
		self.isWiki = isWiki
	}
}

// MARK: - Agent Teams

public struct TeamDeleteImpact: Equatable, Sendable, Decodable {
	public let teamId: String
	public let teamRevision: Int
	public let teamName: String
	public let deletesTeam: Bool
	public let nextLeaderName: String?
}

public struct RemoteAgentProfileSummary: Equatable, Sendable, Identifiable {
	public var id: String
	public var name: String
	public var role: String
	public var description: String
	public var modelKey: String?

	public var libraryHandle: String?
	public var editableRevision: Int?
	public var deleteImpact: [TeamDeleteImpact]?

	public init(id: String, name: String, role: String = "", description: String = "", modelKey: String? = nil, libraryHandle: String? = nil, editableRevision: Int? = nil, deleteImpact: [TeamDeleteImpact]? = nil) {
		self.editableRevision = editableRevision
		self.deleteImpact = deleteImpact
		self.libraryHandle = libraryHandle
		self.id = id
		self.name = name
		self.role = role
		self.description = description
		self.modelKey = modelKey
	}
}

public struct RemoteTeamMemberSummary: Equatable, Sendable, Identifiable {
	public var id: String
	public var handle: String
	public var name: String
	public var role: String
	public var isLeader: Bool

	public var bindingKind: String?
	public var responsibility: String?

	public init(id: String, handle: String, name: String, role: String = "", isLeader: Bool = false, bindingKind: String? = nil, responsibility: String? = nil) {
		self.bindingKind = bindingKind
		self.responsibility = responsibility
		self.id = id
		self.handle = handle
		self.name = name
		self.role = role
		self.isLeader = isLeader
	}
}

public struct RemoteTeamMessageMention: Equatable, Sendable {
	public var participantId: String
	public var handle: String
	public var start: Int
	public var end: Int

	public init(participantId: String, handle: String, start: Int, end: Int) {
		self.participantId = participantId
		self.handle = handle
		self.start = start
		self.end = end
	}
}

public struct RemoteTeamSummary: Equatable, Sendable, Identifiable {
	public var id: String
	public var name: String
	public var description: String
	public var leaderMemberId: String
	public var maxAutomaticRetries: Int?
	public var members: [RemoteTeamMemberSummary]

	public var editableRevision: Int?

	public init(id: String, name: String, description: String = "", leaderMemberId: String = "", members: [RemoteTeamMemberSummary] = [], editableRevision: Int? = nil, maxAutomaticRetries: Int? = nil) {
		self.maxAutomaticRetries = maxAutomaticRetries
		self.editableRevision = editableRevision
		self.id = id
		self.name = name
		self.description = description
		self.leaderMemberId = leaderMemberId
		self.members = members
	}
}

public struct RemoteTeamSessionSummary: Equatable, Sendable, Identifiable {
	public var id: String
	public var teamId: String
	public var teamName: String
	public var title: String
	public var coordinationSessionPath: String
	public var updatedAt: Double

	public init(id: String, teamId: String, teamName: String = "", title: String = "", coordinationSessionPath: String = "", updatedAt: Double = 0) {
		self.id = id
		self.teamId = teamId
		self.teamName = teamName
		self.title = title
		self.coordinationSessionPath = coordinationSessionPath
		self.updatedAt = updatedAt
	}
}

public struct RemoteTeamMessage: Equatable, Sendable, Identifiable {
	public var id: String
	public var role: String
	public var senderId: String?
	public var senderName: String?
	public var attachmentNames: [String]
	public var content: String
	public var timestamp: Double

	public init(id: String, role: String, senderId: String? = nil, senderName: String? = nil, content: String, timestamp: Double = 0, attachmentNames: [String] = []) {
		self.attachmentNames = attachmentNames
		self.id = id
		self.role = role
		self.senderId = senderId
		self.senderName = senderName
		self.content = content
		self.timestamp = timestamp
	}
}

public struct RemoteTeamActivity: Equatable, Sendable, Identifiable {
	public var id: String { memberId }
	public var memberId: String
	public var memberName: String
	public var status: String
	public var detail: String?

	public init(memberId: String, memberName: String, status: String = "idle", detail: String? = nil) {
		self.memberId = memberId
		self.memberName = memberName
		self.status = status
		self.detail = detail
	}
}

public struct RemoteTeamSessionSnapshot: Equatable, Sendable {
	public var session: RemoteTeamSessionSummary
	public var messages: [RemoteTeamMessage]
	public var activities: [RemoteTeamActivity]

	public init(session: RemoteTeamSessionSummary, messages: [RemoteTeamMessage] = [], activities: [RemoteTeamActivity] = []) {
		self.session = session
		self.messages = messages
		self.activities = activities
	}
}

public struct RemoteTeamCatalogResponse: Equatable, Sendable {
	public var agents: [RemoteAgentProfileSummary]
	public var teams: [RemoteTeamSummary]
	public var sessions: [RemoteTeamSessionSummary]

	public static let empty = RemoteTeamCatalogResponse(agents: [], teams: [], sessions: [])

	public init(agents: [RemoteAgentProfileSummary] = [], teams: [RemoteTeamSummary] = [], sessions: [RemoteTeamSessionSummary] = []) {
		self.agents = agents
		self.teams = teams
		self.sessions = sessions
	}
}

// MARK: - Batch Tasks

public enum BatchCreationResult: Sendable {
	case created, nameTaken, failed
}

public extension RemoteProjectSummary {
	var canBeBatchSource: Bool { !isConversation && !cwd.lowercased().hasPrefix("ssh://") }
}

public struct RemoteBatchCreateRequest: Sendable {
	public let name: String
	public let prompt: String
	public let folders: [String]
	public let concurrency: Int
	public let fullAccess: Bool

	public let configuration: RemoteBatchConfiguration?
	public let inheritAccess: Bool

	public init(name: String, prompt: String, folders: [String], concurrency: Int, fullAccess: Bool,
				configuration: RemoteBatchConfiguration? = nil, inheritAccess: Bool = false) {
		self.configuration = configuration
		self.inheritAccess = inheritAccess
		self.name = name.trimmingCharacters(in: .whitespacesAndNewlines)
		self.prompt = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
		self.folders = folders
		self.concurrency = concurrency
		self.fullAccess = fullAccess
	}

	public var nameIsValid: Bool {
		!name.isEmpty && name != "." && name != ".." && name.rangeOfCharacter(from: .controlCharacters.union(CharacterSet(charactersIn: "/\\:"))) == nil
	}

	public func isValid(projects: [RemoteProjectSummary], editing: Bool = false) -> Bool {
		let available = Set(projects.filter(\.canBeBatchSource).map(\.cwd))
		return (editing ? configuration != nil : nameIsValid && !folders.isEmpty && !inheritAccess) &&
			configuration?.valid != false && !prompt.isEmpty && (1...64).contains(concurrency) &&
			Set(folders).count == folders.count && folders.allSatisfy(available.contains)
	}

	func json(editing project: RemoteBatchProjectSummary? = nil) -> JSONValue {
		var fields = project?.batchRevision ?? ["name": .string(name)]
		fields["prompt"] = .string(prompt)
		fields["folders"] = .array(folders.map(JSONValue.string))
		fields["concurrency"] = .number(Double(concurrency))
		fields["executionMode"] = .string(inheritAccess ? "inherit" : (fullAccess ? "full-access" : "sandbox"))
		if let configuration { fields["configuration"] = configuration.json }
		return .object(fields)
	}
}

public struct RemoteBatchTaskItem: Equatable, Sendable, Identifiable {
	public var id: String
	public var name: String
	public var status: String
	public var error: String?
	public var sessionId: String?
	public var updatedAt: Double

	public init(id: String, name: String, status: String = "pending", error: String? = nil, sessionId: String? = nil, updatedAt: Double = 0) {
		self.id = id
		self.name = name
		self.status = status
		self.error = error
		self.sessionId = sessionId
		self.updatedAt = updatedAt
	}
}

public struct RemoteBatchProjectSummary: Equatable, Sendable, Identifiable {
	public var id: String
	public var name: String
	public var prompt: String
	public var concurrency: Int
	public var executionMode: String?
	public var total: Int
	public var completed: Int
	public var running: Int
	public var failed: Int
	public var pending: Int
	public var paused: Int
	public var updatedAt: Double
	public var tasks: [RemoteBatchTaskItem]

	public init(
		id: String,
		name: String,
		prompt: String = "",
		concurrency: Int = 1,
		executionMode: String? = nil,
		total: Int = 0,
		completed: Int = 0,
		running: Int = 0,
		failed: Int = 0,
		pending: Int = 0,
		paused: Int = 0,
		updatedAt: Double = 0,
		tasks: [RemoteBatchTaskItem] = []
	) {
		self.id = id
		self.name = name
		self.prompt = prompt
		self.concurrency = concurrency
		self.executionMode = executionMode
		self.total = total
		self.completed = completed
		self.running = running
		self.failed = failed
		self.pending = pending
		self.paused = paused
		self.updatedAt = updatedAt
		self.tasks = tasks
	}
}

// MARK: - Archived Sessions

public struct RemoteArchivedSession: Equatable, Sendable, Identifiable {
	public var id: String
	public var path: String
	public var title: String
	public var projectCwd: String
	public var projectName: String
	public var archivedAt: Double

	public init(id: String, path: String, title: String, projectCwd: String = "", projectName: String = "", archivedAt: Double = 0) {
		self.id = id
		self.path = path
		self.title = title
		self.projectCwd = projectCwd
		self.projectName = projectName
		self.archivedAt = archivedAt
	}
}

// MARK: - Parsers

extension RemoteAPI {
	public static func readSessionActivity(_ value: JSONValue?) -> RemoteSessionActivitySnapshot {
		guard let value, value.isObject else { return .empty }
		let plan: RemotePlanSnapshot? = {
			guard let obj = value["plan"], obj.isObject,
			      let content = obj["content"]?.stringValue
			else { return nil }
			if content.isEmpty && (obj["pendingRequestId"]?.stringValue ?? "").isEmpty { return nil }
			return RemotePlanSnapshot(
				content: content,
				status: obj["status"]?.stringValue ?? "pending-review",
				pendingRequestId: obj["pendingRequestId"]?.stringValue,
				permissionMode: obj["permissionMode"]?.stringValue
			)
		}()
		let todos = (value["todos"]?.arrayValue ?? []).compactMap { obj -> RemoteTodoItem? in
			guard obj.isObject, let content = obj["content"]?.stringValue, !content.isEmpty else { return nil }
			return RemoteTodoItem(
				id: obj["id"]?.stringValue ?? content,
				content: content,
				status: obj["status"]?.stringValue ?? "pending",
				activeForm: obj["activeForm"]?.stringValue
			)
		}
		let tasks = (value["backgroundTasks"]?.arrayValue ?? []).compactMap { obj -> RemoteBackgroundTask? in
			guard obj.isObject,
			      let id = obj["id"]?.stringValue, !id.isEmpty,
			      let title = obj["title"]?.stringValue, !title.isEmpty
			else { return nil }
			return RemoteBackgroundTask(
				id: id,
				kind: obj["kind"]?.stringValue ?? "bash",
				title: title,
				status: obj["status"]?.stringValue ?? "running",
				detail: obj["detail"]?.stringValue
			)
		}
		return RemoteSessionActivitySnapshot(plan: plan, permissionMode: value["permissionMode"]?.stringValue, todos: todos, backgroundTasks: tasks)
	}

	public static func readGitStatus(_ value: JSONValue?) -> RemoteGitStatusResponse {
		guard let value, value.isObject else { return .empty }
		let entries = (value["entries"]?.arrayValue ?? []).compactMap { obj -> RemoteGitStatusEntry? in
			guard obj.isObject,
			      let path = obj["path"]?.stringValue, !path.isEmpty,
			      let status = obj["status"]?.stringValue, !status.isEmpty
			else { return nil }
			return RemoteGitStatusEntry(path: path, status: status)
		}
		return RemoteGitStatusResponse(
			isRepo: value["isRepo"]?.boolValue == true,
			branch: value["branch"]?.stringValue,
			entries: entries,
			truncated: value["truncated"]?.boolValue == true
		)
	}

	public static func readKnowledgeList(_ value: JSONValue?) -> (processing: Bool, bases: [RemoteKnowledgeBase]) {
		guard let value, value.isObject else { return (false, []) }
		let bases = (value["bases"]?.arrayValue ?? []).compactMap { obj -> RemoteKnowledgeBase? in
			guard obj.isObject, let id = obj["id"]?.stringValue, !id.isEmpty else { return nil }
			return RemoteKnowledgeBase(
				id: id,
				name: obj["name"]?.stringValue ?? id,
				isDefault: obj["isDefault"]?.boolValue == true,
				updatedAt: obj["updatedAt"]?.numberValue ?? 0,
				fileCount: Int(obj["fileCount"]?.numberValue ?? 0)
			)
		}
		return (value["processing"]?.boolValue == true, bases)
	}

	public static func readKnowledgeDir(_ value: JSONValue?) -> [RemoteKnowledgeEntry] {
		(value?["entries"]?.arrayValue ?? []).compactMap { obj -> RemoteKnowledgeEntry? in
			guard obj.isObject, let id = obj["id"]?.stringValue, !id.isEmpty else { return nil }
			return RemoteKnowledgeEntry(
				id: id,
				name: obj["name"]?.stringValue ?? id,
				type: obj["type"]?.stringValue ?? "file",
				size: obj["size"]?.numberValue ?? 0,
				childCount: Int(obj["childCount"]?.numberValue ?? 0),
				status: obj["status"]?.stringValue,
				hasWiki: obj["hasWiki"]?.boolValue == true,
				revision: readFileVersion(obj, key: "revision")
			)
		}
	}

	public static func readKnowledgeFile(_ value: JSONValue?) -> RemoteKnowledgeReadResponse? {
		guard let value, value.isObject, let name = value["name"]?.stringValue, !name.isEmpty else { return nil }
		return RemoteKnowledgeReadResponse(
			name: name,
			mimeType: value["mimeType"]?.stringValue ?? "application/octet-stream",
			dataBase64: value["dataBase64"]?.stringValue ?? "",
			size: Int(value["size"]?.numberValue ?? 0),
			isWiki: value["isWiki"]?.boolValue == true
		)
	}

	static func readSessionAgents(_ value: JSONValue?) -> [RemoteAgentProfileSummary]? {
		guard let raw = value?["agents"]?.arrayValue else { return nil }
		let agents = readTeamCatalog(value).agents
		guard agents.count == raw.count, Set(agents.map(\.id)).count == agents.count,
		      agents.allSatisfy({ $0.libraryHandle?.isEmpty == false && !$0.name.isEmpty }) else { return nil }
		return agents
	}

	public static func readTeamCatalog(_ value: JSONValue?) -> RemoteTeamCatalogResponse {
		guard let value, value.isObject else { return .empty }
		let agents = (value["agents"]?.arrayValue ?? []).compactMap { obj -> RemoteAgentProfileSummary? in
			guard obj.isObject, let id = obj["id"]?.stringValue, !id.isEmpty else { return nil }
			return RemoteAgentProfileSummary(
				id: id,
				name: obj["name"]?.stringValue ?? id,
				role: obj["role"]?.stringValue ?? "",
				description: obj["description"]?.stringValue ?? "",
				modelKey: obj["modelKey"]?.stringValue,
				libraryHandle: obj["libraryHandle"]?.stringValue,
				editableRevision: obj["editableRevision"]?.numberValue.flatMap(Int.init(exactly:)),
				deleteImpact: obj["deleteImpact"].flatMap { try? JSONDecoder().decode([TeamDeleteImpact].self, from: Data($0.serialized().utf8)) }
			)
		}
		let teams = (value["teams"]?.arrayValue ?? []).compactMap { obj -> RemoteTeamSummary? in
			guard obj.isObject, let id = obj["id"]?.stringValue, !id.isEmpty else { return nil }
			let members = (obj["members"]?.arrayValue ?? []).compactMap { m -> RemoteTeamMemberSummary? in
				guard m.isObject, let mid = m["id"]?.stringValue, !mid.isEmpty else { return nil }
				return RemoteTeamMemberSummary(
					id: mid,
					handle: m["handle"]?.stringValue ?? mid,
					name: m["name"]?.stringValue ?? mid,
					role: m["role"]?.stringValue ?? "",
					isLeader: m["isLeader"]?.boolValue == true,
					bindingKind: m["bindingKind"]?.stringValue,
					responsibility: m["responsibility"]?.stringValue
				)
			}
			return RemoteTeamSummary(
				id: id,
				name: obj["name"]?.stringValue ?? id,
				description: obj["description"]?.stringValue ?? "",
				leaderMemberId: obj["leaderMemberId"]?.stringValue ?? "",
				members: members,
				editableRevision: members.count == obj["members"]?.arrayValue?.count
					? obj["editableRevision"]?.numberValue.flatMap(Int.init(exactly:)) : nil,
				maxAutomaticRetries: obj["maxAutomaticRetries"]?.numberValue.flatMap(Int.init(exactly:))
			)
		}
		let sessions = (value["sessions"]?.arrayValue ?? []).compactMap { obj -> RemoteTeamSessionSummary? in
			guard obj.isObject,
			      let id = obj["id"]?.stringValue, !id.isEmpty,
			      let teamId = obj["teamId"]?.stringValue, !teamId.isEmpty
			else { return nil }
			return RemoteTeamSessionSummary(
				id: id,
				teamId: teamId,
				teamName: obj["teamName"]?.stringValue ?? "",
				title: obj["title"]?.stringValue ?? "",
				coordinationSessionPath: obj["coordinationSessionPath"]?.stringValue ?? "",
				updatedAt: obj["updatedAt"]?.numberValue ?? 0
			)
		}
		return RemoteTeamCatalogResponse(agents: agents, teams: teams, sessions: sessions)
	}

	public static func readTeamSessionSnapshot(_ value: JSONValue?) -> RemoteTeamSessionSnapshot? {
		guard let value, value.isObject, let s = value["session"], s.isObject,
		      let id = s["id"]?.stringValue, !id.isEmpty,
		      let teamId = s["teamId"]?.stringValue, !teamId.isEmpty
		else { return nil }
		let session = RemoteTeamSessionSummary(
			id: id,
			teamId: teamId,
			teamName: s["teamName"]?.stringValue ?? "",
			title: s["title"]?.stringValue ?? "",
			coordinationSessionPath: s["coordinationSessionPath"]?.stringValue ?? "",
			updatedAt: s["updatedAt"]?.numberValue ?? 0
		)
		let messages = (value["messages"]?.arrayValue ?? []).compactMap { m -> RemoteTeamMessage? in
			guard m.isObject, let mid = m["id"]?.stringValue, !mid.isEmpty else { return nil }
			return RemoteTeamMessage(
				id: mid,
				role: m["role"]?.stringValue ?? "assistant",
				senderId: m["senderId"]?.stringValue,
				senderName: m["senderName"]?.stringValue,
				content: m["content"]?.stringValue ?? "",
				timestamp: m["timestamp"]?.numberValue ?? 0,
				attachmentNames: m["attachmentNames"]?.arrayValue?.compactMap(\.stringValue) ?? []
			)
		}
		let activities = (value["activities"]?.arrayValue ?? []).compactMap { a -> RemoteTeamActivity? in
			guard a.isObject, let mid = a["memberId"]?.stringValue, !mid.isEmpty else { return nil }
			return RemoteTeamActivity(
				memberId: mid,
				memberName: a["memberName"]?.stringValue ?? mid,
				status: a["status"]?.stringValue ?? "idle",
				detail: a["detail"]?.stringValue
			)
		}
		return RemoteTeamSessionSnapshot(session: session, messages: messages, activities: activities)
	}

	public static func readBatchProjects(_ value: JSONValue?) -> [RemoteBatchProjectSummary] {
		(value?["projects"]?.arrayValue ?? []).compactMap { obj -> RemoteBatchProjectSummary? in
			guard obj.isObject, let id = obj["id"]?.stringValue, !id.isEmpty else { return nil }
			let tasks = (obj["tasks"]?.arrayValue ?? []).compactMap { t -> RemoteBatchTaskItem? in
				guard t.isObject, let tid = t["id"]?.stringValue, !tid.isEmpty else { return nil }
				return RemoteBatchTaskItem(
					id: tid,
					name: t["name"]?.stringValue ?? tid,
					status: t["status"]?.stringValue ?? "pending",
					error: t["error"]?.stringValue,
					sessionId: t["sessionId"]?.stringValue,
					updatedAt: t["updatedAt"]?.numberValue ?? 0
				)
			}
			return RemoteBatchProjectSummary(
				id: id,
				name: obj["name"]?.stringValue ?? id,
				prompt: obj["prompt"]?.stringValue ?? "",
				concurrency: Int(obj["concurrency"]?.numberValue ?? 1),
				executionMode: obj["executionMode"]?.stringValue,
				total: Int(obj["total"]?.numberValue ?? Double(tasks.count)),
				completed: Int(obj["completed"]?.numberValue ?? 0),
				running: Int(obj["running"]?.numberValue ?? 0),
				failed: Int(obj["failed"]?.numberValue ?? 0),
				pending: Int(obj["pending"]?.numberValue ?? 0),
				paused: Int(obj["paused"]?.numberValue ?? 0),
				updatedAt: obj["updatedAt"]?.numberValue ?? 0,
				tasks: tasks
			)
		}
	}

	public static func readArchivedSessions(_ value: JSONValue?) -> [RemoteArchivedSession] {
		(value?["sessions"]?.arrayValue ?? []).compactMap { obj -> RemoteArchivedSession? in
			guard obj.isObject, let path = obj["path"]?.stringValue, !path.isEmpty else { return nil }
			return RemoteArchivedSession(
				id: obj["id"]?.stringValue ?? path,
				path: path,
				title: obj["title"]?.stringValue ?? path,
				projectCwd: obj["projectCwd"]?.stringValue ?? "",
				projectName: obj["projectName"]?.stringValue ?? "",
				archivedAt: obj["archivedAt"]?.numberValue ?? 0
			)
		}
	}
}
