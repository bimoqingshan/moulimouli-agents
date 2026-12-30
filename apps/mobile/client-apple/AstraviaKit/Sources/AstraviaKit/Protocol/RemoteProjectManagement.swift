import Foundation

public struct ManagedProject: Decodable, Equatable, Identifiable, Sendable {
	public let id: String
	public let name: String
	public let folder: String
	public let archived: Bool
}

public struct ProjectJob: Decodable, Equatable, Sendable {
	public enum Status: String, Decodable, Sendable { case confirming, running, done, declined, failed, cancelled }
	public enum Kind: String, Decodable, Sendable { case clone, choose, importZip = "import", exportZip = "export", pullRequest }
	public let id: String
	public let kind: Kind
	public let name: String?
	public let status: Status
	public let missingSources: Int?
	public var active: Bool { status == .confirming || status == .running }
}

public struct ProjectCatalog: Decodable, Equatable, Sendable {
	public let version: String
	public let projects: [ManagedProject]
	public let job: ProjectJob?
}

public struct GitWorkspace: Decodable, Equatable, Sendable {
	public struct Change: Decodable, Equatable, Identifiable, Sendable {
		public var id: String { path }
		public let path: String
		public let status: String
		public let canStage: Bool
		public let canUnstage: Bool
	}

	public struct Worktree: Decodable, Equatable, Identifiable, Sendable {
		public let id: String
		public let name: String
		public let snapshot: Bool
		public let undoable: Bool
	}

	public let version: String
	public let current: String?
	public let branches: [String]
	public let dirty: Bool
	public let hasHead: Bool
	public let canCommit: Bool
	public let truncated: Bool
	public let changes: [Change]
	public let worktrees: [Worktree]
	public let job: ProjectJob?
}

public enum ProjectChange: Equatable, Sendable {
	case create(String), open(String), clone(String), cancelClone(String), choose, importZip, exportZip(String)
	case rename(String, String), archive(String), unarchive(String), remove(String), chat(String)

	var fields: [String: JSONValue] {
		switch self {
		case let .create(name): ["action": "create", "name": .string(name)]
		case let .open(name): ["action": "open", "name": .string(name)]
		case let .clone(url): ["action": "clone", "url": .string(url)]
		case let .cancelClone(id): ["action": "cancelClone", "jobId": .string(id)]
		case .choose: ["action": "choose"]
		case .importZip: ["action": "import"]
		case let .exportZip(id): ["action": "export", "projectId": .string(id)]
		case let .rename(id, name): ["action": "rename", "projectId": .string(id), "name": .string(name)]
		case let .archive(id): ["action": "archive", "projectId": .string(id)]
		case let .unarchive(id): ["action": "unarchive", "projectId": .string(id)]
		case let .remove(id): ["action": "remove", "projectId": .string(id)]
		case let .chat(id): ["action": "chat", "projectId": .string(id)]
		}
	}
}

public enum GitChange: Equatable, Sendable {
	case checkout(String), branch(String), worktree(String), pullRequest(Int)
	case stage(String), unstage(String), preview(String), commit(String)
	case chat(String), apply(String), undo(String), restore(String)

	var fields: [String: JSONValue] {
		switch self {
		case let .checkout(branch): ["action": "checkout", "branch": .string(branch)]
		case let .branch(name): ["action": "branch", "branch": .string(name)]
		case let .pullRequest(number): ["action": "pullRequest", "number": .number(Double(number))]
		case let .worktree(branch): ["action": "worktree", "branch": .string(branch)]
		case let .stage(path): ["action": "stage", "path": .string(path)]
		case let .unstage(path): ["action": "unstage", "path": .string(path)]
		case let .preview(path): ["action": "preview", "path": .string(path)]
		case let .commit(message): ["action": "commit", "message": .string(message)]
		case let .chat(id): ["action": "chat", "worktreeId": .string(id)]
		case let .apply(id): ["action": "apply", "worktreeId": .string(id)]
		case let .undo(id): ["action": "undo", "worktreeId": .string(id)]
		case let .restore(id): ["action": "restore", "worktreeId": .string(id)]
		}
	}
}

public enum ProjectIssue: String, Equatable, Sendable {
	case busy, conflict, dirty, exists, missing, invalid, notRepo, unavailable, failed
}

public enum ProjectResult: Equatable, Sendable {
	case catalog(ProjectCatalog), git(GitWorkspace), session(RemoteSessionSummary), preview(RemoteGitDiff)
	case saved, pending, applied(Int, Int), problem(ProjectIssue)
}

public enum ProjectRequest: Equatable, Sendable {
	case catalog, git(String), manage(String, ProjectChange), change(String, String, GitChange)

	var wire: (RemoteRequestMethod, JSONValue?) {
		switch self {
		case .catalog: return (.projectCatalog, nil)
		case let .git(id): return (.projectGitBranches, ["projectId": .string(id)])
		case let .manage(version, action):
			var fields = action.fields
			fields["version"] = .string(version)
			return (.projectManage, .object(fields))
		case let .change(id, version, action):
			var fields = action.fields
			fields["version"] = .string(version)
			fields["projectId"] = .string(id)
			return (.projectGitChange, .object(fields))
		}
	}

	func read(_ value: JSONValue?) -> ProjectResult {
		guard let value else { return .problem(.failed) }
		if let raw = value["status"]?.stringValue, let issue = ProjectIssue(rawValue: raw) { return .problem(issue) }
		switch (self, value["status"]?.stringValue) {
		case (.catalog, nil):
			guard let data = try? JSONDecoder().decode(ProjectCatalog.self, from: Data(value.serialized().utf8)),
			      !data.version.isEmpty, Set(data.projects.map(\.id)).count == data.projects.count,
			      data.projects.allSatisfy({ !$0.id.isEmpty && !$0.name.isEmpty }) else { return .problem(.failed) }
			return .catalog(data)
		case (.git, "ready"):
			guard let git = value["git"], let data = try? JSONDecoder().decode(GitWorkspace.self, from: Data(git.serialized().utf8)),
			      !data.version.isEmpty, Set(data.worktrees.map(\.id)).count == data.worktrees.count,
			      Set(data.changes.map(\.path)).count == data.changes.count, Set(data.branches).count == data.branches.count else { return .problem(.failed) }
			return .git(data)
		case (.manage(_, .clone), _), (.manage(_, .choose), _), (.manage(_, .importZip), _),
		     (.manage(_, .exportZip), _), (.change(_, _, .pullRequest), _):
			return value["status"]?.stringValue == "pending" ? .pending : .problem(.failed)
		case (.manage(_, .chat), "session"), (.change(_, _, .chat), "session"):
			guard let session = RemoteAPI.readSessionSummary(value["session"]) else { return .problem(.failed) }
			return .session(session)
		case let (.change(_, _, .preview(path)), "preview"):
			guard let diff = RemoteAPI.readGitDiff(value["diff"], path: path) else { return .problem(.failed) }
			return .preview(diff)
		case (.change(_, _, .apply), "applied"):
			guard let applied = value["applied"]?.numberValue.flatMap({ Int(exactly: $0) }), applied >= 0,
			      let unresolved = value["unresolved"]?.numberValue.flatMap({ Int(exactly: $0) }), unresolved >= 0 else { return .problem(.failed) }
			return .applied(applied, unresolved)
		case (.manage(_, .chat), _), (.change(_, _, .chat), _),
		     (.change(_, _, .preview), _), (.change(_, _, .apply), _): return .problem(.failed)
		case (.manage, "saved"), (.change, "saved"): return .saved
		default: return .problem(.failed)
		}
	}
}
