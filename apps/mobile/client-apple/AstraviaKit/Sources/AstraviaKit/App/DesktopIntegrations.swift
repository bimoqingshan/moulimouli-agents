import Foundation

public enum IntegrationKind: String, Decodable, CaseIterable, Sendable {
	case plugin, mcp, provider

	public var types: [String] {
		switch self {
		case .plugin: []
		case .mcp: ["http", "sse"]
		case .provider: ["openai-completions", "openai-responses", "anthropic-messages"]
		}
	}
}

public struct RemoteIntegrationItem: Identifiable, Equatable, Decodable, Sendable {
	public let kind: IntegrationKind
	public let id: String
	public let name: String
	public let enabled: Bool
	public let editable: Bool
	public let removable: Bool
	public let toggleable: Bool
	public let urlEditable: Bool?
	public let type: String?
	public let version: String?
	public let startupTimeout: Int?
	public let models: [String]?
	public let defaultModel: String?

	public var canTest: Bool { enabled || kind == .plugin }
	public var canEdit: Bool { editable && kind.types.contains(type ?? "") }
}

public struct RemoteIntegrationCatalog: Decodable, Sendable {
	public let revision: String
	public let items: [RemoteIntegrationItem]

	static func parse(_ value: JSONValue) -> Self? {
		guard let catalog = try? JSONDecoder().decode(Self.self, from: Data(value.serialized().utf8)),
		      !catalog.revision.isEmpty,
		      Set(catalog.items.map { "\($0.kind.rawValue):\($0.id)" }).count == catalog.items.count,
		      catalog.items.allSatisfy({ (1...128).contains($0.id.utf16.count) && !$0.name.isEmpty }) else { return nil }
		return catalog
	}
}

public struct DesktopIntegrationDraft: Identifiable, Sendable {
	public let kind: IntegrationKind
	public let original: RemoteIntegrationItem?
	public var id: String
	public var type: String
	public var url = ""
	public var timeout: String
	public var name: String
	public var models: String

	public init(kind: IntegrationKind, original: RemoteIntegrationItem? = nil) {
		self.kind = kind
		self.original = original
		id = original?.id ?? ""
		type = original?.type ?? kind.types.first ?? ""
		timeout = String(original?.startupTimeout ?? 10_000)
		name = original?.name ?? ""
		models = original?.models?.joined(separator: "\n") ?? ""
	}

	public var urlEditable: Bool { original == nil || original?.urlEditable == true }
	private var endpoint: String { url.trimmingCharacters(in: .whitespacesAndNewlines) }
	private var displayName: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }
	public var modelIDs: [String] {
		models.split(whereSeparator: \.isNewline).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
	}

	private var validEndpoint: Bool {
		if endpoint.isEmpty { return original != nil }
		guard urlEditable, endpoint.utf16.count <= 2048,
		      !endpoint.contains(where: \.isWhitespace), !endpoint.contains("\\"),
		      endpoint.rangeOfCharacter(from: .controlCharacters) == nil,
		      let url = URLComponents(string: endpoint), url.scheme?.lowercased() == "https",
		      let host = url.host, !host.isEmpty, url.user == nil, url.password == nil,
		      url.query == nil, url.fragment == nil else { return false }
		return true
	}

	public enum Problem { case id, mismatch, url, timeout, name, models }

	public func problem(in catalog: RemoteIntegrationCatalog) -> Problem? {
		guard kind.types.contains(type) else { return .mismatch }
		if let original {
			guard catalog.items.contains(original), original.kind == kind, original.canEdit,
			      original.id == id, kind != .mcp || original.type == type else { return .mismatch }
		} else {
			let pattern = kind == .mcp ? "^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$" : "^[a-z0-9][a-z0-9_-]{0,63}$"
			guard id.range(of: pattern, options: .regularExpression) != nil,
			      !catalog.items.contains(where: { $0.kind == kind && $0.id == id }) else { return .id }
		}
		guard validEndpoint else { return .url }
		if kind == .mcp {
			guard let ms = Int(timeout), (1...300_000).contains(ms) else { return .timeout }
		} else {
			guard (1...128).contains(displayName.utf16.count), displayName.rangeOfCharacter(from: .controlCharacters) == nil else { return .name }
			let ids = modelIDs
			guard (1...128).contains(ids.count), Set(ids).count == ids.count, ids.allSatisfy({
				$0.utf16.count <= 128 && !$0.contains(where: \.isWhitespace) && $0.rangeOfCharacter(from: .controlCharacters) == nil
			}) else { return .models }
		}
		return nil
	}

	fileprivate func payload(in catalog: RemoteIntegrationCatalog) -> JSONValue? {
		guard problem(in: catalog) == nil else { return nil }
		var fields: [String: JSONValue] = ["revision": .string(catalog.revision), "id": .string(id), "create": .bool(original == nil)]
		if !endpoint.isEmpty { fields["url"] = .string(endpoint) }
		if kind == .mcp, let ms = Int(timeout) {
			fields["action"] = "saveMcp"
			fields["type"] = .string(type)
			fields["startupTimeout"] = .number(Double(ms))
		} else {
			fields["action"] = "saveProvider"
			fields["name"] = .string(displayName)
			fields["api"] = .string(type)
			fields["models"] = .array(modelIDs.map(JSONValue.string))
		}
		return .object(fields)
	}
}

