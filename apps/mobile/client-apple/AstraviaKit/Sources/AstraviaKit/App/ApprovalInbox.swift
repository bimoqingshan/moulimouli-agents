import Foundation
import Observation

public struct RemoteApproval: Decodable, Identifiable, Equatable, Sendable {
	public enum Kind: String, Decodable, Sendable { case sandbox, mcp, action }

	public struct Field: Decodable, Equatable, Sendable {
		public struct Option: Decodable, Equatable, Sendable {
			public let value: String
			public let label: String
		}
		public enum Kind: String, Decodable, Sendable {
			case string, number, integer, boolean
			case singleSelect = "single-select"
			case multiSelect = "multi-select"
		}
		public let key, title: String
		public let description, format: String?
		public let kind: Kind
		public let required: Bool
		public let defaultValue: JSONValue?
		public let options: [Option]?
		public let minimum, maximum: Double?
		public let minLength, maxLength, minItems, maxItems: Int?

		public var bounds: String? {
			let low = minimum ?? (minLength ?? minItems).map(Double.init)
			let high = maximum ?? (maxLength ?? maxItems).map(Double.init)
			guard low != nil || high != nil else { return nil }
			return [low, high].map { $0?.formatted() ?? "…" }.joined(separator: " – ")
		}

		func checked(_ raw: JSONValue) throws -> JSONValue {
			switch kind {
			case .integer, .number:
				guard let value = raw.numberValue ?? Double(raw.stringValue ?? ""), value.isFinite,
				      kind != .integer || value.rounded() == value,
				      minimum.map({ value >= $0 }) ?? true, maximum.map({ value <= $0 }) ?? true else { throw ApprovalProblem.invalid }
				return .number(value)
			case .boolean:
				guard raw.boolValue != nil else { throw ApprovalProblem.invalid }
			case .string, .singleSelect:
				guard let value = raw.stringValue,
				      value.utf16.count >= (minLength ?? 0), value.utf16.count <= (maxLength ?? .max),
				      kind != .singleSelect || options?.contains(where: { $0.value == value }) == true else { throw ApprovalProblem.invalid }
			case .multiSelect:
				guard let selected = raw.arrayValue, selected.count >= (minItems ?? 0), selected.count <= (maxItems ?? .max),
				      selected.allSatisfy({ item in options?.contains(where: { $0.value == item.stringValue }) == true }) else { throw ApprovalProblem.invalid }
			}
			return raw
		}
	}

	public let requestId, title: String
	public let kind: Kind
	public let sessionId, sessionTitle, message, scope, target, details: String?
	public let fields: [Field]?
	public let desktopOnly: Bool?
	public let expiresAt: Double?
	public var id: String { kind.rawValue + "/" + requestId }

	public var defaults: [String: JSONValue] {
		var result: [String: JSONValue] = [:]
		for field in fields ?? [] { result[field.key] = field.defaultValue }
		return result
	}

	func answer(allow: Bool, values: [String: JSONValue]) throws -> JSONValue {
		guard desktopOnly != true else { throw ApprovalProblem.unavailable }
		var payload: [String: JSONValue] = [
			"kind": .string(kind.rawValue), "requestId": .string(requestId),
			"decision": .string(allow ? "allow_once" : "deny")
		]
		if allow, kind == .mcp {
			guard let fields else { throw ApprovalProblem.invalid }
			var content: [String: JSONValue] = [:]
			for field in fields {
				guard let raw = values[field.key], raw.stringValue != "" || field.kind == .singleSelect else {
					if field.required { throw ApprovalProblem.invalid }
					continue
				}
				content[field.key] = try field.checked(raw)
			}
			payload["content"] = .object(content)
		}
		return .object(payload)
	}
}

public enum ApprovalProblem: Error { case unavailable, invalid, load, send }

private struct ApprovalPage: Decodable {
	let items: [RemoteApproval]
	let nextOffset: Int?
}

/// Volatile decisions belong to one authenticated link. Never restore them from the session cache.
@Observable
public final class ApprovalInbox {
	public private(set) var items: [RemoteApproval] = []
	public private(set) var loading = false
	public private(set) var sending: String?
	public private(set) var problem: ApprovalProblem?
	@ObservationIgnored private weak var owner: ChannelManager?
	@ObservationIgnored private var generation = 0
	@ObservationIgnored private var revision: Double?

	func connect(_ link: LinkSnapshot, manager: ChannelManager) {
		guard link.isUsable, let status = link.desktop, status.approvals == true else { reset(); return }
		guard manager !== owner || status.approvalRevision != revision else { return }
		owner = manager
		revision = status.approvalRevision
		Task { await refresh() }
	}

	func reset() {
		generation += 1
		owner = nil
		revision = nil
		items = []
		problem = nil
		sending = nil
		loading = false
	}

	public func refresh() async {
		guard let owner else { return }
		generation += 1
		let current = generation
		loading = true
		defer { if current == generation { loading = false } }
		do {
			var result: [RemoteApproval] = []
			var offset = 0
			while true {
				let response = try await owner.request(.approvalList, payload: ["offset": .number(Double(offset))])
				guard current == generation else { return }
				guard let response else { throw ApprovalProblem.load }
				let page = try JSONDecoder().decode(ApprovalPage.self, from: Data(response.serialized().utf8))
				result.append(contentsOf: page.items)
				guard let next = page.nextOffset else { break }
				guard next > offset, next == result.count else { throw ApprovalProblem.load }
				offset = next
			}
			guard Set(result.map(\.id)).count == result.count else { throw ApprovalProblem.load }
			items = result
			problem = nil
		} catch {
			guard current == generation else { return }
			items = []
			problem = .load
		}
	}

	public func respond(_ item: RemoteApproval, allow: Bool, values: [String: JSONValue] = [:]) async throws {
		guard let owner, !loading, sending == nil, items.contains(item), item.desktopOnly != true else { throw ApprovalProblem.unavailable }
		let payload = try item.answer(allow: allow, values: values)
		sending = item.id
		defer { if self.owner === owner { sending = nil } }
		do {
			let response = try await owner.request(.approvalRespond, payload: payload, sessionId: item.sessionId)
			guard self.owner === owner, response?["responded"]?.boolValue == true else { throw ApprovalProblem.send }
			items.removeAll { $0.id == item.id }
		} catch {
			guard self.owner === owner else { throw ApprovalProblem.unavailable }
			if (error as? RemoteRequestError)?.code == .invalidFrame { throw ApprovalProblem.invalid }
			await refresh()
			if (error as? RemoteRequestError)?.code != .notFound { throw ApprovalProblem.send }
		}
	}
}
