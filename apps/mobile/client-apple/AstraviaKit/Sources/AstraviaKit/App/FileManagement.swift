import Foundation
import Observation

public enum FileOperationKind: String, Sendable {
	case createFile, createFolder, rename, move, copy, trash

	public var needsName: Bool { self != .move && self != .trash }
	public var picksDirectory: Bool { self == .move || self == .copy }
}

public enum FileOperationProblem: Equatable, Sendable {
	case permission, unavailable, conflict, exists, busy, tooLarge, failed, readFailed, trashFailed

	@MainActor public var message: String {
		switch self {
		case .permission: L10n.FileTools.permission
		case .unavailable: L10n.FileTools.unsupported
		case .conflict: L10n.FileTools.conflict
		case .exists: L10n.FileTools.exists
		case .busy: L10n.FileTools.busy
		case .tooLarge: L10n.FileTools.tooLarge
		case .failed: L10n.FileTools.failed
		case .readFailed: L10n.FileTools.readFailed
		case .trashFailed: L10n.FileTools.trashFailed
		}
	}
}

enum FileManagementReceipt {
	case ready(version: String, count: Int, bytes: Int)
	case changed(String)
	case problem(FileOperationProblem)

	static func read(_ result: JSONValue?, inspecting: Bool) -> Self {
		switch result?["status"]?.stringValue {
		case "ready" where inspecting:
			guard let version = RemoteAPI.readFileVersion(result),
			      let count = result?["count"]?.numberValue.flatMap({ Int(exactly: $0) }), count > 0,
			      let bytes = result?["bytes"]?.numberValue.flatMap({ Int(exactly: $0) }), bytes >= 0 else { return .problem(.readFailed) }
			return .ready(version: version, count: count, bytes: bytes)
		case "changed" where !inspecting:
			guard let path = result?["path"]?.stringValue, DesktopTextFile.permitsEditing(path) else { return .problem(.failed) }
			return .changed(path)
		case "conflict": return .problem(.conflict)
		case "exists": return .problem(.exists)
		case "busy": return .problem(.busy)
		case "tooLarge": return .problem(.tooLarge)
		case "unsupported": return .problem(.unavailable)
		default: return .problem(inspecting ? .readFailed : .failed)
		}
	}
}

/// An operation remains bound to the folder, pairing and selection the phone displayed.
@Observable
public final class DesktopFileOperation: Identifiable {
	public let kind: FileOperationKind
	public let entry: RemoteFileEntry?
	private let model: AppModel
	private let sessionId: String
	private let pairingId: String
	private let parent: String
	private var version: String?
	public var name: String
	public private(set) var directory: String
	public private(set) var folders: [RemoteFileEntry] = []
	public private(set) var count = 0
	public private(set) var bytes = 0
	public private(set) var busy = false
	public private(set) var problem: FileOperationProblem?
	public private(set) var resultPath: String?

	public init?(model: AppModel, sessionId: String, parent: String, kind: FileOperationKind, entry: RemoteFileEntry? = nil) {
		guard let pairing = model.desktop?.pairingId, model.online, model.link.desktop?.fileManagement == true,
		      !sessionId.isEmpty, parent.isEmpty || DesktopTextFile.permitsEditing(parent),
		      (entry == nil) == (kind == .createFile || kind == .createFolder) else { return nil }
		if let entry {
			guard DesktopTextFile.permitsEditing(entry.path), Self.parent(of: entry.path) == parent else { return nil }
		}
		self.model = model
		self.sessionId = model.resolve(sessionId)
		self.parent = parent
		self.kind = kind
		self.entry = entry
		pairingId = pairing
		directory = parent
		name = entry?.name ?? ""
	}

	public static func parent(of path: String) -> String {
		guard let slash = path.unicodeScalars.lastIndex(of: "/") else { return "" }
		return String(path.unicodeScalars[..<slash])
	}

	public var available: Bool {
		model.online && model.desktop?.pairingId == pairingId && model.link.desktop?.fileManagement == true
	}

	public var validName: Bool {
		!kind.needsName || (DesktopTextFile.permitsEditing(name) && !name.unicodeScalars.contains("/") && name.utf8.count <= 255)
	}

	public var sameTarget: Bool {
		guard let entry, kind != .trash, directory == parent else { return false }
		return kind == .move || entry.name.utf8.elementsEqual(name.utf8)
	}

	public var canSubmit: Bool {
		available && !busy && resultPath == nil && validName && !sameTarget && (entry == nil || version != nil)
	}

	public func prepare() async {
		guard !busy, available, let entry, resultPath == nil else { return }
		busy = true
		problem = nil
		version = nil
		let result = await model.manageFile(sessionId, [
			"action": "inspect", "path": .string(entry.path), "isDirectory": .bool(entry.isDirectory),
			"size": .number(entry.size), "modifiedAt": .number(entry.modifiedAt),
		])
		busy = false
		switch result {
		case let .ready(version, count, bytes):
			self.version = version
			self.count = count
			self.bytes = bytes
			if kind.picksDirectory { await list(directory) }
		case let .problem(issue): problem = issue
		case .changed: problem = .readFailed
		}
	}

	public func list(_ path: String) async {
		guard available, !busy, kind.picksDirectory, version != nil, path.isEmpty || DesktopTextFile.permitsEditing(path) else { return }
		busy = true
		defer { busy = false }
		do {
			let listing = try await model.listFiles(sessionId, path: path)
			guard listing.path == path, available else { problem = .readFailed; return }
			folders = listing.entries.filter { item in
				item.isDirectory && DesktopTextFile.permitsEditing(item.path) && item.path != entry?.path
			}
			directory = path
			problem = nil
		} catch { problem = .readFailed }
	}

	@discardableResult
	public func submit(confirmed: Bool = false) async -> Bool {
		guard canSubmit, kind != .trash || confirmed else { return false }
		var data: [String: JSONValue] = ["action": .string(kind.rawValue)]
		if let entry, let version {
			data["path"] = .string(entry.path)
			data["isDirectory"] = .bool(entry.isDirectory)
			data["version"] = .string(version)
		}
		if kind.needsName { data["name"] = .string(name) }
		if kind.picksDirectory || entry == nil { data["directory"] = .string(directory) }
		if kind == .trash { data["confirmed"] = true }
		busy = true
		defer { busy = false }
		switch await model.manageFile(sessionId, data) {
		case let .changed(path):
			resultPath = path
			problem = nil
			return true
		case let .problem(issue):
			problem = issue == .failed && kind == .trash ? .trashFailed : issue
			if issue == .conflict { version = nil }
		case .ready: problem = .failed
		}
		return false
	}
}
