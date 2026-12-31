import Foundation

/// The extension publishes a whole directory at once. Only attachment metadata
/// crosses in the manifest; user-controlled names are never used as paths.
public nonisolated struct SharedDraftInbox: Sendable {
	public struct Entry: Codable, Identifiable, Sendable {
		public let id: UUID
		public let text: String
		fileprivate let files: [File]
		fileprivate let created: Date
		public var names: [String] { files.map(\.name) }
	}

	fileprivate struct File: Codable, Sendable {
		let kind: PromptAttachment.Kind
		let name: String
		let mimeType: String
	}

	static let group = "group.com.astravia.mobile"

	public static var shared: Self? {
		FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)
			.map { Self(root: $0.appending(path: "Library/Application Support/SharedDrafts")) }
	}

	let root: URL

	/// After merging or discarding this entry, only cleanup may be retried.
	/// Returning to the foreground must not offer a second import.
	public struct Pending {
		public private(set) var entry: Entry?
		public private(set) var removing = false
		public var importable: Entry? { removing ? nil : entry }

		public init() {}

		public mutating func refresh(_ inbox: SharedDraftInbox) throws {
			guard !removing else { return }
			entry = try inbox.next()
		}

		public mutating func deferImport() {
			if !removing { entry = nil }
		}

		public mutating func remove(_ inbox: SharedDraftInbox) throws {
			guard let entry else { return }
			removing = true
			try inbox.remove(entry)
			self.entry = nil
			removing = false
		}
	}

	public final class Writer {
		private let root: URL
		private let staging: URL
		private let id = UUID()
		private var files: [File] = []
		private var text = ""

		public init(inbox: SharedDraftInbox) throws {
			root = inbox.root
			staging = root.appending(path: "." + id.uuidString)
			try FileManager.default.createDirectory(at: staging, withIntermediateDirectories: true)
			var directory = root
			var attributes = URLResourceValues()
			attributes.isExcludedFromBackup = true
			try directory.setResourceValues(attributes)
		}

		public func append(text value: String) throws {
			let value = value.trimmingCharacters(in: .whitespacesAndNewlines)
			let separatorBytes = text.isEmpty ? 0 : 1
			guard !value.isEmpty, text.utf8.count + separatorBytes + value.utf8.count <= 256 * 1024 else { throw CocoaError(.fileReadCorruptFile) }
			text = text.isEmpty ? value : text + "\n" + value
		}

		public func append(data: Data, name: String, mimeType: String, kind: PromptAttachment.Kind) throws {
			guard files.count < PromptDraft.maxAttachments else { throw PromptAttachmentError.tooMany }
			guard !data.isEmpty, data.count <= PromptDraft.maxAttachmentBytes else { throw PromptAttachmentError.tooLarge(name: name) }
			let basename = (name.replacingOccurrences(of: "\\", with: "/") as NSString).lastPathComponent
			guard !basename.isEmpty, basename != ".", basename != "..", basename != "/" else { throw CocoaError(.fileReadInvalidFileName) }
			try data.write(to: staging.appending(path: String(files.count)))
			files.append(File(kind: kind, name: basename, mimeType: mimeType))
		}

		public func save() throws {
			guard !text.isEmpty || !files.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
			let entry = Entry(id: id, text: text, files: files, created: Date())
			try JSONEncoder().encode(entry).write(to: staging.appending(path: "manifest.json"))
			try FileManager.default.moveItem(at: staging, to: root.appending(path: id.uuidString))
		}

		deinit {
			// Failed or cancelled shares were never published.
			try? FileManager.default.removeItem(at: staging)
		}
	}

	public func next() throws -> Entry? {
		guard FileManager.default.fileExists(atPath: root.path) else { return nil }
		let entries = try FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil, options: .skipsHiddenFiles)
		return try entries.compactMap { directory -> Entry? in
			guard let id = UUID(uuidString: directory.lastPathComponent) else { return nil }
			let data = try Data(contentsOf: directory.appending(path: "manifest.json"))
			let entry = try JSONDecoder().decode(Entry.self, from: data)
			guard entry.id == id, entry.files.count <= PromptDraft.maxAttachments else { throw CocoaError(.fileReadCorruptFile) }
			return entry
		}.min { $0.created < $1.created }
	}

	@MainActor public func load(_ entry: Entry) async throws -> PromptDraft {
		let data = try await loadFiles(entry)
		let attachments = zip(entry.files, data).map { file, bytes in
			PromptAttachment(kind: file.kind, name: file.name, mimeType: file.mimeType, data: bytes)
		}
		return PromptDraft(text: entry.text, attachments: attachments)
	}

	@concurrent private func loadFiles(_ entry: Entry) async throws -> [Data] {
		let directory = root.appending(path: entry.id.uuidString)
		return try entry.files.indices.map { index in
			try AttachmentFile.read(directory.appending(path: String(index)), maxBytes: PromptDraft.maxAttachmentBytes)
		}
	}

	public func remove(_ entry: Entry) throws {
		try FileManager.default.removeItem(at: root.appending(path: entry.id.uuidString))
	}
}

extension PromptDraft {
	public mutating func mergeSharedDraft(_ shared: PromptDraft) throws {
		var result = self
		for file in shared.attachments { try result.add(file) }
		result.text = shared.appendingText(to: text)
		self = result
	}

	fileprivate func appendingText(to original: String) -> String {
		[original, text].filter { !$0.isEmpty }.joined(separator: "\n")
	}
}

extension CloudChatModel {
	public func mergeSharedDraft(_ shared: PromptDraft) throws {
		guard authenticated, !preparingDraft else { throw CocoaError(.userCancelled) }
		guard draftAttachments.count + shared.attachments.count <= CloudDraftAttachment.maxCount else {
			throw PromptAttachmentError.tooMany
		}
		for file in shared.attachments where file.data.isEmpty || file.data.count > CloudDraftAttachment.maxBytes {
			throw PromptAttachmentError.tooLarge(name: file.name)
		}
		for file in shared.attachments {
			_ = addDraftAttachment(name: file.name, mimeType: file.mimeType, data: file.data)
		}
		setDraftText(shared.appendingText(to: draftText))
	}
}
