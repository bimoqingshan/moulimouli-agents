import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func processingRecordsRequireSupportAndAnExactReply() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let key = String(repeating: "a", count: 24)
		var requests = [String]()
		desktop.onRequest = { connection, request in
			guard request.method == .knowledgeRecords else { fallback?(connection, request); return }
			requests.append(request.payload?["id"]?.stringValue ?? "latest")
			let payload: JSONValue = requests.count == 1 ? ["record": .null] : ["record": [
				"id": .string(key), "updatedAt": 20, "truncated": false, "items": [["kind": "reply", "text": "Ready"]]
			]]
			try? connection.respond(requestId: request.requestId, success: true, payload: payload)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		#expect(await model.knowledgeRecord() == .failed)
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "knowledge": true, "knowledgeRecords": true])
		try #require(await eventually { model.link.desktop?.knowledgeRecords == true })
		#expect(await model.knowledgeRecord() == .empty)
		#expect(await model.knowledgeRecord(String(repeating: "b", count: 24)) == .failed)
		guard case let .loaded(page) = await model.knowledgeRecord(key) else { Issue.record("Missing record"); return }
		#expect(page.items.first?.text == "Ready")
		let invalid: JSONValue = ["record": ["id": .string(key), "updatedAt": 1, "truncated": false, "items": [["kind": "future", "text": ""]]]]
		#expect(KnowledgeRecordResult(invalid, requested: nil) == .failed)
		#expect(KnowledgeRecordResult(["record": .null], requested: key) == .failed)
	}

	@Test func selectsKnowledgeInOneFolderConfirmsAndRetriesOnlyUnchangedFailures() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let revision = String(repeating: "a", count: 64)
		var rows: [JSONValue] = [
			["id": "one.md", "name": "one.md", "type": "file", "revision": .string(revision), "hasWiki": true],
			["id": "folder", "name": "folder", "type": "directory", "revision": .string(revision), "hasWiki": true],
			["id": "two.md", "name": "two.md", "type": "file", "revision": .string(revision), "hasWiki": false]
		]
		var changes = [JSONValue]()
		var failLoad = false
		desktop.onRequest = { connection, request in
			switch request.method {
			case .knowledgeDir:
				if failLoad {
					try? connection.respond(requestId: request.requestId, success: false, error: RemoteError(code: .notFound, message: "missing", retryable: false))
					return
				}
				try? connection.respond(requestId: request.requestId, success: true, payload: ["kbId": "kb", "relPath": "", "entries": .array(rows)])
			case .knowledgeBatch:
				guard let payload = request.payload else { return }
				#expect(payload["kbId"] == "kb" && payload["relPath"] == "")
				changes.append(payload)
				let result: JSONValue
				switch changes.count {
				case 1:
					#expect(payload["action"] == "deleteWiki")
					#expect(payload["items"]?.arrayValue?.compactMap { $0["id"]?.stringValue } == ["one.md", "folder"])
					rows[0] = ["id": "one.md", "name": "one.md", "revision": .string(revision), "hasWiki": false]
					result = ["applied": ["one.md"], "failed": ["folder"]]
				case 2:
					#expect(payload["items"] == [["id": "folder", "revision": .string(revision)]])
					rows[1] = ["id": "folder", "name": "folder", "type": "directory", "revision": .string(revision), "hasWiki": false]
					result = ["applied": ["folder"], "failed": []]
				case 3:
					#expect(payload["action"] == "deleteEntries")
					rows.removeLast()
					result = ["applied": ["two.md"], "failed": []]
				default:
					result = ["applied": ["another.md"], "failed": []]
				}
				try? connection.respond(requestId: request.requestId, success: true, payload: result)
			case .knowledgeList:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["processing": false, "bases": []])
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "knowledge": true])
		try #require(await eventually { model.link.desktop?.knowledge == true })
		let folder = KnowledgeDirectory(model: model, kbId: "kb", relPath: "")
		await folder.load()
		#expect(folder.entries.count == 3 && !folder.canManage)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "knowledge": true, "knowledgeBatch": true])
		try #require(await eventually { folder.canManage })
		folder.startSelection()
		folder.toggleAll()
		#expect(folder.selected.count == 3 && folder.wikiCount == 2)
		folder.prepare(.deleteEntries)
		folder.cancel()
		#expect(changes.isEmpty && folder.selected.count == 3)
		folder.prepare(.deleteWiki)
		await folder.confirm()
		#expect(folder.selected == ["folder"])
		#expect(folder.entries.count == 3 && !folder.entries[0].hasWiki)
		#expect(folder.notice?.contains("folder") == true)
		folder.prepare(.deleteWiki)
		await folder.confirm()
		#expect(!folder.selecting && folder.entries.allSatisfy { !$0.hasWiki })
		folder.startSelection()
		folder.toggle(folder.entries[2])
		folder.prepare(.deleteEntries)
		await folder.confirm()
		#expect(folder.entries.map(\.id) == ["one.md", "folder"])
		folder.prepare(.deleteEntries, entry: folder.entries[0])
		await folder.confirm()
		#expect(folder.notice == L10n.KnowledgeBatch.uncertain)
		failLoad = true
		await folder.load()
		#expect(folder.loadFailed && folder.entries.count == 2)
		#expect(changes.count == 4)
	}
}
