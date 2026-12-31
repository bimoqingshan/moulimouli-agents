import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func malformedTerminalApprovalReleasesTheOriginalIdBeforeAllowingRetry() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [JSONValue] = []
		desktop.onRequest = { connection, request in
			guard request.method == .sessionTerminal else { fallback?(connection, request); return }
			requests.append(request.payload ?? .null)
			let response: JSONValue = request.payload?["action"] == "close" ? ["status": "closed"] : ["status": "ready", "text": "incomplete"]
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "sessionTerminal": true, "desktopControl": false])
		try #require(await eventually { model.link.desktop?.desktopControl == false })
		#expect(model.sessionTerminal("s1") == nil)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "sessionTerminal": true, "desktopControl": true])
		try #require(await eventually { model.link.desktop?.allowsSessionTerminal == true })
		let terminal = try #require(model.sessionTerminal("s1"))
		await terminal.open()
		#expect(terminal.phase == .failed && terminal.text.isEmpty)
		#expect(requests.last == ["action": "close", "terminalId": .string(terminal.terminalId)])
	}

	@Test func terminalUsesOneAuthorizedSessionAndKeepsOnlyTheLatestSnapshot() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [RemoteRequest] = []
		var response: JSONValue = [
			"status": "ready", "version": 1, "text": "$ ", "truncated": false, "exited": false, "backend": "local", "resize": true,
		]
		desktop.onRequest = { connection, request in
			guard request.method == .sessionTerminal else { fallback?(connection, request); return }
			requests.append(request)
			if response != .null { try? connection.respond(requestId: request.requestId, success: true, payload: response) }
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		#expect(model.sessionTerminal("s1") == nil)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "sessionTerminal": true])
		try #require(await eventually { model.link.desktop?.sessionTerminal == true })
		let terminal = try #require(model.sessionTerminal("s1"))
		#expect(requests.isEmpty)
		await terminal.open()
		let id = JSONValue.string(terminal.terminalId)
		#expect(UUID(uuidString: terminal.terminalId) != nil)
		#expect(requests.first?.payload == ["action": "open", "terminalId": id, "cols": 80, "rows": 24])
		#expect(terminal.phase == .ready && terminal.text == "$ ")
		#expect(await !terminal.write(String(repeating: "🦉", count: 2049)))
		#expect(await !terminal.resize(columns: 500))
		#expect(requests.count == 1)
		response = .null
		let pending = Task { await terminal.read() }
		try #require(await eventually { requests.count == 2 })
		let delayed = requests[1]
		#expect(delayed.payload == ["action": "read", "terminalId": id, "version": 1])
		response = ["status": "ready", "version": 3, "text": "done", "truncated": true, "exited": false, "backend": "local", "resize": true]
		#expect(await terminal.write("echo done\r"))
		#expect(requests.last?.payload == ["action": "write", "terminalId": id, "data": "echo done\r"])
		try connection.respond(requestId: delayed.requestId, success: true, payload: [
			"status": "ready", "version": 2, "text": "old", "truncated": false, "exited": false, "backend": "local", "resize": true,
		])
		await pending.value
		#expect(terminal.version == 3 && terminal.text == "done" && terminal.truncated)
		response = ["status": "ready", "version": 3, "truncated": true, "exited": false, "backend": "local", "resize": true]
		await terminal.read()
		#expect(terminal.text == "done")
		#expect(await terminal.resize(columns: 120))
		#expect(terminal.width == 120)
		#expect(requests.last?.payload == ["action": "resize", "terminalId": id, "cols": 120, "rows": 24])
		response = ["status": "ready", "version": 4, "text": "", "truncated": false, "exited": true, "backend": "local", "resize": true]
		await terminal.read()
		#expect(terminal.phase == .exited && terminal.text.isEmpty)
		#expect(await !terminal.write("\r"))
		response = ["status": "closed"]
		await terminal.close()
		#expect(terminal.phase == .closed)
		#expect(requests.last?.payload == ["action": "close", "terminalId": id])
		#expect(requests.allSatisfy { $0.sessionId == "s1" })
	}

	@Test func closingPendingApprovalOrLosingTheLinkCannotReopenATerminal() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let ready: JSONValue = ["status": "ready", "version": 1, "truncated": false, "exited": false, "backend": "ssh-tty", "resize": false]
		var requests: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			guard request.method == .sessionTerminal else { fallback?(connection, request); return }
			requests.append(request)
			if requests.count == 1 { return }
			let result: JSONValue = request.payload?["action"] == "close" ? ["status": "closed"] : ready
			try? connection.respond(requestId: request.requestId, success: true, payload: result)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		let supported: JSONValue = ["deviceName": "Mac", "sessionTerminal": true]
		try connection.emitEvent(.deviceStatus, payload: supported)
		try #require(await eventually { model.link.desktop?.sessionTerminal == true })
		let first = try #require(model.sessionTerminal("s1"))
		let open = Task { await first.open() }
		try #require(await eventually { requests.count == 1 })
		await first.close()
		#expect(requests.last?.payload == ["action": "close", "terminalId": .string(first.terminalId)])
		try connection.respond(requestId: requests[0].requestId, success: true, payload: ready)
		await open.value
		#expect(first.phase == .closed)
		let second = try #require(model.sessionTerminal("s1"))
		#expect(second.terminalId != first.terminalId)
		await second.open()
		#expect(second.backend == .tty && !second.canResize)
		#expect(await !second.resize(columns: 40))
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "sessionTerminal": false])
		try #require(await eventually { second.phase == .disconnected })
		try connection.emitEvent(.deviceStatus, payload: supported)
		try #require(await eventually { model.link.desktop?.sessionTerminal == true })
		await second.open()
		#expect(await !second.write("\u{03}"))
		#expect(requests.count == 3)
		let third = try #require(model.sessionTerminal("s1"))
		await third.open()
		model.unpair()
		#expect(third.phase == .disconnected)
	}

	@Test func readsCurrentDiagnosticsFiltersToolsAndInterruptsARunningWorkflow() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [RemoteRequest] = []
		var report: JSONValue = [
			"requests": [["at": 30, "model": "chat", "provider": "acme", "inputTokens": 5, "outputTokens": 8,
			              "cacheRead": 10, "cacheWrite": 12, "stopReason": "toolUse"]],
			"requestCount": 1, "toolCount": 2, "workflowCount": 1, "workflowsAvailable": true,
			"tools": [["id": "a", "name": "browser", "at": 30, "status": "error", "durationMs": 2],
			          ["id": "b", "name": "search", "at": 25, "status": "pending"]],
			"workflows": [["id": "wf", "title": "Review", "status": "running", "done": 2, "total": 3]],
		]
		desktop.onRequest = { connection, request in
			guard request.method == .sessionDiagnostics || request.method == .sessionActivityAction else {
				fallback?(connection, request)
				return
			}
			requests.append(request)
			let payload: JSONValue = request.method == .sessionDiagnostics ? report : ["ok": true]
			try? connection.respond(requestId: request.requestId, success: true, payload: payload)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await #expect(throws: DesktopSettingsIssue.unavailable) { _ = try await model.sessionDiagnostics("s1") }
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "sessionDiagnostics": true, "activity": true])
		try #require(await eventually { model.link.desktop?.sessionDiagnostics == true })
		let loaded = try await model.sessionDiagnostics("s1")
		#expect(requests.last?.sessionId == "s1" && requests.last?.payload == .object([:]))
		#expect(loaded.requests.first?.inputTokens == 5 && loaded.requests.first?.cacheWrite == 12)
		#expect(loaded.filteredTools(.error).map(\.name) == ["browser"])
		#expect(loaded.filteredTools(.ok).isEmpty)
		let workflow = try #require(loaded.workflows.first)
		#expect(workflow.running && workflow.done == 2)
		#expect(await model.runSessionActivityAction(sessionId: "s1", action: "interrupt_subagent", taskId: workflow.id))
		#expect(requests.last?.payload == ["action": "interrupt_subagent", "taskId": "wf"])
		report = ["requests": [], "tools": [], "workflows": [], "requestCount": 0, "toolCount": 0, "workflowCount": 0, "workflowsAvailable": false]
		let latest = try await model.sessionDiagnostics("s1")
		#expect(!latest.workflowsAvailable && latest.tools.isEmpty)
		report = ["requests": []]
		await #expect(throws: DesktopSettingsIssue.failed) { _ = try await model.sessionDiagnostics("s1") }
	}
}
