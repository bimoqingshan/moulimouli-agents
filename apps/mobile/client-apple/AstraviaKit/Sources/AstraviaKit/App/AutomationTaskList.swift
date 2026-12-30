import Foundation

public enum AutomationListLoad: Sendable {
	case idle, loading, ready, failed
}

public struct AutomationProjectOverview: Equatable, Sendable {
	public let total: Int
	public let enabled: Int
	public let running: Int
	public let incomplete: Int
	public let featured: [RemoteAutomationTask]
}

public enum AutomationListFilter: String, CaseIterable, Sendable {
	case all, enabled, paused, done

	public func matching(_ tasks: [RemoteAutomationTask], query: String, projectCwd: String? = nil) -> [RemoteAutomationTask] {
		let term = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		return tasks.filter { task in
			if let projectCwd, task.projectCwd != projectCwd { return false }
			guard self == .all || self == task.listCategory else { return false }
			return term.isEmpty || task.name.lowercased().contains(term) || task.prompt.lowercased().contains(term)
		}.sorted { lhs, rhs in
			// Stable sorting keeps ties and tasks from an older desktop in received order.
			switch (lhs.createdAt, rhs.createdAt) {
			case let (a?, b?): return a > b
			case (_?, nil): return true
			default: return false
			}
		}
	}
}

public struct AutomationProjectScope: Hashable, Sendable {
	public let cwd: String
	public let name: String
	public let isConversation: Bool

	public var creationCwd: String? { isConversation ? nil : cwd }

	public func overview(of tasks: [RemoteAutomationTask]) -> AutomationProjectOverview {
		let scoped = tasks.filter { $0.projectCwd == cwd }
		return AutomationProjectOverview(
			total: scoped.count,
			enabled: scoped.count { $0.enabled && $0.suspendedReason?.isEmpty != false },
			running: scoped.count { $0.running },
			incomplete: scoped.count { !$0.running && $0.lastStatus == "failed" },
			featured: Array(scoped.sorted { lhs, rhs in
				if lhs.running != rhs.running { return lhs.running }
				if lhs.enabled != rhs.enabled { return lhs.enabled }
				return (lhs.lastRunAt ?? 0) > (rhs.lastRunAt ?? 0)
			}.prefix(5))
		)
	}

	public func task(id: String, in tasks: [RemoteAutomationTask]) -> RemoteAutomationTask? {
		tasks.first { $0.id == id && $0.projectCwd == cwd }
	}

	public static func choices(projects: [RemoteProjectSummary], tasks: [RemoteAutomationTask]) -> [Self] {
		var seen = Set<String>()
		var result: [Self] = []
		for project in projects where seen.insert(project.cwd).inserted {
			result.append(Self(cwd: project.cwd, name: project.name, isConversation: project.isConversation))
		}
		// Suspended tasks can outlive their project entry.
		for task in tasks where !task.projectCwd.isEmpty && seen.insert(task.projectCwd).inserted {
			result.append(Self(cwd: task.projectCwd, name: task.projectName, isConversation: false))
		}
		return result
	}
}

public enum AutomationCountdown: Equatable, Sendable {
	case minutes(Int), hours(Int), days(Int)

	public init?(remaining: TimeInterval) {
		// The desktop rounds at each boundary, before choosing the next unit.
		guard remaining > 0, let minutes = Int(exactly: max(1, (remaining / 60).rounded())) else { return nil }
		if minutes < 60 { self = .minutes(minutes); return }
		let hours = Int((Double(minutes) / 60).rounded())
		if hours < 48 { self = .hours(hours); return }
		self = .days(Int((Double(hours) / 24).rounded()))
	}

	public var label: String {
		switch self {
		case .minutes(let count): L10n.TaskCountdown.minutes(count)
		case .hours(let count): L10n.TaskCountdown.hours(count)
		case .days(let count): L10n.TaskCountdown.days(count)
		}
	}

	public static func ticks(from start: Date, through deadline: Date) -> UnfoldFirstSequence<Date> {
		sequence(first: start) { tick in
			tick < deadline ? min(tick.addingTimeInterval(60), deadline) : nil
		}
	}
}

public extension RemoteAutomationTask {
	var lastRunDate: Date? {
		lastRunAt.map { Date(timeIntervalSince1970: $0 / 1000) }
	}

	func upcomingRun(after now: Date) -> Date? {
		guard enabled, suspendedReason?.isEmpty != false, let nextRunAt else { return nil }
		let next = Date(timeIntervalSince1970: nextRunAt / 1000)
		return next > now ? next : nil
	}

	/// A run can still be in progress after its schedule has been switched off.
	var listCategory: AutomationListFilter {
		if running { return .enabled }
		if let suspendedReason, !suspendedReason.isEmpty { return .paused }
		if enabled { return .enabled }
		return scheduleKind == "once" && lastRunAt != nil ? .done : .paused
	}
}
