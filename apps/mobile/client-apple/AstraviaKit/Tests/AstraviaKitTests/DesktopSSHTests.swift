import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func createsTestsAndUsesAnSSHHostWithoutTransmittingCredentials() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [JSONValue] = []
		var reply: JSONValue = ["status": "ready", "revision": "a", "hosts": [], "forwards": []]
		desktop.onRequest = { connection, request in
			guard request.method == .desktopSsh else { fallback?(connection, request); return }
			#expect(request.sessionId == nil)
			requests.append(request.payload ?? .null)
			try? connection.respond(requestId: request.requestId, success: true, payload: reply)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await #expect(throws: DesktopSettingsIssue.unavailable) { _ = try await model.desktopSSH() }
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Computer", "desktopSsh": true, "projectManagement": false])
		try #require(await eventually { model.link.desktop?.projectManagement == false })
		await #expect(throws: DesktopSettingsIssue.unavailable) { _ = try await model.desktopSSH() }
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Computer", "desktopSsh": true])
		try #require(await eventually { model.link.desktop?.allowsSSH == true })
		let empty = try await model.desktopSSH()
		#expect(requests == [["action": "list"]])
		let save = DesktopSSHAction.saveHost(host: nil, label: " Lab ", target: "dev@lab.example", port: nil)
		reply = ["status": "cancelled"]
		await #expect(throws: DesktopSettingsIssue.cancelled) { _ = try await model.manageDesktopSSH(save, in: empty) }
		reply = ["status": "changed"]
		#expect(try await model.manageDesktopSSH(save, in: empty) == .changed(localPort: nil))
		#expect(requests.last == ["action": "saveHost", "revision": "a", "label": "Lab", "target": "dev@lab.example"])
		reply = ["status": "ready", "revision": "b", "hosts": [
			["id": "host", "label": "Lab", "target": "dev@lab.example", "status": "disconnected", "projectCount": 0, "targetEditable": true],
		], "forwards": []]
		let catalog = try await model.desktopSSH()
		let host = try #require(catalog.hosts.first)
		reply = ["status": "tested", "ok": true]
		#expect(try await model.manageDesktopSSH(.testHost(host), in: catalog) == .tested(true))
		#expect(requests.last == ["action": "testHost", "hostId": "host", "revision": "b"])
		reply = ["status": "tested"]
		await #expect(throws: DesktopSettingsIssue.failed) { _ = try await model.manageDesktopSSH(.testHost(host), in: catalog) }
		let forward = DesktopSSHAction.openForward(host, remotePort: 3100, localPort: nil, label: "Preview")
		reply = ["status": "changed", "localPort": 3101]
		#expect(try await model.manageDesktopSSH(forward, in: catalog) == .changed(localPort: 3101))
		#expect(requests.last == ["action": "openForward", "hostId": "host", "revision": "b", "remotePort": 3100, "label": "Preview"])
		let add = DesktopSSHAction.addProject(host, remotePath: "/srv/work", name: nil)
		reply = ["status": "conflict"]
		await #expect(throws: DesktopSettingsIssue.conflict) { _ = try await model.manageDesktopSSH(add, in: catalog) }
		reply = ["status": "changed"]
		#expect(try await model.manageDesktopSSH(add, in: catalog) == .changed(localPort: nil))
		#expect(requests.last == ["action": "addProject", "hostId": "host", "revision": "b", "remotePath": "/srv/work"])
		reply = ["status": "duplicate"]
		await #expect(throws: DesktopSettingsIssue.duplicate) { _ = try await model.manageDesktopSSH(add, in: catalog) }
		reply = ["status": "inUse"]
		await #expect(throws: DesktopSettingsIssue.inUse) { _ = try await model.manageDesktopSSH(.removeHost(host), in: catalog) }
	}

	@Test func sshEditsRespectTargetOwnershipPortRangeAndReadOnlyForwards() throws {
		let data: JSONValue = [
			"revision": "current",
			"hosts": [["id": "h", "label": "Box", "target": "dev@box", "port": 2222, "status": "connected", "projectCount": 1, "targetEditable": false]],
			"forwards": [
				["hostId": "h", "remotePort": 81, "localPort": 8081, "source": "plugin", "status": "active"],
				["hostId": "h", "remotePort": 82, "localPort": 8082, "source": "detected", "status": "reconnecting"],
				["hostId": "h", "remotePort": 83, "localPort": 8083, "source": "manual", "status": "failed"],
			],
		]
		let catalog = try #require(DesktopSSHCatalog.parse(data))
		let host = try #require(catalog.hosts.first)
		#expect(!catalog.canRemove(host))
		#expect(!DesktopSSHAction.removeHost(host).isValid(in: catalog))
		#expect(!DesktopSSHAction.saveHost(host: host, label: "Name", target: "different", port: 2222).isValid(in: catalog))
		#expect(!DesktopSSHAction.saveHost(host: host, label: "Name", target: "dev@box", port: nil).isValid(in: catalog))
		#expect(DesktopSSHAction.saveHost(host: host, label: "Name", target: "dev@box", port: 2222).payload(in: catalog) == [
			"action": "saveHost", "revision": "current", "hostId": "h", "label": "Name", "target": "dev@box", "port": 2222,
		])
		for target in ["", "a@b@c", "host:22", "my host", "host\nother"] {
			#expect(!DesktopSSHAction.saveHost(host: nil, label: "Box", target: target, port: nil).isValid(in: catalog))
		}
		for path in ["relative", "/dir/../tmp", "/./folder"] {
			#expect(!DesktopSSHAction.addProject(host, remotePath: path, name: nil).isValid(in: catalog))
		}
		for port in [0, 81, 65536] {
			#expect(!DesktopSSHAction.openForward(host, remotePort: port, localPort: nil, label: nil).isValid(in: catalog))
		}
		for locked in catalog.forwards.prefix(2) {
			#expect(!DesktopSSHAction.closeForward(locked).isValid(in: catalog))
			#expect(!DesktopSSHAction.retryForward(locked).isValid(in: catalog))
		}
		let failed = try #require(catalog.forwards.last)
		#expect(DesktopSSHAction.retryForward(failed).payload(in: catalog) == [
			"action": "retryForward", "hostId": "h", "remotePort": 83, "revision": "current",
		])
		#expect(DesktopSSHAction.closeForward(failed).payload(in: catalog) == [
			"action": "closeForward", "hostId": "h", "remotePort": 83, "revision": "current",
		])
	}
}
