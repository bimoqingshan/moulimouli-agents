import Foundation
import Observation

public enum CloudFileIssue: Error, Equatable {
	case unavailable, missing, conflict, duplicate, invalid, failed, wrongChat, empty, full, tooLarge
	case runnerBusy, runnerUnavailable, runnerAuth, runnerInvalid
	case scheduleLimit

	@MainActor public var message: String {
		switch self {
		case .unavailable: L10n.ProjectFiles.unavailable
		case .missing: L10n.ProjectFiles.missing
		case .conflict: L10n.ProjectFiles.conflict
		case .duplicate: L10n.ProjectFiles.duplicate
		case .invalid: L10n.ProjectFiles.invalid
		case .failed: L10n.ProjectFiles.failed
		case .wrongChat: L10n.ProjectFiles.wrongChat
		case .empty: L10n.ProjectFiles.emptyText
		case .full: L10n.Chat.attachTooMany(CloudDraftAttachment.maxCount)
		case .tooLarge: L10n.CloudGit.tooLarge
		case .runnerBusy: L10n.CloudScript.busy
		case .runnerUnavailable: L10n.CloudScript.unavailable
		case .runnerAuth: L10n.CloudScript.auth
		case .runnerInvalid: L10n.CloudScript.invalid
		case .scheduleLimit: L10n.CloudSchedules.limit
		}
	}

	static func convert(_ error: Error) -> Self {
		if let issue = error as? Self { return issue }
		guard let api = error as? CloudAPIError else { return .failed }
		if api.statusCode == 400 { return .invalid }
		if api.statusCode == 413 { return .tooLarge }
		if api.statusCode == 404 { return .missing }
		if api.code == 40901 { return .duplicate }
		if api.code == 40900 { return .conflict }
		return .failed
	}
}

public struct CloudProjectFile: Identifiable, Hashable, Sendable {
	public enum Kind: String, Sendable { case text, asset }
	public let id, workspaceId, path: String
	public let kind: Kind
	public let sizeBytes: Int64
	public let revision: Int
	public let createdAt, updatedAt: Int64
	public let assetId: String?
	public let mimeType: String

	public var folder: String { (path as NSString).deletingLastPathComponent }
	public var name: String { (path as NSString).lastPathComponent }

	public static func validPath(_ path: String) -> Bool {
		guard (1...240).contains(path.utf8.count), !path.utf8.contains(92),
		      !path.unicodeScalars.contains(where: { $0.properties.generalCategory == .control }) else { return false }
		return path.components(separatedBy: "/").allSatisfy { part in
			(1...120).contains(part.utf8.count) && part != "." && part != ".." &&
				part == part.trimmingCharacters(in: .whitespacesAndNewlines)
		}
	}

	public static let maxTextBytes = 120_000

	static func validText(_ text: String) -> Bool {
		text.utf8.count <= maxTextBytes && !text.utf8.contains(0)
	}

	static func parse(_ value: JSONValue, in workspaceId: String) throws -> Self {
		guard let id = value["id"]?.stringValue, !id.isEmpty, value["workspace_id"]?.stringValue == workspaceId,
		      let path = value["path"]?.stringValue, validPath(path),
		      let kind = value["kind"]?.stringValue.flatMap(Kind.init(rawValue:)),
		      let bytes = value["size_bytes"]?.numberValue.flatMap(Int64.init(exactly:)), bytes >= 0,
		      let revision = value["revision"]?.numberValue.flatMap(Int.init(exactly:)), revision >= 1,
		      let created = value["created_at"]?.numberValue.flatMap(Int64.init(exactly:)),
		      let updated = value["updated_at"]?.numberValue.flatMap(Int64.init(exactly:)),
		      let mime = value["mime_type"]?.stringValue else { throw CloudFileIssue.failed }
		let assetId = value["asset_id"]?.stringValue.flatMap { $0.isEmpty ? nil : $0 }
		guard (kind == .asset) == (assetId != nil) else { throw CloudFileIssue.failed }
		return Self(id: id, workspaceId: workspaceId, path: path, kind: kind, sizeBytes: bytes,
		            revision: revision, createdAt: created, updatedAt: updated, assetId: assetId, mimeType: mime)
	}
}

