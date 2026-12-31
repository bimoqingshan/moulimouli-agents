import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func editsBatchWithARevisionAndConfirmsRecoveryAgainstReviewedTasks() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var updates: [JSONValue] = []
		var recoveries: [JSONValue] = []
		let config: JSONValue = [
			"modelKey": "local/text", "skills": ["review"], "timeoutMinutes": 45,
			"artifactPatterns": ["*.md"], "notifyEnabled": true,
		]
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .batchOptions:
				response = [
					"sources": [], "models": [["key": "local/text", "name": "Text"]],
					"skills": [["name": "review"]], "configuration": config,
				]
			case .batchList:
				let version: JSONValue = updates.isEmpty ? 1 : 2
				let tasks: JSONValue = [["id": "one", "status": "failed"], ["id": "two", "status": "paused"]]
				response = ["projects": [["id": "reports", "name": "Reports", "updatedAt": version, "tasks": tasks]]]
			case .batchUpdate:
				updates.append(request.payload ?? .null)
				response = ["projectId": "reports", "updatedAt": 2]
			case .batchRecover:
				recoveries.append(request.payload ?? .null)
				let targets: JSONValue = recoveries.count == 1 ? ["two"] : ["one"]
				response = ["affectedTaskIds": targets]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		#expect(await model.loadBatchOptions(for: nil) == nil)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "batchTasks": true, "batchConfiguration": true])
		#expect(await eventually { model.link.desktop?.batchConfiguration == true })
		await model.refreshBatchProjects()
		let project = try #require(model.batchProjects.first)
		let loaded = await model.loadBatchOptions(for: project)
		var settings = try #require(loaded?.configuration)
		#expect(settings.json == config)
		settings.timeoutMinutes = 0
		func draft() -> RemoteBatchCreateRequest {
			RemoteBatchCreateRequest(name: project.name, prompt: "Check", folders: ["/code/astravia"],
				concurrency: 2, fullAccess: false, configuration: settings)
		}
		#expect(await !model.updateBatchProject(project, request: draft()))
		settings.timeoutMinutes = 90
		#expect(await model.updateBatchProject(project, request: draft()))
		#expect(await !model.updateBatchProject(project, request: draft()))
		#expect(updates.count == 1)
		#expect(updates.first?["configuration"] == settings.json)
		#expect(updates.first?["updatedAt"] == 1)
		#expect(updates.first?["folders"] == ["/code/astravia"])
		let saved = try #require(model.batchProjects.first)
		#expect(saved.updatedAt == 2)
		let paused = try #require(saved.tasks.last)
		#expect(await model.recoverBatch(saved, action: .resume(paused, "Use CSV")))
		#expect(await model.recoverBatch(saved, action: .retry))
		#expect(recoveries.first?["text"] == "Use CSV")
		#expect(recoveries.last?["taskIds"] == ["one"])
		#expect(await !model.recoverBatch(saved, action: .resume(paused, "Wrong receipt")))
	}

	@Test func batchOptionsRejectIncompleteSettingsInsteadOfClearingFields() {
		let broken: JSONValue = [
			"sources": [], "models": [], "skills": [],
			"configuration": ["timeoutMinutes": 60, "skills": [], "notifyEnabled": false],
		]
		#expect(BatchOptions(broken) == nil)
	}
}
