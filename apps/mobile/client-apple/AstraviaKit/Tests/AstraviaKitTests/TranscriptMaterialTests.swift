import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func materialOnlyUserMessagesSurviveLiveDeliveryHistoryPagingAndReopeningTheCache() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let materials: JSONValue = [
			["kind": "image"], ["kind": "directory", "name": "notes"], ["kind": "reference", "name": "report"],
		]
		desktop.onRequest = { connection, request in
			guard request.method == .sessionHistory else { fallback?(connection, request); return }
			let older = request.payload?["before"] == "u2"
			let entry: JSONValue = older
				? ["kind": "user", "id": "u1", "at": 1, "text": "", "materials": materials]
				: ["kind": "user", "id": "u2", "at": 2, "text": "", "materials": [["kind": "file", "name": "revised.pdf"]]]
			try? connection.respond(requestId: request.requestId, success: true, payload: [
				"entries": [entry], "state": ["status": "idle"], "hasMore": .bool(!older),
			])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try connection.emitEvent(.sessionMessage, payload: [
			"kind": "user", "text": "", "materials": materials, "at": 1,
		], sessionId: "s1")
		try #require(await eventually { model.transcript("s1").items.count == 1 })
		let live = ChatDisplayRows.build(model.transcript("s1").items).rows
		guard case let .user(_, text, files) = live.last else { Issue.record("Missing live user row"); return }
		#expect(text.isEmpty)
		#expect(files.map(\.kind) == [.image, .directory, .reference])
		#expect(files.map(\.name) == ["", "notes", "report"])

		await model.openSession("s1")
		let older = try #require(await model.fetchOlder("s1"))
		model.insertOlder("s1", older)
		let items = model.transcript("s1").items
		let revised = TranscriptAttachment(kind: .file, name: "revised.pdf")
		#expect(items == [.user(id: "u1", text: "", at: 1, attachments: files), .user(id: "u2", text: "", at: 2, attachments: [revised])])

		let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
		defer { try? FileManager.default.removeItem(at: directory) }
		let path = directory.appending(path: "cache.sqlite").path
		let cache = SQLiteSessionCache(path: path)
		cache.saveSessions("desktop", model.sessions)
		cache.saveTranscript("desktop", "s1", items)
		let restored = try #require(SQLiteSessionCache(path: path).loadTranscript("desktop", "s1"))
		#expect(restored == items)
	}
}

extension TranscriptReducerTests {
	@Test func authoritativeMaterialsReplaceOrClearLocalFilesWhileOldDesktopsKeepThem() throws {
		let old = try JSONDecoder().decode(TranscriptAttachment.self, from: Data(#"{"kind":"image","name":"photo.jpg"}"#.utf8))
		let sent = run([.localUser(text: "revise", at: 1, attachments: [old])])
		let cleared = try #require(RemoteAPI.readMessageEvent(["kind": "user", "text": "revise", "materials": [], "at": 2]))
		let legacy = try #require(RemoteAPI.readMessageEvent(["kind": "user", "text": "revise", "at": 2]))
		let revised = try #require(RemoteAPI.readMessageEvent([
			"kind": "user", "text": "revise", "materials": [["kind": "file", "name": "new.pdf"]], "at": 2,
		]))
		let newFile = TranscriptAttachment(kind: .file, name: "new.pdf")
		let echoes: [(RemoteMessageEvent, [TranscriptAttachment])] = [(cleared, []), (legacy, [old]), (revised, [newFile])]
		for (event, expected) in echoes {
			let items = run([.message(event)], from: sent).items
			#expect(items.count == 1)
			guard case let .user(_, _, _, files) = items.first else { Issue.record("Missing user echo"); return }
			#expect(files == expected)
		}
		let entries = RemoteAPI.readTranscriptEntries(["entries": [
			["kind": "user", "id": "first", "text": "revise", "materials": []],
			["kind": "user", "id": "second", "text": "revise"],
		]])
		let history = run([.history(entries: entries, state: RemoteSessionState(status: .idle))], from: sent)
		#expect(history.items == [.user(id: "first", text: "revise", at: nil), .user(id: "second", text: "revise", at: nil)])
		var cached = TranscriptState.empty
		cached.items = [.user(id: "second", text: "revise", at: nil, attachments: [old])]
		let refresh = run([.history(entries: entries, state: RemoteSessionState(status: .idle))], from: cached)
		#expect(refresh.items.last == cached.items.first)
	}

	@Test func rejectsMalformedMaterialListsInsteadOfRestoringStaleFiles() {
		let invalid: [JSONValue] = [
			.null, [:], [["kind": "file"]], [["kind": "directory", "name": "a/b"]],
			[["kind": "image", "name": .null]], [["kind": "reference", "name": "a\\b"]],
			[["kind": "note", "name": "unknown"]], .array(Array(repeating: ["kind": "image"], count: 101)),
		]
		for materials in invalid {
			let item: JSONValue = ["kind": "user", "id": "u", "text": "revise", "materials": materials]
			#expect(RemoteAPI.readMessageEvent(item) == nil)
			#expect(RemoteAPI.readTranscriptEntries(["entries": [item]]).isEmpty)
		}
	}
}
