import Foundation

public enum DesktopSettingsIssue: Error, Equatable {
	case unavailable, cancelled, conflict, failed, invalid, duplicate, inUse

	@MainActor public var message: String {
		switch self {
		case .unavailable: L10n.DesktopSettings.unavailable
		case .cancelled: L10n.DesktopSettings.cancelled
		case .conflict: L10n.DesktopSettings.conflict
		case .failed: L10n.DesktopSettings.failed
		case .invalid: L10n.DesktopSettings.invalid
		case .duplicate: L10n.SSH.duplicate
		case .inUse: L10n.SSH.inUse
		}
	}
}

public struct RemoteKnowledgeSettings: Equatable, Sendable {
	public static let intervals = [0, 3, 5, 10, 30]
	public static let concurrencyOptions = [1, 2, 3, 4, 6, 8]

	public let revision: String
	public let models: [RemoteModelOption]
	public var enabled: Bool
	public var intervalMinutes: Int
	public var concurrency: Int
	public var modelKey: String
	public var reasoningLevel: String

	public var selectedModel: RemoteModelOption? { models.first { $0.key == modelKey } }
	public var isValid: Bool {
		guard Self.intervals.contains(intervalMinutes), Self.concurrencyOptions.contains(concurrency) else { return false }
		if modelKey.isEmpty { return reasoningLevel.isEmpty }
		guard let selectedModel else { return false }
		return reasoningLevel.isEmpty || selectedModel.thinkingLevels.contains(reasoningLevel)
	}

	init?(_ value: JSONValue?) {
		guard let revision = value?["revision"]?.stringValue, !revision.isEmpty,
		      let enabled = value?["enabled"]?.boolValue,
		      let interval = value?["intervalMinutes"]?.numberValue.flatMap(Int.init(exactly:)), Self.intervals.contains(interval),
		      let concurrency = value?["concurrency"]?.numberValue.flatMap(Int.init(exactly:)), Self.concurrencyOptions.contains(concurrency),
		      let modelKey = value?["modelKey"]?.stringValue, let reasoning = value?["reasoningLevel"]?.stringValue,
		      let entries = value?["models"]?.arrayValue else { return nil }
		let options = RemoteAPI.readModelOptions(value)
		guard options.count == entries.count, Set(options.map(\.key)).count == options.count else { return nil }
		self.revision = revision
		self.enabled = enabled
		self.intervalMinutes = interval
		self.concurrency = concurrency
		self.modelKey = modelKey
		self.reasoningLevel = reasoning
		self.models = options
	}

	var payload: JSONValue {
		["action": "save", "revision": .string(revision), "enabled": .bool(enabled), "intervalMinutes": .number(Double(intervalMinutes)),
		 "concurrency": .number(Double(concurrency)), "modelKey": .string(modelKey), "reasoningLevel": .string(reasoningLevel)]
	}
}

public struct RemoteAutomationNotifications: Equatable, Sendable {
	public struct Webhook: Identifiable, Equatable, Sendable {
		public let id: String
		public let name: String
		public let enabled: Bool
	}

	public static let templateLimit = 8192
	public let id: String
	public let updatedAt: Double
	public let webhooks: [Webhook]
	public var notifyClaw: Bool
	public var webhookIds: [String]
	public var when: RemoteAutomationPolicy.Delivery = .always
	public var template = ""
	private let originalIds: Set<String>

	public var missingIds: [String] {
		webhookIds.filter { id in !webhooks.contains { $0.id == id } }
	}

	public var isValid: Bool {
		if webhookIds.isEmpty { return true }
		guard !template.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
		      template.utf16.count <= Self.templateLimit, Set(webhookIds).count == webhookIds.count else { return false }
		return webhookIds.allSatisfy { id in
			webhooks.contains { $0.id == id && ($0.enabled || originalIds.contains(id)) }
		}
	}

