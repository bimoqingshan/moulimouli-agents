import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	func pairedWorkspace(_ desktop: FakeDesktop, cached: [JSONValue] = []) async throws -> (AppModel, RemoteConnection) {
		let platform = AppPlatform.memory(createTransport: desktop.createTransport)
		platform.cache.saveSessions(desktop.identityKey, RemoteAPI.readSessionSummaries(["sessions": .array(cached)]))
		let model = AppModel(platform: platform)
		model.start()
		let invite = PairingURI.build(RemotePairingInvite(pairingId: "pair-1234567890abcdef", mobileSecret: "secret-1234567890abcdef", desktopIdentityKey: desktop.identityKey, desktopName: "MacBook Pro", lanEndpoints: ["192.168.1.20:43117"]))
		#expect(await model.pairWithCode(invite))
		#expect(await eventually { model.online && model.sessionsLoaded && !model.projects.isEmpty })
		let connection = try #require(desktop.onlineAcceptor())
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "lanEndpoints": [], "relayEnabled": false, "runningSessionCount": 0, "activity": true, "memory": true, "automations": true, "workspaceAdmin": true])
		#expect(await eventually { model.link.desktop?.activity == true })
		return (model, connection)
	}

	@Test func distinguishesOlderDesktopsFromDisabledAndInvalidTaskPolicies() throws {
		let old = try #require(RemoteAPI.readAutomationTask(["id": "a", "name": "Report"]))
		#expect(old.policy == nil)
		func read(_ policy: JSONValue) -> RemoteAutomationTask? {
			RemoteAPI.readAutomationTask(["id": "a", "name": "Report", "policy": policy])
		}
		let off = try #require(read(["notifyClaw": false])?.policy)
		#expect(!off.notifyClaw && off.precheckTimeoutSeconds == nil && off.webhooks == nil)
		let max = try #require(read([
			"notifyClaw": false, "precheckTimeoutSeconds": 3600, "webhooks": ["count": 1, "when": "always"]
		])?.policy)
		#expect(max.precheckTimeoutSeconds == 3600 && max.webhooks?.when == .always)
		let invalid: [JSONValue] = [
			.null, [:], ["notifyClaw": "true"], ["notifyClaw": false, "precheckTimeoutSeconds": 0],
			["notifyClaw": true, "precheckTimeoutSeconds": 1.5], ["notifyClaw": false, "precheckTimeoutSeconds": 3601],
			["notifyClaw": false, "webhooks": .null], ["notifyClaw": true, "webhooks": ["count": 0, "when": "success"]],
			["notifyClaw": false, "webhooks": ["count": 1, "when": "skipped"]]
		]
		for policy in invalid { #expect(read(policy) == nil) }
	}

	@Test func pagesPastTheFirstListAndKeepsOlderChatsAcrossLiveUpdates() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let first: JSONValue = ["id": "first", "projectCwd": "/conv"]
		let second: JSONValue = ["id": "second", "projectCwd": "/conv"]
		let third: JSONValue = ["id": "third", "projectCwd": "/conv"]
		var pages: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			guard request.method == .sessionList else { fallback?(connection, request); return }
			pages.append(request)
			let more = request.payload?["before"]?.stringValue == "second"
			let rows = more ? [second, third] : [first, second]
			try? connection.respond(requestId: request.requestId, success: true, payload: ["sessions": .array(rows), "hasMore": .bool(!more)])
		}
		let (model, connection) = try await pairedWorkspace(desktop, cached: [["id": "stale", "projectCwd": "/conv"]])
		defer { model.unpair() }
		#expect(model.sessions.map(\.id) == ["first", "second"])
		#expect(pages.first?.payload?["limit"]?.numberValue == 80)
		#expect(model.hasMoreSessions)
		await model.loadMoreSessions()
		#expect(model.sessions.map(\.id) == ["first", "second", "third"])
		#expect(!model.hasMoreSessions)
		await model.openSession("third")
		try connection.emitEvent(.sessionList, payload: ["sessions": [["id": "new", "projectCwd": "/conv"], first], "hasMore": true])
		#expect(await eventually { model.sessions.first?.id == "new" })
		#expect(model.sessions.map(\.id) == ["new", "first", "second", "third"])
		#expect(!model.hasMoreSessions)
		try connection.emitEvent(.sessionList, payload: ["sessions": [first]])
		#expect(await eventually { model.sessions.map(\.id) == ["first"] })
		await model.loadMoreSessions()
		#expect(pages.count == 2, "An old desktop does not advertise pagination.")
	}

	@Test func pullingToRefreshReconcilesOlderSessionsArchivedOrDeletedOnOtherDevices() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var older = ["archive", "delete", "remote", "keep"]
		desktop.onRequest = { connection, request in
			switch request.method {
			case .sessionList:
				let first = request.payload?["before"] == nil
				let rows: [JSONValue] = (first ? ["head"] : older).map { ["id": .string($0), "projectCwd": "/conv"] }
				try? connection.respond(requestId: request.requestId, success: true, payload: ["sessions": .array(rows), "hasMore": .bool(first)])
			case .sessionArchive, .sessionDelete:
				older.removeAll { $0 == request.sessionId }
				try? connection.respond(requestId: request.requestId, success: true, payload: [:])
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.loadMoreSessions()
		#expect(model.sessions.map(\.id) == ["head", "archive", "delete", "remote", "keep"])
		#expect(await model.archiveSession("archive", archived: true))
		#expect(await model.deleteSession("delete"))
		#expect(model.sessions.map(\.id) == ["head", "remote", "keep"])
		older.removeAll { $0 == "remote" }
		try connection.emitEvent(.sessionList, payload: ["sessions": [["id": "new", "projectCwd": "/conv"]], "hasMore": true])
		#expect(await eventually { model.sessions.map(\.id) == ["new", "head", "remote", "keep"] })
		await model.refreshSessions(reloadOlder: true)
		#expect(model.sessions.map(\.id) == ["head", "keep"])
		#expect(!model.hasMoreSessions)
	}

	@Test func pendingPlanCanBeReviewedAndClearsAfterApproval() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var review: RemoteRequest?
		desktop.onRequest = { connection, request in
			switch request.method {
			case .sessionActivity:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["plan": ["content": "Review", "pendingRequestId": "p1"]])
			case .sessionPlanRespond:
				review = request
				try? connection.respond(requestId: request.requestId, success: true, payload: ["responded": true])
				_ = try? connection.emitEvent(.sessionState, payload: ["status": "running"], sessionId: "s1")
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.openSession("s1")
		let before = model.sessions
		try connection.emitEvent(.sessionState, payload: ["status": "waiting_input", "pendingPlanReview": true], sessionId: "s1")
		#expect(await eventually { model.session("s1")?.pendingPlanReview == true })
		#expect(model.transcript("s1").sessionState.pendingPlanReview == true)
		var watch = SessionWatch()
		#expect(watch.update(from: before, to: model.sessions).first?.kind == .planReview)
		#expect(watch.update(from: model.sessions, to: model.sessions).isEmpty)
		let activity = await model.fetchSessionActivity("s1")
		let pending = try #require(activity.plan?.pendingRequestId)
		#expect(await model.respondToPlanReview(sessionId: "s1", requestId: pending, decision: "approve"))
		#expect(review?.payload?["requestId"]?.stringValue == "p1")
		#expect(await eventually { model.session("s1")?.pendingPlanReview != true })
		#expect(model.transcript("s1").sessionState.pendingPlanReview != true)
	}

	@Test func onlyOneReviewCanBeInFlightAndUnpairingInvalidatesIt() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var submissions: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			guard request.method == .sessionPlanRespond else { fallback?(connection, request); return }
			submissions.append(request)
		}
		let (model, _) = try await pairedWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		let first = Task { await model.respondToPlanReview(sessionId: "s1", requestId: "p1", decision: "revise", feedback: "More detail") }
		#expect(await eventually { !submissions.isEmpty })
		#expect(await !model.respondToPlanReview(sessionId: "s1", requestId: "p1", decision: "approve"))
		#expect(submissions.count == 1)
		#expect(submissions.first?.payload?["feedback"]?.stringValue == "More detail")
		model.unpair()
		#expect(await !first.value)
		#expect(model.lastError == nil)
	}

	@Test func changingMemoryProjectIgnoresALateReadAndRejectsWrongDestination() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var delayed: String?
		var writes: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			switch request.method {
			case .memoryRead where request.payload?["cwd"]?.stringValue == "/a":
				delayed = request.requestId
			case .memoryRead:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["user": ["content": "me"], "project": ["content": "project B"]])
			case .memoryWrite:
				writes.append(request)
				if writes.count > 1 { return }
				try? connection.respond(requestId: request.requestId, success: true, payload: ["saved": true])
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let previous = Task { await model.loadMemory(cwd: "/a") }
		#expect(await eventually { delayed != nil })
		await model.loadMemory(cwd: "/b")
		try connection.respond(requestId: #require(delayed), success: true, payload: ["user": ["content": "me"], "project": ["content": "project A"]])
		await previous.value
		#expect(model.memory?.project?.content == "project B")
		#expect(!model.loadingMemory)
		#expect(await !model.saveMemory(scope: "project", content: "edit", cwd: "/a"))
		#expect(await !model.saveMemory(scope: "project", content: "edit"))
		#expect(await model.saveMemory(scope: "project", content: "edit", cwd: "/b"))
		#expect(writes.count == 1)
		#expect(writes.first?.payload?["cwd"]?.stringValue == "/b")
		let save = Task { await model.saveMemory(scope: "project", content: "late", cwd: "/b") }
		#expect(await eventually { writes.count == 2 })
		await model.loadMemory()
		try connection.respond(requestId: #require(writes.last?.requestId), success: true, payload: ["saved": true])
		#expect(await !save.value)
		#expect(model.memoryProjectCwd == nil)
		#expect(model.memory?.user.content == "me")
		#expect(model.memory?.project?.content != "late")
	}

	@Test func retargetsOnlyWithAnEligibleSessionAndVerifiesTheCommittedTarget() async throws {
		let desktop = scriptedDesktop(moreSessions: [
			["id": "docs", "projectCwd": "/code/astravia", "canBindAutomation": true],
		])
		let fallback = desktop.onRequest
		var submissions: [RemoteRequest] = []
		var answer: JSONValue = ["conflict": true]
		desktop.onRequest = { server, request in
			guard request.method == .automationRetarget || request.method == .automationUpdate else { fallback?(server, request); return }
			submissions.append(request)
			try? server.respond(requestId: request.requestId, success: true, payload: answer)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let task = RemoteAutomationTask(id: "job", name: "Check", scheduleKind: "daily", projectCwd: "/conv", updatedAt: 9,
		                                targetMode: "new-session", agentProfileId: "writer")
		var draft = RemoteAutomationCreateRequest(name: "Daily", prompt: "Update", projectCwd: "/code/astravia", boundSessionId: "docs", retarget: true)
		#expect(await !model.createAutomation(draft))
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationManagement": true, "automationBinding": true])
		try #require(await eventually { model.link.desktop?.automationManagement == true })
		#expect(await model.updateAutomation(task, with: draft) == .failed)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationManagement": true, "automationBinding": true, "automationRetarget": true])
		try #require(await eventually { model.link.desktop?.automationRetarget == true })
		draft.boundSessionId = "gone"
		#expect(await model.updateAutomation(task, with: draft) == .failed)
		#expect(submissions.isEmpty)
		draft.boundSessionId = "docs"
		#expect(await model.updateAutomation(task, with: draft) == .conflict)
		let sent = try #require(submissions.first)
		#expect(sent.method == .automationRetarget && sent.sessionId == "docs")
		#expect(sent.payload?["updatedAt"] == 9 && sent.payload?["target"] == "existing")
		#expect(sent.payload?["agentProfileId"] == nil && sent.payload?["sessionPath"] == nil)
		answer = ["task": ["id": "job", "name": "Daily", "updatedAt": 10, "targetMode": "same-session", "boundSessionId": "wrong", "projectCwd": "/code/astravia", "agentProfileId": "writer"]]
		#expect(await model.updateAutomation(task, with: draft) == .failed)
		answer = ["task": ["id": "job", "name": "Daily", "updatedAt": 10, "targetMode": "same-session", "boundSessionId": "docs", "projectCwd": "/code/astravia", "agentProfileId": "writer"]]
		#expect(await model.updateAutomation(task, with: draft) == .saved)
	}

	@Test func anEventDuringPaginationReloadsThroughTheNewOldestRow() async throws {
		let history = AutomationHistoryList()
		let first = try #require(RemoteAPI.readAutomationHistory([
			"records": [["id": "begin", "startedAt": 2, "status": "running"]], "hasMore": true,
		]))
		let older = try #require(RemoteAPI.readAutomationHistory([
			"records": [["id": "old", "startedAt": 1, "status": "success"]], "hasMore": false,
		]))
		let latest = try #require(RemoteAPI.readAutomationHistory([
			"records": [["id": "begin", "startedAt": 2, "status": "success", "preview": "Ready"]], "hasMore": true,
		]))
		await history.load { _ in first }
		var cursors: [String?] = []
		await history.load(older: true) { before in
			cursors.append(before)
			if cursors.count == 1 {
				await history.load { _ in Issue.record("A refresh must wait for pagination"); return nil }
			}
			return before == nil ? latest : older
		}
		#expect(cursors == ["begin", nil, "begin"])
		#expect(history.records.map(\.id) == ["begin", "old"])
		#expect(history.records.first?.preview == "Ready")
		#expect(!history.loading && !history.failed)
	}

	@Test func countsDownThroughDesktopMinuteHourAndDayBoundaries() {
		#expect(AutomationCountdown(remaining: -1) == nil)
		#expect(AutomationCountdown(remaining: 0) == nil)
		#expect(AutomationCountdown(remaining: 0.001) == .minutes(1))
		#expect(AutomationCountdown(remaining: 89.999) == .minutes(1))
		#expect(AutomationCountdown(remaining: 90) == .minutes(2))
		#expect(AutomationCountdown(remaining: 3569.999) == .minutes(59))
		#expect(AutomationCountdown(remaining: 3570) == .hours(1))
		#expect(AutomationCountdown(remaining: 5370) == .hours(2))
		#expect(AutomationCountdown(remaining: 170969.999) == .hours(47))
		#expect(AutomationCountdown(remaining: 170970) == .days(2))
		#expect(AutomationCountdown(remaining: 214170) == .days(3))
		let start = Date(timeIntervalSince1970: 1_735_691_400)
		let end = start.addingTimeInterval(125)
		let ticks = AutomationCountdown.ticks(from: start, through: end)
		#expect(Array(ticks) == [start, start.addingTimeInterval(60), start.addingTimeInterval(120), end])
		#expect(ticks.map { AutomationCountdown(remaining: end.timeIntervalSince($0)) } == [.minutes(2), .minutes(1), .minutes(1), nil])
	}

	@Test func showsReportedRunTimesAndDropsTheNextTimeWhenThePlanStops() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var task: JSONValue = [
			"id": "a", "name": "Digest", "enabled": true,
			"lastRunAt": 1_735_689_600_000, "nextRunAt": 1_735_693_200_000
		]
		desktop.onRequest = { server, request in
			guard request.method == .automationList else { fallback?(server, request); return }
			try? server.respond(requestId: request.requestId, success: true, payload: ["tasks": [task]])
		}
		let (model, _) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let now = Date(timeIntervalSince1970: 1_735_691_400)
		await model.refreshAutomations()
		var row = try #require(model.automations.first)
		#expect(row.lastRunDate == Date(timeIntervalSince1970: 1_735_689_600))
		#expect(row.upcomingRun(after: now) == Date(timeIntervalSince1970: 1_735_693_200))
		let next = try #require(row.upcomingRun(after: now))
		#expect(AutomationCountdown(remaining: next.timeIntervalSince(now)) == .minutes(30))
		#expect(row.upcomingRun(after: Date(timeIntervalSince1970: 1_735_693_200)) == nil)
		row.suspendedReason = "session-deleted"
		#expect(row.upcomingRun(after: now) == nil)
		task = [
			"id": "a", "name": "Digest", "enabled": false, "scheduleKind": "once",
			"lastRunAt": 1_735_689_600_000, "nextRunAt": 1_735_693_200_000
		]
		await model.refreshAutomations()
		let completed = try #require(model.automations.first)
		#expect(completed.lastRunDate == row.lastRunDate && completed.upcomingRun(after: now) == nil)
		task = ["id": "a", "name": "Digest", "enabled": true]
		await model.refreshAutomations()
		let old = try #require(model.automations.first)
		#expect(old.lastRunDate == nil && old.upcomingRun(after: now) == nil)
	}

	@Test func scopesTasksByDirectoryAndPrefillsTheRightCreationTarget() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let rows: JSONValue = [
			["id": "a", "name": "Daily", "prompt": "Review", "projectCwd": "/a", "projectName": "Docs", "enabled": true],
			["id": "b", "name": "Daily", "prompt": "Review", "projectCwd": "/b", "projectName": "Docs", "enabled": true],
			["id": "c", "name": "Chat", "projectCwd": "/conv"],
			["id": "lost", "name": "Lost", "projectCwd": "/gone", "suspendedReason": "project-removed"],
		]
		desktop.onRequest = { server, request in
			switch request.method {
			case .projectList:
				try? server.respond(requestId: request.requestId, success: true, payload: ["projects": [
					["cwd": "/conv", "name": "Conversation", "kind": "conversation", "sessionCount": 0],
					["cwd": "/a", "name": "Docs", "kind": "project", "sessionCount": 0],
					["cwd": "/b", "name": "Docs", "kind": "project", "sessionCount": 0],
				]])
			case .automationList:
				try? server.respond(requestId: request.requestId, success: true, payload: ["tasks": rows])
			default: fallback?(server, request)
			}
		}
		let (model, _) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.refreshAutomations()
		let options = AutomationProjectScope.choices(projects: model.projects, tasks: model.automations)
		#expect(options.map(\.cwd) == ["/conv", "/a", "/b", "/gone"])
		let docs = try #require(options.first { $0.cwd == "/b" })
		let chat = try #require(options.first { $0.isConversation })
		#expect(docs.creationCwd == "/b" && chat.creationCwd == nil)
		#expect(AutomationListFilter.enabled.matching(model.automations, query: "Review", projectCwd: docs.cwd).map(\.id) == ["b"])
		#expect(AutomationListFilter.paused.matching(model.automations, query: "", projectCwd: docs.cwd).isEmpty)
		#expect(AutomationListFilter.all.matching(model.automations, query: "", projectCwd: chat.cwd).map(\.id) == ["c"])
		#expect(AutomationListFilter.paused.matching(model.automations, query: "", projectCwd: "/gone").map(\.id) == ["lost"])
		#expect(AutomationListFilter.all.matching(model.automations, query: "").count == 4)
	}

	@Test func invalidCreationTimesDoNotHideTasksOrTurnEditsIntoNewTasks() throws {
		let invalid: [JSONValue] = [.null, "20", -1, 1.5, 9_000_000_000_000_000]
		for time in invalid {
			let task = try #require(RemoteAPI.readAutomationTask(["id": "t", "name": "Report", "createdAt": time, "updatedAt": 80]))
			#expect(task.createdAt == nil && task.updatedAt == 80)
		}
	}

	@Test func refreshedTasksStayNewestFirstWithoutReorderingProjectHighlights() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let old: JSONValue = ["id": "old", "name": "Report", "projectCwd": "/a", "createdAt": 10, "updatedAt": 90, "enabled": true]
		let new: JSONValue = ["id": "new", "name": "Report", "projectCwd": "/a", "createdAt": 40, "enabled": true]
		let tied: JSONValue = ["id": "tied", "name": "Other", "projectCwd": "/a", "createdAt": 40, "enabled": true]
		let elsewhere: JSONValue = ["id": "elsewhere", "name": "Report", "projectCwd": "/b", "createdAt": 50]
		var rows: JSONValue = [old]
		desktop.onRequest = { server, request in
			guard request.method == .automationList else { fallback?(server, request); return }
			try? server.respond(requestId: request.requestId, success: true, payload: ["tasks": rows])
		}
		let (model, _) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.refreshAutomations()
		#expect(model.automations.map(\.id) == ["old"])
		rows = [old, new, elsewhere, tied]
		await model.refreshAutomations()
		#expect(AutomationListFilter.all.matching(model.automations, query: "").map(\.id) == ["elsewhere", "new", "tied", "old"])
		#expect(AutomationListFilter.enabled.matching(model.automations, query: "report", projectCwd: "/a").map(\.id) == ["new", "old"])
		let scope = AutomationProjectScope(cwd: "/a", name: "Docs", isConversation: false)
		#expect(scope.overview(of: model.automations).featured.map(\.id) == ["old", "new", "tied"])
		rows = [["id": "z", "name": "Old"], ["id": "a", "name": "Edited", "updatedAt": 90]]
		await model.refreshAutomations()
		#expect(AutomationListFilter.all.matching(model.automations, query: "").map(\.id) == ["z", "a"])
	}

	@Test func projectOverviewUsesExactDirectoriesAndDistinguishesARefreshFailureFromNoTasks() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var reply: JSONValue = ["tasks": [
			["id": "1", "name": "Running", "projectCwd": "/a", "enabled": false, "running": true],
			["id": "2", "name": "Paused", "projectCwd": "/a", "lastStatus": "failed"],
			["id": "3", "name": "Enabled", "projectCwd": "/a", "enabled": true],
			["id": "4", "name": "Nested", "projectCwd": "/a/docs", "enabled": true],
		]]
		desktop.onRequest = { server, request in
			guard request.method == .automationList else { fallback?(server, request); return }
			try? server.respond(requestId: request.requestId, success: true, payload: reply)
		}
		let (model, _) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.refreshAutomations()
		let project = try #require(AutomationProjectScope.choices(projects: model.projects, tasks: model.automations).first { $0.cwd == "/a" })
		let summary = project.overview(of: model.automations)
		#expect(summary.total == 3 && summary.enabled == 1)
		#expect(summary.running == 1 && summary.incomplete == 1)
		#expect(summary.featured.map(\.id) == ["1", "3", "2"])
		reply = ["tasks": false]
		await model.refreshAutomations()
		#expect(model.automationLoad == .failed)
		#expect(project.overview(of: model.automations) == summary)
		reply = ["tasks": []]
		await model.refreshAutomations()
		#expect(model.automationLoad == .ready)
		#expect(project.overview(of: model.automations).total == 0)
		#expect(project.creationCwd == "/a")
	}

	@Test func projectShowsFivePrioritizedTasksAndKeepsTheExactSelectionAcrossChanges() throws {
		let project = AutomationProjectScope(cwd: "/docs", name: "Docs", isConversation: false)
		func task(_ id: String, _ last: Double?, enabled: Bool = true, running: Bool = false, cwd: String = "/docs") -> RemoteAutomationTask {
			RemoteAutomationTask(id: id, name: "Review", enabled: enabled, projectCwd: cwd, running: running, lastRunAt: last)
		}
		var tasks = [
			task("paused", 999, enabled: false), task("never", nil), task("tie-a", 40), task("other", 900, running: true, cwd: "/docs/a"),
			task("manual", 80, enabled: false, running: true), task("tie-b", 40), task("scheduled", 10, running: true),
			task("latest", 55),
		]
		let summary = project.overview(of: tasks)
		#expect(summary.total == 7)
		#expect(summary.featured.map(\.id) == ["scheduled", "manual", "latest", "tie-a", "tie-b"])
		let selected = try #require(summary.featured.last)
		tasks.append(task("new", 200))
		#expect(!project.overview(of: tasks).featured.contains(selected))
		#expect(project.task(id: selected.id, in: tasks) == selected)
		tasks = tasks.filter { $0.id != selected.id }
		tasks.append(task("tie-b", 100, cwd: "/docs/a"))
		#expect(project.task(id: selected.id, in: tasks) == nil)
	}

	@Test func searchesTaskNamesAndInstructionsWithDesktopStatusRules() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let rows: JSONValue = [
			["id": "live", "name": "Daily", "prompt": "Write the report", "enabled": false, "running": true],
			["id": "paused", "name": "Report archive", "enabled": false],
			["id": "lost", "name": "Notes", "enabled": false, "scheduleKind": "once", "lastRunAt": 9, "suspendedReason": "project-removed"],
			["id": "done", "name": "Report", "scheduleKind": "once", "lastRunAt": 0, "enabled": false],
			["id": "on", "name": "Check", "prompt": "More notes", "enabled": true],
		]
		desktop.onRequest = { server, request in
			guard request.method == .automationList else { fallback?(server, request); return }
			try? server.respond(requestId: request.requestId, success: true, payload: ["tasks": rows])
		}
		let (model, _) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.refreshAutomations()
		func ids(_ filter: AutomationListFilter, _ query: String = "") -> [String] {
			filter.matching(model.automations, query: query).map(\.id)
		}
		#expect(ids(.all, "  RePORT ") == ["live", "paused", "done"])
		#expect(ids(.enabled, "report") == ["live"])
		#expect(ids(.paused) == ["paused", "lost"])
		#expect(ids(.done) == ["done"])
		#expect(ids(.enabled) == ["live", "on"])
		#expect(ids(.done, "missing").isEmpty)
		#expect(ids(.all, "  ") == model.automations.map(\.id))
	}

	@Test func readsOnlyTheSelectedProjectsHistoryAndRefreshesTiedRunsAcrossPages() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [JSONValue] = []
		var inserted = false
		desktop.onRequest = { server, request in
			guard request.method == .automationProjectHistory else { fallback?(server, request); return }
			let payload = request.payload ?? .null
			requests.append(payload)
			var ids = ["alpha", "beta"]
			if inserted { ids.insert("latest", at: 0) }
			let index = payload["before"]?.stringValue.flatMap { ids.firstIndex(of: $0) }.map { $0 + 1 } ?? 0
			let records: [JSONValue] = ids.dropFirst(index).prefix(1).map { id in
				["id": .string(id), "taskName": .string(id), "startedAt": 1000, "status": "success"]
			}
			try? server.respond(requestId: request.requestId, success: true, payload: [
				"records": .array(records), "hasMore": .bool(index + 1 < ids.count)
			])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let source = AutomationHistorySource.project("/conv")
		#expect(await model.automationHistory(source) == nil)
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: [
			"deviceName": "Mac", "automations": true, "automationProjectHistory": true
		])
		#expect(await eventually { model.link.desktop?.automationProjectHistory == true })
		let list = AutomationHistoryList()
		func load(_ before: String?) async -> RemoteAutomationHistory? { await model.automationHistory(source, before: before) }
		await list.load(using: load)
		#expect(list.hasMore && list.records.first?.taskName == "alpha")
		await list.load(older: true, using: load)
		#expect(requests == [["projectCwd": "/conv"], ["projectCwd": "/conv", "before": "alpha"]])
		#expect(list.records.map(\.taskName) == ["alpha", "beta"])
		inserted = true
		await list.load(using: load)
		#expect(list.records.map(\.taskName) == ["latest", "alpha", "beta"])
		#expect(!list.hasMore && !list.failed)
		let malformed: JSONValue = ["records": [["id": "run", "status": "success", "startedAt": 10]], "hasMore": false]
		#expect(RemoteAPI.readAutomationHistory(malformed, project: true) == nil)
		#expect(RemoteAPI.readAutomationHistory(malformed)?.records.first?.id == "run")
	}

	@Test func subscribesToTaskChangesOnSupportedDesktopsAndRefreshesTheLoadedHistory() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var watches: [JSONValue] = []
		var finished = false
		var failOlder = false
		desktop.onRequest = { server, request in
			switch request.method {
			case .automationList:
				watches.append(request.payload ?? .null)
				let task: JSONValue = ["id": "report", "name": "Review", "running": .bool(!finished)]
				try? server.respond(requestId: request.requestId, success: true, payload: ["tasks": [task]])
			case .automationHistory:
				let before = request.payload?["before"]?.stringValue
				let result: JSONValue
				if before == nil && finished {
					result = ["records": [["id": "next", "status": "success", "startedAt": 3]], "hasMore": true]
				} else if before == "run" {
					result = failOlder ? .null : ["records": [["id": "old", "status": "success", "startedAt": 1]], "hasMore": false]
				} else {
					let status: JSONValue = finished ? "success" : "running"
					result = ["records": [["id": "run", "status": status, "startedAt": 2]], "hasMore": true]
				}
				try? server.respond(requestId: request.requestId, success: true, payload: result)
			default: fallback?(server, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.refreshAutomations()
		#expect(watches == [.null])
		let modern: JSONValue = ["deviceName": "Mac", "automations": true, "automationManagement": true, "automationEvents": true]
		try connection.emitEvent(.deviceStatus, payload: modern)
		try #require(await eventually { model.link.desktop?.automationEvents == true })
		await model.refreshAutomations()
		#expect(watches.last == ["watch": true])
		#expect(model.automations.first?.running == true)
		let history = AutomationHistoryList()
		func read(_ before: String?) async -> RemoteAutomationHistory? {
			await model.automationHistory("report", before: before)
		}
		await history.load(using: read)
		await history.load(older: true, using: read)
		#expect(history.records.map(\.id) == ["run", "old"])
		let baseline = model.automationChanges
		finished = true
		try connection.emitEvent(.automationChanged)
		try #require(await eventually { model.automationChanges > baseline })
		await model.refreshAutomations()
		#expect(model.automations.first?.running == false)
		failOlder = true
		await history.load(using: read)
		#expect(history.failed && history.records.map(\.id) == ["run", "old"])
		failOlder = false
		await history.load(using: read)
		#expect(history.records.map(\.id) == ["next", "run", "old"])
		#expect(history.records[1].status == "success")
		#expect(!history.failed && !history.hasMore)
		let changes = model.automationChanges
		try connection.emitEvent(.deviceStatus, payload: modern)
		#expect(await eventually { model.automationChanges > changes })
	}

	@Test func opensAnOlderAutomationChatWithoutMovingTheSessionPage() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var receipt: JSONValue = .null
		var requests: [JSONValue] = []
		desktop.onRequest = { server, request in
			if request.method == .automationBind {
				#expect(request.sessionId == "old")
				#expect(request.payload?["projectCwd"] == "/conv")
				try? server.respond(requestId: request.requestId, success: true, payload: ["task": [
					"id": "next", "name": "Earlier report", "projectCwd": "/conv", "enabled": false,
					"targetMode": "same-session", "boundSessionId": "old"
				]])
				return
			}
			guard request.method == .automationLatest else { fallback?(server, request); return }
			requests.append(request.payload ?? .null)
			try? server.respond(requestId: request.requestId, success: true, payload: ["session": receipt])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let task = RemoteAutomationTask(id: "report", name: "Daily", lastRunAt: 100, targetMode: "new-session")
		#expect(await model.latestAutomationSession(task) == .failed)
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationLatest": true, "automationBinding": true])
		try #require(await eventually { model.link.desktop?.automationLatest == true })
		#expect(await model.latestAutomationSession(task) == .unavailable)
		receipt = ["id": "old", "projectCwd": "/conv", "worktree": ["removed": true]]
		#expect(await model.latestAutomationSession(task) == .unavailable)
		receipt = ["title": "No ID"]
		#expect(await model.latestAutomationSession(task) == .failed)
		let bound = RemoteAutomationTask(id: "fixed", name: "Daily", targetMode: "same-session", boundSessionId: "other")
		receipt = ["id": "old", "projectCwd": "/conv", "title": "Earlier report", "canBindAutomation": true]
		#expect(await model.latestAutomationSession(bound) == .unavailable)
		let page = model.sessions.map(\.id)
		#expect(await model.latestAutomationSession(task) == .available("old"))
		#expect(requests.last == ["id": "report"])
		#expect(model.session("old")?.title == "Earlier report")
		#expect(model.sessions.map(\.id) == page)
		await model.openSession("old")
		#expect(model.transcript("old").loaded)
		let chat = try #require(model.session("old"))
		#expect(model.canSchedule(in: chat))
		let draft = RemoteAutomationCreateRequest(
			name: chat.title, prompt: "Review", projectCwd: chat.projectCwd, enabled: false, boundSessionId: chat.id
		)
		#expect(await model.createAutomation(draft))
		#expect(model.automations.first?.boundSessionId == chat.id)
		#expect(model.sessions.map(\.id) == page)
	}

	@Test func createsADedicatedTaskOnlyWithSupportAndAMatchingUnboundReceipt() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var writes: [RemoteRequest] = []
		var response: JSONValue = ["id": "own", "name": "Check", "projectCwd": "/code/astravia", "targetMode": "new-session"]
		desktop.onRequest = { server, request in
			guard request.method == .automationDedicate || request.method == .automationCreate || request.method == .automationBind else {
				fallback?(server, request)
				return
			}
			writes.append(request)
			try? server.respond(requestId: request.requestId, success: true, payload: ["task": response])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		var draft = RemoteAutomationCreateRequest(name: "Check", prompt: "Report", projectCwd: "/code/astravia", dedicated: true)
		#expect(await !model.createAutomation(draft))
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationDedicated": true])
		try #require(await eventually { model.link.desktop?.automationDedicated == true })
		draft.boundSessionId = "docs"
		#expect(await !model.createAutomation(draft))
		#expect(writes.isEmpty)
		draft.boundSessionId = nil
		#expect(await !model.createAutomation(draft))
		response = ["id": "own", "name": "Check", "projectCwd": "/code/astravia", "targetMode": "same-session", "boundSessionId": "other"]
		#expect(await !model.createAutomation(draft))
		response = ["id": "own", "name": "Check", "projectCwd": "/other", "targetMode": "same-session"]
		#expect(await !model.createAutomation(draft))
		#expect(!model.automations.contains { $0.id == "own" })
		response = ["id": "own", "name": "Check", "projectCwd": "/code/astravia", "targetMode": "same-session", "updatedAt": 2]
		#expect(await model.createAutomation(draft))
		let pending = try #require(model.automations.first)
		#expect(pending.id == "own" && pending.awaitingSession)
		#expect(!draft.isValid(projects: model.projects, editing: pending))
		#expect(writes.count == 4)
		#expect(writes.allSatisfy { $0.method == .automationDedicate && $0.sessionId == nil && $0.payload?["sessionPath"] == nil && $0.payload?["dedicated"] == nil })
	}

	@Test func bindsOnlyAnEligibleChatAndRequiresAReceiptForTheSameTarget() async throws {
		let desktop = scriptedDesktop(moreSessions: [
			["id": "docs", "projectCwd": "/code/astravia", "canBindAutomation": true],
			["id": "gone", "projectCwd": "/code/astravia", "canBindAutomation": true, "worktree": ["removed": true]]
		])
		let fallback = desktop.onRequest
		var bound: [RemoteRequest] = []
		var receipt = "other"
		desktop.onRequest = { server, req in
			if req.method == .automationCreate { Issue.record("Must not fall back to a new session") }
			guard req.method == .automationBind else { fallback?(server, req); return }
			bound.append(req)
			try? server.respond(requestId: req.requestId, success: true, payload: ["task": [
				"id": "job", "name": "Review", "projectCwd": "/code/astravia", "updatedAt": 2,
				"targetMode": "same-session", "boundSessionId": .string(receipt)
			]])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let docs = try #require(model.session("docs"))
		#expect(!model.canSchedule(in: docs))
		var draft = RemoteAutomationCreateRequest(name: "Review", prompt: "Update", projectCwd: docs.projectCwd, boundSessionId: docs.id)
		#expect(await !model.createAutomation(draft))
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationBinding": true])
		try #require(await eventually { model.link.desktop?.automationBinding == true })
		#expect(model.canSchedule(in: docs))
		let gone = try #require(model.session("gone"))
		#expect(!model.canSchedule(in: gone))
		var removedProject = docs
		removedProject.projectCwd = "/removed"
		#expect(!model.canSchedule(in: removedProject))
		draft.boundSessionId = "gone"
		#expect(await !model.createAutomation(draft))
		draft.projectCwd = "/conv"
		draft.boundSessionId = "s1"
		#expect(await !model.createAutomation(draft))
		draft.boundSessionId = "docs"
		#expect(await !model.createAutomation(draft))
		#expect(bound.isEmpty)
		draft.projectCwd = "/code/astravia"
		#expect(await !model.createAutomation(draft))
		#expect(!model.automations.contains { $0.id == "job" })
		receipt = "docs"
		#expect(await model.createAutomation(draft))
		let created = try #require(model.automations.first)
		#expect(created.boundSessionId == "docs")
		#expect(bound.last?.sessionId == "docs" && bound.last?.payload?["sessionPath"] == nil)
		#expect(draft.updatePayload(created, projects: model.projects) == nil)
	}

	@Test func createsPausedInOneRequestAndOnlyEnablesTheReviewedTask() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var state: JSONValue?
		var replyID = "quiet"
		var writes: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			switch request.method {
			case .automationCreate, .automationToggle:
				writes.append(request)
				var task: [String: JSONValue] = ["id": .string(replyID), "name": "Review", "projectCwd": "/code/astravia"]
				task["enabled"] = state
				try? connection.respond(requestId: request.requestId, success: true, payload: ["task": .object(task)])
			case .automationList:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["tasks": []])
			default: fallback?(connection, request)
			}
		}
		let (model, _) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let draft = RemoteAutomationCreateRequest(name: "Review", prompt: "Read notes", projectCwd: "/code/astravia", enabled: false)
		for value: JSONValue? in [nil, "false", true] {
			state = value
			#expect(await !model.createAutomation(draft))
			#expect(model.automations.isEmpty)
		}
		state = false
		#expect(await model.createAutomation(draft))
		#expect(writes.count == 4)
		#expect(writes.allSatisfy { $0.method == .automationCreate && $0.payload?["enabled"] == false })
		let created = try #require(model.automations.first)
		#expect(created.listCategory == .paused && created.upcomingRun(after: .distantPast) == nil)
		#expect(await !model.toggleAutomation(created.id, enabled: true))
		state = true
		replyID = "other"
		#expect(await !model.toggleAutomation(created.id, enabled: true))
		#expect(model.automations == [created])
		replyID = created.id
		#expect(await model.toggleAutomation(created.id, enabled: true))
		#expect(writes.last?.payload == ["id": "quiet", "enabled": true])
		#expect(model.automations.first?.listCategory == .enabled)
	}

	@Test func schedulesOnceInAnExistingProjectOnlyAtTheSelectedTime() async throws {
		let log = RequestLog()
		let desktop = scriptedDesktop(recording: log)
		let (model, _) = try await pairedWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		defer { model.unpair() }
		let whenDue = floor(WallClock.nowMs()) + 3_600_000
		var task = RemoteAutomationCreateRequest(name: "Agenda", prompt: "Write notes", scheduleKind: "once", at: 1, projectCwd: "/code/astravia")
		#expect(await !model.createAutomation(task))
		task.at = whenDue
		task.projectCwd = "/not-on-desktop"
		#expect(await !model.createAutomation(task))
		task.projectCwd = "/code/astravia"
		#expect(await model.createAutomation(task))
		let sent = log.entries.filter { $0.method == .automationCreate }
		#expect(sent.count == 1)
		#expect(sent.first?.payload?["at"]?.numberValue == whenDue)
		#expect(sent.first?.payload?["projectCwd"]?.stringValue == task.projectCwd)
		#expect(model.automations.first?.name == "Agenda")
	}

	@Test func editsOnlyLocalTeamsAndRefreshesAfterAConflict() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var edits: [JSONValue] = []
		let archived: JSONValue = ["id": "archived", "handle": "old", "bindingKind": "copy", "responsibility": ""]
		let original: JSONValue = ["id": "lead", "handle": "lead", "isLeader": true, "bindingKind": "reference", "responsibility": "Assign"]
		let initial: JSONValue = ["id": "t", "editableRevision": 4, "leaderMemberId": "lead", "members": [original, archived]]
		let updated: JSONValue = ["id": "t", "editableRevision": 5, "leaderMemberId": "new", "members": [
			["id": "new", "handle": "review", "isLeader": true, "bindingKind": "copy", "responsibility": ""], original,
		]]
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .teamCatalog:
				response = ["agents": [["id": "a", "libraryHandle": "review"], ["id": "private"]],
				            "teams": [edits.isEmpty ? initial : updated, ["id": "read-only", "leaderMemberId": "lead", "members": [original]],
				                      ["id": "partial", "editableRevision": 1, "leaderMemberId": "lead", "members": [original, .null]]]]
			case .teamMembersUpdate:
				edits.append(request.payload ?? .null)
				response = edits.count == 1 ? ["saved": true] : ["conflict": true]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "teams": true])
		#expect(await eventually { model.link.desktop?.teams == true })
		await model.refreshTeams()
		let team = try #require(model.agentTeams.first)
		#expect(team.canEditMembers)
		#expect(model.agentTeams.dropFirst().allSatisfy { !$0.canEditMembers })
		var draft = TeamMembersDraft(team)
		#expect(!draft.canSave)
		#expect(!draft.canAdd(try #require(model.agentProfiles.last)))
		draft.remove("archived")
		draft.members[0].responsibility = "Review"
		let profile = try #require(model.agentProfiles.first)
		draft.add(profile)
		#expect(!draft.canAdd(profile))
		draft.leader = draft.members[1].id
		draft.members[1].copy = true
		#expect(draft.removed.map(\.id) == ["archived"])
		#expect(await model.updateTeamMembers(draft) == .failed)
		#expect(edits.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "teams": true, "teamMembers": true])
		#expect(await eventually { model.link.desktop?.teamMembers == true })
		#expect(await model.updateTeamMembers(draft) == .saved)
		#expect(edits.first == ["teamId": "t", "expectedRevision": 4, "removedMemberIds": ["archived"], "members": [
			["kind": "existing", "memberId": "lead", "leader": false, "responsibility": "Review"],
			["kind": "new", "agentProfileId": "a", "leader": true, "bindingKind": "copy"],
		]])
		let refreshed = try #require(model.agentTeams.first)
		#expect(refreshed.leaderMemberId == "new")
		#expect(await model.updateTeamMembers(draft) == .conflict)
		#expect(edits.count == 1)
		var next = TeamMembersDraft(refreshed)
		next.remove("new")
		#expect(!next.canSave)
		next.leader = "lead"
		#expect(await model.updateTeamMembers(next) == .conflict)
		#expect(edits.count == 2)
		model.unpair()
		#expect(model.agentTeams.isEmpty && model.agentProfiles.isEmpty)
	}

	@Test func createsBatchFromKnownFoldersAndRefreshesWithoutStartingIt() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var submitted: [JSONValue] = []
		var starts = 0
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .batchCreate:
				submitted.append(request.payload ?? .null)
				response = submitted.count == 1 ? ["projectId": "batch"] : ["nameTaken": true]
			case .batchList:
				response = ["projects": [["id": "batch", "name": "Docs", "executionMode": "sandbox", "pending": 1,
					"tasks": [["id": "t", "name": "Docs", "status": "pending"]]]]]
			case .batchAction: starts += 1; response = [:]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		func draft(_ folders: [String], full: Bool = false) -> RemoteBatchCreateRequest {
			RemoteBatchCreateRequest(name: " Docs ", prompt: " Review ", folders: folders, concurrency: 2, fullAccess: full)
		}
		let request = draft(["/code/astravia"])
		#expect(await model.createBatchProject(request) == .failed)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "batchTasks": true, "batchCreate": true])
		#expect(await eventually { model.link.desktop?.batchCreate == true })
		for folders in [[], ["/conv"], ["/missing"], ["/code/astravia", "/code/astravia"]] {
			#expect(await model.createBatchProject(draft(folders)) == .failed)
		}
		#expect(submitted.isEmpty)
		#expect(await model.createBatchProject(request) == .created)
		#expect(submitted == [["name": "Docs", "prompt": "Review", "folders": ["/code/astravia"], "concurrency": 2, "executionMode": "sandbox"]])
		#expect(model.batchProjects.first?.executionMode == "sandbox")
		#expect(model.batchProjects.first?.tasks.first?.status == "pending")
		#expect(await model.createBatchProject(draft(request.folders, full: true)) == .nameTaken)
		#expect(submitted.last?["executionMode"] == "full-access")
		#expect(starts == 0)
	}

	@Test func startsTheConfirmedTaskOnceAndChecksTheDesktopReceiptBeforeAllowingRetry() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var submissions: [RemoteRequest] = []
		var running = false
		desktop.onRequest = { connection, request in
			switch request.method {
			case .automationList:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["tasks": [[
					"id": "a", "name": "Weekly", "projectCwd": "/a", "updatedAt": 12,
					"running": .bool(running), "enabled": false
				]]])
			case .automationRun: submissions.append(request)
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.refreshAutomations()
		let original = try #require(model.automations.first)
		var stale = original
		stale.projectCwd = "/b"
		#expect(await !model.runAutomation(stale))
		#expect(submissions.isEmpty)
		for receipt: JSONValue in [false, "true", true] {
			let attempt = Task { await model.runAutomation(original) }
			try #require(await eventually { model.startingAutomations.contains("a") && !submissions.isEmpty })
			#expect(await !model.runAutomation(original))
			#expect(submissions.count == 1)
			let request = submissions.removeFirst()
			#expect(request.payload == ["id": "a", "updatedAt": 12])
			running = receipt.boolValue == true
			try connection.respond(requestId: request.requestId, success: true, payload: ["accepted": receipt])
			#expect(await attempt.value == running)
			#expect(model.startingAutomations.isEmpty)
		}
		let started = try #require(model.automations.first)
		#expect(started.running && !started.enabled)
		#expect(await !model.runAutomation(started))
		#expect(await !model.runAutomation(original))
		#expect(submissions.isEmpty)
	}

	@Test func unpairingInvalidatesAPendingRunFromALegacyDesktop() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var pending: RemoteRequest?
		desktop.onRequest = { connection, request in
			switch request.method {
			case .automationList:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["tasks": [["id": "old", "name": "Report"]]])
			case .automationRun: pending = request
			default: fallback?(connection, request)
			}
		}
		let (model, _) = try await pairedWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		await model.refreshAutomations()
		let task = try #require(model.automations.first)
		let attempt = Task { await model.runAutomation(task) }
		try #require(await eventually { pending != nil })
		#expect(pending?.payload == ["id": "old"])
		model.unpair()
		#expect(await !attempt.value)
		#expect(model.startingAutomations.isEmpty)
		#expect(model.automations.isEmpty)
		#expect(model.lastError == nil)
	}

	@Test func stopsOnlyTheReviewedAutomationRunAndRefreshesWithoutDisablingIt() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var running: String? = "r1"
		var sent: [JSONValue] = []
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .automationList:
				response = ["tasks": [["id": "a", "name": "Review", "enabled": true,
				                        "running": .bool(running != nil), "runId": running.map(JSONValue.string) ?? .null]]]
			case .automationAbort:
				sent.append(request.payload ?? .null)
				let accepted = request.payload?["runId"]?.stringValue == running
				if accepted { running = nil }
				response = ["accepted": .bool(accepted)]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.refreshAutomations()
		let original = try #require(model.automations.first)
		#expect(await model.stopAutomation(original) == .failed)
		#expect(sent.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationAbort": true])
		try #require(await eventually { model.link.desktop?.automationAbort == true })
		running = "r2"
		#expect(await model.stopAutomation(original) == .changed)
		#expect(await model.stopAutomation(original) == .changed)
		let next = try #require(model.automations.first)
		#expect(next.runId == "r2")
		#expect(await model.stopAutomation(next) == .requested)
		#expect(sent == [["id": "a", "runId": "r1"], ["id": "a", "runId": "r2"]])
		#expect(model.automations.first?.running == false && model.automations.first?.enabled == true)
		#expect(model.automations.first?.runId == nil)
	}

	@Test func rejectsUnsupportedModelWritesAndAnIncorrectSavedModel() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var writes = 0
		desktop.onRequest = { connection, request in
			guard request.method == .automationCreate else { fallback?(connection, request); return }
			writes += 1
			try? connection.respond(requestId: request.requestId, success: true, payload: ["task": ["id": "a", "name": "Summary"]])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let request = RemoteAutomationCreateRequest(name: "Report", prompt: "Review", model: .init(key: "provider/model", reasoning: "high"))
		#expect(await model.automationModels() == nil)
		#expect(await !model.createAutomation(request))
		#expect(writes == 0)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationModels": true])
		#expect(await eventually { model.link.desktop?.automationModels == true })
		#expect(await !model.createAutomation(request))
		#expect(writes == 1 && !model.automations.contains { $0.id == "a" })
		#expect(RemoteAPI.readAutomationTask(["id": "x", "name": "T", "model": ["key": "provider/model", "reasoning": 7]]) == nil)
	}

	@Test func selectsATaskExpertOnlyWithSupportAndChecksTheReceipt() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var submitted: [JSONValue] = []
		desktop.onRequest = { connection, request in
			guard request.method == .automationCreate || request.method == .automationUpdate else {
				fallback?(connection, request)
				return
			}
			submitted.append(request.payload ?? .null)
			try? connection.respond(requestId: request.requestId, success: true, payload: ["task": [
				"id": "review", "name": "Review", "agentProfileId": "different"
			]])
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		var draft = RemoteAutomationCreateRequest(name: "Review", prompt: "Check", agentProfileId: "doc")
		#expect(await !model.createAutomation(draft))
		#expect(submitted.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: [
			"deviceName": "Mac", "automations": true, "automationManagement": true, "sessionAgents": true, "automationAgents": true,
		])
		try #require(await eventually { model.link.desktop?.automationAgents == true })
		#expect(await !model.createAutomation(draft))
		#expect(submitted.first?["agentProfileId"] == "doc")
		#expect(!model.automations.contains { $0.id == "review" })
		let locked = RemoteAutomationTask(id: "review", name: "Review", scheduleKind: "daily", updatedAt: 5,
		                                  targetMode: "same-session", boundSessionId: "chat")
		#expect(await model.updateAutomation(locked, with: draft) == .failed)
		#expect(submitted.count == 1)
		draft.boundSessionId = "chat"
		draft.projectCwd = "/conv"
		#expect(!draft.isValid(projects: model.projects))
		#expect(RemoteAPI.readAutomationTask(["id": "a", "name": "Task", "agentProfileId": " "]) == nil)
	}

	@Test func customCronStartsFromAnEquivalentCalendarTimeOnly() {
		#expect(RemoteAutomationTiming(["scheduleKind": "custom", "cron": "0 9 * * *", "hour": 9]) == nil)
		#expect(RemoteAutomationTiming(["scheduleKind": "hourly", "minute": 0, "cron": "0 9 * * *"]) == nil)
		var plan = RemoteAutomationCreateRequest(name: "Review", prompt: "Report", hour: 8, minute: 15)
		#expect(plan.timing?.cronDraft == "15 8 * * *")
		plan.scheduleKind = "hourly"
		#expect(plan.timing?.cronDraft == "15 * * * *")
		plan.scheduleKind = "weekly"
		plan.weekdays = [5, 1, 0]
		#expect(plan.timing?.cronDraft == "15 8 * * 0,1,5")
		plan.scheduleKind = "monthly"
		plan.monthDays = [31, 1]
		plan.lastDay = true
		#expect(plan.timing?.cronDraft == "15 8 1,31,L * *")
		plan.scheduleKind = "interval"
		#expect(plan.timing?.cronDraft == nil)
		plan.scheduleKind = "once"
		plan.at = 1_800_000_000_000
		#expect(plan.timing?.cronDraft == nil)
	}

	@Test func customCronNeedsDesktopSupportAndMustMatchTheSavedPlan() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var sent: [JSONValue] = []
		let timing: JSONValue = ["scheduleKind": "custom", "cron": "0 9 * * 1-5"]
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .automationPreview:
				response = ["timeZone": "Asia/Kathmandu", "nextRunAt": 1_800_000_000_000]
			case .automationCreate:
				response = ["task": ["id": "t", "name": "Report", "scheduleKind": "custom", "timing": timing, "updatedAt": 7]]
			default: fallback?(connection, request); return
			}
			sent.append(request.payload ?? .null)
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationCalendar": true])
		try #require(await eventually { model.link.desktop?.automationCalendar == true })
		var plan = RemoteAutomationCreateRequest(name: "Report", prompt: "Review", scheduleKind: "custom", cron: "0 9 * * 1-5")
		#expect(await model.automationPreview(plan) == .unavailable)
		#expect(await !model.createAutomation(plan))
		let legacy = RemoteAutomationTask(id: "t", name: "Old", scheduleKind: "custom", scheduleSummary: "Local", updatedAt: 1)
		#expect(plan.updatePayload(legacy, projects: [])?["timing"] == nil)
		#expect(plan.canSendTiming(to: model.link.desktop, editing: legacy))
		try connection.emitEvent(.deviceStatus, payload: [
			"deviceName": "Mac", "automations": true, "automationCalendar": true, "automationCron": true
		])
		try #require(await eventually { model.link.desktop?.automationCron == true })
		for text in ["", "0 9 * *", "0 0 9 * * *"] {
			plan.cron = text
			#expect(await model.automationPreview(plan) == .invalid)
			#expect(await !model.createAutomation(plan))
		}
		#expect(sent.isEmpty)
		plan.cron = "0 9 * * 1-5"
		guard case let .ready(preview) = await model.automationPreview(plan) else { Issue.record("Missing preview"); return }
		#expect(preview.timeZone == "Asia/Kathmandu")
		#expect(sent == [timing])
		#expect(await model.createAutomation(plan))
		let original = try #require(model.automations.first)
		plan.cron = "  0   9 * * 1-5  "
		#expect(plan.updatePayload(original, projects: [])?["timing"] == nil)
		plan.cron = "30 9 * * 1-5"
		#expect(plan.updatePayload(original, projects: [])?["timing"]?["cron"] == "30 9 * * 1-5")
		#expect(await !model.createAutomation(plan))
		#expect(model.automations == [original])
	}

	@Test func validatesCalendarPlansAndSendsOnlyTheTimeForAPreview() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var previews: [JSONValue] = []
		var writes = 0
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .automationPreview:
				previews.append(request.payload ?? .null)
				response = ["timeZone": "Asia/Shanghai", "nextRunAt": 1_800_000_000_000]
			case .automationCreate:
				writes += 1
				response = ["task": ["id": "wrong", "name": "Summary", "scheduleKind": "daily"]]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		var plan = RemoteAutomationCreateRequest(name: "Month", prompt: "Review", scheduleKind: "monthly", lastDay: true)
		#expect(await model.automationPreview(plan) == .unavailable)
		#expect(await !model.createAutomation(plan))
		#expect(previews.isEmpty && writes == 0)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationCalendar": true])
		#expect(await eventually { model.link.desktop?.automationCalendar == true })
		guard case let .ready(preview) = await model.automationPreview(plan) else { Issue.record("Missing monthly preview"); return }
		#expect(preview.timeZone == "Asia/Shanghai" && preview.nextRunAt == 1_800_000_000_000)
		#expect(previews == [["scheduleKind": "monthly", "hour": 9, "minute": 0, "monthDays": [], "lastDay": true]])
		#expect(writes == 0)
		#expect(await !model.createAutomation(plan))
		#expect(writes == 1 && !model.automations.contains { $0.id == "wrong" })
		plan.lastDay = false
		for days in [[], [0], [32], [1, 1]] {
			plan.monthDays = days
			#expect(await !model.createAutomation(plan))
			#expect(await model.automationPreview(plan) == .invalid)
		}
		plan.scheduleKind = "hourly"
		plan.minute = 60
		#expect(await !model.createAutomation(plan))
		plan.minute = 59
		#expect(await model.automationPreview(plan) == .ready(preview))
		#expect(previews.count == 2 && previews.last == ["scheduleKind": "hourly", "minute": 59] && writes == 1)
		#expect(AutomationPreview(["timeZone": "Unknown/Clock", "nextRunAt": 123]) == nil)
		#expect(RemoteAutomationTiming(["scheduleKind": "monthly", "hour": 3, "minute": 30, "monthDays": [1], "lastDay": "false"]) == nil)
		let legacy = RemoteAutomationTask(id: "old", name: "Legacy", scheduleKind: "hourly", updatedAt: 123)
		#expect(plan.updatePayload(legacy, projects: [])?["timing"] == nil)
	}

	@Test func checksHistoryDetailsWithoutRequiringThemOnOlderComputers() throws {
		func read(_ row: JSONValue) -> RemoteAutomationRun? {
			RemoteAPI.readAutomationHistory(["records": [row], "hasMore": false])?.records.first
		}
		let old = try #require(read(["id": "old", "startedAt": 1, "status": "success"]))
		#expect(old.durationMs == nil && old.missedUntil == nil && !old.notificationFailed)
		for row: JSONValue in [
			["id": "a", "startedAt": 1, "status": "success", "durationMs": -1],
			["id": "a", "startedAt": 1, "status": "failed", "durationMs": 1.5],
			["id": "a", "startedAt": 1, "status": "success", "durationMs": "20"],
			["id": "a", "startedAt": 1, "status": "success", "notificationFailed": "true"],
			["id": "a", "startedAt": 2, "status": "missed", "notificationFailed": true],
			["id": "a", "startedAt": 2, "status": "missed", "missedUntil": 1],
			["id": "a", "startedAt": 2, "status": "failed", "missedUntil": 3]
		] { #expect(read(row) == nil) }
	}

	@Test func editsTheSelectedAutomationWithoutLosingTheTargetAndLoadsHistory() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var edits: [JSONValue] = []
		var cursors: [String] = []
		let original: JSONValue = [
			"id": "a", "name": "Review", "prompt": "Report", "enabled": false, "projectCwd": "/conv",
			"updatedAt": 55, "targetMode": "new-session", "scheduleKind": "interval",
			"timing": ["scheduleKind": "interval", "everyMinutes": 32],
		]
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .automationList: response = ["tasks": [original]]
			case .automationUpdate:
				edits.append(request.payload ?? .null)
				response = edits.count == 1 ? ["task": ["id": "a", "name": "Revised", "updatedAt": 56]] : ["conflict": true]
			case .automationHistory:
				let cursor = request.payload?["before"]?.stringValue ?? ""
				cursors.append(cursor)
				response = cursor.isEmpty
					? ["records": [["id": "r1", "startedAt": 3000, "sessionId": "s1", "status": "failed", "error": "Busy", "durationMs": 0, "notificationFailed": true]], "hasMore": true]
					: ["records": [["id": "r2", "startedAt": 2000, "status": "missed", "missedCount": 3, "missedUntil": 2600]], "hasMore": false]
			default: fallback?(connection, request); return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		await model.refreshAutomations()
		let task = try #require(model.automations.first)
		let edit = RemoteAutomationCreateRequest(name: "Revised", prompt: "Report", scheduleKind: "interval", everyMinutes: 32)
		#expect(await model.updateAutomation(task, with: edit) == .failed)
		#expect(await model.automationHistory("a") == nil)
		#expect(edits.isEmpty && cursors.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "automations": true, "automationManagement": true])
		#expect(await eventually { model.link.desktop?.automationManagement == true })
		#expect(await model.updateAutomation(task, with: edit) == .saved)
		#expect(edits.first == ["id": "a", "updatedAt": 55, "name": "Revised", "prompt": "Report"])
		var change = edit
		change.scheduleKind = "weekly"
		change.weekdays = [0, 4]
		change.projectCwd = "/code/astravia"
		#expect(await model.updateAutomation(task, with: change) == .conflict)
		#expect(edits.last?["timing"]?["weekdays"] == [0, 4])
		#expect(edits.last?["projectCwd"] == "/code/astravia")
		#expect(model.automations.first?.name == "Revised")
		let first = await model.automationHistory("a")
		#expect(first?.records.first?.sessionId == "s1" && first?.hasMore == true)
		#expect(first?.records.first?.durationMs == 0 && first?.records.first?.notificationFailed == true)
		#expect(first?.records.first?.status == "failed" && first?.records.first?.error == "Busy")
		let next = await model.automationHistory("a", before: first?.records.last?.id)
		#expect(next?.records.first?.missedCount == 3 && next?.hasMore == false)
		#expect(next?.records.first?.missedUntil == 2600 && next?.records.first?.durationMs == nil)
		#expect(cursors == ["", "r1"])
	}

	@Test func previewsTemplatesThenCreatesAnEditedPausedTaskInTheSelectedProject() async throws {
		let log = RequestLog()
		let desktop = scriptedDesktop(recording: log)
		let (model, _) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let templates = AutomationTemplate.all
		#expect(templates.map(\.id) == ["morningBrief", "dailySummary", "weeklyReview"])
		#expect(templates.map { $0.draft.timing?.cronDraft } == ["0 9 * * 1,2,3,4,5", "0 18 * * *", "0 17 * * 5"])
		#expect(templates.allSatisfy { $0.draft.prompt.contains("\n") && !$0.scheduleLabel.isEmpty })
		#expect(log.entries.allSatisfy { $0.method != .automationCreate })
		var draft = try #require(templates.last?.draft)
		draft.projectCwd = "/code/astravia"
		draft.enabled = false
		draft.name += " v2"
		draft.prompt += "\nReview docs"
		#expect(await model.createAutomation(draft))
		let sent = log.entries.filter { $0.method == .automationCreate }
		#expect(sent.count == 1)
		#expect(sent.first?.payload?["projectCwd"] == "/code/astravia")
		#expect(sent.first?.payload?["weekdays"] == [5])
		#expect(sent.first?.payload?["hour"] == 17)
		let saved = try #require(model.automations.first)
		#expect(saved.listCategory == .paused && saved.name == draft.name && saved.prompt == draft.prompt)
		#expect(AutomationTemplate.all.last?.draft.name != draft.name)
	}

	@Test func createsWeeklyAutomationWithMultipleWeekdays() async throws {
		let log = RequestLog()
		let desktop = scriptedDesktop(recording: log)
		let (model, _) = try await pairedWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		defer { model.unpair() }
		var task = RemoteAutomationCreateRequest(name: "Review", prompt: "Review changes", scheduleKind: "weekly", weekdays: [])
		#expect(await !model.createAutomation(task))
		task.weekdays = [0, 3, 5]
		#expect(await model.createAutomation(task))
		let creations = log.entries.filter { $0.method == .automationCreate }
		#expect(creations.count == 1)
		#expect(creations.first?.payload?["weekdays"] == [0, 3, 5])
	}
}
