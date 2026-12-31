import Foundation

public struct SessionDiagnostics: Decodable, Sendable {
	public struct Request: Decodable, Sendable {
		public let at: Double
		public let model, provider, stopReason: String
		public let inputTokens, outputTokens, cacheRead, cacheWrite: Int
	}

	public struct Tool: Decodable, Sendable {
		public enum Status: String, Decodable, CaseIterable, Sendable { case pending, ok, error }
		public let id, name: String
		public let status: Status
		public let at: Double
		public let durationMs: Double?
	}

	public struct Workflow: Identifiable, Decodable, Sendable {
		public let id, title, status: String
		public let done, total: Int?
		public var running: Bool { status == "running" }
	}

	public let requests: [Request]
	public let tools: [Tool]
	public let workflows: [Workflow]
	public let requestCount, toolCount, workflowCount: Int
	public let workflowsAvailable: Bool

	public func filteredTools(_ status: Tool.Status?) -> [Tool] {
		guard let status else { return tools }
		return tools.filter { $0.status == status }
	}

	static func parse(_ value: JSONValue) -> Self? {
		guard let report = try? JSONDecoder().decode(Self.self, from: Data(value.serialized().utf8)),
		      report.requests.count <= min(report.requestCount, 100), report.tools.count <= min(report.toolCount, 100),
		      report.workflows.count <= min(report.workflowCount, 100),
		      report.requests.allSatisfy({ min($0.inputTokens, $0.outputTokens, $0.cacheRead, $0.cacheWrite) >= 0 }),
		      report.tools.allSatisfy({ !$0.id.isEmpty && ($0.durationMs ?? 0) >= 0 }),
		      report.workflows.allSatisfy({ !$0.id.isEmpty && ($0.done ?? 0) >= 0 && ($0.total ?? 0) >= 0 })
		else { return nil }
		return report
	}
}
