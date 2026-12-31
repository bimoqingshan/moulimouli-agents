import Foundation
import Testing
@testable import AstraviaKit

extension FakeCloudAPI {
	func schedulePushStatus(serverUrl: String, accessToken: String, route: String) async throws -> CloudSchedulePushStatus {
		schedulePushEvents.append("get \(route)")
		if let schedulePushAPI {
			return try await schedulePushAPI.schedulePushStatus(serverUrl: serverUrl, accessToken: accessToken, route: route)
		}
		return CloudSchedulePushStatus(registered: false, deliveryEnabled: scheduleDelivery)
	}

	func registerSchedulePush(
		serverUrl: String, accessToken: String, route: String, token: String, language: String
	) async throws -> CloudSchedulePushStatus {
		schedulePushEvents.append("put \(route) \(token) \(language)")
		await beforeSchedulePushWrite?()
		if let schedulePushFailure { throw schedulePushFailure }
		if let schedulePushAPI {
			return try await schedulePushAPI.registerSchedulePush(serverUrl: serverUrl, accessToken: accessToken, route: route, token: token, language: language)
		}
		return CloudSchedulePushStatus(registered: true, deliveryEnabled: scheduleDelivery)
	}

	func removeSchedulePush(serverUrl: String, accessToken: String, route: String) async throws -> CloudSchedulePushStatus {
		schedulePushEvents.append("delete \(route)")
		if let schedulePushFailure { throw schedulePushFailure }
		if let schedulePushAPI {
			return try await schedulePushAPI.removeSchedulePush(serverUrl: serverUrl, accessToken: accessToken, route: route)
		}
		return CloudSchedulePushStatus(registered: false, deliveryEnabled: scheduleDelivery)
	}
}

private nonisolated enum AlertFixture {
	static let workspace = "cws_" + String(repeating: "b", count: 24)
	static let schedule = "csched_" + String(repeating: "c", count: 24)
	static let run = "crun_" + String(repeating: "d", count: 24)

	static func fields(_ route: String) -> [String: String] {
		["route": route, "kind": "schedule_completed", "workspaceId": workspace, "scheduleId": schedule, "runId": run]
	}
}

