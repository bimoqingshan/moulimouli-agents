import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func desktopSettingsCapabilitiesRoundTripAndDoNotGrantAccessByDefault() throws {
		let capabilities = RemoteCapabilities(
			chat: true, sessionRead: true, sessionExportHtml: true,
			desktopIntegrations: true, sessionTerminal: true, sessionDiagnostics: true, desktopSsh: false,
			knowledgeSettings: true, automationNotifications: false
		)
		let hello = RemoteFrame.hello(RemoteHello(
			role: .desktop, deviceId: "d", deviceName: "Computer", capabilities: capabilities,
			connectionId: "c", identityKey: Vectors.desktopIdentityPublic, ephemeralKey: Vectors.mobileIdentityPublic
		))
		#expect(try RemoteFrame.parse(line: hello.encodedLine()) == hello)
		let old = try #require(RemoteAPI.readDeviceStatus(["deviceName": "Computer", "workspaceAdmin": true, "knowledge": true, "automations": true]))
		#expect(old.sessionExportHtml == nil && old.desktopIntegrations == nil)
		#expect(old.knowledgeSettings == nil && old.automationNotifications == nil)
		#expect(old.sessionTerminal == nil && old.sessionDiagnostics == nil && old.desktopSsh == nil)
	}

	@Test func selectsAndTestsAKnowledgeModelThenSavesOnlySupportedSettings() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [JSONValue] = []
		let models: JSONValue = [["key": "acme/chat", "name": "Chat", "provider": "acme", "thinkingLevels": ["low", "high"]]]
		var reply: JSONValue = ["status": "ready", "settings": [
			"revision": "r1", "enabled": false, "intervalMinutes": 5, "concurrency": 3, "modelKey": "", "reasoningLevel": "", "models": models,
		]]
		desktop.onRequest = { connection, request in
			guard request.method == .knowledgeSettings else { fallback?(connection, request); return }
			requests.append(request.payload ?? .null)
			try? connection.respond(requestId: request.requestId, success: true, payload: reply)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await #expect(throws: DesktopSettingsIssue.unavailable) { _ = try await model.knowledgeSettings() }
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Computer", "knowledge": true, "knowledgeSettings": true])
		try #require(await eventually { model.link.desktop?.knowledgeSettings == true })

		var draft = try await model.knowledgeSettings()
		#expect(requests == [["action": "get"]])
		draft.enabled = true
		draft.modelKey = try #require(draft.models.first?.key)
		draft.reasoningLevel = "high"
		draft.intervalMinutes = 10
		draft.concurrency = 6
		reply = ["status": "tested", "ok": false]
		let failed = try await model.testKnowledgeModel(draft.modelKey)
		#expect(!failed)
		#expect(requests.last == ["action": "test", "modelKey": "acme/chat"])
		reply = ["status": "tested", "ok": true]
		#expect(try await model.testKnowledgeModel(draft.modelKey))
		reply = ["status": "cancelled"]
		await #expect(throws: DesktopSettingsIssue.cancelled) { _ = try await model.saveKnowledgeSettings(draft) }
		reply = ["status": "saved", "settings": [
			"revision": "r2", "enabled": true, "intervalMinutes": 10, "concurrency": 6, "modelKey": "acme/chat", "reasoningLevel": "high", "models": models,
		]]
		let saved = try await model.saveKnowledgeSettings(draft)
		#expect(saved.revision == "r2" && saved.enabled && saved.reasoningLevel == "high")
		#expect(requests.last == [
			"action": "save", "revision": "r1", "enabled": true, "modelKey": "acme/chat", "reasoningLevel": "high", "intervalMinutes": 10, "concurrency": 6,
		])
		reply = ["status": "conflict"]
		await #expect(throws: DesktopSettingsIssue.conflict) { _ = try await model.saveKnowledgeSettings(draft) }
		reply = ["status": "saved"]
		await #expect(throws: DesktopSettingsIssue.failed) { _ = try await model.saveKnowledgeSettings(draft) }
		draft.reasoningLevel = "unsupported"
		await #expect(throws: DesktopSettingsIssue.invalid) { _ = try await model.saveKnowledgeSettings(draft) }
		draft.modelKey = ""
		#expect(!draft.isValid)
		draft.reasoningLevel = ""
		draft.intervalMinutes = 0
		#expect(draft.isValid)
		draft.concurrency = 5
		#expect(!draft.isValid)
	}

	@Test func editsWebhookAndClawThenClearsDeliveryAndRefreshesTheTaskSummary() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let webhooks: JSONValue = [
			["id": "old", "name": "Old", "enabled": false], ["id": "team", "name": "Team", "enabled": true],
			["id": "off", "name": "Disabled", "enabled": false],
		]
		var requests: [JSONValue] = []
		var reply: JSONValue = ["status": "cancelled"]
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .automationNotifications:
				requests.append(request.payload ?? .null)
				response = reply
			case .automationList:
				response = ["tasks": [["id": "digest", "name": "Digest", "policy": ["notifyClaw": false]]]]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await #expect(throws: DesktopSettingsIssue.unavailable) { _ = try await model.automationNotifications("digest") }
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Computer", "automations": true, "automationNotifications": true])
		try #require(await eventually { model.link.desktop?.automationNotifications == true })
		await #expect(throws: DesktopSettingsIssue.cancelled) { _ = try await model.automationNotifications("digest") }
		reply = ["status": "ready", "settings": [
			"id": "digest", "updatedAt": 4, "notifyClaw": true, "webhooks": webhooks,
			"notification": ["webhookIds": ["old", "gone"], "when": "failure", "template": "{{error}}"],
		]]
		var draft = try await model.automationNotifications("digest")
		#expect(requests.last == ["action": "get", "id": "digest"])
		#expect(draft.missingIds == ["gone"])
		await #expect(throws: DesktopSettingsIssue.invalid) { _ = try await model.saveAutomationNotifications(draft) }
		draft.webhookIds = ["off"]
		#expect(!draft.isValid)
		draft.webhookIds = ["old", "team"]
		draft.when = .success
		draft.notifyClaw = false
		draft.template = " \n"
		#expect(!draft.isValid)
		draft.template = String(repeating: "🦉", count: 4096)
		#expect(draft.isValid)
		draft.template += "!"
		#expect(!draft.isValid)
		draft.template = "{{name}} {{reply}}"
		let notification: JSONValue = ["webhookIds": ["old", "team"], "when": "success", "template": "{{name}} {{reply}}"]
		reply = ["status": "saved", "settings": [
			"id": "digest", "updatedAt": 5, "notifyClaw": false, "notification": notification, "webhooks": webhooks,
		]]
		var saved = try await model.saveAutomationNotifications(draft)
		#expect(requests.last == ["action": "save", "id": "digest", "updatedAt": 4, "notifyClaw": false, "notification": notification])
		#expect(saved.updatedAt == 5 && saved.webhookIds == ["old", "team"])
		#expect(model.automations.first?.policy?.notifyClaw == false)
		saved.webhookIds = []
		reply = ["status": "conflict"]
		await #expect(throws: DesktopSettingsIssue.conflict) { _ = try await model.saveAutomationNotifications(saved) }
		reply = ["status": "saved", "settings": ["id": "other", "updatedAt": 6, "notifyClaw": false, "notification": .null, "webhooks": webhooks]]
		await #expect(throws: DesktopSettingsIssue.failed) { _ = try await model.saveAutomationNotifications(saved) }
		reply = ["status": "saved", "settings": ["id": "digest", "updatedAt": 6, "notifyClaw": false, "notification": .null, "webhooks": webhooks]]
		let cleared = try await model.saveAutomationNotifications(saved)
		#expect(cleared.webhookIds.isEmpty && cleared.template.isEmpty)
		#expect(requests.last == ["action": "save", "id": "digest", "updatedAt": 5, "notifyClaw": false, "notification": .null])
	}
}
