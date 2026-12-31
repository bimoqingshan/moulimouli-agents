import Foundation

/// One picture or file the user attached to a prompt, held in memory until it is sent.
public struct PromptAttachment: Equatable, Identifiable, Sendable {
	public nonisolated enum Kind: String, Codable, Sendable {
		case image, file
	}

	public var id: String
	public var kind: Kind
	public var name: String
	public var mimeType: String
	public var data: Data

	public init(id: String = UUID().uuidString, kind: Kind, name: String, mimeType: String, data: Data) {
		self.id = id
		self.kind = kind
		self.name = name
		self.mimeType = mimeType
		self.data = data
	}

	var uploadFields: [String: JSONValue] {
		[
			"kind": .string(kind.rawValue),
			"name": .string(name),
			"mimeType": .string(mimeType),
		]
	}
}

public enum PromptAttachmentError: Error, Equatable {
	case tooLarge(name: String)
	case tooMany
}

/// Display metadata only. The desktop owns the original references, images and context.
public struct RecalledMaterials: Equatable, Sendable {
	let id: String
	public let files: [TranscriptAttachment]
	public let imageCount: Int
	public let contextCount: Int
	public let resourceCount: Int

	init?(_ raw: JSONValue) {
		func count(_ key: String) -> Int? {
			guard let value = raw[key]?.numberValue.flatMap(Int.init(exactly:)), (0 ... 100).contains(value) else { return nil }
			return value
		}
		guard let id = raw["id"]?.stringValue, !id.isEmpty, id.utf16.count <= 256,
		      let items = raw["files"]?.arrayValue, let imageCount = count("imageCount"),
		      let contextCount = count("contextCount"), let resourceCount = count("resourceCount"),
		      (1 ... 100).contains(items.count + imageCount + contextCount + resourceCount) else { return nil }
		var files: [TranscriptAttachment] = []
		for item in items {
			guard let kind = item["kind"]?.stringValue, ["file", "directory", "image"].contains(kind),
			      let name = item["name"]?.stringValue, !name.isEmpty, name.utf16.count <= 256,
			      !name.contains("/"), !name.contains("\\") else { return nil }
			files.append(TranscriptAttachment(kind: kind == "image" ? .image : .file, name: kind == "directory" ? name + "/" : name))
		}
		self.id = id
		self.files = files
		self.imageCount = imageCount
		self.contextCount = contextCount
		self.resourceCount = resourceCount
	}
}

enum RecalledDraftError: Error { case unavailable }

/// What the composer holds before sending: text, attachments and referenced
/// skills for one prompt.
public struct PromptDraft: Equatable, Sendable {
	public nonisolated static let maxAttachmentBytes = RemoteAPI.maxFileBytes
	public nonisolated static let maxAttachments = 6
	public static let maxGoalLength = 16_000

	public var isPlainText: Bool { materials == nil && attachments.isEmpty && references.isEmpty && skills.isEmpty }
	public var canStartGoal: Bool { isPlainText && !trimmedText.isEmpty && trimmedText.utf16.count <= Self.maxGoalLength }

	public var text = ""
	public var materials: RecalledMaterials?
	public private(set) var references: [ProjectReference] = []
	public private(set) var attachments: [PromptAttachment] = []
	/// In the order they were picked; at most one scene, as on the desktop.
	public private(set) var skills: [SkillReference] = []

	public init(text: String = "", attachments: [PromptAttachment] = [], skills: [SkillReference] = []) {
		self.text = text
		self.attachments = attachments
		for skill in skills { add(skill) }
	}

	public var trimmedText: String { text.trimmingCharacters(in: .whitespacesAndNewlines) }

	/// What goes to the desktop: the skill tokens, then the words.
	public var promptText: String { SkillTokens.prompt(skills, trimmedText) }

	/// A prompt needs words or a skill, which is often a whole instruction by
	/// itself; attachments ride along with them.
	public var canSend: Bool { !trimmedText.isEmpty || !skills.isEmpty }

	public var isEmpty: Bool { trimmedText.isEmpty && isPlainText }

	public mutating func add(_ attachment: PromptAttachment) throws {
		guard attachments.count < Self.maxAttachments else { throw PromptAttachmentError.tooMany }
		guard !attachment.data.isEmpty, attachment.data.count <= Self.maxAttachmentBytes else {
			throw PromptAttachmentError.tooLarge(name: attachment.name)
		}
		attachments.append(attachment)
	}

	public mutating func remove(_ id: String) {
		attachments.removeAll { $0.id == id }
	}

	/// Adds a skill once. A prompt may name one scene, so a new scene replaces the old one.
	public mutating func add(_ skill: SkillReference) {
		guard !skills.contains(skill) else { return }
		if skill.kind == .scene { skills.removeAll { $0.kind == .scene } }
		skills.append(skill)
	}

	public mutating func removeSkill(_ id: String) {
		skills.removeAll { $0.id == id }
	}

	public mutating func toggleReference(_ entry: ProjectReference) {
		if let index = references.firstIndex(where: { $0.id == entry.id }) {
			references.remove(at: index)
		} else if let index = references.firstIndex(where: { $0.path == entry.path }) {
			references[index] = entry
		} else if references.count < Self.maxAttachments {
			references.append(entry)
		}
	}

	public mutating func clearReferences() { references = [] }

	public mutating func clear() {
		clearReferences()
		materials = nil
		text = ""
		attachments = []
		skills = []
	}
}

extension PromptDraft {
	/// Adds dictated words after what is already typed, with a space only where
	/// Latin text would otherwise run together (Chinese needs none).
	public mutating func insertDictation(_ dictated: String) {
		let words = dictated.trimmingCharacters(in: .whitespacesAndNewlines)
		guard !words.isEmpty else { return }
		guard let last = text.unicodeScalars.last, let first = words.unicodeScalars.first else {
			text = words
			return
		}
		let afterLatin = last.isASCII && !CharacterSet.whitespacesAndNewlines.contains(last)
		let startsWord = first.isASCII && CharacterSet.alphanumerics.contains(first)
		text += afterLatin && startsWord ? " " + words : words
	}

	/// Shows what dictation has heard so far after `typed`, the text the field
	/// held when listening began. The recognizer revises its words as it goes,
	/// so each call replaces the last one instead of adding to it.
	public mutating func showDictation(_ heard: String, after typed: String) {
		text = typed
		insertDictation(heard)
	}
}
