import Foundation
import Testing
@testable import AstraviaKit

/// Runs only when `scripts/interop.sh` (or a manual `interop-desktop.ts`) is
/// serving the desktop's real TypeScript LAN server and relay: proves the
/// Swift client and the desktop agree on the wire, the crypto and the flows.
nonisolated enum Interop {
	struct Info: Decodable, Sendable {
		let lanPort: Int
		let relayPort: Int
		let invite: String
		let relayOnlyInvite: String
		let filesInvite: String
	}

	static let info: Info? = {
		guard let path = ProcessInfo.processInfo.environment["ASTRAVIA_INTEROP_FILE"],
		      let data = FileManager.default.contents(atPath: path)
		else { return nil }
		return try? JSONDecoder().decode(Info.self, from: data)
	}()

	static let enabled = info != nil

	@MainActor static func platform() -> AppPlatform {
		AppPlatform.memory(createTransport: { url, options in WebSocketTransport(url: url, options: options) }, deviceName: "Interop iPhone")
	}
}

@Suite(.serialized, .enabled(if: Interop.enabled, "set ASTRAVIA_INTEROP_FILE via scripts/interop.sh"))
struct InteropTests {
	@Test func pairsOverTheLanAndMirrorsASessionEndToEnd() async throws {
		let info = try #require(Interop.info)
		let model = AppModel(platform: Interop.platform())
		model.start()
		#expect(await model.pairWithCode(info.invite))
		#expect(await eventually(timeoutMs: 5_000) { model.online })
		#expect(model.link.channel == .lan)
		#expect(await eventually(timeoutMs: 5_000) { model.sessions.contains { $0.id == "s-report" } })
		#expect(await eventually(timeoutMs: 5_000) { model.link.desktop?.deviceName == "Interop MacBook Pro" })

		await model.openSession("s-report")
		let history = model.transcript("s-report")
		#expect(history.items.count == 3, "a user message and two replies in a row")
		if case let .assistant(turn) = history.items[1] {
			#expect(turn.text.contains("| 模块 | 数量 |"))
			#expect(turn.tools.first?.toolName == "web_search")
		} else {
			Issue.record("expected an assistant turn in history")
		}

		let box = model.transcriptBox("s-report")
		#expect(await eventually { box.goalSnapshot != nil })
		#expect(await model.sessionGoal("s-report", .start("Review", replacing: nil)) == .ok)
		let active = try #require(box.goalSnapshot?.goal)
		#expect(active.objective == "Review" && active.tokensUsed == 15)
		#expect(await model.sessionGoal("s-report", .pause(active)) == .ok)
		let paused = try #require(box.goalSnapshot?.goal)
		#expect(paused.status == .paused)
		#expect(await model.sessionGoal("s-report", .clear(active)) == .conflict)
		#expect(await model.sessionGoal("s-report", .resume(paused)) == .ok)
		#expect(await model.sessionGoal("s-report", .clear(active)) == .ok)
		#expect(box.goalSnapshot?.goal == nil)

		let project = "/Users/dev/docs"
		let choices = try #require(await model.fileReferences(.project(project), query: "notes"))
		let reference = try #require(choices.entries.first)
		#expect(reference.path == "notes.txt" && !reference.isDirectory)
		let folders = try #require(await model.fileReferences(.project(project), query: "docs"))
		let folder = try #require(folders.entries.first)
		#expect(folder.path == "docs" && folder.isDirectory)
		let sessionId = try #require(await model.sendPrompt(nil, "帮我检查一下构建", projectCwd: project, references: [reference, folder]))
		#expect(await eventually(timeoutMs: 5_000) { model.transcript(sessionId).pendingQuestion != nil })
		let streamed = model.transcript(sessionId)
		if case let .assistant(turn) = streamed.items.last {
			#expect(turn.text.contains("收到：帮我检查一下构建"))
			#expect(turn.text.contains("[notes.txt] [docs]"))
			#expect(turn.thinking == "先确认需求，")
			#expect(turn.tools.first?.toolName == "bash")
		} else {
			Issue.record("expected a streamed assistant turn, got \(streamed.items)")
		}
		let question = try #require(streamed.pendingQuestion)
		await model.respond(sessionId, requestId: question.requestId, answers: [RemoteQuestionAnswer(question: question.questions[0].question, answers: ["继续"])])
		#expect(await eventually(timeoutMs: 5_000) { model.transcript(sessionId).sessionState.status == .completed })
		if case let .assistant(turn) = model.transcript(sessionId).items.last {
			#expect(turn.text.hasSuffix("好的，已按你的选择继续。"))
			#expect(!turn.streaming)
		}
		model.unpair()
	}

