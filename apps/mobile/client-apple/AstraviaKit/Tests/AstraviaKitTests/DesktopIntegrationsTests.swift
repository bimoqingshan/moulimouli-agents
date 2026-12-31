import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func desktopIntegrationsEnforceCapabilitiesPermissionsAndRevisionsAcrossChanges() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [JSONValue] = []
		let items: JSONValue = [
			["id": "docs", "kind": "plugin", "name": "Docs", "enabled": false, "toggleable": true, "editable": false, "removable": true],
			["id": "docs", "kind": "mcp", "name": "Docs MCP", "type": "http", "startupTimeout": 12000, "enabled": true,
			 "toggleable": true, "editable": true, "removable": true, "urlEditable": false],
			["id": "acme", "kind": "provider", "name": "Acme", "type": "openai-responses", "models": ["chat", "other/chat"],
			 "enabled": true, "toggleable": true, "editable": true, "removable": true, "urlEditable": true],
			["id": "builtin", "kind": "plugin", "name": "System", "enabled": true, "toggleable": false, "editable": false, "removable": false],
		]
		var response: JSONValue = ["status": "ready", "revision": "r1", "items": items]
		desktop.onRequest = { connection, request in
			guard request.method == .desktopIntegrations else { fallback?(connection, request); return }
			requests.append(request.payload ?? .null)
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await #expect(throws: DesktopSettingsIssue.unavailable) { _ = try await model.desktopIntegrations() }
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Computer", "desktopIntegrations": true])
		try #require(await eventually { model.link.desktop?.desktopIntegrations == true })

		let catalog = try await model.desktopIntegrations()
		let plugin = try #require(catalog.items.first { $0.kind == .plugin })
		let mcp = try #require(catalog.items.first { $0.kind == .mcp })
		let provider = try #require(catalog.items.first { $0.kind == .provider })
		let system = try #require(catalog.items.last)
		await #expect(throws: DesktopSettingsIssue.invalid) { _ = try await model.manageDesktopIntegration(.remove(system), in: catalog) }
		await #expect(throws: DesktopSettingsIssue.invalid) { _ = try await model.manageDesktopIntegration(.setEnabled(system, false), in: catalog) }
		#expect(requests == [["action": "list"]])

		response = ["status": "changed"]
		#expect(try await model.manageDesktopIntegration(.configure(.plugin, id: plugin.id), in: catalog) == .changed)
		#expect(requests.last == ["action": "configure", "kind": "plugin", "id": "docs"])
		response = ["status": "cancelled"]
		await #expect(throws: DesktopSettingsIssue.cancelled) { _ = try await model.manageDesktopIntegration(.installPlugin, in: catalog) }
		#expect(requests.last == ["action": "installPlugin", "revision": "r1"])
		response = ["status": "changed"]
		#expect(try await model.manageDesktopIntegration(.setEnabled(plugin, true), in: catalog) == .changed)
		#expect(requests.last == ["action": "setEnabled", "revision": "r1", "kind": "plugin", "id": "docs", "enabled": true])
		response = ["status": "ready", "revision": "r2", "items": items]
		let current = try await model.desktopIntegrations()
		response = ["status": "tested", "ok": true, "toolCount": 3]
		#expect(try await model.manageDesktopIntegration(.test(mcp), in: current) == .tested(ok: true, toolCount: 3))
		#expect(requests.last == ["action": "test", "revision": "r2", "kind": "mcp", "id": "docs"])
		response = ["status": "tested", "ok": false]
		#expect(try await model.manageDesktopIntegration(.test(provider), in: current) == .tested(ok: false, toolCount: nil))
		response = ["status": "tested"]
		await #expect(throws: DesktopSettingsIssue.failed) { _ = try await model.manageDesktopIntegration(.test(plugin), in: current) }
		var timeout = DesktopIntegrationDraft(kind: .mcp, original: mcp)
		#expect(timeout.timeout == "12000" && !timeout.urlEditable)
		timeout.url = "https://example.com"
		await #expect(throws: DesktopSettingsIssue.invalid) { _ = try await model.manageDesktopIntegration(.save(timeout), in: current) }
		timeout.url = ""
		timeout.timeout = "300000"
		response = ["status": "changed"]
		#expect(try await model.manageDesktopIntegration(.save(timeout), in: current) == .changed)
		#expect(requests.last == ["action": "saveMcp", "revision": "r2", "create": false, "type": "http", "id": "docs", "startupTimeout": 300000])
		var draft = DesktopIntegrationDraft(kind: .provider, original: provider)
		draft.name = "New Acme"
		#expect(try await model.manageDesktopIntegration(.save(draft), in: current) == .changed)
		#expect(requests.last == [
			"action": "saveProvider", "revision": "r2", "create": false, "api": "openai-responses", "id": "acme",
			"name": "New Acme", "models": ["chat", "other/chat"],
		])
		#expect(try await model.manageDesktopIntegration(.setDefault(provider, model: "other/chat"), in: current) == .changed)
		#expect(requests.last == ["action": "setDefault", "revision": "r2", "id": "acme", "model": "other/chat"])
		response = ["status": "conflict"]
		await #expect(throws: DesktopSettingsIssue.conflict) { _ = try await model.manageDesktopIntegration(.remove(plugin), in: current) }
		#expect(requests.last == ["action": "remove", "revision": "r2", "kind": "plugin", "id": "docs"])
	}

	@Test func integrationDraftValidatesEndpointModelsAndTimeoutBeforeRequestingApproval() throws {
		let catalog = try #require(RemoteIntegrationCatalog.parse(["revision": "r", "items": []]))
		var provider = DesktopIntegrationDraft(kind: .provider)
		provider.id = "my-provider"
		provider.name = "My provider"
		provider.models = " first \n\nvendor/second "
		for url in ["", "http://example.com", "https://name@example.com", "https://example.com/path?q=1", "https://example.com/#fragment", "https://example.com/ab cd"] {
			provider.url = url
			#expect(DesktopIntegrationAction.save(provider).payload(in: catalog) == nil)
		}
		provider.url = "https://example.com/v1"
		#expect(DesktopIntegrationAction.save(provider).payload(in: catalog) == [
			"action": "saveProvider", "revision": "r", "create": true, "api": "openai-completions", "id": "my-provider",
			"name": "My provider", "models": ["first", "vendor/second"], "url": "https://example.com/v1",
		])
		for text in ["", "m\nm", "bad id", String(repeating: "x", count: 129)] {
			provider.models = text
			#expect(provider.problem(in: catalog) == .models)
		}
		var mcp = DesktopIntegrationDraft(kind: .mcp)
		mcp.id = "Shared.server"
		mcp.type = "sse"
		mcp.url = "https://example.com/mcp"
		#expect(DesktopIntegrationAction.save(mcp).payload(in: catalog) == [
			"action": "saveMcp", "type": "sse", "revision": "r", "create": true, "id": "Shared.server", "startupTimeout": 10000,
			"url": "https://example.com/mcp",
		])
		for invalid in ["0", "1.5", "300001"] {
			mcp.timeout = invalid
			#expect(mcp.problem(in: catalog) == .timeout)
		}
		let invalid: JSONValue = ["kind": "mcp", "id": "tool", "name": "Tool", "enabled": true]
		#expect(RemoteIntegrationCatalog.parse(["revision": "r", "items": [invalid]]) == nil)
	}
}
