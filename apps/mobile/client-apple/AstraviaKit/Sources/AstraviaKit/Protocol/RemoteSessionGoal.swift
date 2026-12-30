import Foundation

public struct SessionGoal: Equatable, Sendable {
	public enum Status: String, Sendable {
		case active, paused, blocked, usageLimited = "usage_limited", complete
	}

	public enum Reason: String, Sendable {
		case restored, executionFailed, noProgress, sessionStartFailed, sessionResumeFailed
	}

	public let id: String
	public let objective: String
	public let status: Status
	public let reason: Reason?
	public let detail: String?
	public let truncated: Bool
	public let tokensUsed: Int
	public let timeUsedSeconds: Double
	public let continuationCount: Int
}

/// A known empty goal is distinct from missing or invalid state.
public struct GoalSnapshot: Equatable, Sendable {
	public let goal: SessionGoal?

	init?(_ value: JSONValue?) {
		if value == .null {
			goal = nil
			return
		}
		guard let id = value?["goalId"]?.stringValue, !id.isEmpty,
		      let objective = value?["objective"]?.stringValue, !objective.isEmpty,
		      let status = value?["status"]?.stringValue.flatMap(SessionGoal.Status.init(rawValue:)),
		      let tokens = value?["tokensUsed"]?.numberValue.flatMap({ Int(exactly: $0) }), tokens >= 0,
		      let seconds = value?["timeUsedSeconds"]?.numberValue, seconds.isFinite, seconds >= 0,
		      let count = value?["continuationCount"]?.numberValue.flatMap({ Int(exactly: $0) }), count >= 0 else { return nil }
		goal = SessionGoal(
			id: id, objective: objective, status: status,
			reason: value?["reason"]?.stringValue.flatMap(SessionGoal.Reason.init(rawValue:)),
			detail: value?["detail"]?.stringValue, truncated: value?["truncated"]?.boolValue == true,
			tokensUsed: tokens, timeUsedSeconds: seconds, continuationCount: count
		)
	}
}

public enum GoalAction: Equatable, Sendable {
	case read, start(String, replacing: SessionGoal?), pause(SessionGoal), resume(SessionGoal), clear(SessionGoal)

	var payload: JSONValue? {
		switch self {
		case .read: return ["action": "read"]
		case let .start(text, previous):
			let objective = text.trimmingCharacters(in: .whitespacesAndNewlines)
			guard !objective.isEmpty, objective.utf16.count <= PromptDraft.maxGoalLength,
			      previous == nil || previous?.status == .complete else { return nil }
			var data: [String: JSONValue] = ["action": "start", "objective": .string(objective)]
			if let previous { data["goalId"] = .string(previous.id) }
			return .object(data)
		case let .pause(goal), let .resume(goal), let .clear(goal):
			let verb: String
			switch self {
			case .pause where goal.status == .active: verb = "pause"
			case .resume where goal.status != .active && goal.status != .complete: verb = "resume"
			case .clear: verb = "clear"
			default: return nil
			}
			return ["action": .string(verb), "goalId": .string(goal.id), "status": .string(goal.status.rawValue)]
		}
	}
}

public enum GoalResult: Equatable, Sendable {
	case ok, busy, conflict, failed
}
