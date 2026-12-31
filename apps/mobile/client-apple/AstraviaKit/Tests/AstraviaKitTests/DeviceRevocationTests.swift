import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func revocationClearsTheOpenWorkspaceAndStopsPendingSessionStarts() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var pending = false
		desktop.onRequest = { connection, request in
			let payload: JSONValue
			switch request.method {
			case .resourceList:
				payload = ["items": [["id": "r", "sessionId": "s1", "name": "report", "path": "report.txt"]]]
			case .knowledgeList:
				payload = ["processing": true, "bases": [["id": "kb"]]]
			case .sessionArchivedList:
				payload = ["sessions": [["path": "archive", "id": "past"]]]
			case .sessionCreate:
				pending = true
				return
			default:
				fallback?(connection, request)
				return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: payload)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "resources": true, "knowledge": true, "workspaceAdmin": true])
		try #require(await eventually { model.link.desktop?.knowledge == true })
		await model.refreshResources()
		await model.refreshKnowledge()
		await model.refreshArchivedSessions()
		await model.openSession("s1")
		let box = model.transcriptBox("s1")
		try #require(box.state.loaded && model.resources.count == 1 && model.knowledgeProcessing)
		try #require(model.knowledgeBases.count == 1 && model.archivedSessions.count == 1)
		var restored = false
		let started = model.startSession("pending", onFailure: { restored = true })
		let local = try #require(started)
		try #require(await eventually { pending && model.isStarting(local) })
		try connection.emitEvent(.deviceRevoked)
		try #require(await eventually { !model.paired && !model.isStarting(local) })
		#expect(model.resources.isEmpty && model.archivedSessions.isEmpty)
		#expect(model.knowledgeBases.isEmpty && !model.knowledgeProcessing)
		#expect(!box.state.loaded && model.transcripts.isEmpty)
		#expect(!restored && model.lastError == L10n.Settings.revoked)
	}

	@Test func computerRevocationStopsTheLinkAndRemovesTheSavedPairing() async throws {
		let desktop = scriptedDesktop()
		let platform = AppPlatform.memory(createTransport: desktop.createTransport)
		let model = AppModel(platform: platform)
		model.start()
		let invite = PairingURI.build(RemotePairingInvite(
			pairingId: "pair-1234567890abcdef", mobileSecret: "secret-1234567890abcdef",
			desktopIdentityKey: desktop.identityKey, desktopName: "Mac", lanEndpoints: ["192.168.1.20:43117"]
		))
		#expect(await model.pairWithCode(invite))
		#expect(await eventually { model.online && model.session("s1") != nil })
		let connection = try #require(desktop.onlineAcceptor())
		try connection.emitEvent(try #require(RemoteEventName(rawValue: "device.revoked")))
		#expect(await eventually { !model.paired })
		#expect(!model.online && model.sessions.isEmpty && model.desktop == nil)
		#expect(model.lastError != nil)
		let relaunched = AppModel(platform: platform)
		relaunched.start()
		#expect(!relaunched.paired)
	}
}
