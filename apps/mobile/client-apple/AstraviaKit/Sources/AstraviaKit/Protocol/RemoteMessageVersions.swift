import Foundation

public struct MessageVersion: Identifiable, Equatable, Sendable {
	public let id: String
	public let text: String
	public let canEdit: Bool
	public let index: Int
	public let count: Int
}

public struct MessageVersions: Equatable, Sendable {
	public let version: String
	public let messages: [MessageVersion]
	public let hasMore: Bool

	var cursor: JSONValue? {
		guard hasMore, let last = messages.last else { return nil }
		return ["version": .string(version), "before": .string(last.id)]
	}
}

public enum MessageVersionAction: Equatable, Sendable {
	case edit(String), previous, next, fork, delete

	func payload(for item: MessageVersion, in page: MessageVersions) -> JSONValue? {
		guard page.messages.contains(item) else { return nil }
		var data: [String: JSONValue] = ["entryId": .string(item.id), "version": .string(page.version)]
		switch self {
		case let .edit(text):
			guard item.canEdit, text.utf16.count <= 100_000, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
			data["action"] = "edit"
			data["text"] = .string(text)
		case .previous where item.index > 0: data["action"] = "previous"
		case .next where item.index + 1 < item.count: data["action"] = "next"
		case .fork: data["action"] = "fork"
		case .delete where item.canEdit: data["action"] = "delete"
		default: return nil
		}
		return .object(data)
	}
}

public enum MessageVersionResult: Equatable, Sendable {
	case ready(MessageVersions), changed, forked(RemoteSessionSummary), conflict, busy, failed
}

extension RemoteAPI {
	static func versionPage(_ value: JSONValue?, after previous: MessageVersions?) -> MessageVersionResult {
		if value?["status"]?.stringValue == "conflict" { return .conflict }
		guard value?["status"]?.stringValue == "ready", let version = value?["version"]?.stringValue, !version.isEmpty,
		      let hasMore = value?["hasMore"]?.boolValue, let raw = value?["messages"]?.arrayValue,
		      !hasMore || !raw.isEmpty else { return .failed }
		if let previous, previous.version != version { return .conflict }
		var items = previous?.messages ?? []
		var seen = Set(items.map(\.id))
		for entry in raw {
			guard let id = entry["entryId"]?.stringValue, !id.isEmpty, seen.insert(id).inserted,
			      let text = entry["text"]?.stringValue, let canEdit = entry["canEdit"]?.boolValue,
			      let index = entry["index"]?.numberValue.flatMap({ Int(exactly: $0) }),
			      let count = entry["count"]?.numberValue.flatMap({ Int(exactly: $0) }), index >= 0, index < count else { return .failed }
			items.append(MessageVersion(id: id, text: text, canEdit: canEdit, index: index, count: count))
		}
		return .ready(MessageVersions(version: version, messages: items, hasMore: hasMore))
	}
}