	init?(_ value: JSONValue?, id: String) {
		guard !id.isEmpty, value?["id"]?.stringValue == id, let updated = value?["updatedAt"]?.numberValue,
		      let claw = value?["notifyClaw"]?.boolValue, let notification = value?["notification"],
		      let entries = value?["webhooks"]?.arrayValue else { return nil }
		let hooks = entries.compactMap { item -> Webhook? in
			guard let id = item["id"]?.stringValue, !id.isEmpty, let name = item["name"]?.stringValue, !name.isEmpty,
			      let enabled = item["enabled"]?.boolValue else { return nil }
			return Webhook(id: id, name: name, enabled: enabled)
		}
		guard hooks.count == entries.count, Set(hooks.map(\.id)).count == hooks.count else { return nil }
		self.id = id
		updatedAt = updated
		notifyClaw = claw
		webhooks = hooks
		if notification == .null {
			webhookIds = []
		} else {
			guard let ids = notification["webhookIds"]?.arrayValue, !ids.isEmpty,
			      let trigger = notification["when"]?.stringValue.flatMap(RemoteAutomationPolicy.Delivery.init(rawValue:)),
			      let text = notification["template"]?.stringValue else { return nil }
			let names = ids.compactMap(\.stringValue)
			guard names.count == ids.count, names.allSatisfy({ !$0.isEmpty }), Set(names).count == names.count else { return nil }
			webhookIds = names
			when = trigger
			template = text
		}
		originalIds = Set(webhookIds)
	}

	var payload: JSONValue {
		let notification: JSONValue = webhookIds.isEmpty ? .null : [
			"webhookIds": .array(webhookIds.map(JSONValue.string)), "when": .string(when.rawValue), "template": .string(template),
		]
		return ["action": "save", "id": .string(id), "updatedAt": .number(updatedAt), "notifyClaw": .bool(notifyClaw), "notification": notification]
	}
}

extension AppModel {
	public func knowledgeSettings() async throws(DesktopSettingsIssue) -> RemoteKnowledgeSettings {
		let result = try await settingsRequest(.knowledgeSettings, payload: ["action": "get"], expecting: "ready")
		guard let settings = RemoteKnowledgeSettings(result["settings"]) else { throw .failed }
		return settings
	}

	public func saveKnowledgeSettings(_ draft: RemoteKnowledgeSettings) async throws(DesktopSettingsIssue) -> RemoteKnowledgeSettings {
		guard draft.isValid else { throw .invalid }
		let result = try await settingsRequest(.knowledgeSettings, payload: draft.payload, expecting: "saved")
		guard let saved = RemoteKnowledgeSettings(result["settings"]) else { throw .failed }
		return saved
	}

	public func testKnowledgeModel(_ key: String) async throws(DesktopSettingsIssue) -> Bool {
		guard !key.isEmpty else { throw .invalid }
		let result = try await settingsRequest(.knowledgeSettings, payload: ["action": "test", "modelKey": .string(key)], expecting: "tested")
		guard let ok = result["ok"]?.boolValue else { throw .failed }
		return ok
	}

	public func automationNotifications(_ id: String) async throws(DesktopSettingsIssue) -> RemoteAutomationNotifications {
		let result = try await settingsRequest(.automationNotifications, payload: ["action": "get", "id": .string(id)], expecting: "ready")
		guard let settings = RemoteAutomationNotifications(result["settings"], id: id) else { throw .failed }
		return settings
	}

	public func saveAutomationNotifications(_ draft: RemoteAutomationNotifications) async throws(DesktopSettingsIssue) -> RemoteAutomationNotifications {
		guard draft.isValid else { throw .invalid }
		let result = try await settingsRequest(.automationNotifications, payload: draft.payload, expecting: "saved")
		guard let saved = RemoteAutomationNotifications(result["settings"], id: draft.id) else { throw .failed }
		await refreshAutomations()
		return saved
	}
}
