import Foundation

public struct RemoteSessionSearchHit: Equatable, Sendable, Identifiable {
	public let session: RemoteSessionSummary
	public let snippet: String
	public var id: String { session.id }
}

public struct RemoteSessionSearchResults: Equatable, Sendable {
	public let results: [RemoteSessionSearchHit]
	public let hasMore: Bool
}

public struct RemoteSessionQueue: Equatable, Codable, Sendable {
	public struct Entry: Equatable, Codable, Sendable, Identifiable {
		public enum Behavior: String, Codable, Sendable { case steer, followUp }
		public enum Kind: String, Codable, Sendable {
			case message
			case contextCompaction = "context_compaction"
		}
		public let id: String
		public let behavior: Behavior
		public let kind: Kind
		public let displayText: String
		public var canGuide: Bool { behavior == .followUp && kind == .message }
	}

	public let paused: Bool
	public let entries: [Entry]
	public let hasMore: Bool

	public func canSwap(_ first: String, _ second: String) -> Bool {
		guard let index = entries.firstIndex(where: { $0.id == first }), index + 1 < entries.count else { return false }
		return entries[index].canGuide && entries[index + 1].canGuide && entries[index + 1].id == second
	}
}

public enum QueueRecall: Equatable, Sendable { case restored, occupied, desktopOnly, uncertain, failed }

public enum SessionQueueAction: Equatable, Sendable {
	case list
	case remove(String)
	case guide(String)
	case resume
	case swap(String, String)

	var payload: JSONValue? {
		switch self {
		case .list: return ["action": "list"]
		case .resume: return ["action": "resume"]
		case let .swap(first, second):
			return ["action": "swap", "firstId": .string(first), "secondId": .string(second)]
		case let .remove(id), let .guide(id):
			guard id.utf16.count <= 256, !id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
			return ["action": self == .remove(id) ? "remove" : "guide", "itemId": .string(id)]
		}
	}
}

extension RemoteAPI {
	public static func readSessionSearch(_ value: JSONValue?) -> RemoteSessionSearchResults? {
		guard let raw = value?["results"]?.arrayValue, let hasMore = value?["hasMore"]?.boolValue else { return nil }
		var seen = Set<String>()
		let results = raw.prefix(50).compactMap { item -> RemoteSessionSearchHit? in
			guard let session = readSessionSummary(item["session"]), let snippet = item["snippet"]?.stringValue,
			      seen.insert(session.id).inserted else { return nil }
			return RemoteSessionSearchHit(session: session, snippet: snippet)
		}
		return RemoteSessionSearchResults(results: results, hasMore: hasMore || raw.count > 50)
	}

	public static func readSessionQueue(_ value: JSONValue?) -> RemoteSessionQueue? {
		guard let raw = value?["entries"]?.arrayValue, let paused = value?["paused"]?.boolValue else { return nil }
		var seen = Set<String>()
		let entries = raw.prefix(50).compactMap { item -> RemoteSessionQueue.Entry? in
			guard let id = item["id"]?.stringValue, id.utf16.count <= 256, !id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
			      let kind = RemoteSessionQueue.Entry.Kind(rawValue: item["kind"]?.stringValue ?? ""),
			      let behavior = RemoteSessionQueue.Entry.Behavior(rawValue: item["behavior"]?.stringValue ?? ""),
			      let displayText = item["displayText"]?.stringValue, seen.insert(id).inserted else { return nil }
			return RemoteSessionQueue.Entry(id: id, behavior: behavior, kind: kind, displayText: displayText)
		}
		return RemoteSessionQueue(paused: paused, entries: entries, hasMore: value?["hasMore"]?.boolValue == true || raw.count > 50)
	}
}
