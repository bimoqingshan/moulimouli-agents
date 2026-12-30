import Foundation
import Testing
@testable import AstraviaKit

private let formApproval: JSONValue = [
	"requestId": "r1", "sessionId": "s1", "title": "Report", "kind": "mcp",
	"fields": [
		["key": "count", "title": "Count", "kind": "integer", "required": true, "minimum": 1, "maximum": 8],
		["key": "flag", "title": "Flag", "kind": "boolean", "required": true, "defaultValue": false],
		["key": "set", "title": "Choose", "kind": "multi-select", "required": true, "options": [["label": "A", "value": "a"]], "minItems": 1]
	]
]

extension AppModelTests {
	@Test func phoneApprovalsUseTypedFieldsAndOriginalSessionThenClearWhenAnswered() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var decisions: [RemoteRequest] = []
		var pending: [JSONValue] = [formApproval]
		desktop.onRequest = { conn, req in
			switch req.method {
			case .approvalList:
				try? conn.respond(requestId: req.requestId, success: true, payload: ["items": .array(pending)])
			case .approvalRespond:
				decisions.append(req)
				pending = []
				try? conn.respond(requestId: req.requestId, success: true, payload: ["responded": true])
			default: fallback?(conn, req)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "approvals": true, "approvalRevision": 1])
		#expect(await eventually { model.approvals.items.count == 1 })
		let item = try #require(model.approvals.items.first)
		var answers = item.defaults
		#expect(answers["flag"] == false)
		answers["count"] = "1.5"
		answers["set"] = ["a"]
		await #expect(throws: ApprovalProblem.invalid) { try await model.approvals.respond(item, allow: true, values: answers) }
		#expect(decisions.isEmpty)
		answers["count"] = "2"
		try await model.approvals.respond(item, allow: true, values: answers)
		#expect(decisions.first?.sessionId == "s1")
		#expect(decisions.first?.payload == ["decision": "allow_once", "requestId": "r1", "kind": "mcp", "content": ["flag": false, "set": ["a"], "count": 2]])
		#expect(model.approvals.items.isEmpty)
		await #expect(throws: ApprovalProblem.unavailable) { try await model.approvals.respond(item, allow: false) }
		#expect(decisions.count == 1)
	}

	@Test func remoteApprovalRevisionsSupersedeStaleResponsesAndRevokeAccess() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [String] = []
		desktop.onRequest = { conn, req in
			if req.method == .approvalList { requests.append(req.requestId) } else { fallback?(conn, req) }
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.approvals.refresh()
		#expect(requests.isEmpty)
		for revision in 1...2 {
			try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "approvals": true, "approvalRevision": .number(Double(revision))])
			#expect(await eventually { requests.count == revision })
		}
		let action: JSONValue = ["requestId": "r2", "title": "Auth", "kind": "action", "desktopOnly": true]
		try connection.respond(requestId: requests[1], success: true, payload: ["items": [action]])
		#expect(await eventually { model.approvals.items.first?.requestId == "r2" })
		try connection.respond(requestId: requests[0], success: true, payload: ["items": [formApproval]])
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "approvals": true, "approvalRevision": 3])
		#expect(await eventually { requests.count == 3 })
		#expect(model.approvals.items.first?.requestId == "r2")
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "approvals": false])
		#expect(await eventually { model.link.desktop?.approvals == false })
		try connection.respond(requestId: requests[2], success: true, payload: ["items": [formApproval]])
		await model.refreshSessions()
		#expect(model.approvals.items.isEmpty)
	}
}
