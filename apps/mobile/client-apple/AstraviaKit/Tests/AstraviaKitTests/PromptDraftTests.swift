import Foundation
import Testing
@testable import AstraviaKit

@Suite struct PromptDraftTests {
	private func file(_ name: String, bytes: Int) -> PromptAttachment {
		PromptAttachment(kind: .file, name: name, mimeType: "application/octet-stream", data: Data(count: bytes))
	}

	@Test func needsWordsToSendAndClearsAfterwards() throws {
		var draft = PromptDraft(text: "  \n ")
		#expect(!draft.canSend)
		try draft.add(file("a.txt", bytes: 10))
		#expect(!draft.canSend, "an attachment alone is not a prompt")
		draft.text = "看看这个\n第二行"
		#expect(draft.canSend)
		#expect(draft.trimmedText == "看看这个\n第二行", "newlines inside the prompt are kept")
		draft.clear()
		#expect(draft.isEmpty)
	}

	@Test func refusesFilesAFrameCannotCarryAndTooManyAttachments() throws {
		var draft = PromptDraft()
		#expect(throws: PromptAttachmentError.tooLarge(name: "big.zip")) { try draft.add(file("big.zip", bytes: PromptDraft.maxAttachmentBytes + 1)) }
		#expect(throws: PromptAttachmentError.tooLarge(name: "empty")) { try draft.add(file("empty", bytes: 0)) }
		for index in 0 ..< PromptDraft.maxAttachments {
			try draft.add(file("f\(index)", bytes: RemoteAPI.maxUploadBytes))
		}
		#expect(throws: PromptAttachmentError.tooMany) { try draft.add(file("one more", bytes: 1)) }
		let first = try #require(draft.attachments.first)
		draft.remove(first.id)
		#expect(draft.attachments.count == PromptDraft.maxAttachments - 1)
	}

	@Test func scheduledSkillShortcutsOnlyReplaceTheLeadingTokenOnSelection() throws {
		let release = RemoteSkillOption(name: "Release Notes", alias: "Highlights", description: "Prepare a summary", kind: .skill, source: "project")
		let original = AutomationInstruction("@skill:pdf /HIGHL\n# Notes\n\n    details", cwd: "/a")
		let shortcut = try #require(TaskSkillShortcut(original.body))
		let hit = try #require([release].matching(shortcut.query).first)
		let replacement = shortcut.selecting(hit, cwd: "/b")
		#expect(replacement.prompt == "@skill:\"Release Notes\"\n# Notes\n\n    details")
		#expect(replacement.skill?.name == "Release Notes")
		#expect(!replacement.needsReview(cwd: "/b") && replacement.needsReview(cwd: "/a"))
		#expect(original.prompt == "@skill:pdf /HIGHL\n# Notes\n\n    details")
		#expect(TaskSkillShortcut("/")?.query == "")
		#expect(TaskSkillShortcut("/整理 周报")?.query == "整理")
		for text in ["", "  /pdf", "Use /pdf", "/tmp/a", "//host", "/a\\b", "`/pdf`", "# Title\n/pdf"] {
			#expect(TaskSkillShortcut(text) == nil)
		}
	}

	@Test func taskSkillNamesStopAtFullWidthAndNonBreakingSpaces() throws {
		let pdf = RemoteSkillOption(name: "pdf", alias: nil, description: "Documents", kind: .skill, source: "project")
		for separator in ["\u{3000}", "\u{00A0}", "\u{202F}"] {
			let shortcut = try #require(TaskSkillShortcut("/pdf\(separator)查看"))
			let draft = shortcut.selecting(pdf, cwd: "/docs")
			#expect(draft.skill?.name == "pdf")
			#expect(draft.body == "查看")
			#expect(draft.prompt == "@skill:pdf\(separator)查看")
		}
	}

	@Test func scheduledInstructionsManageOnlyTheFirstSkillAndKeepTheBody() throws {
		let body = "@skill:second Report\nMention @skill:inline"
		let raw = "@skill:\"First step\"\n  " + body
		var draft = AutomationInstruction(raw, cwd: "/a")
		#expect(draft.skill?.name == "First step")
		#expect(draft.body == body)
		#expect(draft.prompt == raw)
		#expect(!draft.needsReview(cwd: "/a"))
		#expect(draft.needsReview(cwd: "/b"))
		draft.select(SkillReference(kind: .skill, name: "New step"), cwd: "/b")
		#expect(!draft.needsReview(cwd: "/b"))
		#expect(draft.prompt == "@skill:\"New step\" " + body)
		draft.select(nil, cwd: "/b")
		#expect(draft.prompt == body)
		#expect(!draft.needsReview(cwd: nil))
		for prompt in ["@scene:review Test", "Use @skill:pdf", "@skill:\"no closing quote"] {
			let plain = AutomationInstruction(prompt)
			#expect(plain.skill == nil && plain.body == prompt)
		}
		let pdf = RemoteSkillOption(name: "pdf", alias: "Documents", description: "", kind: .skill, source: "user")
		let catalog = SkillCatalog(options: [
			pdf,
			RemoteSkillOption(name: "disabled", description: "", kind: .skill, source: "user", enabled: false),
			RemoteSkillOption(name: "scene", description: "", kind: .scene, source: "scene"),
		])
		#expect(catalog.forAutomation.options == [pdf])
		#expect(SkillCatalog(options: [pdf], failed: true).forAutomation.options == nil)
		var only = AutomationInstruction()
		only.select(pdf.reference, cwd: nil)
		#expect(only.prompt == "@skill:pdf")
		#expect(AutomationInstruction(only.prompt).body.isEmpty)
		#expect(only.needsReview(cwd: "/a"))
		only.body = "Summarize"
		#expect(only.prompt == "@skill:pdf Summarize")
	}

