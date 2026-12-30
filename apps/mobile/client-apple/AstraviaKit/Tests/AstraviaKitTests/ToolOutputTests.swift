import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func fullOutputIsOnDemandAndBoundToOneFinishedTool() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let text = String(repeating: "a", count: 2047) + "🦉" + String(repeating: "读", count: 3200) + "ERROR 123\r\n最后\n"
		var requests: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			guard request.method == .toolResult else { fallback?(connection, request); return }
			requests.append(request)
			if request.payload?["toolCallId"] == "large" {
				try? connection.respond(requestId: request.requestId, success: false, error: RemoteError(code: .tooLarge, message: "too_large", retryable: false))
			} else {
				try? connection.respond(requestId: request.requestId, success: true, payload: [
					"toolCallId": "job", "toolName": "build", "result": .string(text), "isError": true
				])
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		var card = ToolCard(toolCallId: "job", toolName: "build", status: .failed, result: "preview")
		await #expect(throws: ToolOutputProblem.unavailable) { _ = try await model.toolOutput("s1", tool: card) }
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "toolResult": true])
		#expect(await eventually { model.link.desktop?.toolResult == true })
		#expect(requests.isEmpty)
		let output = try await model.toolOutput("s1", tool: card)
		#expect(requests.first?.sessionId == "s1")
		#expect(output.text == text)
		#expect(output.rows(matching: "").joined() == text)
		#expect(output.rows(matching: "error").first?.hasSuffix("ERROR 123") == true)
		#expect(output.rows(matching: "最后") == ["最后"])
		#expect(output.rows(matching: "missing").isEmpty)
		card.toolCallId = "large"
		await #expect(throws: ToolOutputProblem.tooLarge) { _ = try await model.toolOutput("s1", tool: card) }
		#expect(card.result == "preview")
		card.toolCallId = "another"
		await #expect(throws: ToolOutputProblem.unavailable) { _ = try await model.toolOutput("s1", tool: card) }
	}

	@Test func readsCommandLogWithoutDroppingWhitespaceOrMixingSnapshots() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var pages: [RemoteRequest] = []
		var stale = false
		desktop.onRequest = { connection, req in
			guard req.method == .sessionTaskOutput else { fallback?(connection, req); return }
			pages.append(req)
			if req.payload?["taskId"] == "missing" {
				try? connection.respond(requestId: req.requestId, success: false, error: RemoteError(code: .notFound, message: "missing", retryable: false))
				return
			}
			let first = req.payload?["offset"] == nil
			try? connection.respond(requestId: req.requestId, success: true, payload: [
				"taskId": "cmd", "snapshot": stale && !first ? "new" : "current",
				"total": 9, "offset": first ? 0 : 4, "text": first ? "  🦉" : "end\r\n"
			])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await #expect(throws: ToolOutputProblem.unavailable) { _ = try await model.taskOutput("s1", taskId: "cmd") }
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "activity": true, "taskOutput": true])
		try #require(await eventually { model.link.desktop?.taskOutput == true })
		#expect(pages.isEmpty)
		let result = try await model.taskOutput("s1", taskId: "cmd")
		#expect(result.text == "  🦉end\r\n")
		#expect(result.rows(matching: "END") == ["  🦉end"])
		#expect(pages.map(\.sessionId) == ["s1", "s1"])
		#expect(pages.last?.payload == ["taskId": "cmd", "offset": 4, "snapshot": "current"])
		stale = true
		await #expect(throws: ToolOutputProblem.unavailable) { _ = try await model.taskOutput("s1", taskId: "cmd") }
		await #expect(throws: ToolOutputProblem.missing) { _ = try await model.taskOutput("s1", taskId: "missing") }
	}

	@Test func pushConfigureUsesCurrentPairingAndNoProviderToken() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var changes: [JSONValue?] = []
		desktop.onRequest = { conn, req in
			guard req.method == .pushConfigure else { fallback?(conn, req); return }
			changes.append(req.payload)
			try? conn.respond(requestId: req.requestId, success: true, payload: req.payload)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let route = "pr_" + String(repeating: "e", count: 32)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "pushRoute": .string(route)])
		#expect(await eventually { model.pushRoute == route })
		try await model.configurePush(route: route, enabled: true)
		try await model.configurePush(route: route, enabled: false)
		let language = try #require(changes[0]?["language"])
		#expect(changes == [["enabled": true, "platform": "ios", "language": language], ["enabled": false]])
	}
}
