import Foundation

public struct SessionTag: Sendable, Equatable, Identifiable {
	public let id: String
	public let name: String
	public let color: String
	public let assigned: Bool
}

public struct SessionTags: Sendable, Equatable {
	public let version: String
	public let tags: [SessionTag]

	init?(_ value: JSONValue?) {
		guard let version = value?["version"]?.stringValue, !version.isEmpty,
		      let items = value?["tags"]?.arrayValue else { return nil }
		var ids = Set<String>()
		var entries = [SessionTag]()
		for item in items {
			guard let id = item["id"]?.stringValue, !id.isEmpty, ids.insert(id).inserted,
			      let name = item["name"]?.stringValue, (1...64).contains(name.utf16.count),
			      let color = item["color"]?.stringValue, color.hasPrefix("#"), color.count == 7,
			      color.dropFirst().allSatisfy(\.isHexDigit),
			      let assigned = item["assigned"]?.boolValue else { return nil }
			entries.append(SessionTag(id: id, name: name, color: color, assigned: assigned))
		}
		self.version = version
		tags = entries
	}
}

public enum SessionTagChange: Sendable {
	case list
	case save(version: String, id: String?, name: String, color: String)
	case delete(version: String, id: String)
	case assign(version: String, id: String, assigned: Bool)

	var payload: JSONValue {
		switch self {
		case .list: return ["action": "list"]
		case let .save(version, id, name, color):
			var fields: [String: JSONValue] = [
				"action": id == nil ? "create" : "update", "version": .string(version),
				"name": .string(name.trimmingCharacters(in: .whitespacesAndNewlines)), "color": .string(color),
			]
			if let id { fields["id"] = .string(id) }
			return .object(fields)
		case let .delete(version, id):
			return ["action": "delete", "version": .string(version), "id": .string(id)]
		case let .assign(version, id, assigned):
			return ["action": "assign", "version": .string(version), "id": .string(id), "assigned": .bool(assigned)]
		}
	}
}

public struct DesktopSearchFilters: Equatable, Sendable {
	public enum Source: String, Sendable, CaseIterable { case conversation, project, batch, claw }
	public var source: Source?
	public var projectCwd: String?
	public var start: Date?
	public var end: Date?
	public var tagId: String?

	public init() {}
	public var active: Bool { self != DesktopSearchFilters() }
	public var valid: Bool {
		guard let start, let end else { return true }
		return Calendar.current.compare(start, to: end, toGranularity: .day) != .orderedDescending
	}

	func payload(query: String, before: String?, calendar: Calendar = .current) -> JSONValue {
		var fields: [String: JSONValue] = ["query": .string(query), "limit": 50]
		if let source { fields["sourceKind"] = .string(source.rawValue) }
		if let projectCwd { fields["projectCwd"] = .string(projectCwd) }
		if let tagId { fields["tagId"] = .string(tagId) }
		if let start { fields["modifiedFrom"] = .number(calendar.startOfDay(for: start).timeIntervalSince1970 * 1000) }
		if let end, let next = calendar.dateInterval(of: .day, for: end)?.end {
			fields["modifiedBefore"] = .number(next.timeIntervalSince1970 * 1000)
		}
		if let before { fields["before"] = .string(before) }
		return .object(fields)
	}
}
