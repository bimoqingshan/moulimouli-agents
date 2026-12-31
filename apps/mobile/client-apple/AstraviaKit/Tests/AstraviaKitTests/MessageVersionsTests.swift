import Foundation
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
		#expect(!loaded.messages[0].canEditMaterials)
		let file = PromptAttachment(kind: .file, name: "b.md", mimeType: "text/markdown", data: Data([1]))
		#expect(MessageVersionAction.revise("edit", keep: [], adding: [file]).payload(for: loaded.messages[0], in: loaded) == nil)
		let protected: JSONValue = ["entryId": "x", "text": "", "canEdit": false, "index": 0, "count": 1, "materials": []]
		#expect(RemoteAPI.versionPage(page(protected, false), after: nil) == .failed)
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
	@Test func revisesAttachmentsWithoutDroppingReferencesOrChangingTheOldVersion() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var submitted: JSONValue?
		desktop.onRequest = { connection, request in
			switch request.method {
			case .sessionVersions:
				try? connection.respond(requestId: request.requestId, success: true, payload: [
					"status": "ready", "version": "v", "hasMore": false,
					"messages": [
						["entryId": "old", "text": "", "index": 0, "count": 1, "canEdit": false,
						 "materials": [["kind": "image"], ["kind": "file", "name": "a.md"]]],
						["entryId": "plain", "text": "original", "index": 0, "count": 1, "canEdit": true, "materials": []]
					]
				])
			case .sessionVersionsChange:
				submitted = request.payload
				try? connection.respond(requestId: request.requestId, success: true, payload: ["status": "changed"])
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "messageVersions": true])
		try #require(await eventually { model.link.desktop?.messageVersions == true })
		guard case let .ready(page) = await model.messageVersions("s1") else { Issue.record("missing history"); return }
		let entry = try #require(page.messages.first)
		#expect(entry.canRevise && !entry.canEdit && entry.materials.last?.name == "a.md")
		#expect(MessageVersionAction.edit("unsafe").payload(for: entry, in: page) == nil)
		#expect(MessageVersionAction.revise("edit", keep: [2], adding: []).payload(for: entry, in: page) == nil)
		let file = PromptAttachment(kind: .file, name: "b.md", mimeType: "text/markdown", data: Data([1]))
		let result = await model.changeMessageVersion("s1", page: page, item: entry, action: .revise("edit", keep: [1], adding: [file]))
		#expect(result == .changed)
		#expect(submitted == ["action": "editWithMaterials", "entryId": "old", "version": "v",
			"text": "edit", "keep": [1], "attachments": ["up-1"]])
		#expect(entry.text.isEmpty && entry.materials.count == 2)
		#expect(MessageVersionAction.revise(" ", keep: [], adding: []).payload(for: entry, in: page) == nil)
		let imageOnly = MessageVersionAction.revise("", keep: [0], adding: [])
		#expect(await model.changeMessageVersion("s1", page: page, item: entry, action: imageOnly) == .changed)
		#expect(submitted == ["action": "editWithMaterials", "entryId": "old", "version": "v", "text": "", "keep": [0]])
		let plain = try #require(page.messages.last)
		#expect(plain.canEdit && plain.canEditMaterials && plain.materials.isEmpty)
		#expect(MessageVersionAction.edit("edit").payload(for: plain, in: page)?["action"] == "edit")
		let firstAttachment = MessageVersionAction.revise("", keep: [], adding: [file])
		#expect(await model.changeMessageVersion("s1", page: page, item: plain, action: firstAttachment) == .changed)
		#expect(submitted == ["action": "editWithMaterials", "entryId": "plain", "version": "v",
			"text": "", "keep": [], "attachments": ["up-2"]])
	}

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
