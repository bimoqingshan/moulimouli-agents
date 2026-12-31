import Foundation
import Testing
import UniformTypeIdentifiers
@testable import AstraviaKit

struct SharedDraftInboxTests {
	@Test func accountsForLineBreaksAndUTF8WhenCombiningSharedText() throws {
		let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: root) }
		let inbox = SharedDraftInbox(root: root)
		let writer = try SharedDraftInbox.Writer(inbox: inbox)
		try writer.append(text: String(repeating: "a", count: 256 * 1024 - 4))
		#expect(throws: CocoaError.self) { try writer.append(text: "😀") }
		try writer.append(text: "图")
		try writer.save()
		let entry = try #require(try inbox.next())
		#expect(entry.text.utf8.count == 256 * 1024)
		#expect(entry.text.hasSuffix("\n图"))
	}

	@Test func offlineAndChangedTargetsLeaveTheSharePendingAndChatDraftsSeparate() async throws {
		let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: root) }
		let inbox = SharedDraftInbox(root: root)
		let writer = try SharedDraftInbox.Writer(inbox: inbox)
		try writer.append(text: "review")
		try writer.append(data: Data([2]), name: "report.txt", mimeType: "text/plain", kind: .file)
		try writer.save()
		var pending = SharedDraftInbox.Pending()
		try pending.refresh(inbox)
		let entry = try #require(pending.importable)
		let drafts = ComputerDrafts()
		drafts.composer.draft.text = "new"
		drafts.open(.session("chat"))
		let current = drafts.composer
		current.draft.text = "unsent"
		let target = drafts.target
		let shared = try await inbox.load(entry)
		#expect(try !drafts.importShare(shared, online: false, expected: target))
		#expect(drafts.target == target && drafts.composer.draft.text == "unsent")
		drafts.open(.newSession(projectCwd: "/other"))
		#expect(try !drafts.importShare(shared, online: true, expected: target))
		#expect(drafts.composer.draft.isEmpty)
		pending.deferImport()
		try pending.refresh(inbox)
		#expect(pending.importable?.id == entry.id)
		drafts.open(.session("chat"))
		#expect(try drafts.importShare(shared, online: true, expected: target))
		try pending.remove(inbox)
		#expect(try inbox.next() == nil)
		#expect(drafts.target == .newSession() && drafts.composer.draft.text == "new\nreview")
		#expect(drafts.composer.draft.attachments.map(\.name) == ["report.txt"])
		drafts.open(.session("chat"))
		#expect(drafts.composer === current)
		#expect(drafts.composer.draft == PromptDraft(text: "unsent"))
		drafts.forgetSession("chat")
		#expect(drafts.composer.draft.text == "new\nreview")
		drafts.open(.session("chat"))
		#expect(drafts.composer.draft.isEmpty)
	}

	@Test func selectedProjectOwnsItsReferencesAcrossShareAndDraftSwitches() throws {
		let drafts = ComputerDrafts()
		drafts.selectProject("/source")
		drafts.composer.draft.text = "keep"
		let reference = ProjectReference(id: "1", path: "notes.md", isDirectory: false)
		drafts.composer.draft.toggleReference(reference)
		let target = ComputerDrafts.Target.newSession(projectCwd: "/source")
		#expect(try drafts.importShare(PromptDraft(text: "add"), online: true, expected: target))
		#expect(drafts.target == target)
		#expect(drafts.composer.draft.references == [reference])
		drafts.open(.newSession(projectCwd: "/other"))
		drafts.composer.draft.text = "separate"
		drafts.selectProject("/source")
		#expect(drafts.composer.draft.text == "keep\nadd")
		#expect(drafts.composer.draft.references == [reference])
		drafts.selectProject("/fresh")
		#expect(drafts.composer.draft.text == "keep\nadd" && drafts.composer.draft.references.isEmpty)
		drafts.selectProject("/other")
		#expect(drafts.composer.draft.text == "separate")
	}

	@Test func rejectedMergeLeavesTheChatOpenAndDraftResolvesToTheDesktopSession() throws {
		let drafts = ComputerDrafts()
		let file = PromptAttachment(kind: .file, name: "notes", mimeType: "text/plain", data: Data([1]))
		let full = PromptDraft(text: "new", attachments: Array(repeating: file, count: PromptDraft.maxAttachments))
		drafts.composer.draft = full
		drafts.open(.session("local"))
		drafts.composer.draft.text = "chat"
		drafts.resolveSession("local", as: "remote")
		#expect(throws: PromptAttachmentError.tooMany) {
			_ = try drafts.importShare(PromptDraft(attachments: [file]), online: true, expected: .session("local"))
		}
		#expect(drafts.target == .session("local") && drafts.composer.draft.text == "chat")
		drafts.open(.newSession())
		#expect(drafts.composer.draft == full)
		drafts.open(.session("remote"))
		#expect(drafts.composer.draft.text == "chat")
		drafts.open(.session("next-local"))
		drafts.composer.draft.text = "another"
		drafts.open(.newSession())
		drafts.resolveSession("next-local", as: "next-remote")
		drafts.open(.session("next-remote"))
		#expect(drafts.composer.draft.text == "another")
	}

	@Test func failedCleanupOnlyOffersRemovalEvenAfterAnInboxRefresh() async throws {
		let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: root) }
		let inbox = SharedDraftInbox(root: root)
		let writer = try SharedDraftInbox.Writer(inbox: inbox)
		try writer.append(text: "once")
		try writer.save()
		var pending = SharedDraftInbox.Pending()
		try pending.refresh(inbox)
		let entry = try #require(pending.importable)
		let draft = try await inbox.load(entry)
		let drafts = ComputerDrafts()
		#expect(try drafts.importShare(draft, online: true, expected: .newSession()))
		let folder = root.appending(path: entry.id.uuidString)
		let held = root.appending(path: ".held")
		try FileManager.default.moveItem(at: folder, to: held)
		#expect(throws: CocoaError.self) { try pending.remove(inbox) }
		try FileManager.default.moveItem(at: held, to: folder)
		try pending.refresh(inbox)
		#expect(pending.removing && pending.importable == nil)
		try pending.remove(inbox)
		#expect(!pending.removing && pending.entry == nil)
		#expect(try inbox.next() == nil)
		#expect(drafts.composer.draft.text == "once")
	}

	@Test func appAndShareExtensionAgreeOnStorageAndLimits() throws {
		let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
			.deletingLastPathComponent().deletingLastPathComponent()
		func plist(_ path: String) throws -> [String: Any] {
			let data = try Data(contentsOf: root.appending(path: path))
			let object = try PropertyListSerialization.propertyList(from: data, format: nil)
			return try #require(object as? [String: Any])
		}
		for path in ["Config/RemotePush.entitlements", "Config/SharedDrafts.entitlements"] {
			let attributes = try plist(path)
			#expect(attributes["com.apple.security.application-groups"] as? [String] == [SharedDraftInbox.group])
		}
		let info = try plist("MouliShare/Info.plist")
		let service = try #require(info["NSExtension"] as? [String: Any])
		#expect(service["NSExtensionPointIdentifier"] as? String == "com.apple.share-services")
		let attributes = try #require(service["NSExtensionAttributes"] as? [String: Any])
		let activation = try #require(attributes["NSExtensionActivationRule"] as? [String: Any])
		#expect(activation["NSExtensionActivationSupportsFileWithMaxCount"] as? Int == PromptDraft.maxAttachments)
		#expect(activation["NSExtensionActivationSupportsImageWithMaxCount"] as? Int == PromptDraft.maxAttachments)
	}

	@Test func importsSystemTextWebLinkAndTemporaryFileProviders() async throws {
		let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: root) }
		let inbox = SharedDraftInbox(root: root)
		let writer = try SharedDraftInbox.Writer(inbox: inbox)
		try await writer.append(NSItemProvider(object: "Review" as NSString))
		let url = try #require(URL(string: "https://example.com/page"))
		try await writer.append(NSItemProvider(object: url as NSURL))
		let source = root.appending(path: "notes.txt")
		try Data("read before removal".utf8).write(to: source)
		let file = NSItemProvider()
		file.suggestedName = "notes.txt"
		file.registerFileRepresentation(forTypeIdentifier: UTType.plainText.identifier, fileOptions: [], visibility: .all) { callback in
			callback(source, false, nil)
			return nil
		}
		try await writer.append(file)
		try FileManager.default.removeItem(at: source)
		try writer.save()
		let entry = try #require(try inbox.next())
		let draft = try await inbox.load(entry)
		#expect(draft.text == "Review\nhttps://example.com/page")
		#expect(draft.attachments.map(\.name) == ["notes.txt"])
		#expect(draft.attachments.first?.data == Data("read before removal".utf8))
	}

	@Test func publishPreviewImportAndDiscardAreSeparateSteps() async throws {
		let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: root) }
		let inbox = SharedDraftInbox(root: root)
		let writer = try SharedDraftInbox.Writer(inbox: inbox)
		try writer.append(text: "  hello ")
		try writer.append(text: "https://example.com")
		try writer.append(data: Data([1, 2]), name: "../notes.txt", mimeType: "text/plain", kind: .file)
		try writer.append(data: Data([3]), name: "notes.txt", mimeType: "image/png", kind: .image)
		#expect(try inbox.next() == nil)
		try writer.save()
		let second = try SharedDraftInbox.Writer(inbox: inbox)
		try second.append(text: "later")
		try second.save()

		let entry = try #require(try inbox.next())
		#expect(entry.names == ["notes.txt", "notes.txt"])
		let draft = try await inbox.load(entry)
		var computer = PromptDraft(text: "original")
		try computer.mergeSharedDraft(draft)
		#expect(computer.text == "original\nhello\nhttps://example.com")
		#expect(computer.attachments.map(\.kind) == [.file, .image])
		#expect(computer.attachments.map(\.data) == [Data([1, 2]), Data([3])])
		#expect(try inbox.next()?.id == entry.id)
		try inbox.remove(entry)
		let other = try #require(try inbox.next())
		#expect(other.text == "later")
		try inbox.remove(other)
		#expect(try inbox.next() == nil)
	}

	@Test func overCapacityKeepsBothDraftsIntact() async throws {
		let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: root) }
		let inbox = SharedDraftInbox(root: root)
		let writer = try SharedDraftInbox.Writer(inbox: inbox)
		#expect(throws: CocoaError.self) { try writer.save() }
		for _ in 0 ..< PromptDraft.maxAttachments {
			try writer.append(data: Data([0]), name: "a", mimeType: "text/plain", kind: .file)
		}
		#expect(throws: PromptAttachmentError.tooMany) {
			try writer.append(data: Data([1]), name: "b", mimeType: "text/plain", kind: .file)
		}
		try writer.save()
		let entry = try #require(try inbox.next())
		let shared = try await inbox.load(entry)
		let original = PromptDraft(text: "keep", attachments: [shared.attachments[0]])
		var draft = original
		#expect(throws: PromptAttachmentError.tooMany) { try draft.mergeSharedDraft(shared) }
		#expect(draft == original)
		#expect(try inbox.next()?.id == entry.id)
	}
}
