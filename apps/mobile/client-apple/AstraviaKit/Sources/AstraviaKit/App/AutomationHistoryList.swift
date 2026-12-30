import Observation

public enum AutomationHistorySource: Hashable, Sendable {
	case task(String)
	case project(String)

	public func supported(by desktop: RemoteDeviceStatus?) -> Bool {
		switch self {
		case .task: desktop?.automationManagement == true
		case .project: desktop?.automationProjectHistory == true
		}
	}

	public var isProject: Bool {
		if case .project = self { return true }
		return false
	}
}

/// Keep the visible history while refreshing. A new run can move the oldest
/// displayed row onto another page, so use the row as the boundary.
@Observable
public final class AutomationHistoryList {
	public private(set) var records: [RemoteAutomationRun] = []
	public private(set) var hasMore = false
	public private(set) var loading = false
	public private(set) var failed = false
	public private(set) var retryOlder = false
	private var pendingRefresh = false

	public init() {}

	public func load(older: Bool = false, using read: (String?) async -> RemoteAutomationHistory?) async {
		guard !loading else {
			if !older { pendingRefresh = true }
			return
		}
		loading = true
		defer { loading = false }
		var append = older
		repeat {
			pendingRefresh = false
			let page = await window(older: append, using: read)
			guard !Task.isCancelled else { return }
			if let page {
				records = page.records
				hasMore = page.hasMore
			}
			failed = page == nil
			retryOlder = failed && append
			append = false
		} while pendingRefresh
	}

	private func window(older: Bool, using read: (String?) async -> RemoteAutomationHistory?) async -> RemoteAutomationHistory? {
		let anchor = older ? nil : records.last
		var rows = older ? records : []
		var seen = Set(rows.map(\.id))
		while !Task.isCancelled {
			guard let page = await read(rows.last?.id) else { return nil }
			for (index, row) in page.records.enumerated() {
				guard seen.insert(row.id).inserted else { return nil }
				rows.append(row)
				if row.id == anchor?.id {
					return RemoteAutomationHistory(records: rows, hasMore: page.hasMore || index + 1 < page.records.count)
				}
			}
			guard page.hasMore, let anchor, let last = page.records.last, last.startedAt >= anchor.startedAt else {
				return RemoteAutomationHistory(records: rows, hasMore: page.hasMore)
			}
		}
		return nil
	}
}
