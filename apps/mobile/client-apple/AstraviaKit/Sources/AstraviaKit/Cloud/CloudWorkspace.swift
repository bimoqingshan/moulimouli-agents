import Foundation

public struct CloudWorkspace: Identifiable, Equatable, Sendable {
	public let id, name, instructions: String
	public let revision: Int
	public let createdAt, updatedAt: Int64

	static func parse(_ value: JSONValue) throws -> Self {
		guard let id = value["id"]?.stringValue, !id.isEmpty,
		      let name = value["name"]?.stringValue, !name.isEmpty,
		      let instructions = value["instructions"]?.stringValue,
		      let revision = value["revision"]?.numberValue.flatMap(Int.init(exactly:)), revision > 0,
		      let createdAt = value["created_at"]?.numberValue.flatMap(Int64.init(exactly:)),
		      let updatedAt = value["updated_at"]?.numberValue.flatMap(Int64.init(exactly:))
		else { throw CloudWorkspaceIssue.invalidResponse }
		return Self(id: id, name: name, instructions: instructions, revision: revision, createdAt: createdAt, updatedAt: updatedAt)
	}
}

public struct CloudWorkspaceDraft: Sendable {
	public var name: String
	public var instructions: String

	public init(name: String = "", instructions: String = "") {
		self.name = name
		self.instructions = instructions
	}

	public var normalizedName: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }
	public var valid: Bool {
		(1...80).contains(normalizedName.unicodeScalars.count) &&
			!normalizedName.unicodeScalars.contains { $0.properties.generalCategory == .control } &&
			instructions.unicodeScalars.count <= 8_000
	}
}

public struct CloudConversationPage: Sendable {
	static let limit = 50
	public let conversations: [CloudConversationSummary]
	/// A missing list identifies a server that does not support workspaces.
	public let workspaces: [CloudWorkspace]?
	public let workspaceFiles: Bool
	public let workspaceGit: Bool
	public let workspaceRun: Bool
	public let workspaceSchedules: Bool
	public let scheduleEnabled: Bool
	public let scheduleUnread: [String: Int]
	public let workspaceSchedulePush: Bool

	public init(
		conversations: [CloudConversationSummary], workspaces: [CloudWorkspace]?, workspaceFiles: Bool = false,
		workspaceGit: Bool = false, workspaceRun: Bool = false, workspaceSchedules: Bool = false,
		scheduleEnabled: Bool = false, scheduleUnread: [String: Int] = [:], workspaceSchedulePush: Bool = false
	) {
		self.conversations = conversations
		self.workspaces = workspaces
		self.workspaceFiles = workspaceFiles && workspaces != nil
		self.workspaceGit = workspaceGit && self.workspaceFiles
		self.workspaceRun = workspaceRun && self.workspaceFiles
		self.workspaceSchedules = workspaceSchedules && self.workspaceFiles
		self.scheduleEnabled = scheduleEnabled && self.workspaceSchedules
		self.scheduleUnread = self.workspaceSchedules ? scheduleUnread : [:]
		self.workspaceSchedulePush = workspaceSchedulePush
	}
}

enum CloudWorkspaceIssue: Error {
	case invalidResponse, conflict

	@MainActor var message: String {
		switch self {
		case .invalidResponse: L10n.CloudWorkspace.failed
		case .conflict: L10n.CloudWorkspace.conflict
		}
	}
}

struct CachedCloudConversations: Codable {
	let server: String
	let account: Int
	let rows: [CloudConversationSummary]
}

/// Only the current filter owns a page cursor. The open chat can be outside this page.
struct CloudConversationDirectory {
	var filter: String?
	var workspaces: [CloudWorkspace]?
	var workspaceFiles = false
	var workspaceGit = false
	var workspaceRun = false
	var workspaceSchedules = false
	var scheduleEnabled = false
	var scheduleUnread: [String: Int] = [:]
	var workspaceSchedulePush = false
	var unreadStamp = UUID()
	var rows: [CloudConversationSummary] = []
	var hasMore = false
	var request: UUID?
	var loadFailed = false

	mutating func select(_ id: String?) {
		filter = id
		rows = []
		request = nil
		hasMore = false
		loadFailed = false
	}

	mutating func apply(_ page: CloudConversationPage, appending: Bool, unreadAtRequest: UUID? = nil) {
		workspaces = page.workspaces
		workspaceFiles = page.workspaceFiles
		workspaceGit = page.workspaceGit
		workspaceRun = page.workspaceRun
		workspaceSchedules = page.workspaceSchedules
		workspaceSchedulePush = page.workspaceSchedulePush
		scheduleEnabled = page.scheduleEnabled
		if !workspaceSchedules || unreadAtRequest == nil || unreadAtRequest == unreadStamp {
			scheduleUnread = page.scheduleUnread
			unreadStamp = UUID()
		}
		var seen = Set<String>()
		let merged = appending ? rows + page.conversations : page.conversations
		let oldCount = rows.count
		rows = merged.filter { seen.insert($0.id).inserted }
		hasMore = page.conversations.count == CloudConversationPage.limit && (!appending || rows.count > oldCount)
	}

	mutating func update(_ row: CloudConversationSummary) {
		rows.removeAll { $0.id == row.id }
		guard filter == nil || row.workspaceId == filter else { return }
		rows.insert(row, at: 0)
		rows.sort { lhs, rhs in
			if lhs.pinned != rhs.pinned { return lhs.pinned && !rhs.pinned }
			return lhs.updatedAt > rhs.updatedAt
		}
	}
}
