import XCTest

/// Drives the real app. The end-to-end flow needs the interop harness
/// (`scripts/ui-test.sh` starts it and passes the invite through the
/// `ASTRAVIA_UITEST_INVITE` environment variable); without it only the first-run
/// pairing guide and scanner are checked. The app is pinned to Simplified Chinese because
/// the assertions read its copy; it otherwise follows the system language.
final class AstraviaUITests: XCTestCase {
	private var shotDirectory: String? { ProcessInfo.processInfo.environment["ASTRAVIA_UITEST_SHOTS"].flatMap { $0.isEmpty ? nil : $0 } }
	private var invite: String? { ProcessInfo.processInfo.environment["ASTRAVIA_UITEST_INVITE"] }
	private var appearance: String { ProcessInfo.processInfo.environment["ASTRAVIA_UITEST_APPEARANCE"] ?? "dark" }

	private let chinese = ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]

	override func setUp() {
		continueAfterFailure = false
	}

	@MainActor private func openWorkspaceSession(_ id: String = "s-report") throws -> XCUIApplication {
		let app = XCUIApplication()
		let uri = try XCTUnwrap(invite, "run through scripts/ui-test.sh to provide a desktop")
		app.launchArguments = ["-AstraviaEphemeralStorage", "-AstraviaPairURI", uri, "-AstraviaOpenSession", id] + chinese
		app.launch()
		XCTAssertTrue(app.buttons["chat.modelMenu"].waitForExistence(timeout: 15))
		return app
	}

	@MainActor private func openWorkspaceDrawer() throws -> XCUIApplication {
		let app = try openWorkspaceSession()
		app.buttons["drawer.open"].tap()
		XCTAssertTrue(app.buttons["定时任务"].waitForExistence(timeout: 5))
		return app
	}

	@MainActor func testTerminalWaitsForStartShowsOutputAndStopsOnConfirmation() throws {
		let app = try openWorkspaceSession()
		app.buttons["chat.more"].tap()
		let terminal = app.buttons["chat.terminal"]
		XCTAssertTrue(terminal.waitForExistence(timeout: 5))
		terminal.tap()
		let open = app.buttons["terminal.open"]
		XCTAssertTrue(open.waitForExistence(timeout: 5))
		let field = app.textFields["terminal.input"]
		XCTAssertFalse(field.exists)
		open.tap()
		XCTAssertTrue(field.waitForExistence(timeout: 5))
		field.tap()
		field.typeText("pwd")
		app.buttons["terminal.enter"].tap()
		let output = app.staticTexts["terminal.output"]
		XCTAssertTrue(waitForLabel(output, containing: "/workspace/docs"))
		app.buttons["terminal.end"].tap()
		app.alerts.buttons["结束终端"].tap()
		XCTAssertTrue(open.waitForExistence(timeout: 5))
		XCTAssertFalse(field.exists)
	}

	@MainActor func testDiagnosesAModelRequestAndFiltersFailedToolsBeforeCheckingWorkflows() throws {
		let app = try openWorkspaceSession()
		app.buttons["chat.more"].tap()
		let diagnostics = app.buttons["chat.diagnostics"]
		XCTAssertTrue(diagnostics.waitForExistence(timeout: 5))
		diagnostics.tap()
		XCTAssertTrue(app.staticTexts["acme · Chat"].waitForExistence(timeout: 5))
		let tabs = app.segmentedControls["diagnostics.tabs"]
		tabs.buttons["工具调用"].tap()
		let filter = app.descendants(matching: .any)["diagnostics.filter"]
		XCTAssertTrue(filter.waitForExistence(timeout: 5))
		filter.tap()
		app.buttons["失败"].firstMatch.tap()
		XCTAssertTrue(app.staticTexts["read"].waitForExistence(timeout: 5))
		tabs.buttons["工作流"].tap()
		XCTAssertTrue(app.staticTexts["Review changes"].waitForExistence(timeout: 5))
		app.buttons["diagnostics.refresh"].tap()
		XCTAssertTrue(app.staticTexts["Review changes"].exists)
	}

	@MainActor func testSSHShowsComputerPortAndTestsAnExistingHost() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["drawer.settings"].tap()
		let ssh = app.descendants(matching: .any)["settings.ssh"]
		XCTAssertTrue(app.buttons["settings.close"].waitForExistence(timeout: 5))
		if !ssh.isHittable { app.swipeUp() }
		XCTAssertTrue(ssh.waitForExistence(timeout: 5))
		ssh.tap()
		let test = app.buttons["ssh.test.dev"]
		XCTAssertTrue(test.waitForExistence(timeout: 5))
		XCTAssertTrue(app.staticTexts["127.0.0.1:18080 → 8080"].exists)
		test.tap()
		XCTAssertTrue(app.alerts.staticTexts["SSH 连接测试通过。"].waitForExistence(timeout: 5))
	}

	@MainActor func testPreviewsThePairedConversationBeforeSharingIt() throws {
		let app = try openWorkspaceSession()
		app.buttons["chat.more"].tap()
		let export = app.buttons["chat.export"]
		XCTAssertTrue(export.waitForExistence(timeout: 5))
		export.tap()
		XCTAssertTrue(app.buttons["export.share"].waitForExistence(timeout: 10))
		XCTAssertTrue(app.scrollViews["export.preview"].exists)
		XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "## 我")).firstMatch.exists)
	}

	@MainActor func testPreviewsHTMLAsTextWithAnImagePlaceholderBeforeSharing() throws {
		let app = try openWorkspaceSession("s-export")
		app.buttons["chat.more"].tap()
		let export = app.buttons["chat.exportHTML"]
		XCTAssertTrue(export.waitForExistence(timeout: 5))
		export.tap()
		XCTAssertTrue(app.buttons["export.share"].waitForExistence(timeout: 10))
		let source = app.scrollViews["export.preview"]
		let preview = source.staticTexts.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "First question", "[图片]"))
		XCTAssertTrue(preview.firstMatch.exists)
		XCTAssertFalse(app.webViews.firstMatch.exists)
	}

	@MainActor func testFindsAnOlderReplyAndReturnsToTheLastMessage() throws {
		let app = try openWorkspaceSession("s-timeline")
		app.buttons["chat.more"].tap()
		let find = app.buttons["chat.timeline"]
		XCTAssertTrue(find.waitForExistence(timeout: 5))
		find.tap()
		let search = app.searchFields.firstMatch
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		search.typeText("needle")
		let hit = app.buttons["timeline.hit.timeline-2"]
		XCTAssertTrue(hit.waitForExistence(timeout: 5))
		hit.tap()
		let back = app.buttons["chat.scrollToBottom"]
		XCTAssertTrue(back.waitForExistence(timeout: 10))
		XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "Needle")).firstMatch.waitForExistence(timeout: 5))
		back.tap()
		XCTAssertTrue(app.staticTexts["Line 126"].waitForExistence(timeout: 5))
	}

	@MainActor func testReadsRefreshesAndCopiesBackgroundCommandLog() throws {
		let app = try openWorkspaceSession()
		app.buttons["chat.more"].tap()
		let files = app.buttons["chat.panel.files"]
		XCTAssertTrue(files.waitForExistence(timeout: 5))
		files.tap()
		app.segmentedControls.buttons["后台任务"].tap()
		let log = app.buttons["task.output.open.build"]
		XCTAssertTrue(log.waitForExistence(timeout: 5))
		log.tap()
		let search = app.searchFields.firstMatch
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		search.typeText("last")
		XCTAssertTrue(app.staticTexts["Last match"].waitForExistence(timeout: 5))
		app.buttons["task.output.refresh"].tap()
		XCTAssertTrue(app.buttons["tool.output.copy"].waitForExistence(timeout: 5))
		app.buttons["tool.output.copy"].tap()
		XCTAssertTrue(waitForLabel(app.buttons["tool.output.copy"], containing: "已复制"))
	}

	@MainActor func testSearchesAndCopiesFullToolOutput() throws {
		let app = try openWorkspaceSession()
		let group = app.buttons.matching(identifier: "turn.work").firstMatch
		XCTAssertTrue(group.waitForExistence(timeout: 8))
		settledTap(group)
		let card = app.buttons["tool.card.t1"]
		XCTAssertTrue(card.waitForExistence(timeout: 5))
		settledTap(card)
		let open = app.buttons["tool.output.open"]
		XCTAssertTrue(open.waitForExistence(timeout: 5))
		open.tap()
		let search = app.searchFields.firstMatch
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		search.typeText("last")
		XCTAssertTrue(app.staticTexts["Last match"].waitForExistence(timeout: 5))
		app.buttons["tool.output.copy"].tap()
		XCTAssertTrue(waitForLabel(app.buttons["tool.output.copy"], containing: "已复制"))
	}

	@MainActor func testReviewsAnOperationAndApprovesOnlyOnce() throws {
		let app = try openWorkspaceSession()
		let field = composerField(app)
		field.tap()
		field.typeText("review report access")
		app.buttons["composer.send"].tap()
		let inbox = app.buttons["approval-inbox"]
		XCTAssertTrue(inbox.waitForExistence(timeout: 5))
		inbox.tap()
		XCTAssertTrue(app.staticTexts["/notes/report.md"].waitForExistence(timeout: 5))
		app.buttons["仅允许本次"].tap()
		XCTAssertTrue(app.staticTexts["没有待审批的请求"].waitForExistence(timeout: 5))
		app.buttons["关闭"].tap()
		XCTAssertTrue(inbox.waitForNonExistence(timeout: 5))
	}

	@MainActor func testGitDiffToFileEditRetainsConflictingDraftUntilExplicitReload() throws {
		let app = try openWorkspaceSession()
		app.buttons["chat.more"].tap()
		let git = app.buttons["chat.panel.git"]
		XCTAssertTrue(git.waitForExistence(timeout: 5))
		git.tap()
		let diff = app.buttons["git.diff.draft.txt"]
		XCTAssertTrue(diff.waitForExistence(timeout: 5))
		diff.tap()
		let text = app.textViews["git.diffText"]
		XCTAssertTrue(text.waitForExistence(timeout: 5))
		XCTAssertEqual(text.value as? String, "+Original")
		app.buttons["已暂存"].tap()
		XCTAssertEqual(text.value as? String, "+Index change")
		app.buttons["git.openFile"].tap()
		let edit = app.buttons["files.edit"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let draft = app.textViews["files.draft"]
		XCTAssertTrue(draft.waitForExistence(timeout: 5))
		draft.tap()
		draft.typeText("Local")
		app.buttons["files.save"].tap()
		XCTAssertTrue(app.buttons["files.reload"].waitForExistence(timeout: 5))
		XCTAssertTrue((draft.value as? String)?.contains("Local") == true)
		XCTAssertFalse(app.buttons["files.save"].isEnabled)
		app.buttons["files.reload"].tap()
		app.alerts.firstMatch.buttons["从电脑重新加载"].tap()
		let loaded = NSPredicate(format: "value == %@", "Elsewhere")
		XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: loaded, object: draft)], timeout: 5), .completed)
		draft.tap()
		draft.typeText("Final")
		app.buttons["files.save"].tap()
		let updated = NSPredicate(format: "value CONTAINS %@", "Final")
		XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: updated, object: app.textViews["files.preview"])], timeout: 5), .completed)
	}

	@MainActor func testPagesThroughTheDrawerAndReviewsAnOlderSession() throws {
		let app = try openWorkspaceDrawer()
		let more = app.buttons["sessions.loadMore"]
		let list = app.scrollViews["drawer.scroll"]
		for _ in 0..<4 where !more.isHittable { list.swipeUp() }
		XCTAssertTrue(more.isHittable)
		more.tap()
		let older = app.buttons["drawer.session.d:s-review"]
		XCTAssertTrue(more.waitForNonExistence(timeout: 5))
		// Pending reviews sort ahead of recent sessions after loading.
		for _ in 0..<3 where !older.isHittable { list.swipeDown() }
		XCTAssertTrue(older.isHittable)
		older.tap()
		let approve = app.buttons["批准计划"]
		XCTAssertTrue(approve.waitForExistence(timeout: 5))
		approve.tap()
		XCTAssertTrue(app.staticTexts["approved"].waitForExistence(timeout: 5))
		XCTAssertFalse(approve.exists)
	}

	@MainActor func testManagesGitChangesFromThePairedProjectsDrawer() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["更多"].tap()
		let projects = app.buttons["projects.open"]
		XCTAssertTrue(projects.waitForExistence(timeout: 5))
		projects.tap()
		let git = app.buttons["projects.git.docs"]
		XCTAssertTrue(git.waitForExistence(timeout: 5))
		git.tap()
		let stage = app.buttons["git.stage.docs.md"]
		XCTAssertTrue(stage.waitForExistence(timeout: 5))
		stage.tap()
		let commit = app.buttons["git.commit"]
		XCTAssertTrue(commit.waitForExistence(timeout: 5))
		commit.tap()
		let message = app.textFields["projects.input"]
		XCTAssertTrue(message.waitForExistence(timeout: 5))
		message.tap()
		message.typeText("Docs")
		app.buttons["projects.confirm"].tap()
		XCTAssertTrue(commit.waitForNonExistence(timeout: 5))
		XCTAssertTrue(app.staticTexts["工作区干净"].firstMatch.waitForExistence(timeout: 5))
	}

	@MainActor func testCreatesAndTrashesAFileFromTheFolder() throws {
		let app = try openWorkspaceSession("s-docs")
		app.buttons["chat.more"].tap()
		app.buttons["chat.panel.files"].tap()
		XCTAssertTrue(app.buttons["files.create"].waitForExistence(timeout: 5))
		app.buttons["files.create"].tap()
		app.buttons["files.createFile"].tap()
		let name = app.textFields["fileAction.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		name.tap()
		name.typeText("phone-ui.md")
		app.buttons["fileAction.submit"].tap()
		let more = app.buttons["files.actions.phone-ui.md"]
		XCTAssertTrue(more.waitForExistence(timeout: 5))
		more.tap()
		app.buttons["files.trash"].tap()
		let submit = app.buttons["fileAction.submit"]
		let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: submit)
		wait(for: [ready], timeout: 5)
		submit.tap()
		app.alerts.buttons["移入废纸篓"].tap()
		XCTAssertTrue(more.waitForNonExistence(timeout: 5))
	}

	@MainActor func testRunsPausesAndClearsAGoal() throws {
		let app = try openWorkspaceSession("s-docs")
		let open = app.buttons["chat.goal"]
		XCTAssertTrue(open.waitForExistence(timeout: 5))
		open.tap()
		let field = app.descendants(matching: .any)["goal.objective"].firstMatch
		XCTAssertTrue(field.waitForExistence(timeout: 5))
		field.tap()
		field.typeText("Ship docs")
		app.buttons["goal.start"].tap()
		let pause = app.buttons["goal.pause"]
		XCTAssertTrue(pause.waitForExistence(timeout: 5))
		pause.tap()
		let resume = app.buttons["goal.resume"]
		XCTAssertTrue(resume.waitForExistence(timeout: 5))
		resume.tap()
		XCTAssertTrue(pause.waitForExistence(timeout: 5))
		app.buttons["goal.clear"].tap()
		app.alerts.buttons["清除目标"].tap()
		XCTAssertTrue(field.waitForExistence(timeout: 5))
	}

	@MainActor func testAddsAndRemovesAProjectFileBeforeSending() throws {
		let app = try openWorkspaceSession("s-docs")
		app.buttons["composer.attach"].tap()
		let references = app.buttons["attach.references"]
		XCTAssertTrue(references.waitForExistence(timeout: 5))
		references.tap()
		let entry = app.buttons.matching(identifier: "references.item")
			.matching(NSPredicate(format: "label CONTAINS %@", "notes.txt")).firstMatch
		XCTAssertTrue(entry.waitForExistence(timeout: 5))
		entry.tap()
		app.buttons["references.done"].tap()
		let chip = app.buttons["composer.reference"]
		XCTAssertTrue(chip.waitForExistence(timeout: 5))
		chip.tap()
		XCTAssertTrue(chip.waitForNonExistence(timeout: 5))
	}

	@MainActor func testEditsThenRestoresAnEarlierVersion() throws {
		let app = try openWorkspaceSession("s-versions")
		func versions() {
			app.buttons["chat.more"].tap()
			XCTAssertTrue(app.buttons["chat.versions"].waitForExistence(timeout: 5))
			app.buttons["chat.versions"].tap()
		}
		versions()
		let edit = app.buttons["versions.edit.user-0"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let draft = app.textViews["versions.draft"]
		XCTAssertTrue(draft.waitForExistence(timeout: 5))
		draft.tap()
		draft.typeText(" updated")
		app.buttons["versions.attach"].tap()
		let samples = app.buttons["composer.attach.sample"]
		XCTAssertTrue(samples.waitForExistence(timeout: 5))
		settledTap(samples)
		XCTAssertTrue(samples.waitForNonExistence(timeout: 5))
		app.buttons["versions.send"].tap()
		XCTAssertTrue(draft.waitForNonExistence(timeout: 5))
		versions()
		let edited = app.buttons["versions.edit.user-1"]
		XCTAssertTrue(edited.waitForExistence(timeout: 5))
		edited.tap()
		let keep = app.buttons["versions.keep.0"]
		XCTAssertTrue(keep.waitForExistence(timeout: 5))
		XCTAssertTrue(keep.isSelected)
		XCTAssertEqual(app.buttons["versions.keep.1"].label, "notes.txt")
		keep.tap()
		XCTAssertFalse(keep.isSelected)
		app.buttons["versions.cancel"].tap()
		let previous = app.buttons["versions.previous.user-1"]
		XCTAssertTrue(previous.waitForExistence(timeout: 5))
		previous.tap()
		XCTAssertTrue(previous.waitForNonExistence(timeout: 5))
		XCTAssertTrue(app.staticTexts["Original prompt"].waitForExistence(timeout: 5))
		versions()
		let remove = app.buttons["versions.delete.user-0"]
		XCTAssertTrue(remove.waitForExistence(timeout: 5))
		remove.tap()
		let preview = app.staticTexts["versions.delete.text"]
		XCTAssertTrue(preview.waitForExistence(timeout: 5))
		XCTAssertEqual(preview.label, "Original prompt")
		app.buttons["versions.cancel"].tap()
		XCTAssertTrue(remove.waitForExistence(timeout: 5))
		remove.tap()
		let confirm = app.buttons["versions.delete.confirm"]
		XCTAssertTrue(confirm.waitForExistence(timeout: 5))
		confirm.tap()
		XCTAssertTrue(confirm.waitForNonExistence(timeout: 5))
		XCTAssertTrue(app.staticTexts["Original prompt"].waitForNonExistence(timeout: 5))
	}

	@MainActor func testTakesBackFollowUpWithAttachmentsAndRemovesOnlyTheGroup() throws {
		let app = try openWorkspaceSession("s-build")
		let queue = app.buttons["chat.queue"]
		XCTAssertTrue(queue.waitForExistence(timeout: 5))
		queue.tap()
		let recall = app.buttons["queue.recall.q-build"]
		XCTAssertTrue(recall.waitForExistence(timeout: 5))
		recall.tap()
		let group = app.buttons["composer.materials"]
		XCTAssertTrue(group.waitForExistence(timeout: 5))
		group.tap()
		XCTAssertTrue(app.staticTexts["notes.txt"].waitForExistence(timeout: 5))
		app.buttons["materials.remove"].tap()
		XCTAssertTrue(group.waitForNonExistence(timeout: 5))
		XCTAssertEqual(composerField(app).value as? String, "Review")
	}

	@MainActor func testCreatesAssignsAndFiltersDesktopSessionTags() throws {
		let app = try openWorkspaceSession("s-report")
		app.buttons["chat.more"].tap()
		let tags = app.buttons["chat.tags"]
		XCTAssertTrue(tags.waitForExistence(timeout: 5))
		tags.tap()
		let add = app.buttons["tags.new"]
		XCTAssertTrue(add.waitForExistence(timeout: 5))
		add.tap()
		let name = app.textFields["tags.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		let save = app.buttons["tags.save"]
		XCTAssertFalse(save.isEnabled)
		let label = "Review" + String(UUID().uuidString.prefix(6))
		name.tap()
		name.typeText(label)
		save.tap()

		let tag = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@ AND label CONTAINS[c] %@", "tags.choose.", label)).firstMatch
		XCTAssertTrue(tag.waitForExistence(timeout: 5))
		let identifier = tag.identifier
		func waitForAssignment(_ selected: Bool) {
			let ready = NSPredicate(format: "selected == %@ AND enabled == true", NSNumber(value: selected))
			wait(for: [XCTNSPredicateExpectation(predicate: ready, object: tag)], timeout: 5)
		}
		waitForAssignment(true)
		tag.tap()
		waitForAssignment(false)
		tag.tap()
		waitForAssignment(true)
		app.buttons["tags.close"].tap()
		XCTAssertTrue(tag.waitForNonExistence(timeout: 5))

		app.buttons["drawer.open"].tap()
		let search = app.buttons["drawer.search"]
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		let query = app.searchFields.firstMatch
		XCTAssertTrue(query.waitForExistence(timeout: 5))
		query.tap()
		query.typeText("docs\n")
		let project = app.buttons["search.project./Users/dev/docs"]
		XCTAssertTrue(project.waitForExistence(timeout: 5))
		let filters = app.buttons["search.filters"]
		XCTAssertTrue(filters.waitForExistence(timeout: 5))
		filters.tap()
		let option = app.buttons[identifier]
		XCTAssertTrue(option.waitForExistence(timeout: 5))
		if !option.isHittable { app.swipeUp() }
		XCTAssertFalse(option.isSelected)
		option.tap()
		XCTAssertTrue(option.isSelected)
		app.buttons["search.apply"].tap()
		XCTAssertTrue(option.waitForNonExistence(timeout: 5))
		XCTAssertTrue(project.waitForNonExistence(timeout: 5))
		query.tap()
		query.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 4))
		let hit = app.buttons["search.desktop.s-report"]
		XCTAssertTrue(hit.waitForExistence(timeout: 5))
		XCTAssertFalse(app.buttons["search.desktop.s-build"].exists)
		XCTAssertFalse(app.buttons["search.desktop.s-docs"].exists)
		hit.tap()
		XCTAssertTrue(app.buttons["chat.modelMenu"].waitForExistence(timeout: 5))
	}

	@MainActor func testSearchesHistoryThenQueuesGuidesAndRemovesAFollowUp() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["drawer.search"].tap()
		let search = app.searchFields.firstMatch
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		search.typeText("needle")
		let hit = app.buttons["search.desktop.s-search"]
		XCTAssertTrue(hit.waitForExistence(timeout: 5))
		XCTAssertTrue(hit.label.contains("A needle in the history"))
		hit.tap()
		XCTAssertTrue(app.buttons["composer.stop"].waitForExistence(timeout: 5))
		let composer = composerField(app)
		composer.tap()
		composer.typeText("Check again")
		let send = app.buttons["composer.queue"]
		XCTAssertTrue(send.waitForExistence(timeout: 5))
		send.tap()
		let failure = app.alerts.firstMatch
		XCTAssertTrue(failure.waitForExistence(timeout: 5))
		failure.buttons.firstMatch.tap()
		XCTAssertEqual(composer.value as? String, "Check again")
		XCTAssertFalse(app.buttons["chat.queue"].exists)
		send.tap()
		let queue = app.buttons["chat.queue"]
		XCTAssertTrue(queue.waitForExistence(timeout: 5))
		XCTAssertFalse(app.staticTexts["Check again"].exists)
		composer.tap()
		composer.typeText("Second follow-up")
		send.tap()
		queue.tap()
		let up = app.buttons["queue.up.q2"]
		XCTAssertTrue(up.waitForExistence(timeout: 5))
		up.tap()
		XCTAssertTrue(app.buttons["queue.down.q2"].waitForExistence(timeout: 5))
		app.buttons["queue.recall.q2"].tap()
		XCTAssertTrue(app.buttons["queue.close"].waitForNonExistence(timeout: 5))
		XCTAssertEqual(composer.value as? String, "Second follow-up")
		queue.tap()
		XCTAssertTrue(app.staticTexts["Check again"].waitForExistence(timeout: 5))
		let guide = app.buttons["queue.guide.q1"]
		XCTAssertTrue(guide.waitForExistence(timeout: 5))
		guide.tap()
		XCTAssertTrue(guide.waitForNonExistence(timeout: 5))
		app.buttons["queue.remove.q1"].tap()
		XCTAssertTrue(app.staticTexts["暂无待发消息"].waitForExistence(timeout: 5))
		app.buttons["queue.close"].tap()
		XCTAssertTrue(queue.waitForNonExistence(timeout: 5))
	}

	@MainActor func testCreatesATeamFromAnExpert() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["专家团"].tap()
		let create = app.buttons["team.create"]
		XCTAssertTrue(create.waitForExistence(timeout: 5))
		create.tap()
		let name = app.textFields["team.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		name.tap()
		name.typeText("Delivery")
		let add = app.buttons["team.add.a"]
		XCTAssertTrue(add.waitForExistence(timeout: 5))
		if !add.isHittable { app.swipeUp() }
		add.tap()
		app.buttons["team.save"].tap()
		XCTAssertTrue(app.staticTexts["Delivery"].waitForExistence(timeout: 5))
	}

	@MainActor func testAddsAnExpertAndTransfersLeadership() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["专家团"].tap()
		let edit = app.buttons["team.edit.t"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let add = app.buttons["team.add.a"]
		XCTAssertTrue(add.waitForExistence(timeout: 5))
		if !add.isHittable { app.swipeUp() }
		add.tap()
		let transfer = app.buttons["team.leader.profile:a"]
		XCTAssertTrue(transfer.waitForExistence(timeout: 5))
		if !transfer.isHittable { app.swipeUp() }
		transfer.tap()
		app.buttons["team.save"].tap()
		XCTAssertTrue(app.staticTexts["Reviewer · 队长"].waitForExistence(timeout: 5))
	}

	@MainActor func testOpensComputerIntegrationsAndTestsACustomProvider() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["插件 · 技能"].tap()
		let integrations = app.descendants(matching: .any)["abilities.integrations"]
		XCTAssertTrue(integrations.waitForExistence(timeout: 5))
		integrations.tap()
		let provider = app.segmentedControls.buttons["服务商"]
		XCTAssertTrue(provider.waitForExistence(timeout: 5))
		provider.tap()
		let test = app.buttons["integrations.test.acme"]
		XCTAssertTrue(test.waitForExistence(timeout: 5))
		test.tap()
		let result = app.alerts.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "服务地址可访问")).firstMatch
		XCTAssertTrue(result.waitForExistence(timeout: 5))
	}

	@MainActor func testChangesKnowledgeSettingsAndChecksTheSelectedModelBeforeSaving() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["知识库"].tap()
		let settings = app.buttons["knowledge.settings"]
		XCTAssertTrue(settings.waitForExistence(timeout: 5))
		settings.tap()
		let enabled = app.switches["knowledge.settings.enabled"]
		XCTAssertTrue(enabled.waitForExistence(timeout: 5))
		enabled.tap()
		app.descendants(matching: .any)["knowledge.settings.model"].tap()
		let chat = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "acme/chat")).firstMatch
		XCTAssertTrue(chat.waitForExistence(timeout: 5))
		chat.tap()
		app.buttons["knowledge.settings.test"].tap()
		XCTAssertTrue(app.staticTexts["模型服务地址可访问。"].waitForExistence(timeout: 5))
		app.buttons["desktop.settings.save"].tap()
		XCTAssertTrue(enabled.waitForNonExistence(timeout: 5))
	}

	@MainActor func testReadsProcessingRecordsAndReturnsToTheLibraryFolder() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["知识库"].tap()
		let library = app.buttons["knowledge.base.library"]
		XCTAssertTrue(library.waitForExistence(timeout: 5))
		library.tap()
		let records = app.buttons["knowledge.records"]
		XCTAssertTrue(records.waitForExistence(timeout: 5))
		records.tap()
		XCTAssertTrue(app.staticTexts["模型请求超时。"].waitForExistence(timeout: 5))
		app.buttons["knowledge.records.older"].tap()
		XCTAssertTrue(app.staticTexts["请求过于频繁，模型服务暂时限流。"].waitForExistence(timeout: 5))
		app.buttons["knowledge.records.close"].tap()
		XCTAssertTrue(app.buttons["knowledge.select"].waitForExistence(timeout: 5))
	}

	@MainActor func testConfirmsOnlyWikiBeforePermanentlyDeletingSources() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["知识库"].tap()
		let library = app.buttons["knowledge.base.library"]
		XCTAssertTrue(library.waitForExistence(timeout: 5))
		library.tap()
		let select = app.buttons["knowledge.select"]
		XCTAssertTrue(select.waitForExistence(timeout: 5))
		select.tap()
		let all = app.buttons["knowledge.all"]
		let wiki = app.buttons["knowledge.wiki"]
		let sources = app.buttons["knowledge.sources"]
		XCTAssertTrue(all.waitForExistence(timeout: 5))
		all.tap()
		sources.tap()
		app.alerts.buttons["取消"].tap()
		XCTAssertTrue(wiki.isEnabled)
		wiki.tap()
		app.alerts.buttons["仅清理 Wiki"].tap()
		XCTAssertTrue(select.waitForExistence(timeout: 5))
		select.tap()
		XCTAssertTrue(app.buttons["knowledge.pick.guide.md"].waitForExistence(timeout: 5))
		XCTAssertTrue(app.buttons["knowledge.pick.notes.md"].exists)
		all.tap()
		XCTAssertFalse(wiki.isEnabled)
		sources.tap()
		app.alerts.buttons["删除原资料"].tap()
		XCTAssertTrue(app.staticTexts["暂无知识文档"].waitForExistence(timeout: 5))
	}

	@MainActor func testCreatesBatchFromOneLocalProjectWithoutStarting() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["更多"].tap()
		let batch = app.buttons["批量任务"]
		XCTAssertTrue(batch.waitForExistence(timeout: 5))
		batch.tap()
		let new = app.buttons["batch.new"]
		XCTAssertTrue(new.waitForExistence(timeout: 5))
		new.tap()
		let name = app.textFields["batch.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		name.tap()
		name.typeText("Reports")
		let prompt = app.descendants(matching: .any)["batch.prompt"]
		prompt.tap()
		prompt.typeText("Review the docs")
		let submit = app.buttons["batch.create"]
		XCTAssertFalse(submit.isEnabled)
		let select = app.switches["batch.folder./Users/dev/docs"]
		if !select.isHittable { app.swipeUp() }
		select.tap()
		submit.tap()
		XCTAssertTrue(app.staticTexts["docs pending"].waitForExistence(timeout: 5))
		let edit = app.buttons["batch.edit.batch"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let notify = app.switches["batch.notify"]
		XCTAssertTrue(notify.waitForExistence(timeout: 5))
		if !notify.isHittable { app.swipeUp() }
		let oldValue = try XCTUnwrap(notify.value as? String)
		notify.tap()
		app.buttons["batch.save"].tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		XCTAssertTrue(notify.waitForExistence(timeout: 5))
		XCTAssertNotEqual(try XCTUnwrap(notify.value as? String), oldValue)
	}

	@MainActor func testSearchesForAProjectOpensItsTasksAndReturnsToTheProject() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["drawer.search"].tap()
		let search = app.searchFields.firstMatch
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		search.typeText("docs")
		let project = app.buttons["search.project./Users/dev/docs"]
		XCTAssertTrue(project.waitForExistence(timeout: 5))
		project.tap()
		let entry = app.buttons["project.automations"]
		XCTAssertTrue(entry.waitForExistence(timeout: 5))
		let digest = app.buttons["project.task.digest"]
		XCTAssertTrue(digest.waitForExistence(timeout: 5))
		digest.tap()
		let all = app.buttons["automation.all"]
		XCTAssertTrue(all.waitForExistence(timeout: 5))
		XCTAssertTrue(app.switches["automation.toggle.digest"].exists)
		XCTAssertFalse(app.buttons["automation.new"].exists)
		all.tap()
		let scope = app.buttons["automation.scope"]
		XCTAssertTrue(scope.waitForExistence(timeout: 5))
		XCTAssertTrue(scope.label.contains("/Users/dev/docs"))
		XCTAssertTrue(app.buttons["automation.projectHistory"].exists)
		let back = app.navigationBars.buttons["docs"]
		XCTAssertTrue(back.waitForExistence(timeout: 5))
		back.tap()
		XCTAssertTrue(entry.waitForExistence(timeout: 5))
	}

	@MainActor func testOpensRecentRunsForTheSelectedProjectAndLoadsTheNextPage() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let scope = app.buttons["automation.scope"]
		XCTAssertTrue(scope.waitForExistence(timeout: 5))
		XCTAssertFalse(app.buttons["automation.projectHistory"].exists)
		scope.tap()
		app.buttons["docs · /Users/dev/docs"].tap()
		app.buttons["automation.projectHistory"].tap()
		let first = app.descendants(matching: .any)["automation.historyTask.first-report"]
		XCTAssertTrue(first.waitForExistence(timeout: 5))
		app.buttons["automation.moreHistory"].tap()
		let older = app.descendants(matching: .any)["automation.historyTask.other-report"]
		XCTAssertTrue(older.waitForExistence(timeout: 5))
		XCTAssertEqual(older.label, "Link audit")
	}

	@MainActor func testScopesTasksAndStartsANewTaskInTheSelectedProject() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let scope = app.buttons["automation.scope"]
		XCTAssertTrue(scope.waitForExistence(timeout: 5))
		scope.tap()
		app.buttons["docs · /Users/dev/docs"].tap()
		XCTAssertTrue(app.buttons["automation.edit.digest"].exists)
		app.buttons["automation.new"].tap()
		let project = app.buttons["automation.project"]
		for _ in 0..<3 where !project.isHittable { app.swipeUp() }
		XCTAssertTrue((project.value as? String ?? project.label).contains("/Users/dev/docs"))
	}

	@MainActor func testShowsTheLastTimeWithoutANextTimeForAPausedTask() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let last = app.descendants(matching: .any)["automation.last.digest"]
		XCTAssertTrue(last.waitForExistence(timeout: 5))
		XCTAssertTrue(last.label.contains("上次运行"))
		XCTAssertFalse(app.descendants(matching: .any)["automation.next.digest"].exists)
	}

	@MainActor func testSearchesTaskInstructionsAndResetsAnEmptyFilter() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		let field = app.searchFields.firstMatch
		XCTAssertTrue(field.waitForExistence(timeout: 5))
		field.tap()
		field.typeText("REVIEW")
		XCTAssertTrue(edit.exists)
		app.buttons["已完成"].tap()
		let reset = app.buttons["automation.reset"]
		XCTAssertTrue(reset.waitForExistence(timeout: 5))
		reset.tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
	}

	@MainActor func testOpensLatestAutomationChatFromTheTaskCard() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let open = app.buttons["automation.latest.digest"]
		XCTAssertTrue(open.waitForExistence(timeout: 5))
		open.tap()
		XCTAssertTrue(app.buttons["chat.modelMenu"].waitForExistence(timeout: 5))
	}

	@MainActor func testStoppingOnlyTheConfirmedAutomationRun() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let stop = app.buttons["automation.stop.digest"]
		XCTAssertTrue(stop.waitForExistence(timeout: 5))
		stop.tap()
		app.alerts.buttons["取消"].tap()
		XCTAssertTrue(stop.exists)
		stop.tap()
		app.alerts.buttons["中止本次"].tap()
		XCTAssertTrue(app.staticTexts["automation.stop.notice.digest"].waitForExistence(timeout: 5))
		XCTAssertFalse(stop.exists)
	}

	@MainActor func testReviewsTheTaskAndProjectBeforeStartingItManually() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let stop = app.buttons["automation.stop.digest"]
		XCTAssertTrue(stop.waitForExistence(timeout: 5))
		stop.tap()
		app.alerts.buttons["中止本次"].tap()
		let run = app.buttons["automation.run.digest"]
		XCTAssertTrue(run.waitForExistence(timeout: 5))
		run.tap()
		XCTAssertTrue(app.alerts.staticTexts["Daily digest"].exists)
		XCTAssertTrue(app.alerts.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "/Users/dev/docs")).firstMatch.exists)
		app.alerts.buttons["取消"].tap()
		XCTAssertTrue(run.exists)
		run.tap()
		app.alerts.buttons["立即运行"].tap()
		XCTAssertTrue(stop.waitForExistence(timeout: 5))
	}

	@MainActor func testEditsAndOpensRunHistory() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let name = app.textFields["automation.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		let oldName = try XCTUnwrap(name.value as? String)
		name.tap()
		name.typeText(" v2")
		app.buttons["automation.save"].tap()
		XCTAssertTrue(app.staticTexts[oldName + " v2"].waitForExistence(timeout: 5))
		app.buttons["automation.history.digest"].tap()
		XCTAssertTrue(app.staticTexts["Review limit reached"].waitForExistence(timeout: 5))
		XCTAssertTrue(app.staticTexts["automation.elapsed.r1"].exists)
		XCTAssertTrue(app.descendants(matching: .any)["automation.delivery.r2"].exists)
		XCTAssertTrue(app.staticTexts["automation.lastMissed.r3"].exists)
		app.buttons["打开会话"].tap()
		XCTAssertTrue(app.buttons["chat.modelMenu"].waitForExistence(timeout: 5))
	}

	@MainActor func testPreviewsAndAppliesLongInstructionsOnlyWhenConfirmed() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let expand = app.buttons["automation.prompt.expand"]
		XCTAssertTrue(expand.waitForExistence(timeout: 5))
		let draft = app.textViews["automation.prompt.draft"]
		expand.tap()
		XCTAssertTrue(draft.waitForExistence(timeout: 5))
		draft.tap()
		draft.typeText(" Discard")
		app.buttons["automation.prompt.cancel"].tap()
		let preview = app.buttons["automation.prompt.preview"]
		XCTAssertTrue(preview.waitForExistence(timeout: 5))
		preview.tap()
		let toggle = app.segmentedControls["automation.prompt.mode"]
		XCTAssertTrue(toggle.waitForExistence(timeout: 5))
		toggle.buttons["编辑"].tap()
		XCTAssertEqual(draft.value as? String, "Review the project")
		draft.tap()
		draft.typeText("\n\n# Summary\n- Sources")
		let updated = draft.value as? String
		XCTAssertTrue(updated?.contains("# Summary") == true)
		toggle.buttons["预览"].tap()
		XCTAssertTrue(app.descendants(matching: .any)["automation.prompt.rendered"].waitForExistence(timeout: 5))
		app.buttons["automation.prompt.done"].tap()
		let save = app.buttons["automation.save"]
		XCTAssertTrue(save.waitForExistence(timeout: 5))
		save.tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		XCTAssertTrue(expand.waitForExistence(timeout: 5))
		expand.tap()
		XCTAssertTrue(draft.waitForExistence(timeout: 5))
		XCTAssertEqual(draft.value as? String, updated)
	}

	@MainActor func testSelectsATaskSkillWithASlashAndKeepsTheRestOfTheDraft() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let add = app.buttons["automation.new"]
		XCTAssertTrue(add.waitForExistence(timeout: 5))
		add.tap()
		let expand = app.buttons["automation.prompt.expand"]
		XCTAssertTrue(expand.waitForExistence(timeout: 5))
		expand.tap()
		let draft = app.textViews["automation.prompt.draft"]
		XCTAssertTrue(draft.waitForExistence(timeout: 5))
		draft.tap()
		draft.typeText("/p")
		let keep = app.buttons["automation.suggest.dismiss"]
		XCTAssertTrue(keep.waitForExistence(timeout: 5))
		keep.tap()
		XCTAssertEqual(draft.value as? String, "/p")
		draft.tap()
		draft.typeText("df Review notes")
		let pdf = app.buttons["automation.suggest.pdf"]
		XCTAssertTrue(pdf.waitForExistence(timeout: 5))
		pdf.tap()
		XCTAssertEqual(draft.value as? String, "Review notes")
		app.buttons["automation.prompt.done"].tap()
		XCTAssertTrue(expand.waitForExistence(timeout: 5))
		expand.tap()
		XCTAssertTrue(draft.waitForExistence(timeout: 5))
		XCTAssertEqual(draft.value as? String, "Review notes")
		XCTAssertTrue(app.buttons["automation.prompt.removeSkill"].exists)
	}

	@MainActor func testChangesTheTaskSkillAndClearsItWithoutChangingThePrompt() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let choose = app.buttons["automation.skill"]
		if !choose.isHittable { app.swipeUp() }
		XCTAssertTrue(choose.waitForExistence(timeout: 5))
		for title in ["前端设计", "pdf"] {
			choose.tap()
			let row = app.buttons.matching(NSPredicate(format: "identifier == 'skills.row' AND label CONTAINS %@", title)).firstMatch
			XCTAssertTrue(row.waitForExistence(timeout: 5))
			row.tap()
			XCTAssertTrue(choose.waitForExistence(timeout: 5))
		}
		app.buttons["automation.save"].tap()
		let saved = app.descendants(matching: .any)["automation.skill.digest"]
		XCTAssertTrue(saved.waitForExistence(timeout: 5))
		XCTAssertTrue(app.staticTexts["Review the project"].exists)
		edit.tap()
		let remove = app.buttons["automation.removeSkill"]
		if !remove.isHittable { app.swipeUp() }
		remove.tap()
		app.buttons["automation.save"].tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		XCTAssertFalse(saved.exists)
		XCTAssertTrue(app.staticTexts["Review the project"].exists)
	}

	@MainActor func testSelectsAndClearsTheExpertForFutureScheduledChats() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let button = app.buttons["automation.agent"]
		if !button.isHittable { app.swipeUp() }
		button.tap()
		let expert = app.buttons["sessionAgent.a"]
		XCTAssertTrue(expert.waitForExistence(timeout: 5))
		expert.tap()
		app.buttons["automation.save"].tap()
		let saved = app.descendants(matching: .any)["automation.agent.digest"]
		XCTAssertTrue(saved.waitForExistence(timeout: 5))
		edit.tap()
		if !button.isHittable { app.swipeUp() }
		button.tap()
		app.buttons["sessionAgent.plain"].tap()
		app.buttons["automation.save"].tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		XCTAssertFalse(saved.exists)
	}

	@MainActor func testSelectsATaskModelAndReturnsToFollowingTheDesktopDefault() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let picker = app.buttons["automation.model"]
		XCTAssertTrue(picker.waitForExistence(timeout: 5))
		picker.tap()
		let search = app.searchFields.firstMatch
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		search.typeText("GLM")
		app.buttons["modelSheet.model.zai/glm-5"].tap()
		app.buttons["modelSheet.done"].tap()
		let clear = app.buttons["automation.model.default"]
		XCTAssertTrue(clear.waitForExistence(timeout: 5))
		clear.tap()
		XCTAssertFalse(clear.exists)
		app.buttons["automation.save"].tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
	}

	@MainActor func testReviewsScheduledNotificationSettingsAndCanUndoChanges() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let open = app.buttons["automation.notifications.digest"]
		XCTAssertTrue(open.waitForExistence(timeout: 5))
		open.tap()
		let claw = app.switches["automation.notifications.claw"]
		XCTAssertTrue(claw.waitForExistence(timeout: 5))
		let save = app.buttons["desktop.settings.save"]
		XCTAssertFalse(save.isEnabled)
		XCTAssertTrue(app.descendants(matching: .any)["automation.notifications.template"].exists)
		claw.tap()
		XCTAssertTrue(save.isEnabled)
		claw.tap()
		XCTAssertFalse(save.isEnabled)
	}

	@MainActor func testShowsReadOnlyTaskChecksAndNotificationsBeforeChangingProjects() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let card = app.descendants(matching: .any)["automation.policy.digest"]
		XCTAssertTrue(card.waitForExistence(timeout: 5))
		XCTAssertTrue(card.label.contains("30") && card.label.contains("Claw"))
		let edit = app.buttons["automation.edit.digest"]
		if !edit.isHittable { app.swipeUp() }
		edit.tap()
		let summary = app.descendants(matching: .any)["automation.policy"]
		for _ in 0..<4 where !summary.isHittable { app.swipeUp() }
		XCTAssertTrue(summary.label.contains("2") && summary.label.contains("仅失败时"))
	}

	@MainActor func testChangesATaskTargetWithoutCreatingANewTask() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let mode = app.buttons["automation.targetMode"]
		if !mode.isHittable { app.swipeUp() }
		mode.tap()
		app.buttons["新建专属会话"].tap()
		let save = app.buttons["automation.save"]
		save.tap()
		app.alerts.firstMatch.buttons["取消"].tap()
		save.tap()
		app.alerts.firstMatch.buttons["确认更换"].tap()
		XCTAssertTrue(app.descendants(matching: .any)["automation.pending.digest"].waitForExistence(timeout: 5))
		edit.tap()
		if !mode.isHittable { app.swipeUp() }
		mode.tap()
		app.buttons["每次运行新建会话"].tap()
		save.tap()
		app.alerts.firstMatch.buttons["确认更换"].tap()
		XCTAssertTrue(app.buttons["automation.latest.digest"].waitForExistence(timeout: 5))
	}

	@MainActor func testReviewsThenAppliesATemplateWithoutChangingTheProjectOrActivation() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let add = app.buttons["automation.new"]
		XCTAssertTrue(add.waitForExistence(timeout: 5))
		add.tap()
		let project = app.buttons["automation.project"]
		XCTAssertTrue(project.waitForExistence(timeout: 5))
		if !project.isHittable { app.swipeUp() }
		project.tap()
		app.buttons["docs · /Users/dev/docs"].tap()
		let enabled = app.switches["automation.enabled"]
		if !enabled.isHittable { app.swipeDown() }
		enabled.tap()
		let name = app.textFields["automation.name"]
		name.tap()
		name.typeText("Draft")
		let menu = app.buttons["automation.templates"]
		if !menu.isHittable { app.swipeDown() }
		menu.tap()
		app.buttons["automation.template.dailySummary"].tap()
		app.alerts.buttons["取消"].tap()
		XCTAssertEqual(name.value as? String, "Draft")
		menu.tap()
		app.buttons["automation.template.weeklyReview"].tap()
		app.alerts.buttons["填入模板"].tap()
		XCTAssertEqual(name.value as? String, "每周复盘")
		XCTAssertEqual(enabled.value as? String, "0")
		XCTAssertTrue((project.value as? String)?.contains("/Users/dev/docs") == true)
		app.buttons["automation.create"].tap()
		XCTAssertTrue(app.staticTexts["每周复盘"].waitForExistence(timeout: 5))
	}

	@MainActor func testSavesPausedAndKeepsTheEnabledDefaultForTheNextDraft() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let add = app.buttons["automation.new"]
		XCTAssertTrue(add.waitForExistence(timeout: 5))
		add.tap()
		let enabled = app.switches["automation.enabled"]
		XCTAssertTrue(enabled.waitForExistence(timeout: 5))
		XCTAssertEqual(enabled.value as? String, "1")
		enabled.tap()
		let name = app.textFields["automation.name"]
		name.tap()
		name.typeText("Quiet")
		let prompt = app.descendants(matching: .any)["automation.prompt"]
		prompt.tap()
		prompt.typeText("Review")
		let save = app.buttons["automation.create"]
		XCTAssertEqual(save.label, "创建为已暂停")
		save.tap()
		let toggle = app.switches["automation.toggle.weekly"]
		XCTAssertTrue(toggle.waitForExistence(timeout: 5))
		XCTAssertEqual(toggle.value as? String, "0")
		add.tap()
		XCTAssertTrue(enabled.waitForExistence(timeout: 5))
		XCTAssertEqual(enabled.value as? String, "1")
	}

	@MainActor func testReviewsADedicatedChatBeforeScheduling() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let add = app.buttons["automation.new"]
		XCTAssertTrue(add.waitForExistence(timeout: 5))
		add.tap()
		let name = app.textFields["automation.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		name.tap()
		name.typeText("Daily")
		let prompt = app.descendants(matching: .any)["automation.prompt"]
		prompt.tap()
		prompt.typeText("Check")
		let mode = app.buttons["automation.targetMode"]
		if !mode.isHittable { app.swipeUp() }
		mode.tap()
		app.buttons["新建专属会话"].tap()
		let create = app.buttons["automation.create"]
		create.tap()
		let review = app.alerts.firstMatch
		XCTAssertTrue(review.waitForExistence(timeout: 5))
		review.buttons["取消"].tap()
		create.tap()
		review.buttons["确认创建"].tap()
		XCTAssertTrue(app.descendants(matching: .any)["automation.pending.dedicated"].waitForExistence(timeout: 5))
	}

	@MainActor func testSchedulesFromAnOpenChatAndKeepsTheConversationAfterReview() throws {
		let app = try openWorkspaceSession("s-docs")
		app.buttons["chat.more"].tap()
		let schedule = app.buttons["session.schedule.s-docs"]
		XCTAssertTrue(schedule.waitForExistence(timeout: 5))
		schedule.tap()
		let name = app.textFields["automation.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		XCTAssertEqual(name.value as? String, "更新安装文档")
		let enabled = app.switches["automation.enabled"]
		enabled.tap()
		let prompt = app.descendants(matching: .any)["automation.prompt"]
		prompt.tap()
		prompt.typeText("Check the links")
		let create = app.buttons["automation.create"]
		create.tap()
		let review = app.alerts.firstMatch
		XCTAssertTrue(review.waitForExistence(timeout: 5))
		XCTAssertTrue(review.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "/Users/dev/docs")).firstMatch.exists)
		review.buttons["取消"].tap()
		XCTAssertTrue(create.exists)
		create.tap()
		review.buttons["确认创建"].tap()
		XCTAssertTrue(create.waitForNonExistence(timeout: 5))
		XCTAssertTrue(app.buttons["chat.modelMenu"].exists)
	}

	@MainActor func testChoosesAndReviewsAnExistingChatForAScheduledTask() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let add = app.buttons["automation.new"]
		XCTAssertTrue(add.waitForExistence(timeout: 5))
		add.tap()
		let name = app.textFields["automation.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		name.tap()
		name.typeText("Weekly notes")
		let prompt = app.descendants(matching: .any)["automation.prompt"]
		prompt.tap()
		prompt.typeText("Review last week")
		let mode = app.buttons["automation.targetMode"]
		if !mode.isHittable { app.swipeUp() }
		mode.tap()
		app.buttons["复用已有会话"].tap()
		let create = app.buttons["automation.create"]
		XCTAssertFalse(create.isEnabled)
		app.buttons["automation.select"].tap()
		let choose = app.buttons["automation.target.s-report"]
		XCTAssertTrue(choose.waitForExistence(timeout: 5))
		XCTAssertFalse(app.buttons["automation.target.s-docs"].exists)
		choose.tap()
		create.tap()
		let review = app.alerts.firstMatch
		XCTAssertTrue(review.waitForExistence(timeout: 5))
		review.buttons["取消"].tap()
		create.tap()
		review.buttons["确认创建"].tap()
		let bound = app.buttons["automation.bound.bound"]
		XCTAssertTrue(bound.waitForExistence(timeout: 5))
		bound.tap()
		XCTAssertTrue(app.buttons["chat.modelMenu"].waitForExistence(timeout: 5))
	}

	@MainActor func testSchedulesOnceInTheSelectedProject() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let new = app.buttons["automation.new"]
		XCTAssertTrue(new.waitForExistence(timeout: 5))
		new.tap()
		let name = app.textFields["automation.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		name.tap()
		name.typeText("Agenda")
		let prompt = app.descendants(matching: .any)["automation.prompt"]
		prompt.tap()
		prompt.typeText("Write notes")
		app.buttons["单次"].tap()
		app.buttons["automation.project"].tap()
		app.buttons["docs · /Users/dev/docs"].tap()
		app.buttons["automation.create"].tap()
		XCTAssertTrue(app.staticTexts["Once /Users/dev/docs"].waitForExistence(timeout: 5))
		let next = app.descendants(matching: .any)["automation.next.weekly"]
		XCTAssertTrue(next.waitForExistence(timeout: 5))
		XCTAssertTrue(next.label.contains("小时后") || next.label.contains("分钟后"))
	}

	@MainActor func testSelectsCronValuesAndReopensTheSameSchedule() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		app.buttons["automation.schedule"].tap()
		app.buttons["自定义 Cron"].tap()
		let field = app.textFields["automation.cron"]
		XCTAssertTrue(field.waitForExistence(timeout: 5))
		func select(_ key: String, _ values: [Int], cancel: Bool = false) {
			let row = app.buttons["automation.cron." + key]
			if !row.isHittable { app.swipeUp() }
			row.tap()
			for value in values {
				let choice = app.buttons["automation.cron.value.\(value)"]
				if !choice.isHittable { app.swipeUp() }
				choice.tap()
			}
			app.buttons[cancel ? "automation.cron.cancel" : "automation.cron.apply"].tap()
		}
		select("minute", [1], cancel: true)
		XCTAssertEqual(field.value as? String, "0 9 * * *")
		select("minute", [1, 2])
		select("hour", [10])
		select("day", [1])
		select("month", [2])
		select("weekday", [1, 5])
		if !field.isHittable { app.swipeDown() }
		let expected = "0-2 9,10 1 2 1,5"
		XCTAssertEqual(field.value as? String, expected)
		XCTAssertTrue(app.staticTexts["automation.preview"].waitForExistence(timeout: 5))
		app.buttons["automation.save"].tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		XCTAssertTrue(field.waitForExistence(timeout: 5))
		XCTAssertEqual(field.value as? String, expected)
	}

	@MainActor func testValidatesCustomCronAndReopensTheSavedExpression() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let picker = app.buttons["automation.schedule"]
		XCTAssertTrue(picker.waitForExistence(timeout: 5))
		picker.tap()
		app.buttons["自定义 Cron"].tap()
		let cron = app.textFields["automation.cron"]
		XCTAssertTrue(cron.waitForExistence(timeout: 5))
		XCTAssertEqual(cron.value as? String, "0 9 * * *")
		cron.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
		cron.typeText("9")
		XCTAssertTrue(app.staticTexts["automation.cron.invalid"].waitForExistence(timeout: 5))
		let save = app.buttons["automation.save"]
		XCTAssertFalse(save.isEnabled)
		cron.typeText(XCUIKeyboardKey.delete.rawValue + "/2")
		XCTAssertTrue(app.staticTexts["automation.preview"].waitForExistence(timeout: 5))
		XCTAssertTrue(save.isEnabled)
		save.tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		XCTAssertTrue(cron.waitForExistence(timeout: 5))
		XCTAssertEqual(cron.value as? String, "0 9 * * */2")
	}

	@MainActor func testPreviewsHourlyAndEditsAMonthEndPlan() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let edit = app.buttons["automation.edit.digest"]
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let picker = app.buttons["automation.schedule"]
		XCTAssertTrue(picker.waitForExistence(timeout: 5))
		picker.tap()
		app.buttons["每小时"].tap()
		XCTAssertTrue(app.textFields["automation.minute"].waitForExistence(timeout: 5))
		XCTAssertTrue(app.staticTexts["automation.preview"].waitForExistence(timeout: 5))
		picker.tap()
		app.buttons["每月"].tap()
		let save = app.buttons["automation.save"]
		XCTAssertFalse(save.isEnabled)
		let last = app.switches["automation.lastDay"]
		if !last.isHittable { app.swipeUp() }
		last.tap()
		app.buttons["automation.monthday.31"].tap()
		XCTAssertTrue(app.staticTexts["automation.preview"].waitForExistence(timeout: 5))
		XCTAssertTrue(save.isEnabled)
		save.tap()
		XCTAssertTrue(edit.waitForExistence(timeout: 5))
		edit.tap()
		let selected = app.buttons["automation.monthday.31"]
		if !selected.isHittable { app.swipeUp() }
		XCTAssertTrue(selected.isSelected)
		XCTAssertEqual(app.switches["automation.lastDay"].value as? String, "1")
	}

	@MainActor func testWeeklyAutomationRequiresAtLeastOneDayAndSendsTheSelection() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["定时任务"].tap()
		let new = app.buttons["automation.new"]
		XCTAssertTrue(new.waitForExistence(timeout: 5))
		new.tap()
		let name = app.textFields["automation.name"]
		XCTAssertTrue(name.waitForExistence(timeout: 5))
		name.tap()
		name.typeText("Review")
		let prompt = app.descendants(matching: .any)["automation.prompt"]
		prompt.tap()
		prompt.typeText("Review changes")
		app.buttons["automation.schedule"].tap()
		app.buttons["每周"].tap()
		let monday = app.buttons["automation.weekday.1"]
		XCTAssertTrue(monday.waitForExistence(timeout: 5))
		monday.tap()
		let create = app.buttons["automation.create"]
		XCTAssertFalse(create.isEnabled)
		monday.tap()
		app.buttons["automation.weekday.3"].tap()
		XCTAssertTrue(create.isEnabled)
		create.tap()
		XCTAssertTrue(app.staticTexts["Days 1,3"].waitForExistence(timeout: 5))
	}

	@MainActor func testProjectMemoryRequiresExplicitSelectionAndKeepsEditsSeparate() throws {
		let app = try openWorkspaceDrawer()
		app.buttons["记忆"].tap()
		let scope = app.buttons["项目记忆"]
		XCTAssertTrue(scope.waitForExistence(timeout: 5))
		scope.tap()
		let editor = app.textViews["memory.editor"]
		XCTAssertFalse(editor.exists)
		let picker = app.buttons["memory.project"]
		picker.tap()
		app.buttons["docs · /Users/dev/docs"].tap()
		XCTAssertTrue(editor.waitForExistence(timeout: 5))
		XCTAssertEqual(editor.value as? String, "/Users/dev/docs")
		editor.tap()
		editor.typeText(" : checked")
		app.buttons["memory.save"].tap()
		XCTAssertTrue(app.staticTexts["记忆已保存"].waitForExistence(timeout: 5))
		app.buttons["用户记忆"].tap()
		XCTAssertTrue(editor.waitForExistence(timeout: 5))
		XCTAssertEqual(editor.value as? String, "Personal")
		scope.tap()
		XCTAssertTrue(editor.waitForExistence(timeout: 5))
		XCTAssertTrue((editor.value as? String)?.contains("checked") == true)
	}

	@MainActor func testConnectComputerFromTheDrawerKeepsTheCurrentChat() throws {
		let invite = try XCTUnwrap(invite, "run through scripts/ui-test.sh to provide a desktop")
		let app = XCUIApplication()
		app.launchArguments = ["-AstraviaEphemeralStorage", "-AstraviaPairURI", invite, "-AstraviaOpenSession", "s-report"] + chinese
		app.launch()
		XCTAssertTrue(app.buttons["chat.modelMenu"].waitForExistence(timeout: 15))
		let drawer = app.buttons["drawer.open"]
		XCTAssertTrue(drawer.waitForExistence(timeout: 15))
		drawer.tap()
		let connect = app.buttons["home.connect"]
		XCTAssertTrue(connect.waitForExistence(timeout: 5))
		XCTAssertTrue(connect.label.contains("连接电脑"))
		XCTAssertTrue(connect.label.contains("Interop MacBook Pro"))
		connect.tap()
		XCTAssertTrue(app.buttons["pair.invite"].waitForExistence(timeout: 5))
		XCTAssertTrue(app.buttons["pair.manual"].exists)
		app.buttons["pair.close"].tap()
		XCTAssertTrue(connect.waitForExistence(timeout: 5))
		app.buttons["home.close"].tap()
		XCTAssertTrue(app.buttons["chat.modelMenu"].waitForExistence(timeout: 5), "closing pairing returns to the open chat")
	}

	@MainActor func testGuidesToPairingOnFirstLaunch() {
		let app = XCUIApplication()
		app.launchArguments = ["-AstraviaEphemeralStorage"] + chinese
		app.launch()
		let pair = app.buttons["home.pair"]
		XCTAssertTrue(pair.waitForExistence(timeout: 10), "an unpaired Work tab should guide to pairing")
		XCTAssertTrue(app.staticTexts["还没有连接电脑"].exists)
		XCTAssertFalse(app.buttons["filter.status"].exists, "an unpaired Work tab shows nothing but the guide")
		shot(app, "0-guide")

		pair.tap()
		XCTAssertTrue(app.staticTexts["对准电脑端的二维码"].waitForExistence(timeout: 10))
		app.buttons["pair.close"].tap()
		XCTAssertTrue(pair.waitForExistence(timeout: 5), "closing the scanner returns to the guide")

		app.tabBars.buttons["设置"].tap()
		let scan = app.buttons["settings.scan"]
		XCTAssertTrue(scan.waitForExistence(timeout: 5), "Settings offers a scan while unpaired")
		XCTAssertFalse(app.buttons["settings.unpair"].exists)
		scan.tap()
		XCTAssertTrue(app.staticTexts["对准电脑端的二维码"].waitForExistence(timeout: 10))
		app.buttons["pair.close"].tap()
		app.tabBars.buttons["工作"].tap()

		app.buttons["home.pair"].tap()
		XCTAssertTrue(app.staticTexts["对准电脑端的二维码"].waitForExistence(timeout: 10))
		XCTAssertTrue(app.buttons["pair.manual"].exists)
		shot(app, "1-pair")
		app.buttons["pair.manual"].tap()
		XCTAssertTrue(app.textFields["pair.endpoint"].waitForExistence(timeout: 5))
		app.textFields["pair.endpoint"].typeText("not an address\n")
		XCTAssertTrue(app.staticTexts["请输入形如 192.168.1.20:43117 的地址"].waitForExistence(timeout: 5))
		shot(app, "2-manual")
	}

	/// A brand-new phone paired with the harness desktop, on Work with its sessions listed.
	@MainActor private func launchPaired(_ extra: [String] = []) throws -> XCUIApplication {
		let invite = try XCTUnwrap(invite, "run through scripts/ui-test.sh to provide a desktop")
		let app = XCUIApplication()
		app.launchArguments = ["-AstraviaEphemeralStorage", "-AstraviaPairURI", invite, "-AstraviaUITestAttachments"] + extra + chinese
		app.launch()
		if !app.buttons["session.s-report"].waitForExistence(timeout: 15) {
			shot(app, "fail-home")
			XCTFail("Work should list the desktop's sessions")
		}
		return app
	}

	@MainActor func testWorkListFiltersAndCollapsesItsTitle() throws {
		let app = try launchPaired()
		XCTAssertTrue(app.buttons["session.s-build"].exists)
		XCTAssertTrue(app.buttons["session.s-docs"].exists)
		XCTAssertFalse(app.buttons["link.status.compact"].exists, "the small title waits until the large one scrolls away")
		// Pull to refresh at the top: the refresh control grows the inset for a moment, which must not collapse the title.
		app.buttons["session.s-report"].swipeDown(velocity: .fast)
		sleep(2)
		XCTAssertFalse(app.buttons["link.status.compact"].exists, "back at the top after a refresh, only the large title shows")
		shot(app, "3-home")

		// Status filter: only the running session is in progress.
		pick(app, "filter.status", "处理中")
		XCTAssertTrue(app.buttons["session.s-build"].waitForExistence(timeout: 5))
		XCTAssertFalse(app.buttons["session.s-report"].exists)
		pick(app, "filter.status", "所有")
		// Kind filter: choosing projects opens a third chip for one project.
		XCTAssertFalse(app.buttons["filter.project"].exists)
		pick(app, "filter.kind", "项目")
		XCTAssertTrue(app.buttons["filter.project"].waitForExistence(timeout: 5))
		XCTAssertFalse(app.buttons["session.s-report"].exists, "conversations are not projects")
		pick(app, "filter.project", "docs")
		XCTAssertTrue(app.buttons["session.s-docs"].waitForExistence(timeout: 5))
		XCTAssertFalse(app.buttons["session.s-build"].exists)
		shot(app, "4-filtered")
		pick(app, "filter.kind", "所有类型")
		XCTAssertFalse(app.buttons["filter.project"].waitForExistence(timeout: 2), "leaving projects drops the project chip")
		XCTAssertTrue(app.buttons["session.s-report"].waitForExistence(timeout: 5))

		// Scrolling the large title away hands over to the small one with the link icon.
		app.swipeUp()
		XCTAssertTrue(app.buttons["link.status.compact"].waitForExistence(timeout: 5))
		shot(app, "9-collapsed")
	}

	@MainActor func testChatMergesRepliesAndSwitchesModel() throws {
		let app = try launchPaired()
		app.buttons["session.s-report"].tap()
		// Two replies in a row are one turn; their tool calls fold into one step group.
		XCTAssertTrue(app.descendants(matching: .any)["turn.a1"].waitForExistence(timeout: 10))
		XCTAssertFalse(app.descendants(matching: .any)["turn.a1b"].exists, "the second reply merges into the first turn")
		// Text between tool rounds closes a step group: thinking + web_search, then write_file.
		let groups = app.buttons.matching(identifier: "turn.work")
		XCTAssertEqual(groups.allElementsBoundByIndex.map(\.label), ["完成了 2 步操作", "完成了 1 步操作"])
		settledTap(groups.firstMatch)
		XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS 'web_search'")).firstMatch.waitForExistence(timeout: 5))
		XCTAssertFalse(app.staticTexts.containing(NSPredicate(format: "label CONTAINS 'write_file'")).firstMatch.exists, "the second group stays folded")
		XCTAssertFalse(app.tabBars.buttons["工作"].isHittable, "the chat page hides the tab bar")
		shot(app, "5-history")

		// The title switches the model, then the thinking levels that model offers.
		let modelMenu = app.buttons["chat.modelMenu"]
		XCTAssertTrue(modelMenu.waitForExistence(timeout: 5))
		XCTAssertTrue(waitForLabel(modelMenu, containing: "Claude Opus 5 · 中"), "starts on the desktop's current model: \(modelMenu.label)")
		pick(app, "chat.modelMenu", "GLM 5")
		XCTAssertTrue(waitForLabel(modelMenu, containing: "GLM 5"))
		pick(app, "chat.modelMenu", "最高")
		XCTAssertTrue(waitForLabel(modelMenu, containing: "GLM 5 · 最高"))
		shot(app, "5b-model")
	}

	@MainActor func testFailedTurnShowsOneErrorLine() throws {
		let app = try launchPaired()
		app.buttons["session.s-docs"].tap()
		let modelMenu = app.buttons["chat.modelMenu"]
		XCTAssertTrue(waitForLabel(modelMenu, containing: "Claude Opus 5 · 中"))
		// A turn that fails: waiting feedback right away, then one error line that counts the retry.
		let field = composerField(app)
		XCTAssertTrue(field.waitForExistence(timeout: 5))
		field.tap()
		field.typeText("模拟报错")
		app.buttons["composer.send"].tap()
		let status = app.descendants(matching: .any)["turn.status"]
		XCTAssertTrue(status.waitForExistence(timeout: 3), "a sent message shows the turn working at once")
		XCTAssertEqual(status.label, "等待模型响应")
		let failure = app.descendants(matching: .any)["turn.error"]
		XCTAssertTrue(failure.waitForExistence(timeout: 10), "the failure shows without reopening the chat")
		XCTAssertTrue(waitForLabel(failure, containing: "Connection error."), failure.label)
		XCTAssertTrue(waitForLabel(failure, containing: "×2"), "the retry that fails the same way adds to the count: \(failure.label)")
		XCTAssertEqual(app.descendants(matching: .any).matching(identifier: "turn.error").count, 1, "retries merge into one line")
		XCTAssertTrue(waitForLabel(modelMenu, containing: "Claude Opus 5 · 中"), "a failed turn keeps showing the model: \(modelMenu.label)")
		shot(app, "5c-error")
		// Tapping the conversation puts the keyboard away.
		XCTAssertTrue(app.keyboards.firstMatch.exists)
		app.staticTexts["模拟报错"].tap()
		XCTAssertTrue(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.keyboards.firstMatch)], timeout: 3) == .completed, "tapping outside the composer hides the keyboard")
	}

	@MainActor func testChoosesAnExpertAndStartsANewConversation() throws {
		let app = try launchPaired()
		app.buttons["work.newSession"].tap()
		let button = app.buttons["newSession.agent"]
		XCTAssertTrue(button.waitForExistence(timeout: 5))
		button.tap()
		let search = app.searchFields.firstMatch
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		search.typeText("Review code")
		let expert = app.buttons["sessionAgent.a"]
		XCTAssertTrue(expert.waitForExistence(timeout: 5))
		expert.tap()
		XCTAssertEqual(button.value as? String, "Reviewer")
		button.tap()
		XCTAssertTrue(search.waitForExistence(timeout: 5))
		search.tap()
		search.typeText("@REVIEW")
		XCTAssertTrue(expert.waitForExistence(timeout: 5))
		XCTAssertTrue(expert.isSelected)
		expert.tap()
		let field = composerField(app)
		field.tap()
		field.typeText("Check docs")
		app.buttons["composer.send"].tap()
		XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Check docsReviewer")).firstMatch.waitForExistence(timeout: 8))
	}

	@MainActor func testNewSessionWithAttachmentsAnswersAQuestion() throws {
		let app = try launchPaired()
		// New Session: start in a project and land straight in its chat.
		app.buttons["work.newSession"].tap()
		XCTAssertTrue(app.staticTexts["让我们开始吧"].waitForExistence(timeout: 5))
		XCTAssertTrue(app.staticTexts["我可以帮你处理工作，有什么可以帮助你的？"].exists)
		XCTAssertFalse(app.tabBars.buttons["工作"].isHittable, "New Session hides the tab bar like a chat")
		pick(app, "newSession.model", "GLM 5")
		pick(app, "newSession.location", "astravia")
		// The attach button opens a sheet: Photos and Camera lead the strip, Files is the list below.
		app.buttons["composer.attach"].tap()
		let photos = app.buttons["attach.photos"]
		XCTAssertTrue(photos.waitForExistence(timeout: 5))
		XCTAssertTrue(app.buttons["attach.camera"].exists)
		XCTAssertTrue(app.buttons["attach.files"].exists)
		XCTAssertTrue(app.buttons["attach.recent"].waitForExistence(timeout: 5), "recent photos follow Camera in the strip")
		XCTAssertLessThan(photos.frame.maxY, app.buttons["attach.files"].frame.minY, "the strip sits above the list")
		shot(app, "6a-attach")
		settledTap(app.buttons["attach.camera"])
		XCTAssertTrue(app.descendants(matching: .any)["attach.notice"].waitForExistence(timeout: 5), "the simulator has no camera")
		settledTap(app.buttons["composer.attach.sample"])
		XCTAssertTrue(app.descendants(matching: .any).matching(identifier: "composer.attachment").firstMatch.waitForExistence(timeout: 5))
		XCTAssertEqual(app.descendants(matching: .any).matching(identifier: "composer.attachment").count, 2)
		// Send appears once there is text; Return adds a line instead of sending.
		XCTAssertFalse(app.buttons["composer.send"].exists, "nothing to send yet")
		let field = composerField(app)
		XCTAssertTrue(field.waitForExistence(timeout: 5))
		field.tap()
		field.typeText("帮我检查一下构建\n顺便看看附件")
		XCTAssertTrue(app.buttons["composer.send"].waitForExistence(timeout: 3), "Return adds a line instead of sending")
		shot(app, "6-new-session")
		app.buttons["composer.send"].tap()

		let option = app.buttons["question.option.继续"]
		XCTAssertTrue(option.waitForExistence(timeout: 15), "the desktop's question should reach the phone")
		XCTAssertTrue(app.descendants(matching: .any)["bubble.attachments"].exists, "the bubble lists what was attached")
		XCTAssertTrue(
			app.staticTexts.containing(NSPredicate(format: "label CONTAINS '附件：photo-sample.jpg'")).firstMatch.waitForExistence(timeout: 5),
			"the desktop received both uploads with the prompt"
		)
		XCTAssertTrue(app.buttons["chat.modelMenu"].label.contains("GLM 5"), "the session started on the chosen model")
		shot(app, "7-question")

		// Back lands on Work, where the session waiting on us sits on top.
		app.navigationBars.buttons.element(boundBy: 0).tap()
		let first = app.cells.element(boundBy: 1)
		XCTAssertTrue(first.waitForExistence(timeout: 5))
		XCTAssertTrue(first.staticTexts["待你决策"].exists, "a session waiting on the user is pinned to the top")
		XCTAssertTrue(first.staticTexts["astravia"].exists, "it was started in the chosen project")
		shot(app, "8-waiting")
		first.tap()
		// The question replaces the composer: answer two questions, the second with Other.
		XCTAssertTrue(option.waitForExistence(timeout: 10))
		XCTAssertFalse(composerField(app).exists, "the question takes the composer's place")
		XCTAssertFalse(app.buttons["question.next"].isEnabled, "Next waits for an answer")
		option.tap()
		app.buttons["question.next"].tap()
		XCTAssertTrue(app.buttons["question.option.测试"].waitForExistence(timeout: 5))
		XCTAssertFalse(app.buttons["question.submit"].isEnabled)
		app.buttons["question.option.测试"].tap()
		app.buttons["question.other"].tap()
		let other = app.textFields["question.otherField"]
		XCTAssertTrue(other.waitForExistence(timeout: 5))
		other.typeText("设计")
		shot(app, "8b-question-panel")
		app.buttons["question.submit"].tap()
		XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS '你的选择：继续；测试、设计'")).firstMatch.waitForExistence(timeout: 10))
		XCTAssertTrue(composerField(app).waitForExistence(timeout: 5), "the composer comes back once answered")
	}

	@MainActor func testHoldingTheEmptyFieldDictatesIntoIt() throws {
		let app = try launchPaired(["-AstraviaUITestDictation", "帮我看看构建"])
		// An idle session: while one is running the field's button is Stop, not Send.
		app.buttons["session.s-docs"].tap()
		let field = composerField(app)
		XCTAssertTrue(field.waitForExistence(timeout: 10))
		XCTAssertEqual(field.placeholderValue, "指示 MouliMouli 或按住说话…")
		let attach = app.buttons["composer.attach"].frame
		let box = app.descendants(matching: .any)["composer.box"].frame
		XCTAssertEqual(attach.height, box.height, accuracy: 0.5, "the attach button and a one-line field are the same height")
		XCTAssertEqual(attach.midY, box.midY, accuracy: 0.5)
		// Hold, slide up, let go: nothing is kept.
		let start = field.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
		start.press(forDuration: 1.2, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -160)))
		sleep(1)
		XCTAssertFalse(app.buttons["composer.send"].exists, "sliding up cancels the dictation")
		// Hold and let go: the words land in the field, unsent.
		field.press(forDuration: 1.5)
		XCTAssertTrue(app.buttons["composer.send"].waitForExistence(timeout: 3), "the dictated words fill the field")
		XCTAssertEqual(field.value as? String, "帮我看看构建")
		XCTAssertFalse(app.staticTexts["帮我看看构建"].exists, "dictation never sends by itself")
		shot(app, "5d-dictated")
		// A tap on the empty field still starts typing.
		field.tap()
		XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 3))
	}

	@MainActor func testSettingsShowsTheComputerAndUnpairs() throws {
		let app = try launchPaired()
		app.tabBars.buttons["设置"].tap()
		let computer = app.descendants(matching: .any)["settings.computer"]
		XCTAssertTrue(computer.waitForExistence(timeout: 5))
		XCTAssertTrue(computer.label.contains("Interop MacBook Pro"), "Settings names the paired computer")
		XCTAssertTrue(app.buttons["settings.rescan"].exists, "rescanning lives in Settings now")
		shot(app, "10-settings")

		app.buttons["settings.unpair"].tap()
		app.alerts.buttons["解除配对"].tap()
		XCTAssertTrue(app.buttons["settings.scan"].waitForExistence(timeout: 5), "after unpairing Settings offers a fresh scan")
		app.tabBars.buttons["工作"].tap()
		XCTAssertTrue(app.buttons["home.pair"].waitForExistence(timeout: 5), "Work falls back to the pairing guide")
	}

	/// The multi-line composer shows up as a text view or a text field depending on the OS.
	@MainActor private func composerField(_ app: XCUIApplication) -> XCUIElement {
		app.descendants(matching: .any).matching(identifier: "composer.field").firstMatch
	}

	@MainActor private func waitForLabel(_ element: XCUIElement, containing text: String) -> Bool {
		let predicate = NSPredicate(format: "label CONTAINS %@", text)
		return XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: predicate, object: element)], timeout: 5) == .completed
	}

	/// Taps once the element stops moving, e.g. after a chat scrolls to its latest line.
	@MainActor private func settledTap(_ element: XCUIElement) {
		XCTAssertTrue(element.waitForExistence(timeout: 5))
		var frame = element.frame
		for _ in 0 ..< 20 {
			Thread.sleep(forTimeInterval: 0.15)
			if element.frame == frame { break }
			frame = element.frame
		}
		element.tap()
	}

	/// Opens a menu chip and chooses the option whose label starts with `option`.
	@MainActor private func pick(_ app: XCUIApplication, _ menu: String, _ option: String) {
		let chip = app.buttons[menu]
		XCTAssertTrue(chip.waitForExistence(timeout: 5), "\(menu) should be on screen")
		chip.tap()
		let item = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", option)).firstMatch
		XCTAssertTrue(item.waitForExistence(timeout: 5), "\(menu) should offer \(option)")
		// A tap while the menu is still opening only highlights the item.
		Thread.sleep(forTimeInterval: 0.8)
		item.tap()
	}

	/// Screenshots are for reviewing the design; only runs that save them wait for animations to settle.
	@MainActor private func shot(_ app: XCUIApplication, _ name: String) {
		guard let directory = shotDirectory else { return }
		Thread.sleep(forTimeInterval: 0.6)
		let screenshot = app.screenshot()
		let attachment = XCTAttachment(screenshot: screenshot)
		attachment.name = name
		attachment.lifetime = .keepAlways
		add(attachment)
		try? screenshot.pngRepresentation.write(to: URL(fileURLWithPath: directory).appendingPathComponent("\(appearance)-\(name).png"))
	}
}
