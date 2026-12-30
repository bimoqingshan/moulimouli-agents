import Foundation

public enum AutomationChatResult: Equatable, Sendable {
	case available(String)
	case unavailable, failed
}

public enum AutomationStopResult: Sendable {
	case requested, changed, failed
}

public enum WorkspaceSaveResult: Sendable {
	case saved, conflict, failed
}

public struct RemoteAutomationPolicy: Codable, Equatable, Sendable {
	public enum Delivery: String, Codable, Sendable {
		case always, success, failure
	}

	public struct Webhooks: Codable, Equatable, Sendable {
		public let count: Int
		public let when: Delivery
	}

	public let notifyClaw: Bool
	public let precheckTimeoutSeconds: Int?
	public let webhooks: Webhooks?

	init?(_ value: JSONValue?) {
		guard let notify = value?["notifyClaw"]?.boolValue else { return nil }
		notifyClaw = notify
		if let raw = value?["precheckTimeoutSeconds"] {
			guard let seconds = raw.numberValue.flatMap(Int.init(exactly:)), (1...3600).contains(seconds) else { return nil }
			precheckTimeoutSeconds = seconds
		} else {
			precheckTimeoutSeconds = nil
		}
		if let hooks = value?["webhooks"] {
			guard let count = hooks["count"]?.numberValue.flatMap(Int.init(exactly:)), (1...9_007_199_254_740_991).contains(count),
			      let when = hooks["when"]?.stringValue.flatMap(Delivery.init(rawValue:)) else { return nil }
			webhooks = Webhooks(count: count, when: when)
		} else {
			webhooks = nil
		}
	}
}

public struct RemoteAutomationModel: Codable, Equatable, Sendable {
	public let key: String
	public let reasoning: String?

	public init(key: String, reasoning: String? = nil) {
		self.key = key
		self.reasoning = reasoning
	}

	var isValid: Bool {
		!key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
			reasoning?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty != true
	}

	init?(_ value: JSONValue?) {
		guard let key = value?["key"]?.stringValue,
		      value?["reasoning"] == nil || value?["reasoning"]?.stringValue != nil else { return nil }
		self.init(key: key, reasoning: value?["reasoning"]?.stringValue)
		guard isValid else { return nil }
	}

	var json: JSONValue {
		var fields: [String: JSONValue] = ["key": .string(key)]
		if let reasoning { fields["reasoning"] = .string(reasoning) }
		return .object(fields)
	}

	public var choice: ModelChoice { ModelChoice(modelKey: key, thinkingLevel: reasoning) }
}

public struct RemoteAutomationTiming: Codable, Hashable, Sendable {
	public let scheduleKind: String
	public private(set) var hour: Int?
	public private(set) var minute: Int?
	public private(set) var weekdays: [Int]?
	public private(set) var monthDays: [Int]?
	public private(set) var lastDay: Bool?
	public private(set) var everyMinutes: Int?
	public private(set) var at: Double?
	public private(set) var cron: String?

	public var isCalendar: Bool { at == nil && everyMinutes == nil }

	/// A one-off date or an interval anchored to its creation time has no equivalent calendar rule.
	public var cronDraft: String? {
		if let cron { return cron }
		guard let minute else { return nil }
		guard let hour else { return "\(minute) * * * *" }
		let dates = (monthDays ?? []).map(String.init) + (lastDay == true ? ["L"] : [])
		let day = dates.isEmpty ? "*" : dates.joined(separator: ",")
		let weekday = weekdays?.map(String.init).joined(separator: ",") ?? "*"
		return "\(minute) \(hour) \(day) * \(weekday)"
	}

	init?(_ value: JSONValue?) {
		guard let value, let kind = value["scheduleKind"]?.stringValue else { return nil }
		guard kind == "custom" || value["cron"] == nil else { return nil }
		scheduleKind = kind
		switch kind {
		case "custom":
			let preset = ["at", "everyMinutes", "hour", "minute", "weekdays", "monthDays", "lastDay"]
			guard let raw = value["cron"]?.stringValue, !preset.contains(where: { value[$0] != nil }) else { return nil }
			guard let expression = AutomationCron(raw) else { return nil }
			cron = expression.normalized
		case "once":
			guard let ms = value["at"]?.numberValue, ms > 0, ms <= 8_640_000_000_000_000, ms.rounded() == ms else { return nil }
			at = ms
		case "interval":
			guard let interval = value["everyMinutes"]?.numberValue.flatMap(Int.init(exactly:)), (1...10_080).contains(interval) else { return nil }
			everyMinutes = interval
		case "hourly", "daily", "weekly", "monthly":
			guard let m = value["minute"]?.numberValue.flatMap(Int.init(exactly:)), (0...59).contains(m) else { return nil }
			minute = m
			if kind == "hourly" { return }
			guard let h = value["hour"]?.numberValue.flatMap(Int.init(exactly:)), (0...23).contains(h) else { return nil }
			hour = h
			if kind == "weekly" {
				guard let days = Self.days(value["weekdays"], in: 0...6), !days.isEmpty else { return nil }
				weekdays = days
			} else if kind == "monthly" {
				guard let last = value["lastDay"]?.boolValue, let days = Self.days(value["monthDays"], in: 1...31),
				      last || !days.isEmpty else { return nil }
				monthDays = days
				lastDay = last
			}
		default: return nil
		}
	}

	private static func days(_ value: JSONValue?, in range: ClosedRange<Int>) -> [Int]? {
		guard let values = value?.arrayValue, values.count <= range.count else { return nil }
		let days = values.compactMap { $0.numberValue.flatMap(Int.init(exactly:)) }
		guard Set(days).count == values.count, days.allSatisfy(range.contains) else { return nil }
		return days.sorted()
	}
}

