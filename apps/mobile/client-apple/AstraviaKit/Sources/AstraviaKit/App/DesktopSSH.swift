import Foundation

extension RemoteDeviceStatus {
	public var allowsSSH: Bool { desktopSsh == true && projectManagement != false }
}

public struct RemoteSSHHost: Identifiable, Decodable, Equatable, Sendable {
	public enum Status: String, Decodable, Sendable { case disconnected, connecting, connected, unverifiable }
	public let id, label, target: String
	public let port: Int?
	public let status: Status
	public let projectCount: Int
	public let targetEditable: Bool
}

public struct RemoteSSHForward: Identifiable, Decodable, Equatable, Sendable {
	public enum Source: String, Decodable, Sendable { case manual, detected, plugin }
	public enum Status: String, Decodable, Sendable { case active, reconnecting, failed }
	public let hostId: String
	public let remotePort, localPort: Int
	public let label: String?
	public let source: Source
	public let status: Status
	public var id: String { "\(hostId):\(remotePort)" }
	public var canClose: Bool { source != .plugin && status != .reconnecting }
	public var canRetry: Bool { canClose && status == .failed }
}

public struct DesktopSSHCatalog: Decodable, Sendable {
	public let revision: String
	public let hosts: [RemoteSSHHost]
	public let forwards: [RemoteSSHForward]

	public func canRemove(_ host: RemoteSSHHost) -> Bool {
		host.projectCount == 0 && !forwards.contains { $0.hostId == host.id }
	}

	static func parse(_ value: JSONValue) -> Self? {
		guard let catalog = try? JSONDecoder().decode(Self.self, from: Data(value.serialized().utf8)),
		      !catalog.revision.isEmpty, Set(catalog.forwards.map(\.id)).count == catalog.forwards.count else { return nil }
		let ids = Set(catalog.hosts.map(\.id))
		guard ids.count == catalog.hosts.count,
		      catalog.hosts.allSatisfy({ !$0.id.isEmpty && !$0.target.isEmpty && $0.projectCount >= 0 && SSHInput.port($0.port) }),
		      catalog.forwards.allSatisfy({ ids.contains($0.hostId) && SSHInput.port($0.localPort) && SSHInput.port($0.remotePort) })
		else { return nil }
		return catalog
	}
}

private enum SSHInput {
	static func port(_ value: Int?) -> Bool { value.map { (1...65535).contains($0) } ?? true }

	static func text(_ raw: String, max: Int = 128) -> String? {
		let value = raw.trimmingCharacters(in: .whitespacesAndNewlines)
		guard (1...max).contains(value.utf16.count), value.rangeOfCharacter(from: .controlCharacters.union(.newlines)) == nil else { return nil }
		return value
	}
}

public enum DesktopSSHAction: Sendable {
	case saveHost(host: RemoteSSHHost?, label: String, target: String, port: Int?)
	case removeHost(RemoteSSHHost)
	case testHost(RemoteSSHHost)
	case addProject(RemoteSSHHost, remotePath: String, name: String?)
	case openForward(RemoteSSHHost, remotePort: Int, localPort: Int?, label: String?)
	case closeForward(RemoteSSHForward)
	case retryForward(RemoteSSHForward)

	public func isValid(in catalog: DesktopSSHCatalog) -> Bool { payload(in: catalog) != nil }

	func payload(in catalog: DesktopSSHCatalog) -> JSONValue? {
		var fields: [String: JSONValue] = ["revision": .string(catalog.revision)]
		switch self {
		case let .saveHost(host, label, target, port):
			guard let name = SSHInput.text(label), let address = SSHInput.text(target, max: 255),
			      address.range(of: #"^[A-Za-z0-9._][A-Za-z0-9._-]*(?:@[A-Za-z0-9._][A-Za-z0-9._-]*)?$"#, options: .regularExpression) != nil,
			      SSHInput.port(port) else { return nil }
			if let host {
				guard catalog.hosts.contains(host), host.targetEditable || (host.target == address && host.port == port) else { return nil }
				fields["hostId"] = .string(host.id)
			}
			fields["action"] = "saveHost"
			fields["label"] = .string(name)
			fields["target"] = .string(address)
			if let port { fields["port"] = .number(Double(port)) }
		case let .testHost(host):
			guard catalog.hosts.contains(host) else { return nil }
			fields["action"] = "testHost"
			fields["hostId"] = .string(host.id)
		case let .removeHost(host):
			guard catalog.hosts.contains(host), catalog.canRemove(host) else { return nil }
			fields["action"] = "removeHost"
			fields["hostId"] = .string(host.id)
		case let .addProject(host, remotePath, name):
			guard catalog.hosts.contains(host), let path = SSHInput.text(remotePath, max: 2048), path.hasPrefix("/"),
			      !path.split(separator: "/").contains(where: { $0 == "." || $0 == ".." }) else { return nil }
			fields["action"] = "addProject"
			fields["hostId"] = .string(host.id)
			fields["remotePath"] = .string(path)
			if let name {
				guard let value = SSHInput.text(name) else { return nil }
				fields["name"] = .string(value)
			}
		case let .openForward(host, remotePort, localPort, label):
			guard catalog.hosts.contains(host), SSHInput.port(remotePort), SSHInput.port(localPort),
			      !catalog.forwards.contains(where: { $0.hostId == host.id && $0.remotePort == remotePort }) else { return nil }
			fields["action"] = "openForward"
			fields["hostId"] = .string(host.id)
			fields["remotePort"] = .number(Double(remotePort))
			if let localPort { fields["localPort"] = .number(Double(localPort)) }
			if let label {
				guard let value = SSHInput.text(label) else { return nil }
				fields["label"] = .string(value)
			}
		case let .closeForward(forward), let .retryForward(forward):
			guard catalog.forwards.contains(forward), forward.canClose else { return nil }
			if case .retryForward = self {
				guard forward.canRetry else { return nil }
				fields["action"] = "retryForward"
			} else {
				fields["action"] = "closeForward"
			}
			fields["hostId"] = .string(forward.hostId)
			fields["remotePort"] = .number(Double(forward.remotePort))
		}
		return .object(fields)
	}
}

public enum DesktopSSHResult: Equatable, Sendable {
	case tested(Bool)
	case changed(localPort: Int?)
}

extension AppModel {
	public func desktopSSH() async throws(DesktopSettingsIssue) -> DesktopSSHCatalog {
		let value = try await settingsRequest(.desktopSsh, payload: ["action": "list"], expecting: "ready")
		guard let catalog = DesktopSSHCatalog.parse(value) else { throw .failed }
		return catalog
	}

	public func manageDesktopSSH(_ action: DesktopSSHAction, in catalog: DesktopSSHCatalog) async throws(DesktopSettingsIssue) -> DesktopSSHResult {
		guard let payload = action.payload(in: catalog) else { throw .invalid }
		if case .testHost = action {
			let result = try await settingsRequest(.desktopSsh, payload: payload, expecting: "tested")
			guard let ok = result["ok"]?.boolValue else { throw .failed }
			return .tested(ok)
		}
		let result = try await settingsRequest(.desktopSsh, payload: payload, expecting: "changed")
		let port = result["localPort"]?.numberValue.flatMap(Int.init(exactly:))
		guard result["localPort"] == nil || (port != nil && SSHInput.port(port)) else { throw .failed }
		if case .addProject = action { await refreshProjects() }
		return .changed(localPort: port)
	}
}
