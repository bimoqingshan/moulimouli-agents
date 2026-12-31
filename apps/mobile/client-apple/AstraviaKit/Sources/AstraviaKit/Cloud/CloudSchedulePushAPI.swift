import Foundation

public nonisolated struct CloudScheduleAlert: Equatable, Sendable, Identifiable {
	public enum Kind: String, Sendable {
		case completed = "schedule_completed"
		case failed = "schedule_failed"
	}

	public let kind: Kind
	public let route, workspaceId, scheduleId, runId: String
	public var id: String { runId }

	public init?(_ fields: [String: String]) {
		guard fields.count == 5, let kind = fields["kind"].flatMap(Kind.init(rawValue:)),
		      let route = fields["route"], Self.validRoute(route),
		      let workspace = fields["workspaceId"], Self.valid(workspace, "cws_", 24),
		      let schedule = fields["scheduleId"], Self.valid(schedule, "csched_", 24),
		      let run = fields["runId"], Self.valid(run, "crun_", 24) else { return nil }
		self.kind = kind
		self.route = route
		self.workspaceId = workspace
		self.scheduleId = schedule
		self.runId = run
	}

	static func validRoute(_ value: String) -> Bool { valid(value, "sp_", 32) }

	private static func valid(_ value: String, _ prefix: String, _ count: Int) -> Bool {
		value.hasPrefix(prefix) && value.utf8.count == prefix.utf8.count + count &&
			value.utf8.dropFirst(prefix.utf8.count).allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
	}
}

public struct CloudSchedulePushStatus: Sendable {
	public let registered, deliveryEnabled: Bool
}

extension URLSessionCloudAPI {
	private func schedulePush(
		_ server: String, _ token: String, _ route: String, method: String, body: [String: Any]? = nil
	) async throws -> CloudSchedulePushStatus {
		guard CloudScheduleAlert.validRoute(route) else { throw PushProblem.invalid }
		let url = "\(normalize(server))/api/v1/cloud-schedule-push/\(route)/ios"
		let response = try await sendJSON(url: url, method: method, bearer: token, body: body)
		guard let registered = response["registered"]?.boolValue, let enabled = response["delivery_enabled"]?.boolValue else {
			throw PushProblem.invalid
		}
		return CloudSchedulePushStatus(registered: registered, deliveryEnabled: enabled)
	}

	public func schedulePushStatus(serverUrl: String, accessToken: String, route: String) async throws -> CloudSchedulePushStatus {
		try await schedulePush(serverUrl, accessToken, route, method: "GET")
	}

	public func registerSchedulePush(
		serverUrl: String, accessToken: String, route: String, token: String, language: String
	) async throws -> CloudSchedulePushStatus {
		guard !token.isEmpty, language == "zh" || language == "en" else { throw PushProblem.invalid }
		return try await schedulePush(serverUrl, accessToken, route, method: "PUT", body: ["token": token, "language": language])
	}

	public func removeSchedulePush(serverUrl: String, accessToken: String, route: String) async throws -> CloudSchedulePushStatus {
		let response = try await schedulePush(serverUrl, accessToken, route, method: "DELETE")
		guard !response.registered else { throw PushProblem.removal }
		return response
	}
}