	/// Through the relay, where a chunk has to fit the relay's message limit.
	@Test func browsesAndReadsDesktopFilesInChunksThroughTheRelay() async throws {
		let info = try #require(Interop.info)
		let model = AppModel(platform: Interop.platform())
		model.start()
		#expect(await model.pairWithCode(info.filesInvite))
		#expect(await eventually(timeoutMs: 12_000) { model.online && model.isAvailable(.files) })
		#expect(model.link.channel == .relay)
		try await checkCommandLog(model)
		try await checkChatExport(model)

		let root = try await model.listFiles("s-report", path: "")
		#expect(root.path == "")
		#expect(root.entries.map(\.name).sorted() == ["docs", "notes.txt", "out", "report.html", "weekly.md"])
		// Build output is browsable but deliberately absent from the desktop reference index.
		let ignored = try #require(await model.fileReferences(.session("s-report"), query: "out"))
		#expect(ignored.entries.isEmpty)
		let out = try await model.listFiles("s-report", path: "out")
		#expect(out.entries.map(\.path).sorted() == ["out/big.bin", "out/data.csv"])

		// A reply's link, exactly as written.
		let weekly = try await model.statFile("s-report", path: "./weekly.md")
		#expect(weekly.path == "weekly.md")
		let text = try await model.readFile("s-report", weekly)
		#expect(String(data: text.data, encoding: .utf8)?.hasPrefix("# 第 38 周周报") == true)

		let create = try #require(DesktopFileOperation(model: model, sessionId: "s-report", parent: "", kind: .createFile))
		create.name = "../escape"
		#expect(!create.canSubmit)
		create.name = "weekly.md"
		#expect(await !create.submit())
		#expect(create.problem == .exists)
		create.name = "phone.md"
		try #require(await create.submit())
		let created = try await model.listFiles("s-report", path: "")
		let phone = try #require(created.entries.first { $0.name == "phone.md" })
		let rename = try #require(DesktopFileOperation(model: model, sessionId: "s-report", parent: "", kind: .rename, entry: phone))
		await rename.prepare()
		#expect(!rename.canSubmit)
		rename.name = "phone 2.md"
		try #require(await rename.submit())
		let renamed = try await model.statFile("s-report", path: "phone 2.md")
		let move = try #require(DesktopFileOperation(model: model, sessionId: "s-report", parent: "", kind: .move, entry: renamed.entry))
		await move.prepare()
		let destination = try #require(move.folders.first { $0.name == "out" })
		await move.list(destination.path)
		try #require(await move.submit())
		#expect(move.resultPath == "out/phone 2.md")
		let moved = try await model.statFile("s-report", path: "out/phone 2.md")
		let duplicate = try #require(DesktopFileOperation(model: model, sessionId: "s-report", parent: "out", kind: .copy, entry: moved.entry))
		await duplicate.prepare()
		duplicate.name = "duplicate.md"
		try #require(await duplicate.submit())
		let copied = try await model.statFile("s-report", path: "out/duplicate.md")
		let trash = try #require(DesktopFileOperation(model: model, sessionId: "s-report", parent: "out", kind: .trash, entry: copied.entry))
		await trash.prepare()
		#expect(await !trash.submit())
		#expect(trash.count == 1 && trash.bytes == 0)
		try #require(await trash.submit(confirmed: true))
		let refreshed = try await model.listFiles("s-report", path: "out")
		#expect(refreshed.entries.contains(moved.entry))
		#expect(!refreshed.entries.contains(copied.entry))

		let big = try await model.statFile("s-report", path: "out/big.bin")
		let content = try await model.readFile("s-report", big)
		#expect(content.data.count == 1_600_000, "three chunks through the relay")

		await #expect(throws: FileViewError.forbidden) { _ = try await model.statFile("s-report", path: "../.ssh/id_rsa") }
		await #expect(throws: FileViewError.forbidden) { _ = try await model.listFiles("s-report", path: "..") }
		await #expect(throws: FileViewError.notFound) { _ = try await model.statFile("s-report", path: "missing.md") }
		model.unpair()
	}

