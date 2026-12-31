import Foundation

public struct MessageVersion: Identifiable, Equatable, Sendable {
	public let id: String
	public let text: String
	public let canEdit: Bool
	public let index: Int
	public let count: Int
	// Older desktops omit the field. An explicit empty list allows adding the first attachment.
	private(set) var materialOptions: [VersionMaterial]?
	public var materials: [VersionMaterial] { materialOptions ?? [] }
	public var canEditMaterials: Bool { materialOptions != nil }
	public var canRevise: Bool { canEdit || canEditMaterials }
}

public struct VersionMaterial: Equatable, Sendable {
	public nonisolated enum Kind: String, Codable, Sendable {
		case file, directory, image, reference
	}

	public let kind: Kind
	public let name: String?

	init?(_ field: JSONValue) {
		guard let kind = field["kind"]?.stringValue.flatMap(Kind.init(rawValue:)) else { return nil }
		let name = field["name"]?.stringValue
		if let name {
			guard !name.isEmpty, name.utf16.count <= 256, !name.contains("/"), !name.contains("\\") else { return nil }
		} else if kind != .image || field["name"] != nil { return nil }
		self.kind = kind
		self.name = name
	}

	static func readList(_ value: JSONValue) -> [VersionMaterial]? {
		guard let rows = value.arrayValue, rows.count <= 100 else { return nil }
		let decoded = rows.compactMap(VersionMaterial.init)
		return decoded.count == rows.count ? decoded : nil
	}
}

public struct MessageVersions: Equatable, Sendable {
	public let version: String
	public let messages: [MessageVersion]
	public let hasMore: Bool

	var cursor: JSONValue? {
		guard hasMore, let last = messages.last else { return nil }
		return ["version": .string(version), "before": .string(last.id)]
	}
}

public enum MessageVersionAction: Equatable, Sendable {
	case edit(String), previous, next, fork, delete
	case revise(String, keep: Set<Int>, adding: [PromptAttachment])

	func payload(for item: MessageVersion, in page: MessageVersions) -> JSONValue? {
		guard page.messages.contains(item) else { return nil }
		var data: [String: JSONValue] = ["entryId": .string(item.id), "version": .string(page.version)]
		switch self {
		case let .edit(text):
			guard item.canEdit, text.utf16.count <= 100_000, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
			data["action"] = "edit"
			data["text"] = .string(text)
		case let .revise(text, keep, adding):
			guard item.canEditMaterials, !item.materials.isEmpty || !adding.isEmpty,
			      keep.isSubset(of: item.materials.indices), adding.count <= PromptDraft.maxAttachments,
			      text.utf16.count <= 100_000,
			      !keep.isEmpty || !adding.isEmpty || !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
			data["action"] = "editWithMaterials"
			data["text"] = .string(text)
			data["keep"] = .array(keep.sorted().map { .number(Double($0)) })
		case .previous where item.index > 0: data["action"] = "previous"
		case .next where item.index + 1 < item.count: data["action"] = "next"
		case .fork: data["action"] = "fork"
		case .delete where item.canEdit: data["action"] = "delete"
		default: return nil
		}
		return .object(data)
	}
}

public enum MessageVersionResult: Equatable, Sendable {
	case ready(MessageVersions), changed, forked(RemoteSessionSummary), conflict, busy, failed
}

extension RemoteAPI {
	static func versionPage(_ value: JSONValue?, after previous: MessageVersions?) -> MessageVersionResult {
		if value?["status"]?.stringValue == "conflict" { return .conflict }
		guard value?["status"]?.stringValue == "ready", let version = value?["version"]?.stringValue, !version.isEmpty,
		      let hasMore = value?["hasMore"]?.boolValue, let raw = value?["messages"]?.arrayValue,
		      !hasMore || !raw.isEmpty else { return .failed }
		if let previous, previous.version != version { return .conflict }
		var items = previous?.messages ?? []
		var seen = Set(items.map(\.id))
		for entry in raw {
			guard let id = entry["entryId"]?.stringValue, !id.isEmpty, seen.insert(id).inserted,
			      let text = entry["text"]?.stringValue, let canEdit = entry["canEdit"]?.boolValue,
			      let index = entry["index"]?.numberValue.flatMap({ Int(exactly: $0) }),
			      let count = entry["count"]?.numberValue.flatMap({ Int(exactly: $0) }), index >= 0, index < count else { return .failed }
			var materials: [VersionMaterial]?
			if let field = entry["materials"] {
				guard let decoded = VersionMaterial.readList(field), decoded.isEmpty == canEdit else { return .failed }
				materials = decoded
			}
			items.append(MessageVersion(id: id, text: text, canEdit: canEdit, index: index, count: count, materialOptions: materials))
		}
		return .ready(MessageVersions(version: version, messages: items, hasMore: hasMore))
	}
}