	@Test func sendsASkillWithoutWordsAndKeepsOneScene() {
		let pdf = SkillReference(kind: .skill, name: "pdf")
		let weekly = SkillReference(kind: .scene, name: "weekly")
		var draft = PromptDraft()
		draft.add(pdf)
		#expect(draft.canSend, "a skill is often the whole instruction")
		#expect(!draft.isEmpty)
		#expect(draft.promptText == "@skill:pdf")
		draft.add(pdf)
		draft.add(weekly)
		draft.add(SkillReference(kind: .scene, name: "daily"))
		#expect(draft.skills.map(\.id) == ["skill:pdf", "scene:daily"], "no duplicates; a second scene replaces the first")
		draft.text = "  合并这两份  "
		#expect(draft.promptText == "@skill:pdf @scene:daily 合并这两份")
		draft.removeSkill(pdf.id)
		#expect(draft.skills.map(\.id) == ["scene:daily"])
		draft.clear()
		#expect(draft.isEmpty)
	}
}

@Suite struct SkillTokensTests {
	@Test func quotesNamesTheDesktopCannotReadBare() {
		#expect(SkillReference(kind: .skill, name: "前端设计").token == "@skill:前端设计")
		#expect(SkillReference(kind: .skill, name: "pdf tools").token == #"@skill:"pdf tools""#)
		#expect(SkillReference(kind: .scene, name: #"say "hi""#).token == #"@scene:"say hi""#)
	}

	@Test func splitsTheLeadingReferencesFromTheText() {
		let (skills, body) = SkillTokens.split(#"@skill:pdf  @scene:"周 报" @skill:pdf 帮我写 @skill:later"#)
		#expect(skills.map(\.id) == ["skill:pdf", "scene:周 报"])
		#expect(body == "帮我写 @skill:later", "a token mid-sentence stays in the text")

		#expect(SkillTokens.split("@skill:pdf").skills.map(\.name) == ["pdf"])
		#expect(SkillTokens.split("@skill:pdf").body == "")
		#expect(SkillTokens.split("@skill:pdf，然后") == SkillTokens.split("@skill:pdf ，然后"), "full-width punctuation ends a bare name, as on the desktop")
		#expect(SkillTokens.split("@skill:pdf，然后").body == "，然后")
		#expect(SkillTokens.split("mail a@skill:x").skills.isEmpty)
		#expect(SkillTokens.split(#"@skill:"open"#).skills.isEmpty, "an unclosed quote is plain text")
		#expect(SkillTokens.split("@mcp:github hi").body == "@mcp:github hi")
	}

	@Test func roundTripsWhatTheDraftSends() {
		let skills = [SkillReference(kind: .skill, name: "a b"), SkillReference(kind: .scene, name: "周报")]
		let split = SkillTokens.split(SkillTokens.prompt(skills, "正文\n第二行"))
		#expect(split.skills == skills)
		#expect(split.body == "正文\n第二行")
	}

	@Test func searchesNamesAliasesAndDescriptionsInTheDesktopsOrder() {
		let options = [
			RemoteSkillOption(name: "frontend-design", alias: "前端设计", description: "Build pages", kind: .skill, source: "builtin"),
			RemoteSkillOption(name: "pdf", description: "合并与拆分 PDF", kind: .skill, source: "user"),
			RemoteSkillOption(name: "weekly", description: "Write the weekly DESIGN review", kind: .scene, source: "scene"),
		]
		#expect(options.matching("  ").map(\.name) == ["frontend-design", "pdf", "weekly"])
		#expect(options.matching("design").map(\.name) == ["frontend-design", "weekly"])
		#expect(options.matching("前端").map(\.name) == ["frontend-design"])
		#expect(options.matching("拆分").map(\.name) == ["pdf"])
	}

	@Test func dictationJoinsWhatIsTyped() {
		var draft = PromptDraft()
		draft.insertDictation("  帮我看看构建 ")
		#expect(draft.text == "帮我看看构建")
		draft.insertDictation("顺便跑测试")
		#expect(draft.text == "帮我看看构建顺便跑测试", "Chinese needs no space")
		draft.text = "Run the build."
		draft.insertDictation("then tests")
		#expect(draft.text == "Run the build. then tests")
		draft.text = "第一行\n"
		draft.insertDictation("second")
		#expect(draft.text == "第一行\nsecond")
		draft.insertDictation("   ")
		#expect(draft.text == "第一行\nsecond")
	}

	@Test func dictationRevisionsReplaceEachOther() {
		var draft = PromptDraft(text: "Run the build.")
		let typed = draft.text
		draft.showDictation("then", after: typed)
		draft.showDictation("then tests", after: typed)
		#expect(draft.text == "Run the build. then tests")
	}

	@Test func hearingNothingYetLeavesTheTypedTextAlone() {
		var draft = PromptDraft(text: "Run the build. \n")
		draft.showDictation("", after: draft.text)
		#expect(draft.text == "Run the build. \n")
	}

	@Test func aSecondDictationContinuesAfterTheFirst() {
		var draft = PromptDraft(text: "Run the build.")
		draft.showDictation("then tests", after: draft.text)
		let typed = draft.text
		draft.showDictation("and lint", after: typed)
		draft.showDictation("and lint it", after: typed)
		#expect(draft.text == "Run the build. then tests and lint it")
	}

	@Test func chineseDictationJoinsWithoutASpace() {
		var draft = PromptDraft(text: "帮我")
		draft.showDictation("看看构建", after: draft.text)
		#expect(draft.text == "帮我看看构建")
	}
}
