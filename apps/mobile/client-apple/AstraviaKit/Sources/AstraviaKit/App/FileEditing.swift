import Foundation
import Observation

/// Only canonical, project-relative paths can be written. The desktop also
/// checks the real path, file type and version immediately before committing.
public enum DesktopTextFile {
	public static let maxBytes = 128 * 1024
	static let maxEncodedBytes = 160 * 1024

	static func isProjectPath(_ path: String, allowingDotfiles: Bool) -> Bool {
		// Split on scalars so a combining mark cannot obscure a path separator.
		let scalars = path.unicodeScalars
		guard !path.isEmpty, path.utf8.count <= 4096, scalars.first != "~",
		      !scalars.contains(where: { $0 == "\\" || $0 == ":" || $0 == "\u{FFFD}" || $0.properties.generalCategory == .control }) else { return false }
		return scalars.split(separator: "/", omittingEmptySubsequences: false).allSatisfy { part in
			guard !part.isEmpty, String(part) != ".", String(part) != ".." else { return false }
			return allowingDotfiles || (part.first != "." && part.first != "~" && part.last != "." && part.last != " ")
		}
	}

	public static func permitsEditing(_ path: String) -> Bool {
		isProjectPath(path, allowingDotfiles: false)
	}

	static func validate(_ text: String) throws(FileEditError) {
		guard !text.utf8.contains(0) else { throw .invalidText }
		// Match RemoteFrame.encodedLine, including quotes and escaped controls.
		guard text.utf8.count <= maxBytes, JSONValue.string(text).serialized().utf8.count <= maxEncodedBytes else { throw .tooLarge }
	}

	static func textForSave(_ draft: String, original: String) -> String {
		// The keyboard inserts LF. Preserve an existing CRLF convention while
		// leaving mixed line endings, indentation and final newlines untouched.
		guard original.contains("\r\n") else { return draft }
		let other = original.replacingOccurrences(of: "\r\n", with: "")
		guard !other.contains("\r"), !other.contains("\n") else { return draft }
		return draft.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\n", with: "\r\n")
	}
}

public enum FileEditError: Error, Equatable, Sendable {
	case conflict, tooLarge, invalidText, saveFailed, changedTarget
	case access(FileViewError)

	@MainActor public var message: String {
		switch self {
		case .conflict: L10n.Files.conflict
		case .tooLarge: L10n.Files.editTooLarge
		case .invalidText: L10n.Files.invalidText
		case .saveFailed: L10n.Files.saveFailed
		case .changedTarget: L10n.Files.changedTarget
		case .access(.unsupportedDesktop): L10n.Files.editPermission
		case .access(.forbidden): L10n.Files.editUnavailable
		case let .access(error): error.message
		}
	}
}

/// One editor binds to one phone–desktop pairing, session and file. Switching
/// the frontmost chat can never redirect an old draft to a different file.
@Observable
public final class DesktopFileEditor: Identifiable {
	private let model: AppModel
	private let desktopKey: String
	private let pairingID: String
	public let sessionId: String
	public let path: String
	private var snapshot: RemoteTextSnapshot?
	public var draft = ""
	public private(set) var busy = false
	public private(set) var error: FileEditError?
	public private(set) var conflicted = false

	public init?(model: AppModel, sessionId: String, path: String) {
		guard let desktop = model.desktop, model.online, model.link.desktop?.fileWrite == true,
		      !sessionId.isEmpty, DesktopTextFile.permitsEditing(path) else { return nil }
		self.model = model
		desktopKey = desktop.desktopIdentityKey
		pairingID = desktop.pairingId
		self.sessionId = model.resolve(sessionId)
		self.path = path
	}

	public var loaded: Bool { snapshot != nil }
	public var hasChanges: Bool {
		guard let snapshot else { return false }
		return !draft.utf8.elementsEqual(snapshot.text.utf8)
	}

	public var isCurrent: Bool {
		model.desktop?.desktopIdentityKey == desktopKey && model.desktop?.pairingId == pairingID
	}

	public var accessError: FileEditError? {
		if !isCurrent { return .changedTarget }
		if !model.online { return .access(.offline) }
		if model.link.desktop?.fileWrite != true { return .access(.unsupportedDesktop) }
		return nil
	}

	public var canSave: Bool {
		!busy && !conflicted && accessError == nil && hasChanges
	}

	public func load(discardChanges: Bool = false) async {
		guard !busy, !hasChanges || discardChanges else { return }
		guard isCurrent else { error = .changedTarget; return }
		busy = true
		defer { busy = false }
		do {
			let latest = try await model.editFile(sessionId, path: path)
			guard isCurrent, !Task.isCancelled else { return }
			snapshot = latest
			draft = latest.text
			conflicted = false
			error = nil
		} catch {
			self.error = error
		}
	}

	public func save() async -> Bool {
		guard isCurrent else { error = .changedTarget; return false }
		guard canSave, let snapshot else { return false }
		let originalDraft = draft
		let text = DesktopTextFile.textForSave(draft, original: snapshot.text)
		busy = true
		defer { busy = false }
		do {
			let saved = try await model.editFile(sessionId, path: path, saving: RemoteTextSnapshot(version: snapshot.version, text: text))
			guard isCurrent else { error = .changedTarget; return false }
			self.snapshot = saved
			if draft.utf8.elementsEqual(originalDraft.utf8) { draft = saved.text }
			error = nil
			return !hasChanges
		} catch {
			self.error = error
			if error == .conflict { conflicted = true }
			return false
		}
	}
}