	@Test func fallsBackToTheRelayWhenTheLanIsUnreachable() async throws {
		let info = try #require(Interop.info)
		let model = AppModel(platform: Interop.platform())
		model.start()
		#expect(await model.pairWithCode(info.relayOnlyInvite))
		#expect(await eventually(timeoutMs: 12_000) { model.online })
		#expect(model.link.channel == .relay)
		#expect(await eventually(timeoutMs: 5_000) { !model.sessions.isEmpty })
		await model.openSession("s-build")
		#expect(model.transcript("s-build").items.count == 1)
		var restored = PromptDraft()
		let recall = await model.recallFollowUp("s-build", itemId: "q-build") { restored = $0; return true }
		try #require(recall == .restored)
		#expect(restored.materials?.files.first?.name == "notes.txt")
		#expect(restored.materials?.contextCount == 1)
		#expect(model.transcript("s-build").sessionState.queue?.entries.isEmpty == true)
		restored.text = "Edited on phone"
		#expect(await model.queueFollowUp("s-build", draft: restored))
		#expect(model.transcript("s-build").sessionState.queue?.entries.first?.displayText == "Edited on phone")

		// The largest attachment the phone sends must fit one sealed frame through the real relay.
		await model.loadModels("s-report")
		#expect(model.models["s-report"]?.map(\.key) == ["anthropic/claude-opus-5", "zai/glm-5"])
		#expect(await model.configure("s-report", modelKey: "zai/glm-5", thinkingLevel: "max"))
		#expect(model.transcript("s-report").sessionState.thinkingLevel == "max")
		let largest = PromptAttachment(kind: .file, name: "largest.bin", mimeType: "application/octet-stream", data: Data((0 ..< RemoteAPI.maxUploadBytes).map { UInt8(truncatingIfNeeded: $0 &* 31) }))
		#expect(await model.sendPrompt("s-report", "看附件", attachments: [largest]) == "s-report")
		#expect(model.lastError == nil)
		#expect(await eventually(timeoutMs: 8_000) {
			if case let .assistant(turn) = model.transcript("s-report").items.last { return turn.text.contains("largest.bin \(RemoteAPI.maxUploadBytes)B") }
			return false
		})
		model.unpair()
	}

	private func checkChatExport(_ model: AppModel) async throws {
		let chat = try await model.exportChat("s-export")
		let body = "## \(L10n.Timeline.question)\n\nFirst question\n\n## \(L10n.Timeline.answer)\n\n" +
			String(repeating: "段落", count: 72_000) + "🦉\nLast reply  \n"
		#expect(chat.markdown == "# \(L10n.ChatExport.untitled)\n\n" + body)
		#expect(chat.preview.joined() == chat.markdown)
		#expect(chat.preview.count > 1)
		#expect(!chat.markdown.contains("hidden thoughts") && !chat.markdown.contains("private"))
		#expect(try await model.exportChat("s-empty-export").markdown.isEmpty)
		let file = try await model.exportChatHTML("s-export")
		#expect(file.html.contains("First question") && file.html.contains("🦉\nLast reply"))
		#expect(file.html.contains("data:image/png;base64,iVBORw0KGgo="))
		#expect(!file.html.contains("hidden thoughts"))
		#expect(try await model.exportChatHTML("s-empty-export").html.isEmpty)
	}

	private func checkCommandLog(_ model: AppModel) async throws {
		let snapshot = await model.fetchSessionActivity("s-report")
		let task = try #require(snapshot.backgroundTasks.first { $0.kind == "bash" })
		let log = try await model.taskOutput("s-report", taskId: task.id)
		#expect(log.text.utf16.count == 128 * 1024 + 14)
		#expect(log.rows(matching: "Last") == ["Last match"])
		#expect(log.text.hasSuffix("🦉\nLast match\r\n"))
	}

	@Test func reviewsARequestAndManagesWorkOnThePairedComputer() async throws {
		let info = try #require(Interop.info)
		let model = AppModel(platform: Interop.platform())
		model.start()
		defer { model.unpair() }
		try #require(await model.pairManually("127.0.0.1:\(info.lanPort)"))
		try #require(await eventually(timeoutMs: 5_000) { model.online && model.link.desktop?.automationManagement == true })

		await model.openSession("s-report")
		let history = model.transcript("s-report")
		let tool = try #require(history.items.compactMap { item -> ToolCard? in
			guard case let .assistant(turn) = item else { return nil }
			return turn.tools.first
		}.first)
		let output = try await model.toolOutput("s-report", tool: tool)
		#expect(output.rows(matching: "last") == ["Last match"])
		try await checkCommandLog(model)
		try await checkChatExport(model)
		#expect(await model.sendPrompt("s-report", "review report access") == "s-report")
		try #require(await eventually(timeoutMs: 5_000) { model.approvals.items.first?.target == "/notes/report.md" })
		let request = try #require(model.approvals.items.first)
		try await model.approvals.respond(request, allow: true)
		await model.approvals.refresh()
		#expect(model.approvals.items.isEmpty && model.approvals.problem == nil)

		await model.refreshProjects()
		let cwd = try #require(model.projects.first { $0.name == "docs" }?.cwd)
		let choices = try #require(await model.automationModels())
		let chosen = RemoteAutomationModel(key: "zai/glm-5", reasoning: "max")
		#expect(choices.contains { $0.key == chosen.key && $0.thinkingLevels.contains("max") })
		let chatPreference = model.lastModelChoice
		await model.loadSkills(cwd: cwd)
		let skills = try #require(model.skillCatalog(cwd: cwd).forAutomation.options)
		let shortcut = try #require(TaskSkillShortcut("/rel Agenda"))
		let release = try #require(skills.matching(shortcut.query).first)
		#expect(!skills.contains { $0.kind == .scene })
		var instructions = shortcut.selecting(release, cwd: cwd)
		#expect(instructions.body == "Agenda" && !instructions.needsReview(cwd: cwd))
		let startMs = floor(WallClock.nowMs())
		let single = RemoteAutomationCreateRequest(name: "Agenda", prompt: instructions.prompt, scheduleKind: "once", at: startMs + 3_600_000, projectCwd: cwd, agentProfileId: "a")
		#expect(await model.createAutomation(single))
		#expect(model.automations.first?.prompt == "@skill:release Agenda")
		#expect(model.automations.first?.scheduleSummary == "Once " + cwd)
		#expect(model.automations.first?.agentProfileId == "a" && model.automations.first?.agentName == "Reviewer")
		#expect(model.automations.first?.enabled == true)
		let scheduled = try #require(model.automations.first)
		let startTime = Date(timeIntervalSince1970: startMs / 1000)
		let fireTime = try #require(scheduled.upcomingRun(after: startTime))
		#expect(scheduled.createdAt != nil && scheduled.nextRunAt == single.at)
		#expect(AutomationCountdown(remaining: fireTime.timeIntervalSince(startTime)) == .hours(1))
		var paused = single
		paused.enabled = false
		#expect(await model.createAutomation(paused))
		#expect(model.automations.first?.listCategory == .paused)
		#expect(model.automations.first?.upcomingRun(after: startTime) == nil)
		let dedicated = RemoteAutomationCreateRequest(name: "Research", prompt: "Review", projectCwd: cwd, enabled: false, model: chosen, agentProfileId: "a", dedicated: true)
		#expect(await model.createAutomation(dedicated))
		let pending = try #require(model.automations.first)
		#expect(pending.awaitingSession && pending.projectCwd == cwd && pending.agentProfileId == "a" && pending.model == chosen)
		#expect(pending.listCategory == .paused)
		#expect(model.link.desktop?.automationCron == true)
		var custom = RemoteAutomationCreateRequest(name: "Weekdays", prompt: "Review", scheduleKind: "custom", cron: "70 9 * * 1-5")
		#expect(await model.automationPreview(custom) == .invalid)
		custom.cron = "*/15 8-18 * * 1-5"
		let requestedAt = WallClock.nowMs()
		guard case let .ready(next) = await model.automationPreview(custom) else { Issue.record("Missing cron preview"); return }
		#expect(next.nextRunAt > requestedAt)
		var calendar = Calendar(identifier: .gregorian)
		calendar.timeZone = try #require(TimeZone(identifier: next.timeZone))
		let fire = Date(timeIntervalSince1970: next.nextRunAt / 1000)
		#expect((2...6).contains(calendar.component(.weekday, from: fire)))
		#expect((8...18).contains(calendar.component(.hour, from: fire)))
		#expect(calendar.component(.minute, from: fire).isMultiple(of: 15))
		#expect(await model.createAutomation(custom))
		#expect(model.automations.first?.timing?.cron == custom.cron)
		var plan = RemoteAutomationCreateRequest(name: "Hourly notes", prompt: "Review", scheduleKind: "hourly", minute: 45)
		let before = WallClock.nowMs()
		guard case let .ready(preview) = await model.automationPreview(plan) else { Issue.record("Missing hourly preview"); return }
		#expect(preview.nextRunAt > before && TimeZone(identifier: preview.timeZone) != nil)
		#expect(await model.createAutomation(plan))
		#expect(model.automations.first?.timing == plan.timing)
		let existing = try #require(model.sessions.first { $0.allowsAutomation(in: cwd) })
		plan.scheduleKind = "monthly"
		plan.monthDays = [31, 1]
		plan.enabled = false
		plan.lastDay = true
		plan.projectCwd = cwd
		plan.boundSessionId = existing.id
		#expect(await model.createAutomation(plan))
		#expect(model.automations.first?.timing?.monthDays == [1, 31] && model.automations.first?.timing?.lastDay == true)
		#expect(model.automations.first?.listCategory == .paused)
		var daily = RemoteAutomationCreateRequest(name: "Docs", prompt: "Review the links", projectCwd: cwd, boundSessionId: existing.id, model: chosen)
		#expect(await model.createAutomation(daily))
		#expect(model.automations.first?.targetMode == "same-session" && model.automations.first?.boundSessionId == existing.id)
		#expect(model.automations.first?.model == chosen)
		daily.projectCwd = model.conversationCwd
		#expect(await !model.createAutomation(daily))
		daily.boundSessionId = "s-report"
		#expect(await model.createAutomation(daily))
		#expect(model.automations.first?.boundSessionId == "s-report")
		await model.refreshAutomations()
		let task = try #require(model.automations.first { $0.id == "digest" })
		#expect(task.createdAt == 0)
		#expect(task.lastRunDate == Date(timeIntervalSince1970: 123.456))
		#expect(task.upcomingRun(after: .distantPast) == nil)
		let projectRuns = AutomationHistorySource.project(task.projectCwd)
		let page = try #require(await model.automationHistory(projectRuns))
		#expect(page.hasMore && page.records.first?.taskName == task.name)
		let olderRun = try #require(await model.automationHistory(projectRuns, before: page.records.last?.id))
		#expect(!olderRun.hasMore && olderRun.records.first?.taskName == "Link audit")
		#expect(olderRun.records.first?.sessionId == "s-docs")
		let policy = try #require(task.policy)
		#expect(policy.notifyClaw && policy.precheckTimeoutSeconds == 30)
		#expect(policy.webhooks?.count == 2 && policy.webhooks?.when == .failure)
		#expect(await model.latestAutomationSession(task) == .available("s-report"))
		#expect(task.running && task.runId == "run-1")
		let taskChanges = model.automationChanges
		#expect(await model.stopAutomation(task) == .requested)
		#expect(await eventually { model.automationChanges > taskChanges })
		#expect(model.automations.first?.running == false)
		#expect(model.automations.first?.enabled == task.enabled)
		#expect(await model.stopAutomation(task) == .changed)
		let stopped = try #require(model.automations.first)
		#expect(await model.runAutomation(stopped))
		let manual = try #require(model.automations.first)
		#expect(manual.runId == "manual-1" && manual.enabled == stopped.enabled)
		#expect(await !model.runAutomation(manual))
		#expect(await model.stopAutomation(manual) == .requested)
		let pdf = try #require(skills.first { $0.name == "pdf" })
		instructions = AutomationInstruction(task.prompt, cwd: cwd)
		instructions.select(pdf.reference, cwd: cwd)
		var update = RemoteAutomationCreateRequest(name: "Morning", prompt: instructions.prompt, projectCwd: cwd, model: chosen, agentProfileId: "a")
		#expect(await model.updateAutomation(task, with: update) == .saved)
		#expect(await model.updateAutomation(task, with: update) == .conflict)
		let selected = try #require(model.automations.first { $0.id == task.id })
		#expect(selected.model == chosen)
		#expect(selected.prompt == "@skill:pdf " + task.prompt)
		instructions = AutomationInstruction(selected.prompt, cwd: cwd)
		instructions.select(nil, cwd: cwd)
		update.prompt = instructions.prompt
		#expect(selected.agentProfileId == "a" && selected.agentName == "Reviewer")
		#expect(update.updatePayload(selected, projects: model.projects)?["agentProfileId"] == nil)
		#expect(update.updatePayload(selected, projects: model.projects)?["model"] == nil)
		update.model = nil
		#expect(update.updatePayload(selected, projects: model.projects)?["model"] == .null)
		update.agentProfileId = nil
		#expect(update.updatePayload(selected, projects: model.projects)?["agentProfileId"] == .null)
		#expect(await model.updateAutomation(selected, with: update) == .saved)
		#expect(model.automations.first?.prompt == task.prompt)
		#expect(model.automations.first?.model == nil)
		#expect(model.automations.first?.agentProfileId == nil)
		#expect(model.lastModelChoice == chatPreference)
		let cleared = try #require(model.automations.first { $0.id == task.id })
		plan.boundSessionId = nil
		#expect(await model.updateAutomation(cleared, with: plan) == .saved)
		let monthly = try #require(model.automations.first { $0.id == task.id })
		#expect(monthly.timing == plan.timing)
		let taskUpdate = try #require(plan.updatePayload(monthly, projects: model.projects))
		#expect(taskUpdate["timing"] == nil && taskUpdate["policy"] == nil)
		plan.retarget = true
		plan.projectCwd = existing.projectCwd
		plan.boundSessionId = existing.id
		#expect(await model.updateAutomation(monthly, with: plan) == .saved)
		let fixed = try #require(model.automations.first { $0.id == task.id })
		#expect(fixed.policy == policy)
		#expect(fixed.boundSessionId == existing.id && fixed.projectCwd == existing.projectCwd)
		plan.boundSessionId = nil
		plan.dedicated = true
		#expect(await model.updateAutomation(fixed, with: plan) == .saved)
		let pendingTask = try #require(model.automations.first { $0.id == task.id })
		#expect(pendingTask.awaitingSession && pendingTask.timing == monthly.timing)
		plan.dedicated = false
		#expect(await model.updateAutomation(pendingTask, with: plan) == .saved)
		#expect(model.automations.first { $0.id == task.id }?.targetMode == "new-session")
		let runs = await model.automationHistory(task.id)
		#expect(runs?.records.first?.sessionId == "s-report")
		#expect(runs?.records.first?.durationMs == 61000)
		#expect(runs?.records.first(where: { $0.notificationFailed })?.status == "success")
		#expect(runs?.records.last?.missedUntil == 61000)

		let finalTask = try #require(model.automations.first { $0.id == task.id })
		custom.projectCwd = finalTask.projectCwd
		let mixed = try #require(AutomationCron("*/15 9 L * 5-7"))
		custom.cron = try #require(mixed.replacing(.hour, with: [9, 10, 11]))
		#expect(custom.cron == "*/15 9-11 L * 5-7")
		guard case let .ready(mixedPreview) = await model.automationPreview(custom) else {
			Issue.record("The desktop could not preview the edited expression")
			return
		}
		let nextDate = Date(timeIntervalSince1970: mixedPreview.nextRunAt / 1000)
		let days = try #require(calendar.range(of: .day, in: .month, for: nextDate))
		let lastDay = calendar.component(.day, from: nextDate) == days.last
		let dayOfWeek = calendar.component(.weekday, from: nextDate)
		#expect(lastDay || [1, 6, 7].contains(dayOfWeek))
		#expect((9...11).contains(calendar.component(.hour, from: nextDate)))
		#expect(await model.updateAutomation(finalTask, with: custom) == .saved)
		let customTask = try #require(model.automations.first { $0.id == task.id })
		#expect(customTask.timing?.cron == custom.cron)
		custom.name = "Morning review"
		#expect(custom.updatePayload(customTask, projects: model.projects)?["timing"] == nil)
		#expect(await model.updateAutomation(customTask, with: custom) == .saved)
		await model.refreshAutomations()
		#expect(model.automations.first?.timing?.cron == custom.cron)

		let saved = try #require(model.automations.first { $0.id == task.id })
		var expanded = AutomationInstruction("@skill:release\n# Before", cwd: saved.projectCwd)
		expanded.body = "# Notes\n\n- Item\n- Next\n\n```text\n  indented\n```"
		#expect(MarkdownBlock.parse(expanded.body) == [.heading(1, "Notes"), .bullets(["Item", "Next"]), .code("  indented")])
		custom.prompt = expanded.prompt
		#expect(await model.updateAutomation(saved, with: custom) == .saved)
		await model.refreshAutomations()
		let reopened = try #require(model.automations.first { $0.id == task.id })
		#expect(reopened.prompt == "@skill:release\n" + expanded.body)
		#expect(AutomationInstruction(reopened.prompt, cwd: reopened.projectCwd) == expanded)
		#expect(reopened.timing == saved.timing && reopened.projectCwd == saved.projectCwd)
		#expect(reopened.createdAt == task.createdAt)

		await model.refreshKnowledge()
		let base = try #require(model.knowledgeBases.first)
		guard case .loaded(let newest) = await model.knowledgeRecord() else {
			Issue.record("Expected latest processing record"); return
		}
		#expect(newest.items.first?.kind == .timeout)
		let previousID = try #require(newest.olderId)
		guard case .loaded(let older) = await model.knowledgeRecord(previousID) else {
			Issue.record("Expected previous processing record"); return
		}
		#expect(older.items.first?.kind == .rate && older.newerId == newest.id)
		let directory = KnowledgeDirectory(model: model, kbId: base.id, relPath: "")
		await directory.load()
		#expect(directory.entries.count == 2)
		directory.startSelection()
		directory.toggleAll()
		#expect(directory.wikiCount == 2)
		directory.prepare(.deleteWiki)
		await directory.confirm()
		#expect(directory.entries.map(\.name).sorted() == ["guide.md", "notes.md"])
		#expect(directory.entries.allSatisfy { !$0.hasWiki })
		directory.startSelection()
		directory.toggleAll()
		directory.prepare(.deleteEntries)
		await directory.confirm()
		#expect(directory.entries.isEmpty)
		#expect(model.knowledgeBases.first?.fileCount == 0)

		let batch = RemoteBatchCreateRequest(name: "Docs", prompt: "Review", folders: [cwd], concurrency: 1, fullAccess: false)
		#expect(await model.createBatchProject(batch) == .created)
		#expect(model.batchProjects.first?.tasks.first?.status == "pending")

		await model.refreshTeams()
		let team = try #require(model.agentTeams.first)
		var draft = TeamMembersDraft(team)
		let expert = try #require(model.agentProfiles.first)
		draft.add(expert)
		draft.leader = try #require(draft.members.first { $0.profileId == expert.id }?.id)
		#expect(await model.updateTeamMembers(draft) == .saved)
		#expect(model.agentTeams.first?.members.first { $0.isLeader }?.name == expert.name)
		let review = try #require(await model.createTeamSession(teamId: "t"))
		let reviewFile = PromptAttachment(kind: .file, name: "review.txt", mimeType: "text/plain", data: Data("review".utf8))
		#expect(await model.sendTeamMessage(sessionId: review.session.id, text: "", attachments: [reviewFile]))
		let reopenedReview = try #require(await model.getTeamSession(sessionId: review.session.id))
		#expect(reopenedReview.messages.last?.attachmentNames == ["review.txt"])

		let long = "s-timeline"
		await model.openSession(long)
		#expect(model.transcript(long).hasOlder)
		#expect(!model.transcript(long).items.contains { $0.id == "timeline-2" })
		let initial = try #require(await model.timeline(long, query: ""))
		#expect(initial.hasMore && initial.hits.first?.id == "timeline-126")
		let second = try #require(await model.timeline(long, query: "", after: initial))
		#expect(second.hits.count > initial.hits.count)
		#expect(await model.timeline(long, query: "other", after: second) == nil)
		let matches = try #require(await model.timeline(long, query: "[needle]"))
		let answer = try #require(matches.hits.first)
		#expect(answer.kind == .assistant && answer.snippet.contains("🦉") && matches.hits.count == 1)
		let destination = await model.locateMessage(long, hit: answer, query: matches.query)
		#expect(destination == "timeline-2-text-b1")
		#expect(model.transcript(long).items.last?.id == "timeline-126")
		#expect(model.transcript(long).items.count == 127)

		let id = "s-versions"
		await model.openSession(id)
		guard case let .ready(page) = await model.messageVersions(id), let first = page.messages.first else {
			Issue.record("Version page unavailable")
			return
		}
		#expect(first.text == "Original prompt")
		#expect(await model.changeMessageVersion(id, page: page, item: first, action: .edit("Corrected prompt")) == .changed)
		try #require(await eventually(timeoutMs: 5_000) { model.transcript(id).stale })
		#expect(!model.transcript("s-report").stale)
		await model.openSession(id)
		#expect(!model.transcript(id).stale)
		#expect(await model.changeMessageVersion(id, page: page, item: first, action: .fork) == .conflict)
		guard case let .ready(next) = await model.messageVersions(id), let edited = next.messages.first else {
			Issue.record("Edited version missing")
			return
		}
		#expect(edited.index == 1 && edited.count == 2 && edited.text == "Corrected prompt")
		let note = PromptAttachment(kind: .file, name: "notes.txt", mimeType: "text/plain", data: Data("Note".utf8))
		let image = PromptAttachment(kind: .image, name: "sample.jpg", mimeType: "image/jpeg", data: Data([1, 2]))
		#expect(await model.changeMessageVersion(id, page: next, item: edited, action: .revise("With files", keep: [], adding: [note, image])) == .changed)
		guard case let .ready(rich) = await model.messageVersions(id), let withFiles = rich.messages.first else {
			Issue.record("Missing uploaded materials")
			return
		}
		#expect(withFiles.materials.compactMap(\.name) == ["notes.txt", "sample.jpg"])
		await model.openSession(id)
		guard case let .user(_, firstRevision, _, firstFiles) = model.transcript(id).items.last else {
			Issue.record("Missing revised user message")
			return
		}
		#expect(firstRevision == "With files" && firstFiles.map(\.name) == ["notes.txt", "sample.jpg"])
		#expect(await model.changeMessageVersion(id, page: rich, item: withFiles, action: .revise("With files", keep: [0], adding: [])) == .changed)
		guard case let .ready(one) = await model.messageVersions(id), let kept = one.messages.first else {
			Issue.record("Missing retained material")
			return
		}
		#expect(kept.materials.compactMap(\.name) == ["notes.txt"])
		await model.openSession(id)
		guard case let .user(_, secondRevision, _, secondFiles) = model.transcript(id).items.last else {
			Issue.record("Missing revised attachment list")
			return
		}
		#expect(secondRevision == firstRevision && secondFiles.map(\.name) == ["notes.txt"])
		#expect(await model.changeMessageVersion(id, page: one, item: kept, action: .previous) == .changed)
		#expect(await model.changeMessageVersion(id, page: rich, item: withFiles, action: .previous) == .changed)
		#expect(await model.changeMessageVersion(id, page: next, item: edited, action: .previous) == .changed)
		guard case let .forked(fork) = await model.changeMessageVersion(id, page: page, item: first, action: .fork) else {
			Issue.record("Fork unavailable")
			return
		}
		#expect(model.session(fork.id)?.title == "Original prompt")
		await model.openSession(fork.id)
		#expect(model.transcript(fork.id).items.count == 1)
		await model.openSession(id)
		#expect(model.transcript(id).items.count == 1)
		#expect(await model.changeMessageVersion(id, page: next, item: edited, action: .delete) == .conflict)
		#expect(await model.changeMessageVersion(id, page: page, item: first, action: .delete) == .changed)
		try #require(await eventually(timeoutMs: 5_000) { model.transcript(id).stale })
		await model.openSession(id)
		#expect(!model.transcript(id).stale && model.transcript(id).items.isEmpty)
		#expect(model.transcript(fork.id).items.count == 1)
		guard case let .ready(empty) = await model.messageVersions(id) else {
			Issue.record("History unavailable after deleting the last prompt")
			return
		}
		#expect(empty.messages.isEmpty)

		guard case let .catalog(catalog) = await model.projectRequest(.catalog), let project = catalog.projects.first else {
			Issue.record("Project list unavailable")
			return
		}
		let rename = ProjectRequest.manage(catalog.version, .rename(project.id, "Documents"))
		#expect(await model.projectRequest(rename) == .saved)
		#expect(await model.projectRequest(rename) == .problem(.conflict))
		guard case let .catalog(updated) = await model.projectRequest(.catalog),
		      case let .git(git) = await model.projectRequest(.git(project.id)),
		      let file = git.changes.first else {
			Issue.record("Missing managed repository")
			return
		}
		#expect(updated.projects.first?.name == "Documents")
		#expect(await model.projectRequest(.manage(updated.version, .exportZip(project.id))) == .pending)
		guard case let .catalog(export) = await model.projectRequest(.catalog) else {
			Issue.record("Expected the export result")
			return
		}
		#expect(export.job?.kind == .exportZip)
		#expect(export.job?.status == .done)
		#expect(export.job?.name == "Documents")
		#expect(file.canStage && !git.canCommit && git.current == "main")
		guard case let .preview(diff) = await model.projectRequest(.change(project.id, git.version, .preview(file.path))) else {
			Issue.record("Expected project diff")
			return
		}
		#expect(diff.unstaged == "+docs")
		let stage = ProjectRequest.change(project.id, git.version, .stage(file.path))
		#expect(await model.projectRequest(stage) == .saved)
		#expect(await model.projectRequest(stage) == .problem(.conflict))
		guard case let .git(staged) = await model.projectRequest(.git(project.id)), staged.canCommit else {
			Issue.record("Expected staged changes")
			return
		}
		#expect(await model.projectRequest(.change(project.id, staged.version, .commit("Docs"))) == .saved)
		guard case let .git(clean) = await model.projectRequest(.git(project.id)), !clean.dirty,
		      let tree = clean.worktrees.first,
		      case let .session(chat) = await model.projectRequest(.change(project.id, clean.version, .chat(tree.id))) else {
			Issue.record("Expected a worktree session")
			return
		}
		#expect(model.session(chat.id)?.title == "Task")
		#expect(model.session(chat.id)?.worktree?.branch == "task")
		#expect(await model.projectRequest(.change(project.id, clean.version, .pullRequest(42))) == .pending)
		guard case let .git(declined) = await model.projectRequest(.git(project.id)) else {
			Issue.record("Expected the PR decision")
			return
		}
		#expect(declined.job?.kind == .pullRequest)
		#expect(declined.job?.status == .declined)
		#expect(declined.job?.active == false)
		try await checkDesktopSettings(model)
		try await checkDevelopmentTools(model)
	}

	private func checkDevelopmentTools(_ model: AppModel) async throws {
		let terminal = try #require(model.sessionTerminal("s-report"))
		await terminal.open()
		try #require(terminal.phase == .ready)
		#expect(await terminal.write("pwd\r"))
		let deadline = Date().addingTimeInterval(3)
		repeat {
			await terminal.read()
		} while terminal.phase == .ready && !terminal.text.contains("/workspace/docs") && Date() < deadline
		#expect(terminal.text.contains("/workspace/docs"))
		#expect(await terminal.resize(columns: 120))
		#expect(terminal.width == 120)
		await terminal.close()
		#expect(terminal.phase == .closed)

		let report = try await model.sessionDiagnostics("s-report")
		#expect(report.requests.first?.model == "Chat")
		#expect(report.requests.first?.inputTokens == 12)
		#expect(report.filteredTools(.error).first?.name == "read")
		#expect(report.workflows.first?.done == 2)

		let catalog = try await model.desktopSSH()
		let host = try #require(catalog.hosts.first { $0.id == "dev" })
		#expect(try await model.manageDesktopSSH(.testHost(host), in: catalog) == .tested(true))
		let action = DesktopSSHAction.openForward(host, remotePort: 3000, localPort: 13000, label: "Preview")
		#expect(try await model.manageDesktopSSH(action, in: catalog) == .changed(localPort: 13000))
		let opened = try await model.desktopSSH()
		let forward = try #require(opened.forwards.first { $0.localPort == 13000 })
		#expect(try await model.manageDesktopSSH(.closeForward(forward), in: opened) == .changed(localPort: nil))
		let closed = try await model.desktopSSH()
		#expect(closed.forwards == catalog.forwards)
	}

	private func checkDesktopSettings(_ model: AppModel) async throws {
		var settings = try await model.knowledgeSettings()
		settings.enabled = true
		settings.intervalMinutes = 10
		settings.concurrency = 4
		settings.modelKey = "acme/chat"
		settings.reasoningLevel = "high"
		#expect(try await model.testKnowledgeModel("acme/chat"))
		let saved = try await model.saveKnowledgeSettings(settings)
		#expect(saved.revision != settings.revision && saved.enabled)
		#expect(saved.intervalMinutes == 10 && saved.concurrency == 4)
		#expect(saved.modelKey == "acme/chat" && saved.reasoningLevel == "high")
		#expect(try await model.knowledgeSettings() == saved)

		var delivery = try await model.automationNotifications("digest")
		#expect(delivery.webhookIds == ["notes", "team"] && delivery.notifyClaw)
		delivery.webhookIds = ["notes"]
		delivery.notifyClaw = false
		delivery.when = .success
		delivery.template = "{{name}} {{reply}}"
		let after = try await model.saveAutomationNotifications(delivery)
		#expect(after.updatedAt > delivery.updatedAt && after.template == delivery.template)
		#expect(after.when == .success && !after.notifyClaw && after.webhookIds == ["notes"])
		#expect(try await model.automationNotifications("digest") == after)
		let policy = try #require(model.automations.first { $0.id == "digest" }?.policy)
		#expect(policy.webhooks?.count == 1 && policy.precheckTimeoutSeconds == 30)

		let catalog = try await model.desktopIntegrations()
		let item = try #require(catalog.items.first { $0.kind == .provider && $0.id == "acme" })
		#expect(try await model.manageDesktopIntegration(.test(item), in: catalog) == .tested(ok: true, toolCount: nil))
		#expect(try await model.manageDesktopIntegration(.setEnabled(item, false), in: catalog) == .changed)
		let refreshed = try await model.desktopIntegrations()
		#expect(refreshed.revision != catalog.revision && refreshed.items.first?.enabled == false)
	}

	@Test func startsAnExpertChatInTheSelectedProjectAndChecksTheReceiptBeforeSending() async throws {
		let info = try #require(Interop.info)
		let model = AppModel(platform: Interop.platform())
		model.start()
		defer { model.unpair() }
		try #require(await model.pairManually("127.0.0.1:\(info.lanPort)"))
		try #require(await eventually(timeoutMs: 5_000) { model.online && model.link.desktop?.sessionAgents == true })
		await model.refreshProjects()
		let cwd = try #require(model.projects.first { $0.name == "docs" }?.cwd)
		let experts = try #require(await model.sessionAgents())
		let reviewer = try #require(experts.first { $0.libraryHandle == "review" })
		let local = try #require(model.startSession("Check docs", projectCwd: cwd, agentProfileId: reviewer.id))
		#expect(model.isStarting(local))
		#expect(model.transcript(local).items.count == 1)
		try #require(await eventually(timeoutMs: 5_000) {
			model.resolve(local) != local && model.transcript(model.resolve(local)).pendingQuestion != nil
		})
		let target = model.resolve(local)
		#expect(model.session(target)?.projectCwd == cwd)
		guard case let .assistant(turn) = model.transcript(target).items.last else {
			Issue.record("Expert reply missing")
			return
		}
		#expect(turn.text.contains("Check docsReviewer"))

		var restored = false
		let failed = try #require(model.startSession("Keep draft", agentProfileId: "removed") { restored = true })
		try #require(await eventually(timeoutMs: 5_000) { restored })
		#expect(model.resolve(failed) == failed)
		#expect(model.lastError == L10n.SessionAgent.unavailable)
		#expect(RemoteAPI.readSessionAgents(["agents": [["id": "team-copy", "name": "Copy"]]]) == nil)
		#expect(RemoteAPI.readSessionAgents(["agents": []]) == [])
	}

	@Test func pairsManuallyWithVerificationCodeAndCredentialHandOver() async throws {
		let info = try #require(Interop.info)
		let model = AppModel(platform: Interop.platform())
		model.start()
		var sawCode = false
		let observer = Task {
			while !Task.isCancelled {
				if case let .awaitingApproval(code, _) = model.pairing, code.count == 6 { sawCode = true }
				try? await Task.sleep(nanoseconds: 5_000_000)
			}
		}
		#expect(await model.pairManually("127.0.0.1:\(info.lanPort)"))
		observer.cancel()
		#expect(sawCode)
		#expect(model.desktop?.desktopName == "Interop MacBook Pro")
		#expect(await eventually(timeoutMs: 5_000) { model.online })
		#expect(model.link.channel == .lan)
		model.unpair()
	}

	@Test func refusesAnInviteWithAForeignIdentityKey() async throws {
		let info = try #require(Interop.info)
		var invite = try PairingURI.parse(info.invite)
		invite.desktopIdentityKey = Base64URL.encode(RemoteIdentityKeyPair.generate().publicKey)
		invite.relayBaseUrl = nil
		let model = AppModel(platform: Interop.platform())
		model.start()
		#expect(await model.pairWithCode(PairingURI.build(invite)) == false)
		#expect(model.pairing == .failed(.unauthorized) || model.pairing == .failed(.unreachable))
		#expect(!model.paired)
	}
}
