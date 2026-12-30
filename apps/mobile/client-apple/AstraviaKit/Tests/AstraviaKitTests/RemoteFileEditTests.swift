import Foundation
import Testing
@testable import AstraviaKit

private let versionA = String(repeating: "a", count: 64)
private let versionB = String(repeating: "b", count: 64)

extension AppModelTests {
	private func fileWorkspace(_ desktop: FakeDesktop, write: Bool = true, diff: Bool = true) async throws -> (AppModel, RemoteConnection) {
		let (model, connection) = try await pairedWorkspace(desktop)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "fileRead": true, "fileWrite": .bool(write), "gitDiff": .bool(diff)])
		#expect(await eventually { model.link.desktop?.fileRead == true })
		return (model, connection)
	}

	@Test func managingFilesRequiresItsOwnGrantAndAChangedFolderMustBeInspectedAgain() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			guard request.method == .fileManage else { fallback?(connection, request); return }
			requests.append(request)
			let payload: JSONValue = request.payload?["action"] == "inspect"
				? ["status": "ready", "version": .string(versionA), "count": 3, "bytes": 15]
				: ["status": "conflict"]
			try? connection.respond(requestId: request.requestId, success: true, payload: payload)
		}
		let (model, connection) = try await fileWorkspace(desktop)
		defer { model.unpair() }
		let entry = RemoteFileEntry(name: "docs", path: "docs", isDirectory: true, size: 0, modifiedAt: 3.5)
		func action() -> DesktopFileOperation? {
			DesktopFileOperation(model: model, sessionId: "s1", parent: "", kind: .trash, entry: entry)
		}
		#expect(action() == nil)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "fileRead": true, "fileManagement": true])
		try #require(await eventually { model.link.desktop?.fileManagement == true })
		let trash = try #require(action())
		#expect(!trash.canSubmit)
		await trash.prepare()
		#expect(trash.canSubmit && trash.count == 3 && trash.bytes == 15)
		#expect(requests.last?.payload == ["action": "inspect", "path": "docs", "isDirectory": true, "modifiedAt": 3.5, "size": 0])
		#expect(await !trash.submit())
		#expect(requests.count == 1)
		#expect(await !trash.submit(confirmed: true))
		#expect(requests.last?.payload == ["action": "trash", "path": "docs", "isDirectory": true, "version": .string(versionA), "confirmed": true])
		#expect(trash.problem == .conflict && !trash.canSubmit)
		let next = try #require(DesktopFileOperation(model: model, sessionId: "s1", parent: "", kind: .createFolder))
		next.name = "notes"
		#expect(next.canSubmit)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "fileManagement": false, "fileWrite": true])
		try #require(await eventually { !next.available })
		#expect(await !next.submit())
		#expect(requests.count == 2)
	}

	@Test func previewEditAndSavePreserveWhitespaceAndRefreshAnEqualSizeCachedPreview() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var text = "  old\t\r\n"
		var version = versionA
		var writes: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			let payload: JSONValue
			switch request.method {
			case .fileStat:
				payload = ["file": ["name": "a.md", "path": "dir/a.md", "modifiedAt": 1, "size": 11, "mimeType": "text/markdown"]]
			case .fileRead:
				let data = Data([0xef, 0xbb, 0xbf]) + Data(text.utf8)
				payload = ["data": .string(data.base64EncodedString()), "totalSize": .number(Double(data.count)), "offset": 0, "modifiedAt": 1, "mimeType": "text/markdown"]
			case .fileEdit:
				payload = ["text": .string(text), "version": .string(version)]
			case .fileSave:
				writes.append(request)
				text = request.payload?["text"]?.stringValue ?? ""
				version = versionB
				payload = ["version": .string(version)]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: payload)
		}
		let (model, _) = try await fileWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		defer { model.unpair() }
		let info = try await model.statFile("s1", path: "dir/a.md")
		let preview = try await model.readFile("s1", info)
		let editor = try #require(DesktopFileEditor(model: model, sessionId: "s1", path: info.path))
		await editor.load()
		#expect(editor.draft == text)
		#expect(!editor.canSave)
		editor.draft = "  new\t\n"
		#expect(await editor.save())
		#expect(!editor.hasChanges)
		#expect(writes.first?.sessionId == "s1")
		#expect(writes.first?.payload == ["path": "dir/a.md", "text": "  new\t\r\n", "version": .string(versionA)])
		let updated = try await model.readFile("s1", info)
		#expect(updated.data != preview.data)
		#expect(updated.data == Data([0xef, 0xbb, 0xbf]) + Data("  new\t\r\n".utf8))
		editor.draft = ""
		#expect(await editor.save())
		#expect(writes.last?.payload?["version"]?.stringValue == versionB)
		#expect(text.isEmpty)
	}

	@Test(arguments: [RemoteErrorCode.fileChanged, .requestTimeout])
	func failedSaveKeepsDraftAndInvalidatesEqualSizeCachedPreview(_ failure: RemoteErrorCode) async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var text = "base"
		desktop.onRequest = { connection, request in
			switch request.method {
			case .fileRead:
				let data = Data(text.utf8)
				let payload: JSONValue = ["data": .string(data.base64EncodedString()), "totalSize": 4, "offset": 0, "modifiedAt": 1]
				try? connection.respond(requestId: request.requestId, success: true, payload: payload)
			case .fileEdit:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["text": .string(text), "version": .string(versionA)])
			case .fileSave:
				// A missing acknowledgement can follow a successful write.
				text = failure == .fileChanged ? "edit" : "mine"
				try? connection.respond(requestId: request.requestId, success: false, error: RemoteError(code: failure, message: "changed", retryable: false))
			default: fallback?(connection, request)
			}
		}
		let (model, _) = try await fileWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		defer { model.unpair() }
		let entry = RemoteFileEntry(name: "doc", path: "doc", isDirectory: false, size: 4, modifiedAt: 1)
		let info = RemoteFileInfo(entry: entry, mimeType: "text/plain", displayPath: entry.path)
		#expect(try await model.readFile("s1", info).data == Data("base".utf8))
		let editor = try #require(DesktopFileEditor(model: model, sessionId: "s1", path: entry.path))
		await editor.load()
		editor.draft = "mine"
		#expect(await !editor.save())
		#expect(editor.draft == "mine" && editor.hasChanges)
		#expect(try await model.readFile("s1", info).data == Data(text.utf8))
	}

	@Test func conflictKeepsTheDraftAndRequiresExplicitReloadBeforeAnotherSave() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var latest = "base"
		var writes: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			switch request.method {
			case .fileEdit:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["version": .string(latest == "base" ? versionA : versionB), "text": .string(latest)])
			case .fileSave:
				writes.append(request)
				if request.payload?["version"]?.stringValue == versionA {
					try? connection.respond(requestId: request.requestId, success: false, error: RemoteError(code: .fileChanged, message: "changed", retryable: false))
				} else {
					try? connection.respond(requestId: request.requestId, success: true, payload: ["version": .string(versionA)])
				}
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await fileWorkspace(desktop)
		defer { model.unpair() }
		let editor = try #require(DesktopFileEditor(model: model, sessionId: "s1", path: "doc.txt"))
		await editor.load()
		editor.draft = "local"
		latest = "elsewhere"
		#expect(await !editor.save())
		#expect(editor.error == .conflict && editor.conflicted)
		await editor.load()
		#expect(editor.draft == "local")
		#expect(await !editor.save())
		#expect(writes.count == 1)
		await editor.load(discardChanges: true)
		#expect(editor.draft == "elsewhere" && !editor.hasChanges)
		editor.draft = "final"
		#expect(await editor.save())
		#expect(writes.last?.payload?["version"]?.stringValue == versionB)
		editor.draft = "keep"
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "fileWrite": false, "gitDiff": true])
		#expect(await eventually { !editor.canSave })
		#expect(editor.accessError == .access(.unsupportedDesktop))
		#expect(model.link.desktop?.fileWrite == false)
		#expect(model.isAvailable(.git))
		#expect(await !editor.save())
		model.unpair()
		#expect(await !editor.save())
		#expect(editor.error == .changedTarget && editor.draft == "keep")
		#expect(writes.count == 2)
	}

	@Test func invalidPathsVersionsOrOversizedEscapedFieldsNeverReachSave() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var edits = 0
		var writes = 0
		desktop.onRequest = { connection, request in
			switch request.method {
			case .fileEdit:
				edits += 1
				try? connection.respond(requestId: request.requestId, success: true, payload: ["text": "original", "version": .string(edits == 1 ? versionA.uppercased() : versionA)])
			case .fileSave:
				writes += 1
				try? connection.respond(requestId: request.requestId, success: true, payload: ["version": .string(versionB)])
			default: fallback?(connection, request)
			}
		}
		let (model, _) = try await fileWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		defer { model.unpair() }
		for path in ["", "/tmp/a", "~/a", "foo/~/a", "C:/a", "file://a", ".config/x", "x/.hidden", "./a", "x/../a", "dir\\a",
		             "a\u{0}", "a\nb", "x//file", "a\u{0085}", "\u{FFFD}", ".\u{0301}file", "d./a", "file ", String(repeating: "a", count: 4097)] {
			#expect(DesktopFileEditor(model: model, sessionId: "s1", path: path) == nil)
		}
		#expect(edits == 0)
		let editor = try #require(DesktopFileEditor(model: model, sessionId: "s1", path: "file.txt"))
		await editor.load()
		#expect(!editor.loaded)
		await editor.load()
		editor.draft = String(repeating: "你", count: 45_000)
		#expect(await !editor.save())
		#expect(editor.error == .tooLarge)
		editor.draft = String(repeating: "\t", count: 80 * 1024)
		#expect(await !editor.save())
		#expect(editor.error == .tooLarge)
		editor.draft = "a\u{0}b"
		#expect(await !editor.save())
		#expect(editor.error == .invalidText)
		#expect(writes == 0)
		try DesktopTextFile.validate(String(repeating: "/", count: 128 * 1024))
		try DesktopTextFile.validate(String(repeating: "\t", count: 80 * 1024 - 1))
	}

	@Test func oldComputersNeverReceiveEditOrDiffWhileGitDiffWorksWithoutFileWrite() async throws {
		let log = RequestLog()
		let desktop = scriptedDesktop(recording: log)
		let fallback = desktop.onRequest
		desktop.onRequest = { connection, request in
			switch request.method {
			case .projectGitStatus:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["isRepo": true, "truncated": true, "entries": [["path": ".gitignore", "status": "MM"], ["path": "new.txt", "status": "??"]]])
			case .projectGitDiff:
				log.entries.append(request)
				let path = request.payload?["path"]?.stringValue ?? ""
				try? connection.respond(requestId: request.requestId, success: true, payload: ["path": .string(path), "staged": .string(path == ".gitignore" ? "+index" : ""), "unstaged": "+working", "binary": false, "truncated": true])
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		#expect(DesktopFileEditor(model: model, sessionId: "s1", path: "readme.md") == nil)
		#expect(model.link.desktop?.fileWrite == nil)
		await #expect(throws: FileEditError.access(.unsupportedDesktop)) { _ = try await model.editFile("s1", path: "readme.md") }
		await #expect(throws: FileViewError.unsupportedDesktop) { _ = try await model.fetchGitDiff(sessionId: "s1", path: "file") }
		#expect(!log.entries.contains { [.fileEdit, .fileSave, .projectGitDiff].contains($0.method) })
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "gitDiff": true])
		#expect(await eventually { model.isAvailable(.git) })
		#expect(!model.isAvailable(.files))
		let status = await model.fetchGitStatus(sessionId: "s1")
		#expect(status.truncated)
		let tracked = try #require(status.entries.first)
		let diff = try await model.fetchGitDiff(sessionId: "s1", path: tracked.path)
		#expect(diff.staged == "+index" && diff.unstaged == "+working" && diff.truncated)
		#expect(log.entries.last?.sessionId == "s1")
		let untracked = try await model.fetchGitDiff(sessionId: "s1", path: "new.txt")
		#expect(untracked.staged.isEmpty && untracked.unstaged == "+working")
		await #expect(throws: FileViewError.forbidden) { _ = try await model.fetchGitDiff(sessionId: "s1", path: "../bad") }
	}

	@Test func gitDiffRejectsMismatchedPathsAndOversizedSections() {
		let binary: JSONValue = ["path": "asset.png", "staged": "", "unstaged": "", "binary": true, "truncated": false]
		#expect(RemoteAPI.readGitDiff(binary, path: "asset.png")?.binary == true)
		#expect(RemoteAPI.readGitDiff(binary, path: "other") == nil)
		let large: JSONValue = ["path": "a", "staged": .string(String(repeating: "x", count: 65537)), "unstaged": "", "binary": false, "truncated": false]
		#expect(RemoteAPI.readGitDiff(large, path: "a") == nil)
	}
}
