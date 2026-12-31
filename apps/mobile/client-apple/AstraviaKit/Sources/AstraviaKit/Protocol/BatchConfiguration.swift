import Foundation

public struct RemoteBatchConfiguration: Equatable, Sendable {
	public var modelKey: String?
	public var skills: [String]
	public var timeoutMinutes: Int
	public var artifactPatterns: [String]
	public var notifyEnabled: Bool

	public var valid: Bool {
		(1...10_080).contains(timeoutMinutes) && skills.count <= 8 && Set(skills).count == skills.count &&
			Set(artifactPatterns).count == artifactPatterns.count &&
			(skills + artifactPatterns).allSatisfy { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
	}

	var json: JSONValue {
		var fields: [String: JSONValue] = [
			"skills": .array(skills.map(JSONValue.string)), "timeoutMinutes": .number(Double(timeoutMinutes)),
			"artifactPatterns": .array(artifactPatterns.map(JSONValue.string)), "notifyEnabled": .bool(notifyEnabled),
		]
		if let modelKey { fields["modelKey"] = .string(modelKey) }
		return .object(fields)
	}
}

public struct BatchOptions: Sendable {
	public let models: [String: String]
	public let skills: [String: String]
	public let sources: Set<String>
	public let configuration: RemoteBatchConfiguration

	init?(_ payload: JSONValue?) {
		guard let config = payload?["configuration"], let timeout = config["timeoutMinutes"]?.numberValue,
		      let minutes = Int(exactly: timeout), let notify = config["notifyEnabled"]?.boolValue,
		      let skillNames = batchStrings(config["skills"]), let patterns = batchStrings(config["artifactPatterns"]),
		      let sources = batchStrings(payload?["sources"]), let models = payload?["models"]?.arrayValue,
		      let skills = payload?["skills"]?.arrayValue,
		      config["modelKey"] == nil || config["modelKey"]?.stringValue?.isEmpty == false else { return nil }
		configuration = RemoteBatchConfiguration(modelKey: config["modelKey"]?.stringValue, skills: skillNames,
			timeoutMinutes: minutes, artifactPatterns: patterns, notifyEnabled: notify)
		guard configuration.valid else { return nil }
		var modelNames: [String: String] = [:]
		for row in models {
			guard let key = row["key"]?.stringValue, !key.isEmpty, let label = row["name"]?.stringValue else { return nil }
			modelNames[key] = label
		}
		var aliases: [String: String] = [:]
		for row in skills {
			guard let name = row["name"]?.stringValue, !name.isEmpty else { return nil }
			aliases[name] = row["alias"]?.stringValue ?? name
		}
		if let saved = configuration.modelKey, modelNames[saved] == nil { modelNames[saved] = saved }
		for saved in skillNames where aliases[saved] == nil { aliases[saved] = saved }
		self.models = modelNames
		self.skills = aliases
		self.sources = Set(sources)
	}
}

private func batchStrings(_ value: JSONValue?) -> [String]? {
	guard let list = value?.arrayValue else { return nil }
	let strings = list.compactMap(\.stringValue)
	return strings.count == list.count ? strings : nil
}

public enum BatchRecovery: Sendable {
	case resume(RemoteBatchTaskItem, String)
	case retry, reset

	func payload(for project: RemoteBatchProjectSummary) -> (JSONValue, [String])? {
		var fields = project.batchRevision
		switch self {
		case let .resume(task, text):
			guard task.status == "paused", project.tasks.contains(task), !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
			fields["action"] = "resume"
			fields["taskId"] = .string(task.id)
			fields["text"] = .string(text)
			return (.object(fields), [task.id])
		case .retry, .reset:
			let ids = project.tasks.filter { $0.status == "failed" }.map(\.id)
			guard !ids.isEmpty else { return nil }
			if case .retry = self { fields["action"] = "retry" } else { fields["action"] = "reset" }
			fields["taskIds"] = .array(ids.map(JSONValue.string))
			return (.object(fields), ids)
		}
	}

	func accepts(_ result: JSONValue?, expected: [String]) -> Bool {
		guard let ids = batchStrings(result?["affectedTaskIds"]) else { return false }
		return ids.count == expected.count && Set(ids) == Set(expected)
	}
}

extension RemoteBatchProjectSummary {
	var batchRevision: [String: JSONValue] { ["projectId": .string(id), "updatedAt": .number(updatedAt)] }
}
