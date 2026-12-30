import Foundation

public struct TimelineHit: Identifiable, Sendable, Equatable {
	public enum Kind: String, Sendable { case user, assistant }
	public let id: String
	public let kind: Kind
	public let snippet: String
	public let at: Double?

	/// Settled answers can occupy several Markdown rows, even within one reply.
	public func rowID(in rows: [ChatDisplayRow], matching query: String) -> String? {
		if kind == .user {
			return rows.first { row in
				if case let .user(key, _, _) = row { return key == id }
				return false
			}?.id
		}
		let piece = "\(id)-text"
		var first: String?
		for row in rows {
			switch row {
			case let .liveText(key, _, _) where key == piece: return key
			case let .markdownBlock(key, block, _) where key.hasPrefix(piece + "-b"):
				if first == nil { first = key }
				if query.isEmpty || block.containsText(query) { return key }
			default: continue
			}
		}
		return first
	}
}

private extension MarkdownBlock {
	func containsText(_ query: String) -> Bool {
		func matches(_ text: String) -> Bool { text.range(of: query, options: .caseInsensitive) != nil }
		switch self {
		case let .heading(_, value), let .paragraph(value), let .quote(value), let .code(value): return matches(value)
		case let .bullets(lines): return lines.contains(where: matches)
		case let .ordered(items): return items.contains { matches($0.text) }
		case let .table(header, rows): return header.contains(where: matches) || rows.contains { $0.contains(where: matches) }
		case .rule: return false
		}
	}
}

public struct TimelinePage: Equatable, Sendable {
	public let query: String
	public let hits: [TimelineHit]
	public let hasMore: Bool

	init?(_ value: JSONValue?, query: String, after page: TimelinePage?) {
		guard let raw = value?["hits"]?.arrayValue, raw.count <= 40,
		      let more = value?["hasMore"]?.boolValue, !more || !raw.isEmpty else { return nil }
		var results = page?.hits ?? []
		var seen = Set(results.map(\.id))
		for item in raw {
			guard let id = item["id"]?.stringValue, !id.isEmpty, seen.insert(id).inserted,
			      let kind = item["kind"]?.stringValue.flatMap(TimelineHit.Kind.init(rawValue:)),
			      let snippet = item["snippet"]?.stringValue, !snippet.isEmpty, snippet.utf16.count <= 364 else { return nil }
			results.append(TimelineHit(id: id, kind: kind, snippet: snippet, at: item["at"]?.numberValue))
		}
		self.query = query
		hits = results
		hasMore = more
	}
}