public struct CloudProjectDocument: Sendable {
	public let file: CloudProjectFile
	public let content: String?
	public let attachment: CloudAttachment?

	static func parse(_ data: JSONValue, for original: CloudProjectFile) throws -> Self {
		guard let row = data["file"] else { throw CloudFileIssue.failed }
		let file = try CloudProjectFile.parse(row, in: original.workspaceId)
		guard original.id == file.id else { throw CloudFileIssue.failed }
		switch file.kind {
		case .text:
			guard let content = data["content"]?.stringValue, CloudProjectFile.validText(content),
			      content.utf8.count == file.sizeBytes else { throw CloudFileIssue.failed }
			return Self(file: file, content: content, attachment: nil)
		case .asset:
			guard let asset = data["attachment"], let id = asset["asset_id"]?.stringValue, id == file.assetId,
			      let name = asset["name"]?.stringValue, !name.isEmpty,
			      let kind = asset["kind"]?.stringValue, !kind.isEmpty,
			      let mime = asset["mime_type"]?.stringValue,
			      let url = asset["asset_url"]?.stringValue, let parsed = URL(string: url),
			      let scheme = parsed.scheme?.lowercased(), ["https", "http"].contains(scheme), parsed.host != nil,
			      let bytes = asset["size_bytes"]?.numberValue.flatMap(Int64.init(exactly:)), bytes >= 0
			else { throw CloudFileIssue.failed }
			let attachment = CloudAttachment(
				kind: kind, name: name, mimeType: mime,
				textContent: asset["text_content"]?.stringValue ?? "", textStatus: asset["text_status"]?.stringValue ?? "",
				assetId: id, assetUrl: url, sizeBytes: bytes
			)
			return Self(file: file, content: nil, attachment: attachment)
		}
	}

	var snapshot: CloudAttachment? {
		if let attachment { return attachment }
		guard let content, !content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
		return CloudAttachment(kind: "file", name: file.path, mimeType: "text/plain", textContent: content, sizeBytes: file.sizeBytes)
	}
}

public struct CloudProjectWrite: Sendable {
	let original: CloudProjectFile?
	let path: String
	let content: String?
	let assetId: String?
}

@Observable
public final class CloudProjectDraft: Identifiable {
	public let id = UUID()
	public private(set) var original: CloudProjectFile?
	public var path: String
	public var text: String
	public private(set) var assetId: String?
	public private(set) var upload: CloudDraftAttachment?
	public var isText: Bool { upload == nil && assetId == nil }
	public var valid: Bool {
		CloudProjectFile.validPath(path) && (!isText || CloudProjectFile.validText(text))
	}

	public init(path: String = "", text: String = "") {
		self.original = nil
		self.path = path
		self.text = text
	}

	public init(editing document: CloudProjectDocument) {
		self.original = document.file
		self.path = document.file.path
		self.text = document.content ?? ""
		self.assetId = document.file.assetId
	}

	public convenience init?(resource: CloudResourceAsset) {
		guard resource.hasOriginal else { return nil }
		self.init(path: resource.name)
		assetId = resource.id
	}

	public convenience init(importing data: Data, name: String, mimeType: String) throws {
		guard data.count <= CloudDraftAttachment.maxBytes else { throw CloudFileIssue.invalid }
		self.init(path: name)
		if data.count <= CloudProjectFile.maxTextBytes, !data.contains(0), let content = String(data: data, encoding: .utf8) {
			text = content
		} else {
			upload = CloudDraftAttachment(name: name, mimeType: mimeType, data: data)
		}
	}

	func uploaded(_ id: String) {
		assetId = id
		upload = nil
	}

	public func makeCopy() {
		original = nil
		path = ""
	}

	var write: CloudProjectWrite {
		CloudProjectWrite(original: original, path: path, content: isText ? text : nil, assetId: assetId)
	}
}
