import Foundation
import Observation

public enum CloudGitSource: Equatable, Sendable {
	case snapshot(String)
	case oid(String)
}

public struct CloudGitCommit: Identifiable, Sendable {
	public let oid, parent, message: String
	public let sequence, changed: Int
	public let createdAt: Int64
	public var id: String { oid }

	public static func normalizedMessage(_ input: String) -> String? {
		let value = input.trimmingCharacters(in: .whitespacesAndNewlines)
		guard (1...200).contains(value.unicodeScalars.count),
		      !value.unicodeScalars.contains(where: { $0.properties.generalCategory == .control }) else { return nil }
		return value
	}

	static func validOID(_ value: String) -> Bool {
		value.utf8.count == 40 && value.utf8.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
	}

	static func parse(_ data: JSONValue) throws -> Self {
		guard let oid = data["oid"]?.stringValue, validOID(oid),
		      let parent = data["parent"]?.stringValue, parent.isEmpty || validOID(parent),
		      let message = data["message"]?.stringValue, normalizedMessage(message) != nil,
		      let sequence = data["sequence"]?.numberValue.flatMap(Int.init(exactly:)), sequence >= 1,
		      let changed = data["changed"]?.numberValue.flatMap(Int.init(exactly:)), changed > 0,
		      let createdAt = data["created_at"]?.numberValue.flatMap(Int64.init(exactly:))
		else { throw CloudFileIssue.failed }
		return Self(oid: oid, parent: parent, message: message, sequence: sequence, changed: changed, createdAt: createdAt)
	}
}

public struct CloudGitChange: Identifiable, Sendable {
	public enum Status: String, Sendable { case added, modified, deleted }
	public let path: String
	public let status: Status
	// Git identifies paths by bytes. Canonically equivalent Unicode spellings can be separate files.
	public var id: Data { Data(path.utf8) }

	static func parse(_ data: JSONValue) throws -> Self {
		guard let path = data["path"]?.stringValue, CloudProjectFile.validPath(path),
		      let status = data["status"]?.stringValue.flatMap(Status.init(rawValue:)) else { throw CloudFileIssue.failed }
		return Self(path: path, status: status)
	}

	static func list(_ data: JSONValue) throws -> [Self] {
		guard let items = data["changes"]?.arrayValue else { throw CloudFileIssue.failed }
		let changes = try items.map(parse)
		guard Set(changes.map(\.id)).count == changes.count else { throw CloudFileIssue.failed }
		return changes
	}
}

public struct CloudGitStatus: Sendable {
	public enum BlockedReason: Equatable, Sendable {
		case invalidPath(String)
		case tooLarge
	}
	public let head, snapshot: String
	public let changes: [CloudGitChange]
	public let excludedAssets: Int
	public let history: [CloudGitCommit]
	public let blockedReason: BlockedReason?

	static func parse(_ data: JSONValue) throws -> Self {
		guard let head = data["head"]?.stringValue, let snapshot = data["snapshot"]?.stringValue,
		      let count = data["excluded_assets"]?.numberValue.flatMap(Int.init(exactly:)), count >= 0,
		      let items = data["history"]?.arrayValue else { throw CloudFileIssue.failed }
		let history = try items.map(CloudGitCommit.parse)
		guard head == (history.first?.oid ?? ""), Set(history.map(\.oid)).count == history.count else { throw CloudFileIssue.failed }
		let changes = try CloudGitChange.list(data)
		let blocked: BlockedReason?
		if let reason = data["blocked_reason"] {
			guard changes.isEmpty, snapshot.isEmpty else { throw CloudFileIssue.failed }
			switch reason.stringValue {
			case "invalid_path":
				guard let path = data["blocked_path"]?.stringValue, !path.isEmpty else { throw CloudFileIssue.failed }
				blocked = .invalidPath(path)
			case "too_large": blocked = .tooLarge
			default: throw CloudFileIssue.failed
			}
		} else {
			guard !snapshot.isEmpty else { throw CloudFileIssue.failed }
			blocked = nil
		}
		return Self(head: head, snapshot: snapshot, changes: changes, excludedAssets: count, history: history, blockedReason: blocked)
	}
}

public struct CloudGitRevision: Sendable {
	public let commit: CloudGitCommit
	public let changes: [CloudGitChange]

	static func parse(_ data: JSONValue, oid: String) throws -> Self {
		guard let info = data["commit"] else { throw CloudFileIssue.failed }
		let commit = try CloudGitCommit.parse(info)
		let changes = try CloudGitChange.list(data)
		guard commit.oid == oid, changes.count == commit.changed else { throw CloudFileIssue.failed }
		return Self(commit: commit, changes: changes)
	}
}

public struct CloudGitPreview: Sendable {
	public let path: String
	public let status: CloudGitChange.Status
	public let before, after: String?

	static func parse(_ data: JSONValue, path: String) throws -> Self {
		let change = try CloudGitChange.parse(data)
		let before = data["before"]?.stringValue
		let after = data["after"]?.stringValue
		guard change.path.utf8.elementsEqual(path.utf8),
		      (before != nil) == (change.status != .added), (after != nil) == (change.status != .deleted),
		      [before, after].compactMap({ $0 }).allSatisfy(CloudProjectFile.validText) else { throw CloudFileIssue.failed }
		return Self(path: path, status: change.status, before: before, after: after)
	}
}

/// Keep the message on conflict, but require a fresh review of the workspace before resubmitting.
@Observable
public final class CloudGitReview {
	public let files: CloudWorkspaceFiles
	public var message = ""
	public private(set) var status: CloudGitStatus?
	public private(set) var busy = false
	public private(set) var issue: CloudFileIssue?
	public private(set) var lastCommit: CloudGitCommit?
	public private(set) var bundle: Data?

	public init(files: CloudWorkspaceFiles) { self.files = files }

	public var canCommit: Bool {
		files.supportsGit && !files.saving && !busy && status?.changes.isEmpty == false &&
			CloudGitCommit.normalizedMessage(message) != nil
	}

	public func refresh() async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		issue = nil
		bundle = nil
		do { status = try await files.gitStatus() }
		catch { invalidate(error) }
	}

	public func submit() async {
		guard canCommit, let status else { return }
		busy = true
		issue = nil
		lastCommit = nil
		do {
			lastCommit = try await files.commitGit(snapshot: status.snapshot, message: message)
			message = ""
			busy = false
			await refresh()
		} catch {
			busy = false
			invalidate(error)
		}
	}

	public func exportBundle() async {
		guard !busy, let status, !status.head.isEmpty else { return }
		busy = true
		defer { busy = false }
		issue = nil
		do { bundle = try await files.gitBundle(head: status.head) }
		catch {
			if error == .conflict || error == .unavailable { invalidate(error) }
			else { issue = error }
		}
	}

	public func invalidate(_ error: CloudFileIssue) {
		issue = error
		status = nil
		bundle = nil
	}
}

