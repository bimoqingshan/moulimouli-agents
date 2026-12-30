import Foundation

struct SessionListPage {
	private(set) var rows: [RemoteSessionSummary]
	private(set) var hasMore: Bool

	static func request(before: String? = nil) -> JSONValue {
		var payload: [String: JSONValue] = ["limit": 80]
		if let before { payload["before"] = .string(before) }
		return .object(payload)
	}

	init(_ payload: JSONValue?, appendingTo previous: [RemoteSessionSummary] = []) {
		var seen = Set(previous.map(\.id))
		let page = RemoteAPI.readSessionSummaries(payload).filter { seen.insert($0.id).inserted }
		rows = previous + page
		hasMore = payload?["hasMore"]?.boolValue == true && !page.isEmpty
	}

	/// A live event describes only the first page. Preserve the suffix after
	/// the last common row, including displaced rows when the head is all new.
	func preservingTail(of previous: [RemoteSessionSummary], hadMore: Bool) -> Self {
		guard hasMore, !previous.isEmpty else { return self }
		let previousIDs = Set(previous.map(\.id))
		let boundary = rows.last { previousIDs.contains($0.id) }
		let start = previous.firstIndex { $0.id == boundary?.id }.map { $0 + 1 } ?? 0
		let seen = Set(rows.map(\.id))
		let older = previous.dropFirst(start).filter { !seen.contains($0.id) }
		var merged = self
		merged.rows += older
		merged.hasMore = older.isEmpty || hadMore
		return merged
	}
}
