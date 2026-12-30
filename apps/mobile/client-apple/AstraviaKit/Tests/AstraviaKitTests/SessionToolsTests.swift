import Foundation
import Testing
@testable import AstraviaKit

private let followUp: JSONValue = ["id": "m1", "kind": "message", "behavior": "followUp", "displayText": "Check again"]
private let steer: JSONValue = ["id": "m1", "kind": "message", "behavior": "steer", "displayText": "Check again"]
private let pending: JSONValue = ["paused": false, "entries": [followUp]]
private let emptyQueue: JSONValue = ["paused": false, "entries": []]

extension AppModelTests {
	private func enableSessionTools(_ model: AppModel, _ connection: RemoteConnection) async throws {
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "sessionSearch": true, "sessionQueue": true])
		#expect(await eventually { model.link.desktop?.sessionSearch == true && model.link.desktop?.sessionQueue == true })
	}

	@Test func startsGoalOnANewSessionAndKeepsTheLatestDesktopUpdate() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [RemoteRequest] = []
		var prompts = 0
		func goal(_ status: String) -> JSONValue {
			["goalId": "g", "objective": "Ship docs", "status": .string(status), "tokensUsed": 15, "timeUsedSeconds": 2.5, "continuationCount": 1]
		}
		desktop.onRequest = { connection, request in
			if request.method == .sessionPrompt { prompts += 1 }
			guard request.method == .sessionGoal else { fallback?(connection, request); return }
			requests.append(request)
			let reply: JSONValue
			switch request.payload?["action"]?.stringValue {
			case "read": reply = ["status": "ok", "goal": .null]
			case "start": reply = ["status": "ok", "goal": goal("active")]
			case "pause": reply = ["status": "ok", "goal": goal("paused")]
			case "resume":
				_ = try? connection.emitEvent(.sessionState, payload: ["status": "idle", "goal": goal("blocked")], sessionId: "s2")
				reply = ["status": "ok", "goal": goal("active")]
			case "clear": reply = ["status": "conflict", "goal": goal("complete")]
			default: reply = ["status": "busy"]
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: reply)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		#expect(model.startSession("Ship docs", asGoal: true) == nil)
		#expect(await model.sessionGoal("s1", .read) == .failed)
		#expect(requests.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "goalMode": true])
		try #require(await eventually { model.link.desktop?.goalMode == true })
		await model.openSession("s1")
		try #require(await eventually { model.transcriptBox("s1").goalSnapshot != nil })
		#expect(model.transcriptBox("s1").goalSnapshot?.goal == nil)
		let local = try #require(model.startSession("  Ship docs ", asGoal: true))
		try #require(await eventually { model.resolve(local) == "s2" && !model.isStarting(local) })
		let box = model.transcriptBox("s2")
		#expect(box.state.items.isEmpty && prompts == 0)
		#expect(requests.last?.payload == ["action": "start", "objective": "Ship docs"])
		let active = try #require(box.goalSnapshot?.goal)
		#expect(active.tokensUsed == 15 && active.timeUsedSeconds == 2.5)
		#expect(await model.sessionGoal(local, .pause(active)) == .ok)
		#expect(requests.last?.payload == ["action": "pause", "goalId": "g", "status": "active"])
		let paused = try #require(box.goalSnapshot?.goal)
		#expect(paused.status == .paused)
		#expect(await model.sessionGoal(local, .resume(paused)) == .ok)
		try #require(await eventually { box.goalSnapshot?.goal?.status == .blocked })
		let blocked = try #require(box.goalSnapshot?.goal)
		#expect(await model.sessionGoal(local, .clear(blocked)) == .conflict)
		#expect(box.goalSnapshot?.goal?.status == .complete)
		try connection.emitEvent(.sessionState, payload: ["status": "running"], sessionId: "s2")
		#expect(await eventually { box.state.sessionState.status == .running })
		#expect(box.goalSnapshot?.goal?.status == .complete)
		try connection.emitEvent(.sessionState, payload: ["status": "idle", "goal": .null], sessionId: "s2")
		#expect(await eventually { box.goalSnapshot?.goal == nil })
		#expect(GoalSnapshot(goal("unknown")) == nil)
		#expect(!PromptDraft(text: String(repeating: "中", count: 16_001)).canStartGoal)
	}

	@Test func selectsProjectFilesForPromptsAndFollowUpsAndRestoresAfterRejection() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var searches: [RemoteRequest] = []
		var prompts: [RemoteRequest] = []
		let entry: JSONValue = ["id": "file", "path": "Docs/A b.md", "isDirectory": false]
		let folder: JSONValue = ["id": "dir", "path": "Docs", "isDirectory": true]
		desktop.onRequest = { connection, request in
			switch request.method {
			case .fileReferences:
				searches.append(request)
				try? connection.respond(requestId: request.requestId, success: true, payload: ["entries": .array([folder, entry]), "hasMore": true])
			case .sessionPrompt:
				prompts.append(request)
				if request.payload?["text"] == "stale" {
					try? connection.respond(requestId: request.requestId, success: false, error: RemoteError(code: .fileChanged, message: "changed", retryable: false))
				} else {
					try? connection.respond(requestId: request.requestId, success: true, payload: ["accepted": true, "queued": true, "queue": pending])
				}
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		#expect(await model.fileReferences(.project("/work"), query: "") == nil)
		#expect(searches.isEmpty)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "fileReferences": true, "sessionQueue": true])
		try #require(await eventually { model.link.desktop?.fileReferences == true })
		let preview = await model.fileReferences(.project("/work"), query: "")
		#expect(searches.first?.payload == ["projectCwd": "/work", "query": ""])
		let page = try #require(await model.fileReferences(.session("s1"), query: "Docs"))
		#expect(preview == page && page.hasMore)
		#expect(searches.last?.sessionId == "s1")
		#expect(searches.last?.payload == ["query": "Docs"])
		var draft = PromptDraft(text: "review")
		draft.toggleReference(page.entries[0])
		draft.toggleReference(page.entries[1])
		draft.toggleReference(page.entries[0])
		let before = model.transcript("s1")
		#expect(await model.sendPrompt("s1", "stale", references: draft.references) == nil)
		#expect(model.transcript("s1").items == before.items)
		#expect(model.transcript("s1").sessionState.status == before.sessionState.status)
		#expect(model.lastError == L10n.ProjectRefs.changed)
		#expect(await model.sendPrompt("s1", draft.promptText, references: draft.references) == "s1")
		#expect(prompts.last?.payload?["references"] == .array([entry]))
		#expect(prompts.last?.payload?["attachments"] == nil)
		try connection.emitEvent(.sessionState, payload: ["status": "running"], sessionId: "s1")
		try #require(await eventually { model.canQueueFollowUp("s1") })
		draft.text = "later"
		draft.toggleReference(page.entries[0])
		#expect(await model.queueFollowUp("s1", draft: draft))
		#expect(prompts.last?.payload?["references"] == .array([entry,folder]))
		#expect(prompts.last?.payload?["streamingBehavior"] == "followUp")
		draft.clear()
		#expect(draft.isEmpty)
		#expect(ProjectReferencePage(["entries": [["path": "../no", "id": "x", "isDirectory": false]], "hasMore": false]) == nil)
	}

	@Test func aLateHistoryReadCannotRestoreThePreviousBranch() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var waiting: [String] = []
		desktop.onRequest = { connection, request in
			guard request.method == .sessionHistory else { fallback?(connection, request); return }
			waiting.append(request.requestId)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		defer { model.unpair() }
		func answer(_ index: Int, _ entry: String) throws {
			let payload: JSONValue = [
				"entries": [["kind": "user", "id": .string(entry), "text": .string(entry), "at": 1]],
				"state": ["status": "idle"],
			]
			try connection.respond(requestId: waiting[index], success: true, payload: payload)
		}
		let original = Task { await model.openSession("s1") }
		try #require(await eventually { waiting.count == 1 })
		try connection.emitEvent(.sessionState, payload: ["status": "idle", "historyChanged": true], sessionId: "s1")
		try #require(await eventually { model.transcript("s1").stale })
		let refresh = Task { await model.openSession("s1") }
		try #require(await eventually { waiting.count == 2 })
		try answer(1, "changed")
		await refresh.value
		#expect(model.transcript("s1").items.first?.id == "changed")
		try answer(0, "previous")
		await original.value
		#expect(model.transcript("s1").items.first?.id == "changed")
	}

	@Test func worktreeLabelsSurviveCachingAndRemovedChatsWaitForRestore() async throws {
		let log = RequestLog()
		let desktop = scriptedDesktop(recording: log)
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		defer { model.unpair() }
		#expect(await model.projectRequest(.catalog) == .problem(.unavailable))
		#expect(!log.entries.contains { $0.method == .projectCatalog })
		let removed: JSONValue = ["id": "s1", "projectCwd": "/work", "worktree": ["removed": true]]
		let recovered: JSONValue = ["id": "s1", "projectCwd": "/work", "worktree": ["branch": "task"]]
		try connection.emitEvent(.sessionList, payload: ["sessions": [removed]])
		#expect(await eventually { model.session("s1")?.worktree?.removed == true })
		let count = log.entries.filter { $0.method == .sessionOpen }.count
		await model.openSession("s1")
		#expect(log.entries.filter { $0.method == .sessionOpen }.count == count)
		try connection.emitEvent(.sessionList, payload: ["sessions": [recovered]])
		#expect(await eventually { model.session("s1")?.worktree?.branch == "task" })
		let session = try #require(model.session("s1"))
		let cached = try JSONDecoder().decode(RemoteSessionSummary.self, from: JSONEncoder().encode(session))
		#expect(cached.worktree?.branch == "task")
		#expect(cached.worktree?.removed == false)
		await model.openSession("s1")
		#expect(log.entries.filter { $0.method == .sessionOpen }.count == count + 1)
	}

	@Test func unadvertisedCapabilitiesKeepSearchLocalAndDoNotQueueWhileStreaming() async throws {
		let log = RequestLog()
		let desktop = scriptedDesktop(recording: log)
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { withExtendedLifetime(desktop) {} }
		defer { model.unpair() }
		try connection.emitEvent(.sessionState, payload: ["status": "running"], sessionId: "s1")
		#expect(await eventually { model.session("s1")?.status == .running })
		let search = DesktopSessionSearch()
		let request = DesktopSessionSearch.Request("周报", model: model)
		await search.search(request, using: model, delay: .zero)
		#expect(search.status(for: request) == .idle)
		#expect(search.hits(for: request, in: model.sessions).map(\.id) == ["s1"])
		#expect(!model.canQueueFollowUp("s1"))
		#expect(await !model.queueFollowUp("s1", draft: PromptDraft(text: "later")))
		#expect(await !model.updateSessionQueue("s1", action: .list))
		#expect(!log.entries.contains { [.sessionSearch, .sessionQueue, .sessionPrompt].contains($0.method) })
	}

	@Test func searchMergesMessageSnippetsAndOpensAnOlderChatWithoutChangingThePage() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var queries: [RemoteRequest] = []
		let old: JSONValue = ["session": ["id": "s-paged", "title": "Earlier", "projectCwd": "/old"], "snippet": "周报正文"]
		let recent: JSONValue = ["session": ["id": "s1", "title": "整理周报", "projectCwd": "/conv"], "snippet": "第二份周报"]
		desktop.onRequest = { connection, request in
			guard request.method == .sessionSearch else { fallback?(connection, request); return }
			queries.append(request)
			switch request.payload?["query"]?.stringValue {
			case "delay": break
			case "fail": try? connection.respond(requestId: request.requestId, success: true, payload: [:])
			default: try? connection.respond(requestId: request.requestId, success: true, payload: ["results": [old, recent, old], "hasMore": true])
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try await enableSessionTools(model, connection)
		let search = DesktopSessionSearch()
		let long = DesktopSessionSearch.Request(String(repeating: "🙂", count: 101), model: model)
		await search.search(long, using: model, delay: .zero)
		#expect(search.status(for: long) == .tooLong)
		await search.search(.init("   ", model: model), using: model, delay: .zero)
		await search.search(.init("disabled", model: model, enabled: false), using: model, delay: .zero)
		#expect(queries.isEmpty)
		let failed = DesktopSessionSearch.Request("fail", model: model)
		await search.search(failed, using: model, delay: .zero)
		#expect(search.status(for: failed) == .failed)
		let delayed = Task { await search.search(.init("delay", model: model), using: model, delay: .zero) }
		#expect(await eventually { queries.count == 2 })
		let request = DesktopSessionSearch.Request(" 周报 ", model: model)
		#expect(search.status(for: request) == .loading)
		await search.search(request, using: model, delay: .zero)
		#expect(queries.last?.payload == ["query": "周报", "limit": 50])
		try connection.respond(requestId: queries[1].requestId, success: true, payload: ["results": [], "hasMore": false])
		await delayed.value
		guard case let .loaded(result) = search.status(for: request) else { Issue.record("Missing search results"); return }
		#expect(result.hasMore)
		let hits = search.hits(for: request, in: model.sessions)
		#expect(hits.map(\.id) == ["s-paged", "s1"])
		#expect(hits.last?.snippet == "第二份周报")
		let hit = try #require(hits.first)
		#expect(!model.prepareSearchHit(hit, from: "another desktop"))
		#expect(model.prepareSearchHit(hit, from: model.desktop?.desktopIdentityKey))
		await model.openSession(hit.id)
		#expect(model.transcript(hit.id).hasOlder)
		#expect(model.session(hit.id)?.projectCwd == "/old")
		#expect(model.sessions.map(\.id) == ["s1"])
		model.unpair()
		#expect(model.session(hit.id) == nil)
		#expect(search.hits(for: .init("周报", model: model), in: model.sessions).isEmpty)
	}

	@Test func restoresQueueMaterialsAndKeepsReferencesOnRejectedSend() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var composer = PromptDraft()
		var attempts = [RemoteRequest]()
		var malformed = true
		var removals = 0
		desktop.onRequest = { connection, request in
			switch request.method {
			case .sessionQueueDraft:
				#expect(request.payload?["includeAttachments"] == true)
				let materials: JSONValue = [
					"id": "original", "files": [["kind": "file", "name": "report.md"], ["kind": "directory", "name": "docs"]],
					"imageCount": 1, "contextCount": 2, "resourceCount": 1
				]
				try? connection.respond(requestId: request.requestId, success: true, payload: [
					"itemId": "m1", "text": "", "materials": malformed ? ["id": "missing"] : materials
				])
			case .sessionQueue:
				#expect(composer.materials?.id == "original")
				#expect(request.payload == ["action": "remove", "itemId": "m1", "draftId": "original"])
				removals += 1
				try? connection.respond(requestId: request.requestId, success: true, payload: emptyQueue)
			case .sessionPromptRecalled:
				attempts.append(request)
				if attempts.count == 1 {
					try? connection.respond(requestId: request.requestId, success: false, error: RemoteError(code: .notFound, message: "expired", retryable: false))
				} else {
					try? connection.respond(requestId: request.requestId, success: true, payload: ["accepted": true])
				}
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try connection.emitEvent(.deviceStatus, payload: [
			"deviceName": "Desk", "sessionQueue": true, "queueEditing": true, "queueAttachments": true
		])
		try #require(await eventually { model.link.desktop?.queueAttachments == true })
		await model.openSession("s1")
		try connection.emitEvent(.sessionState, payload: ["status": "running", "queue": pending], sessionId: "s1")
		try #require(await eventually { model.transcript("s1").sessionState.queue?.entries.first?.id == "m1" })
		func recall() async -> QueueRecall {
			await model.recallFollowUp("s1", itemId: "m1") { composer = $0; return true }
		}
		#expect(await recall() == .failed)
		#expect(removals == 0 && composer.isEmpty)
		malformed = false
		#expect(await recall() == .restored)
		#expect(removals == 1 && !composer.canStartGoal)
		#expect(composer.text.isEmpty && !composer.isEmpty && !composer.canSend)
		#expect(composer.materials?.files.map(\.name) == ["report.md", "docs/"])
		#expect(composer.materials?.contextCount == 2)
		composer.text = "edited"
		#expect(await !model.queueFollowUp("s1", draft: composer))
		#expect(model.lastError == L10n.Recalled.unavailable)
		#expect(attempts.first?.payload == ["text": "edited", "streamingBehavior": "followUp", "draftId": "original"])
		try connection.emitEvent(.sessionState, payload: ["status": "idle", "queue": emptyQueue], sessionId: "s1")
		try #require(await eventually { !model.transcript("s1").sessionState.status.isActive })
		#expect(await model.sendPrompt("s1", composer.promptText, materials: composer.materials) == "s1")
		#expect(attempts.last?.payload == ["text": "edited", "draftId": "original"])
		composer.clear()
		#expect(composer.materials == nil && composer.isEmpty)
	}

	@Test func reordersAndRecallsOnlyIntoAnEmptyComposerBeforeRemoving() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		let second: JSONValue = ["id": "m2", "kind": "message", "behavior": "followUp", "displayText": "Short…"]
		let full = String(repeating: "line\n", count: 200) + "tail"
		var actions = [String]()
		var composer = PromptDraft(text: "existing")
		var unavailable = false
		var rejectRemoval = false
		desktop.onRequest = { connection, request in
			switch request.method {
			case .sessionQueueDraft:
				#expect(request.payload?["itemId"] == "m2")
				let response: JSONValue = unavailable ? ["itemId": "m2", "desktopOnly": true] : ["itemId": "m2", "text": .string(full)]
				try? connection.respond(requestId: request.requestId, success: true, payload: response)
			case .sessionQueue:
				let action = request.payload?["action"]?.stringValue ?? ""
				actions.append(action)
				if action == "swap" {
					#expect(request.payload == ["action": "swap", "firstId": "m1", "secondId": "m2"])
				} else {
					#expect(composer.text == full)
					#expect(request.payload?["itemId"] == "m2")
				}
				let result: JSONValue = action == "swap" ? ["paused": true, "entries": [second, followUp]] : rejectRemoval ? [:] : pending
				try? connection.respond(requestId: request.requestId, success: true, payload: result)
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try await enableSessionTools(model, connection)
		await model.openSession("s1")
		let queue: JSONValue = ["paused": true, "entries": [followUp, second]]
		try connection.emitEvent(.sessionState, payload: ["status": "running", "queue": queue], sessionId: "s1")
		#expect(await eventually { model.transcript("s1").sessionState.queue?.entries.count == 2 })
		#expect(await !model.updateSessionQueue("s1", action: .swap("m1", "m2")))
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Desk", "sessionQueue": true, "queueEditing": true])
		#expect(await eventually { model.link.desktop?.queueEditing == true })
		#expect(await model.updateSessionQueue("s1", action: .swap("m1", "m2")))
		#expect(model.transcript("s1").sessionState.queue?.entries.map(\.id) == ["m2", "m1"])
		#expect(await !model.updateSessionQueue("s1", action: .swap("m1", "m2")))
		func recall() async -> QueueRecall {
			await model.recallFollowUp("s1", itemId: "m2") { draft in
				guard composer == PromptDraft() else { return false }
				composer = draft
				return true
			}
		}
		#expect(await recall() == .occupied)
		#expect(composer.text == "existing")
		composer.clear()
		unavailable = true
		#expect(await recall() == .desktopOnly)
		#expect(actions == ["swap"])
		unavailable = false
		rejectRemoval = true
		#expect(await recall() == .uncertain)
		#expect(composer.text == full)
		composer.clear()
		rejectRemoval = false
		#expect(await recall() == .restored)
		#expect(composer.text == full)
		#expect(model.transcript("s1").sessionState.queue?.entries.map(\.id) == ["m1"])
		#expect(actions == ["swap", "remove", "remove"])
	}

	@Test func followUpAppearsOnlyWhenDeliveredAndSupportsGuideRemoveAndResume() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var prompts: [RemoteRequest] = []
		var commands: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			switch request.method {
			case .sessionOpen:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["state": ["status": "running", "queue": emptyQueue]])
			case .sessionHistory:
				try? connection.respond(requestId: request.requestId, success: true, payload: ["entries": [], "state": ["status": "running"]])
			case .sessionPrompt:
				prompts.append(request)
				try? connection.respond(requestId: request.requestId, success: true, payload: ["accepted": true, "queued": true, "queue": pending])
			case .sessionQueue:
				commands.append(request)
				let next: JSONValue = request.payload?["action"] == "guide" ? ["paused": false, "entries": [steer]] : emptyQueue
				try? connection.respond(requestId: request.requestId, success: true, payload: next)
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try await enableSessionTools(model, connection)
		await model.openSession("s1")
		let box = model.transcriptBox("s1")
		#expect(box.state.sessionState.queue?.entries == [])
		#expect(model.canQueueFollowUp("s1"))
		let draft = PromptDraft(text: "Check again", attachments: [.init(kind: .file, name: "file.txt", mimeType: "text/plain", data: Data([1]))])
		#expect(await model.queueFollowUp("s1", draft: draft))
		#expect(prompts.first?.payload == ["text": "Check again", "streamingBehavior": "followUp", "attachments": ["up-1"]])
		#expect(box.state.items.isEmpty)
		#expect(box.state.sessionState.queue?.entries.first?.displayText == "Check again")
		try connection.emitEvent(.sessionState, payload: ["status": "thinking"], sessionId: "s1")
		#expect(await eventually { box.state.sessionState.status == .thinking })
		#expect(await model.updateSessionQueue("s1", action: .guide("m1")))
		#expect(commands.last?.payload == ["action": "guide", "itemId": "m1"])
		#expect(box.state.sessionState.queue?.entries.first?.behavior == .steer)
		#expect(await !model.updateSessionQueue("s1", action: .guide("m1")))
		#expect(await !model.updateSessionQueue("s1", action: .remove("")))
		#expect(await model.updateSessionQueue("s1", action: .remove("m1")))
		#expect(commands.last?.payload == ["action": "remove", "itemId": "m1"])
		#expect(box.state.sessionState.queue?.entries == [])
		try connection.emitEvent(.sessionState, payload: ["status": "running", "queue": ["paused": true, "entries": [followUp]]], sessionId: "s1")
		#expect(await eventually { box.state.sessionState.queue?.paused == true })
		#expect(!model.canQueueFollowUp("s1"))
		#expect(await !model.queueFollowUp("s1", draft: draft))
		#expect(prompts.count == 1)
		#expect(await !model.updateSessionQueue("s1", action: .guide("m1")))
		#expect(await model.updateSessionQueue("s1", action: .resume))
		#expect(commands.last?.payload == ["action": "resume"])
		#expect(commands.count == 3)
		#expect(box.state.items.isEmpty)
		try connection.emitEvent(.sessionMessage, payload: ["kind": "user", "text": "Check again", "at": 8], sessionId: "s1")
		#expect(await eventually { box.state.items.count == 1 })
		if case let .user(_, text, _, _) = box.state.items.first { #expect(text == draft.text) }
		else { Issue.record("Expected a delivered user message") }
	}

	@Test func turnEndingDuringUploadStillHandsTheFollowUpToTheDesktopWithoutEchoing() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var upload: String?
		var prompt: RemoteRequest?
		desktop.onRequest = { connection, request in
			switch request.method {
			case .sessionUpload: upload = request.requestId
			case .sessionPrompt:
				prompt = request
				try? connection.respond(requestId: request.requestId, success: true, payload: ["accepted": true])
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try await enableSessionTools(model, connection)
		try connection.emitEvent(.sessionState, payload: ["status": "running"], sessionId: "s1")
		#expect(await eventually { model.canQueueFollowUp("s1") })
		let draft = PromptDraft(text: "Check again", attachments: [.init(kind: .file, name: "doc.txt", mimeType: "text/plain", data: Data([1]))])
		let sending = Task { await model.queueFollowUp("s1", draft: draft) }
		#expect(await eventually { upload != nil })
		try connection.emitEvent(.sessionState, payload: ["status": "running", "queue": ["paused": true, "entries": [followUp]]], sessionId: "s1")
		#expect(await eventually { model.transcript("s1").sessionState.queue?.paused == true })
		try connection.respond(requestId: #require(upload), success: true, payload: ["uploadId": "paused"])
		#expect(await !sending.value)
		#expect(prompt == nil)
		upload = nil
		try connection.emitEvent(.sessionState, payload: ["status": "running", "queue": emptyQueue], sessionId: "s1")
		#expect(await eventually { model.canQueueFollowUp("s1") })
		let retry = Task { await model.queueFollowUp("s1", draft: draft) }
		#expect(await eventually { upload != nil })
		try connection.emitEvent(.sessionState, payload: ["status": "completed"], sessionId: "s1")
		#expect(await eventually { model.session("s1")?.status == .completed })
		try connection.respond(requestId: #require(upload), success: true, payload: ["uploadId": "u1"])
		#expect(await retry.value)
		#expect(prompt?.payload == ["text": "Check again", "streamingBehavior": "followUp", "attachments": ["u1"]])
		#expect(model.transcript("s1").items.isEmpty)
	}

	@Test func queueIgnoresDuplicateOrInvalidIDsAndNeverOffersToGuideCompaction() {
		let compaction: JSONValue = ["id": "c1", "kind": "context_compaction", "behavior": "followUp", "displayText": ""]
		let oversized: JSONValue = ["id": .string(String(repeating: "x", count: 257)), "kind": "message", "behavior": "followUp", "displayText": "x"]
		let queue = RemoteAPI.readSessionQueue(["paused": true, "entries": [followUp, followUp, compaction, oversized], "hasMore": true])
		#expect(queue?.entries.map(\.id) == ["m1", "c1"])
		#expect(queue?.entries.last?.canGuide == false)
		#expect(queue?.hasMore == true)
		#expect(SessionQueueAction.remove(String(repeating: "x", count: 257)).payload == nil)
		#expect(RemoteAPI.readSessionQueue(["entries": []]) == nil)
	}

	@Test func pushedQueueWinsOverLateListAndFailedFollowUpLeavesTranscriptUntouched() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var delayed: String?
		desktop.onRequest = { connection, request in
			switch request.method {
			case .sessionQueue: delayed = request.requestId
			case .sessionPrompt: try? connection.respond(requestId: request.requestId, success: true, payload: ["accepted": false])
			default: fallback?(connection, request)
			}
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		try await enableSessionTools(model, connection)
		let list = Task { await model.updateSessionQueue("s1", action: .list) }
		#expect(await eventually { delayed != nil })
		let box = model.transcriptBox("s1")
		try connection.emitEvent(.sessionState, payload: ["status": "running", "queue": pending], sessionId: "s1")
		#expect(await eventually { box.state.sessionState.queue?.entries.count == 1 })
		try connection.respond(requestId: #require(delayed), success: true, payload: emptyQueue)
		#expect(await list.value)
		#expect(box.state.sessionState.queue?.entries.count == 1)
		#expect(await !model.queueFollowUp("s1", draft: PromptDraft(text: "unsent")))
		#expect(box.state.items.isEmpty)
		#expect(model.lastError != nil)
		try connection.emitEvent(.sessionState, payload: ["status": "waiting_input", "pendingPlanReview": true], sessionId: "s1")
		#expect(await eventually { box.state.sessionState.pendingPlanReview == true })
		#expect(!model.canQueueFollowUp("s1"))
		#expect(await !model.updateSessionQueue("s1", action: .remove("m1")))
	}
}
