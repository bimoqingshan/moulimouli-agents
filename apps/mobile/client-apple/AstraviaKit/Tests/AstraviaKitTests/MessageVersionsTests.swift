import Testing
@testable import AstraviaKit

struct MessageVersionsTests {
	@Test func versionPagesKeepTheirIdentityAndOnlyAllowValidActions() throws {
		let oldest: JSONValue = ["entryId": "old", "text": "preview", "canEdit": false, "index": 0, "count": 1]
		let newest: JSONValue = ["entryId": "new", "text": "prompt", "canEdit": true, "index": 1, "count": 2]
		func page(_ entry: JSONValue, _ more: Bool) -> JSONValue {
			["status": "ready", "version": "v", "messages": .array([entry]), "hasMore": .bool(more)]
		}
		guard case let .ready(first) = RemoteAPI.versionPage(page(newest, true), after: nil),
		      case let .ready(loaded) = RemoteAPI.versionPage(page(oldest, false), after: first) else {
			Issue.record("Expected two pages")
			return
		}
		#expect(first.cursor?["before"] == "new" && loaded.cursor == nil)
		#expect(loaded.messages.map(\.id) == ["new", "old"])
		#expect(RemoteAPI.versionPage(page(newest, false), after: first) == .failed)
		#expect(MessageVersionAction.edit("edit").payload(for: loaded.messages[1], in: loaded) == nil)
		#expect(MessageVersionAction.delete.payload(for: loaded.messages[1], in: loaded) == nil)
		#expect(MessageVersionAction.delete.payload(for: loaded.messages[1], in: first) == nil)
		#expect(MessageVersionAction.delete.payload(for: loaded.messages[0], in: loaded) == [
			"action": "delete", "entryId": "new", "version": "v"
		])
		#expect(MessageVersionAction.next.payload(for: loaded.messages[0], in: loaded) == nil)
		#expect(MessageVersionAction.previous.payload(for: loaded.messages[0], in: loaded)?["version"] == "v")
	}
}

extension AppModelTests {
	@Test func deletingASavedPromptNeedsSeparateSupportAndChecksTheResult() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests = [JSONValue]()
		desktop.onRequest = { connection, request in
			guard request.method == .sessionVersionsChange else { fallback?(connection, request); return }
			if let payload = request.payload { requests.append(payload) }
			let status = requests.count == 1 ? "busy" : "conflict"
			try? connection.respond(requestId: request.requestId, success: true, payload: ["status": .string(status)])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let item = MessageVersion(id: "one", text: "first", canEdit: true, index: 0, count: 1)
		let page = MessageVersions(version: "saved", messages: [item], hasMore: false)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "messageVersions": true])
		try #require(await eventually { model.link.desktop?.messageVersions == true })
		#expect(await model.changeMessageVersion("s1", page: page, item: item, action: .delete) == .failed)
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "messageVersions": true, "messageDeletion": true])
		try #require(await eventually { model.link.desktop?.messageDeletion == true })
		#expect(await model.changeMessageVersion("s1", page: page, item: item, action: .delete) == .busy)
		#expect(await model.changeMessageVersion("s1", page: page, item: item, action: .delete) == .conflict)
		#expect(requests.first == ["action": "delete", "entryId": "one", "version": "saved"])
	}
}
