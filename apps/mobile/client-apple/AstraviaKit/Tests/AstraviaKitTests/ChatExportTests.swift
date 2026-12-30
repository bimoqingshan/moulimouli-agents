import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func exportNeedsSupportAndAFullSnapshotBeforeItCanBeShared() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var pages: [RemoteRequest] = []
		var stale = false
		desktop.onRequest = { connection, req in
			guard req.method == .sessionExport else { fallback?(connection, req); return }
			pages.append(req)
			if req.sessionId == "large" {
				try? connection.respond(requestId: req.requestId, success: false, error: RemoteError(code: .tooLarge, message: "limit", retryable: false))
				return
			}
			let first = req.payload?["offset"] == nil
			let part1 = #"[{"kind":"user","text":"🦉"#
			let part2 = req.sessionId == "partial" ? "}" : #""}]"#
			try? connection.respond(requestId: req.requestId, success: true, payload: [
				"snapshot": stale && !first ? "changed" : "original",
				"total": .number(Double(part1.utf16.count + part2.utf16.count)),
				"offset": .number(first ? 0 : Double(part1.utf16.count)), "text": .string(first ? part1 : part2)
			])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await #expect(throws: ToolOutputProblem.unavailable) { _ = try await model.exportChat("s1") }
		#expect(pages.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "sessionExport": true])
		try #require(await eventually { model.link.desktop?.sessionExport == true })
		let doc = try await model.exportChat("s1")
		#expect(doc.markdown.hasSuffix("## \(L10n.Timeline.question)\n\n🦉\n"))
		#expect(doc.preview.joined() == doc.markdown)
		#expect(pages.map(\.sessionId) == ["s1", "s1"])
		#expect(pages.last?.payload?["snapshot"] == "original")
		await #expect(throws: ToolOutputProblem.unavailable) { _ = try await model.exportChat("partial") }
		await #expect(throws: ToolOutputProblem.tooLarge) { _ = try await model.exportChat("large") }
		stale = true
		await #expect(throws: ToolOutputProblem.unavailable) { _ = try await model.exportChat("s1") }
	}
}
