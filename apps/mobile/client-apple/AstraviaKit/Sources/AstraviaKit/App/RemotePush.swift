import Foundation

public enum PushProblem: Error { case invalid, unavailable, removal }

/// A notification can request navigation only. Current desktop state owns all decisions.
public struct RemotePush: Equatable, Sendable {
	public let route: String
	public let sessionId: String?

	public nonisolated static func validRoute(_ value: String) -> String? {
		value.hasPrefix("pr_") && hex(String(value.dropFirst(3)), count: 32) ? value : nil
	}

	private nonisolated static func hex(_ value: String, count: Int) -> Bool {
		value.utf8.count == count && value.utf8.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
	}

	public nonisolated init?(_ data: [String: String]) {
		guard let route = data["route"].flatMap(Self.validRoute), let kind = data["kind"] else { return nil }
		self.route = route
		if kind == "approval", (data["sessionId"] ?? "").isEmpty {
			sessionId = nil
		} else if ["waiting", "completed", "failed"].contains(kind),
		          let session = data["sessionId"], Self.hex(session, count: 24) {
			sessionId = session
		} else { return nil }
	}

	public enum Navigation: Equatable, Sendable { case discard, waitForDesktop, open }

	public func navigation(paired: Bool, registered: String?, desktop: RemoteDeviceStatus?) -> Navigation {
		guard paired, route == registered else { return .discard }
		guard let desktop else { return .waitForDesktop }
		guard route == desktop.pushRoute, sessionId != nil || desktop.approvals == true else { return .discard }
		return .open
	}
}