private nonisolated final class SchedulePushHTTP: URLProtocol, @unchecked Sendable {
	override class func canInit(with request: URLRequest) -> Bool { true }
	override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
	override func stopLoading() {}

	override func startLoading() {
		let url = request.url!
		guard request.value(forHTTPHeaderField: "Authorization") == "Bearer a1", url.query == nil else {
			client?.urlProtocol(self, didFailWithError: URLError(.userAuthenticationRequired))
			return
		}
		let workspace = AlertFixture.workspace, schedule = AlertFixture.schedule, run = AlertFixture.run
		let base = "/api/v1/cloud-workspaces/\(workspace)/schedules"
		let route = url.deletingLastPathComponent().lastPathComponent
		let endpoint = "/api/v1/cloud-schedule-push/\(route)/ios"
		let data: String
		switch (request.httpMethod, url.path) {
		case ("GET", endpoint) where route.hasPrefix("sp_") && route.utf8.count == 35:
			data = #"{"registered":true,"delivery_enabled":true}"#
		case ("PUT", endpoint) where payload() == ["token": "ab12", "language": "zh"]:
			data = #"{"registered":true,"delivery_enabled":true}"#
		case ("DELETE", endpoint):
			data = #"{"registered":false,"delivery_enabled":true}"#
		case ("GET", base):
			data = #"{"items":[{"id":"\#(schedule)","workspace_id":"\#(workspace)","name":"Example","file_id":"main","path":"src/run.ts","file_revision":2,"stdin":"","files":[],"cycle":"once","state":"completed","next_at":100,"started_at":100,"created_at":1,"revision":3,"unread":1}]}"#
		case ("GET", base + "/" + schedule + "/runs"):
			data = #"{"items":[{"id":"\#(run)","workspace_id":"\#(workspace)","schedule_id":"\#(schedule)","status":"ok","stdout":"current\n","stderr":"","truncated":false,"duration_ms":8,"due_at":100,"started_at":101,"unread":true}]}"#
		case ("POST", base + "/" + schedule + "/runs/" + run + "/read") where payload()?.isEmpty == true:
			data = #"{"read":true}"#
		default:
			client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
			return
		}
		let http = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
		client?.urlProtocol(self, didReceive: http, cacheStoragePolicy: .notAllowed)
		client?.urlProtocol(self, didLoad: Data(#"{"code":0,"data":\#(data)}"#.utf8))
		client?.urlProtocolDidFinishLoading(self)
	}

	private func payload() -> [String: String]? {
		if let data = request.httpBody { return (try? JSONSerialization.jsonObject(with: data)) as? [String: String] }
		guard let stream = request.httpBodyStream else { return nil }
		stream.open()
		defer { stream.close() }
		return (try? JSONSerialization.jsonObject(with: stream)) as? [String: String]
	}
}

struct CloudSchedulePushTests {
	private func login(_ api: FakeCloudAPI, settings: MemoryKeyValueStore = MemoryKeyValueStore(),
	                   secrets: MemoryKeyValueStore = MemoryKeyValueStore(), supported: Bool = true) async throws -> CloudChatModel {
		api.workspaceSchedulePush = supported
		if api.workspaces == nil { api.workspaces = [] }
		api.workspaceFiles = true
		api.workspaceSchedules = true
		let model = CloudChatModel(settings: settings, secrets: secrets, api: api)
		_ = try await model.login(username: "alice", password: "test")
		try #require(await eventually { !model.loadingConversations })
		return model
	}

	private func optIn(_ push: CloudSchedulePush) async throws -> String {
		await push.enable { true } register: { push.receive("ab12", language: "zh") }
		try #require(await eventually { !push.busy })
		return try #require(push.route)
	}

	@Test func coldTapReadsTheVerifiedResultAndLeavesCurrentChatAndDraftUntouched() async throws {
		let config = URLSessionConfiguration.ephemeral
		config.protocolClasses = [SchedulePushHTTP.self]
		let session = URLSession(configuration: config)
		defer { session.invalidateAndCancel() }
		let api = FakeCloudAPI()
		api.schedulePushAPI = URLSessionCloudAPI(session: session)
		api.scheduleAPI = api.schedulePushAPI
		api.scheduleUnread = [AlertFixture.workspace: 1]
		api.workspaces = ["other", AlertFixture.workspace].map { CloudWorkspace(id: $0, name: $0, instructions: "", revision: 1, createdAt: 1, updatedAt: 2) }
		let settings = MemoryKeyValueStore(), secrets = MemoryKeyValueStore()
		let first = try await login(api, settings: settings, secrets: secrets)
		#expect(!first.schedulePush.wantsNotifications && api.schedulePushEvents.isEmpty)
		let route = try await optIn(first.schedulePush)
		let payload = AlertFixture.fields(route)
		let alert = try #require(CloudScheduleAlert(payload))
		let fresh = CloudChatModel(settings: settings, secrets: secrets, api: api)
		#expect(fresh.scheduleAction(alert) == .wait)
		fresh.start()
		try #require(await eventually { fresh.ready && fresh.supportsSchedulePush && !fresh.loadingConversations })
		#expect(fresh.scheduleAction(alert) == .open)
		await fresh.schedulePush.enable(restoring: true) { true } register: { fresh.schedulePush.receive("ab12", language: "zh") }
		try #require(await eventually { !fresh.schedulePush.busy })
		#expect(fresh.schedulePush.route == route && fresh.schedulePush.problem == nil)
		fresh.selectWorkspace("other")
		try #require(await eventually { !fresh.loadingConversations })
		fresh.setDraftText("Do not replace")
		let target = fresh.draftTarget
		let run = try await fresh.scheduleResult(alert)
		#expect(run.id == alert.runId && run.stdout == "current\n" && run.unread)
		try await fresh.markScheduleAlertRead(alert, run: run)
		#expect(fresh.scheduleUnread.isEmpty && fresh.draftTarget == target && fresh.draftText == "Do not replace")
		#expect(fresh.selectedWorkspaceId == "other" && fresh.messages.isEmpty)
		var other = payload
		other["runId"] = "crun_" + String(repeating: "e", count: 24)
		let missing = try #require(CloudScheduleAlert(other))
		await #expect(throws: CloudFileIssue.missing) { try await fresh.scheduleResult(missing) }
		await #expect(throws: CloudFileIssue.unavailable) { try await fresh.markScheduleAlertRead(missing, run: run) }
		let wrong = try #require(CloudScheduleAlert(AlertFixture.fields("sp_" + String(repeating: "0", count: 32))))
		#expect(fresh.scheduleAction(wrong) == .ignore)
		await fresh.schedulePush.disable()
		#expect(fresh.scheduleAction(alert) == .ignore && fresh.schedulePush.problem == nil)
		#expect(api.schedulePushEvents.last == "delete \(route)")
	}

	@Test func payloadAcceptsOnlyTheTypedScheduleFieldsNeverDesktopRoutes() throws {
		let payload = AlertFixture.fields("sp_" + String(repeating: "a", count: 32))
		#expect(CloudScheduleAlert(payload) != nil && RemotePush(payload) == nil)
		for (key, value) in [("kind", "completed"), ("route", "pr_" + String(repeating: "a", count: 32)),
		                     ("workspaceId", AlertFixture.workspace.uppercased()), ("scheduleId", AlertFixture.run),
		                     ("runId", AlertFixture.run + "/"), ("sessionId", "unexpected")] {
			var wrong = payload
			wrong[key] = value
			#expect(CloudScheduleAlert(wrong) == nil)
		}
	}

	@Test func newOptInRequiresSchedulesButCanAlwaysTurnOffAnExistingRegistration() async throws {
		let api = FakeCloudAPI()
		let model = try await login(api)
		let push = model.schedulePush
		let route = try await optIn(push)
		api.workspaceSchedules = false
		model.refreshConversations()
		try #require(await eventually { !model.loadingConversations && !model.supportsWorkspaceSchedules })
		#expect(push.visible && push.route == route)
		await push.disable()
		#expect(!push.visible)
		let events = api.schedulePushEvents
		await push.enable { Issue.record("Unexpected permission prompt"); return true } register: {}
		#expect(api.schedulePushEvents == events)
	}

	@Test func optInFailuresAndPermissionDenialLeaveNoRegistration() async throws {
		let api = FakeCloudAPI()
		let model = try await login(api)
		let push = model.schedulePush
		#expect(push.visible && model.supportsWorkspaceSchedules)
		var requested = false
		await push.enable(restoring: true) { requested = true; return true } register: {}
		#expect(!requested && api.schedulePushEvents.isEmpty)
		api.scheduleDelivery = false
		await push.enable { requested = true; return true } register: {}
		#expect(!requested && push.problem == L10n.SchedulePush.unavailable)
		api.scheduleDelivery = true
		await push.enable { false } register: { requested = true }
		#expect(!requested && push.problem == L10n.SchedulePush.permission)
		await push.enable { true } register: { push.registrationFailed() }
		#expect(push.problem == L10n.SchedulePush.failed)
		api.schedulePushFailure = CloudAPIError(statusCode: 409, code: 40907, message: "Limit")
		await push.enable { true } register: { push.receive("test", language: "en") }
		try #require(await eventually { !push.busy })
		#expect(push.route == nil && push.problem == L10n.SchedulePush.limit)
	}

	@Test func rotatingTokenKeepsTheRouteAndPairedDesktopCanStayOnIndependently() async throws {
		let api = FakeCloudAPI()
		let model = try await login(api)
		let desktop = "pr_" + String(repeating: "a", count: 32)
		try await model.enablePush(route: desktop, token: "desktop") {}
		let route = try await optIn(model.schedulePush)
		model.schedulePush.receive("rotated", language: "en")
		try #require(await eventually { !model.schedulePush.busy })
		#expect(model.schedulePush.route == route && api.schedulePushEvents.last == "put \(route) rotated en")
		api.workspaceSchedulePush = false
		model.refreshConversations()
		try #require(await eventually { !model.loadingConversations })
		#expect(!model.supportsSchedulePush && model.schedulePush.visible)
		await model.schedulePush.disable()
		#expect(!model.schedulePush.visible && model.pushRoute == desktop)
		let count = api.schedulePushEvents.count
		model.schedulePush.receive("ignored", language: "en")
		await model.schedulePush.enable { true } register: {}
		#expect(count == api.schedulePushEvents.count && !model.schedulePush.busy)
	}

	@Test func signOutWaitsForAnInFlightRegistrationBeforeDeletingIt() async throws {
		let api = FakeCloudAPI()
		let model = try await login(api)
		let push = model.schedulePush
		let route = try await optIn(push)
		var pending: CheckedContinuation<Void, Never>?
		api.beforeSchedulePushWrite = { await withCheckedContinuation { pending = $0 } }
		push.receive("second", language: "en")
		try #require(await eventually { pending != nil })
		let removing = Task { await push.disable() }
		try #require(await eventually { push.removalPending })
		model.signOut()
		#expect(!model.authenticated && !push.wantsNotifications && push.route == nil)
		#expect(!api.schedulePushEvents.contains("delete \(route)"))
		pending?.resume()
		await removing.value
		try #require(await eventually { !api.logoutServers.isEmpty })
		#expect(api.schedulePushEvents.last == "delete \(route)")
		#expect(!push.visible && !push.busy)
	}

	@Test func failedRemovalCanBeRetriedAndNeverReactivatesAfterSignOut() async throws {
		let api = FakeCloudAPI()
		let model = try await login(api)
		let route = try await optIn(model.schedulePush)
		api.schedulePushFailure = CloudAPIError(statusCode: 503, code: 50300, message: "Offline")
		await model.schedulePush.disable()
		#expect(model.schedulePush.problem == L10n.SchedulePush.removeFailed && model.schedulePush.removalPending)
		#expect(!model.schedulePush.wantsNotifications)
		await model.schedulePush.enable(restoring: true) { true } register: { Issue.record("Must not reactivate") }
		model.signOut()
		try #require(await eventually { !api.logoutServers.isEmpty })
		#expect(api.schedulePushEvents.filter { $0 == "delete \(route)" }.count == 2)
		#expect(model.error == L10n.SchedulePush.removeFailed && !model.authenticated && !model.schedulePush.visible)
	}

	@Test func restoringDifferentAccountDropsPreviousRoute() async throws {
		let api = FakeCloudAPI()
		let settings = MemoryKeyValueStore(), secrets = MemoryKeyValueStore()
		let original = try await login(api, settings: settings, secrets: secrets)
		let route = try await optIn(original.schedulePush)
		let alert = try #require(CloudScheduleAlert(AlertFixture.fields(route)))
		api.userId = 42
		let current = CloudChatModel(settings: settings, secrets: secrets, api: api)
		current.start()
		try #require(await eventually { current.ready && current.supportsSchedulePush })
		#expect(current.scheduleAction(alert) == .ignore && current.schedulePush.route == nil)
		await current.schedulePush.enable(restoring: true) { true } register: { Issue.record("Unexpected registration") }
	}

	@Test func revokedServerRouteDoesNotReregisterOrOpenThePreviousResult() async throws {
		let api = FakeCloudAPI()
		let model = try await login(api)
		let route = try await optIn(model.schedulePush)
		let alert = try #require(CloudScheduleAlert(AlertFixture.fields(route)))
		await #expect(throws: CloudFileIssue.unavailable) { try await model.scheduleResult(alert) }
		await model.schedulePush.enable(restoring: true) {
			Issue.record("Revoked route prompted for permission")
			return true
		} register: { Issue.record("Revoked route requested APNs registration") }
		#expect(model.schedulePush.problem == L10n.SchedulePush.removed)
		#expect(!model.schedulePush.wantsNotifications && model.scheduleAction(alert) == .ignore)
		#expect(api.schedulePushEvents.filter { $0.hasPrefix("put ") }.count == 1)
	}
}