public enum AutomationPreviewResult: Equatable, Sendable {
	case ready(AutomationPreview)
	case invalid, unavailable
}

public struct AutomationPreview: Equatable, Sendable {
	public let timeZone: String
	public let nextRunAt: Double

	init?(_ value: JSONValue?) {
		guard let zone = value?["timeZone"]?.stringValue, TimeZone(identifier: zone) != nil,
		      let ms = value?["nextRunAt"]?.numberValue, ms > 0, ms <= 8_640_000_000_000_000, ms.rounded() == ms else { return nil }
		timeZone = zone
		nextRunAt = ms
	}
}

public struct RemoteAutomationRun: Identifiable, Equatable, Sendable {
	public let id: String
	public let taskName: String?
	public let status: String
	public let startedAt: Double
	public let sessionId: String?
	public let preview: String?
	public let error: String?
	public let reason: String?
	public let missedCount: Int?
	public let durationMs: Int?
	public let missedUntil: Double?
	public let notificationFailed: Bool
}

public struct RemoteAutomationHistory: Sendable {
	public let records: [RemoteAutomationRun]
	public let hasMore: Bool
}

public extension RemoteAPI {
	static func readAutomationHistory(_ value: JSONValue?, project: Bool = false) -> RemoteAutomationHistory? {
		guard let rows = value?["records"]?.arrayValue, let more = value?["hasMore"]?.boolValue,
		      !more || !rows.isEmpty else { return nil }
		if project && rows.count > 20 { return nil }
		var records: [RemoteAutomationRun] = []
		for row in rows {
			guard let id = row["id"]?.stringValue, !id.isEmpty,
			      let status = row["status"]?.stringValue, !status.isEmpty,
			      let date = row["startedAt"]?.numberValue else { return nil }
			let taskName = project ? row["taskName"]?.stringValue : nil
			if project {
				guard let taskName, !taskName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
				      !records.contains(where: { $0.id == id }), date <= (records.last?.startedAt ?? date),
				      ["running", "success", "failed", "aborted", "skipped", "missed"].contains(status) else { return nil }
			}
			let duration = row["durationMs"]?.numberValue.flatMap(Int.init(exactly:))
			if row["durationMs"] != nil {
				guard let duration, (0...9_007_199_254_740_991).contains(duration) else { return nil }
			}
			let until = row["missedUntil"]?.numberValue
			if row["missedUntil"] != nil {
				guard status == "missed", let until, until >= date, until > 0,
				      until <= 8_640_000_000_000_000, until.rounded() == until else { return nil }
			}
			let notificationFailed = row["notificationFailed"]?.boolValue
			if row["notificationFailed"] != nil {
				guard notificationFailed != nil, status == "success" || status == "failed" else { return nil }
			}
			records.append(RemoteAutomationRun(
				id: id, taskName: taskName, status: status, startedAt: date, sessionId: row["sessionId"]?.stringValue,
				preview: row["preview"]?.stringValue, error: row["error"]?.stringValue,
				reason: row["reason"]?.stringValue, missedCount: row["missedCount"]?.numberValue.flatMap(Int.init(exactly:)),
				durationMs: duration, missedUntil: until, notificationFailed: notificationFailed ?? false
			))
		}
		return RemoteAutomationHistory(records: records, hasMore: more)
	}
}

extension RemoteSessionSummary {
	public func allowsAutomation(in project: String?) -> Bool {
		canBindAutomation == true && projectCwd == project && worktree?.removed != true
	}
}

extension RemoteAutomationCreateRequest {
	/// A bound conversation supplies its own expert. Keep the saved choice for future new chats.
	func savedAgent(for original: RemoteAutomationTask) -> String? {
		boundSessionId == nil ? agentProfileId : original.agentProfileId
	}

	func matchesTarget(_ result: RemoteAutomationTask, replacing original: RemoteAutomationTask) -> Bool {
		guard retarget else { return true }
		guard let revision = original.updatedAt, let updated = result.updatedAt, updated > revision,
		      result.projectCwd == projectCwd, result.boundSessionId == boundSessionId else { return false }
		return result.targetMode == (dedicated || boundSessionId != nil ? "same-session" : "new-session")
	}

	/// Omitted timing preserves desktop-only schedules and an interval's original anchor.
	func updatePayload(_ original: RemoteAutomationTask, projects: [RemoteProjectSummary]) -> JSONValue? {
		guard let updatedAt = original.updatedAt, isValid(projects: projects, editing: original) else { return nil }
		var patch: [String: JSONValue] = [
			"id": .string(original.id), "updatedAt": .number(updatedAt), "name": .string(name), "prompt": .string(prompt),
		]
		if original.agentProfileId != savedAgent(for: original) { patch["agentProfileId"] = agentProfileId.map(JSONValue.string) ?? .null }
		if original.model != model { patch["model"] = model?.json ?? .null }
		if retarget, let projectCwd {
			patch["projectCwd"] = .string(projectCwd)
			patch["target"] = .string(boundSessionId != nil ? "existing" : dedicated ? "dedicated" : "fresh")
		} else if original.targetMode == "new-session" {
			let previous = projects.first { $0.cwd == original.projectCwd }?.isConversation == true ? nil : original.projectCwd
			if previous != projectCwd { patch["projectCwd"] = projectCwd.map(JSONValue.string) ?? .null }
		}
		if let before = original.timing, before != timing {
			patch["timing"] = .object(timingFields)
		}
		return .object(patch)
	}
}
