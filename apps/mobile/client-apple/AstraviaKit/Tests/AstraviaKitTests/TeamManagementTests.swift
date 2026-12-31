import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func createsAnExpertAndTeamThenUploadsToThatTeamSession() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var writes: [JSONValue] = []
		var uploads: [String?] = []
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .teamCatalog:
				response = ["agents": [["id": "a", "name": "Editor", "libraryHandle": "review", "editableRevision": 1, "deleteImpact": []]]]
			case .teamManage:
				writes.append(request.payload ?? .null)
				response = ["saved": true]
			case .teamSessionUpload:
				uploads.append(request.sessionId)
				response = ["uploadId": "file1"]
			case .teamSessionSend:
				writes.append(request.payload ?? .null)
				response = ["accepted": true]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		var agent = AgentProfileDraft()
		agent.name = "Editor"
		agent.handle = "review"
		let file = PromptAttachment(kind: .file, name: "a.txt", mimeType: "text/plain", data: Data([1, 2]))
		#expect(await model.manageTeam(.save(agent)) == .failed)
		#expect(await !model.sendTeamMessage(sessionId: "ts", text: "read", attachments: [file]))
		#expect(writes.isEmpty && uploads.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Desk", "teams": true, "teamManagement": true, "teamAttachments": true])
		#expect(await eventually { model.link.desktop?.teamManagement == true })
		#expect(await model.manageTeam(.save(agent)) == .saved)
		#expect(writes.first?["action"] == "createAgent")
		let profile = try #require(model.agentProfiles.first)
		#expect(profile.name == "Editor")
		var team = TeamMembersDraft()
		team.name = "Review team"
		team.retries = 0
		team.add(profile)
		#expect(await model.updateTeamMembers(team) == .saved)
		#expect(writes.last == ["action": "createTeam", "name": "Review team", "description": "", "maxAutomaticRetries": 0, "members": [
			["kind": "new", "agentProfileId": "a", "leader": true, "bindingKind": "reference"],
		]])
		#expect(await model.sendTeamMessage(sessionId: "ts", text: "read", targetMemberIds: ["lead"], attachments: [file]))
		#expect(uploads == ["ts"])
		#expect(writes.last == ["sessionId": "ts", "text": "read", "targetMemberIds": ["lead"], "attachments": ["file1"]])
		#expect(await model.manageTeam(.deleteAgent(profile)) == .saved)
		#expect(writes.last == ["action": "deleteAgent", "agentProfileId": "a", "expectedRevision": 1, "reviewedTeams": []])
		model.unpair()
	}
}