public enum DesktopIntegrationAction: Sendable {
	case configure(IntegrationKind, id: String? = nil)
	case installPlugin
	case save(DesktopIntegrationDraft)
	case setEnabled(RemoteIntegrationItem, Bool)
	case remove(RemoteIntegrationItem)
	case test(RemoteIntegrationItem)
	case setDefault(RemoteIntegrationItem, model: String)

	func payload(in catalog: RemoteIntegrationCatalog) -> JSONValue? {
		let revision = JSONValue.string(catalog.revision)
		switch self {
		case let .configure(kind, id):
			if let id {
				guard catalog.items.contains(where: { $0.kind == kind && $0.id == id }) else { return nil }
				return ["action": "configure", "kind": .string(kind.rawValue), "id": .string(id)]
			}
			return ["action": "configure", "kind": .string(kind.rawValue)]
		case .installPlugin:
			return ["action": "installPlugin", "revision": revision]
		case let .save(draft):
			return draft.payload(in: catalog)
		case let .setDefault(item, model):
			guard catalog.items.contains(item), item.kind == .provider, item.enabled, item.models?.contains(model) == true else { return nil }
			return ["action": "setDefault", "revision": revision, "id": .string(item.id), "model": .string(model)]
		case let .setEnabled(item, enabled):
			guard catalog.items.contains(item), item.toggleable else { return nil }
			return ["action": "setEnabled", "revision": revision, "kind": .string(item.kind.rawValue), "id": .string(item.id), "enabled": .bool(enabled)]
		case let .remove(item):
			guard catalog.items.contains(item), item.removable else { return nil }
			return ["action": "remove", "revision": revision, "kind": .string(item.kind.rawValue), "id": .string(item.id)]
		case let .test(item):
			guard catalog.items.contains(item), item.canTest else { return nil }
			return ["action": "test", "revision": revision, "kind": .string(item.kind.rawValue), "id": .string(item.id)]
		}
	}
}

public enum DesktopIntegrationResult: Equatable, Sendable {
	case changed
	case tested(ok: Bool, toolCount: Int?)
}

extension AppModel {
	public func desktopIntegrations() async throws(DesktopSettingsIssue) -> RemoteIntegrationCatalog {
		let result = try await settingsRequest(.desktopIntegrations, payload: ["action": "list"], expecting: "ready")
		guard let catalog = RemoteIntegrationCatalog.parse(result) else { throw .failed }
		return catalog
	}

	public func manageDesktopIntegration(
		_ action: DesktopIntegrationAction, in catalog: RemoteIntegrationCatalog
	) async throws(DesktopSettingsIssue) -> DesktopIntegrationResult {
		guard let payload = action.payload(in: catalog) else { throw .invalid }
		if case .test = action {
			let result = try await settingsRequest(.desktopIntegrations, payload: payload, expecting: "tested")
			let count = result["toolCount"]?.numberValue.flatMap(Int.init(exactly:))
			guard let ok = result["ok"]?.boolValue, result["toolCount"] == nil || (count ?? -1) >= 0 else { throw .failed }
			return .tested(ok: ok, toolCount: count)
		}
		_ = try await settingsRequest(.desktopIntegrations, payload: payload, expecting: "changed")
		return .changed
	}
}
