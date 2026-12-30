package org.astravia.android.domain.work

import kotlinx.serialization.json.Json
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.RemoteSkillOption
import org.astravia.android.domain.remote.RemoteSkillOption.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SkillReferenceTest {
    private val review = SkillReference(Kind.Skill, "code-review")
    private val weekly = SkillReference(Kind.Scene, "周报 模板")

    @Test
    fun scheduledSkillShortcutsOnlyReplaceTheLeadingTokenOnSelection() {
        val release = RemoteSkillOption("Release Notes", "Highlights", "Prepare a summary", Kind.Skill, "project")
        val original = AutomationInstruction.read("@skill:pdf /HIGHL\n# Notes\n\n    details", "/a")
        val shortcut = checkNotNull(TaskSkillShortcut.read(original.body))
        val hit = listOf(release).matching(shortcut.query).single()
        val replacement = shortcut.selecting(hit, "/b")
        assertEquals("@skill:\"Release Notes\"\n# Notes\n\n    details", replacement.prompt)
        assertEquals("Release Notes", replacement.skill?.name)
        assertFalse(replacement.needsReview("/b"))
        assertTrue(replacement.needsReview("/a"))
        assertEquals("@skill:pdf /HIGHL\n# Notes\n\n    details", original.prompt)
        assertEquals("", TaskSkillShortcut.read("/")?.query)
        assertEquals("整理", TaskSkillShortcut.read("/整理 周报")?.query)
        for (text in listOf("", "  /pdf", "Use /pdf", "/tmp/a", "//host", "/a\\b", "`/pdf`", "# Title\n/pdf")) {
            assertEquals(null, TaskSkillShortcut.read(text))
        }
    }

    @Test
    fun taskSkillNamesStopAtFullWidthAndNonBreakingSpaces() {
        val pdf = RemoteSkillOption("pdf", null, "Documents", Kind.Skill, "project")
        for (separator in listOf("\u3000", "\u00A0", "\u202F")) {
            val shortcut = checkNotNull(TaskSkillShortcut.read("/pdf${separator}查看"))
            val draft = shortcut.selecting(pdf, "/docs")
            assertEquals("pdf", draft.skill?.name)
            assertEquals("查看", draft.body)
            assertEquals("@skill:pdf${separator}查看", draft.prompt)
        }
    }

    @Test
    fun theSchedulerOnlyEditsTheFirstSkillAndPreservesTheRest() {
        val body = "@skill:second Report\nMention @skill:inline"
        val original = "@skill:\"First step\"\n  $body"
        val draft = AutomationInstruction.read(original, "/a")
        assertEquals("First step", draft.skill?.name)
        assertEquals(body, draft.body)
        assertEquals(original, draft.prompt)
        assertFalse(draft.needsReview("/a"))
        assertTrue(draft.needsReview("/b"))
        val next = draft.withSkill(SkillReference(Kind.Skill, "New step"), "/b")
        assertFalse(next.needsReview("/b"))
        assertEquals("@skill:\"New step\" $body", next.prompt)
        assertEquals(body, next.withSkill(null, "/b").prompt)
        for (text in listOf("@scene:review Hello", "Use @skill:pdf", "@skill:\"no closing quote")) {
            assertEquals(AutomationInstruction(text), AutomationInstruction.read(text))
        }
        val pdf = RemoteSkillOption("pdf", "Documents", "", Kind.Skill, "user")
        val catalog = SkillCatalog(listOf(pdf, pdf, pdf.copy(name = "off", enabled = false), pdf.copy(kind = Kind.Scene)))
        assertEquals(listOf(pdf), catalog.forAutomation.options)
        assertEquals(null, catalog.copy(failed = true).forAutomation.options)
        val only = AutomationInstruction().withSkill(review, null)
        assertEquals("@skill:code-review", only.prompt)
        assertEquals("", AutomationInstruction.read(only.prompt).body)
        assertEquals("@skill:code-review Review", only.copy(body = "Review").prompt)
        assertTrue(only.needsReview("/a"))
    }

    @Test
    fun skillsGoFirstAsTokensTheDesktopReads() {
        assertEquals("@skill:code-review @scene:\"周报 模板\" 看看这次改动", SkillTokens.prompt(listOf(review, weekly), "看看这次改动"))
        assertEquals("@skill:code-review", SkillTokens.prompt(listOf(review), ""))
        assertEquals("@skill:\"say hi\"", SkillReference(Kind.Skill, "say \"hi\"").token, "quotes inside a name are dropped")
    }

    @Test
    fun aMessageIsSplitIntoItsLeadingSkillsAndTheRest() {
        assertEquals(listOf(review, weekly) to "看看这次改动", SkillTokens.split("@skill:code-review @scene:\"周报 模板\" 看看这次改动"))
        assertEquals(listOf(review) to "", SkillTokens.split("@skill:code-review"))
        assertEquals(listOf(SkillReference(Kind.Skill, "翻译")) to "，谢谢", SkillTokens.split("@skill:翻译，谢谢"))
        assertEquals(emptyList<SkillReference>() to "请用 @skill:code-review 看看", SkillTokens.split("请用 @skill:code-review 看看"), "only leading tokens count")
        assertEquals(emptyList<SkillReference>() to "@skill:\"未闭合", SkillTokens.split("@skill:\"未闭合"))
    }

    @Test
    fun aDraftTakesOneSceneAndCanBeSentWithOnlyASkill() {
        var draft = PromptDraft().addingSkill(review).addingSkill(review)
        assertEquals(listOf(review), draft.skills)
        assertTrue(draft.canSend, "a skill is often a whole instruction")
        draft = draft.addingSkill(weekly).addingSkill(SkillReference(Kind.Scene, "日报"))
        assertEquals(listOf(review, SkillReference(Kind.Scene, "日报")), draft.skills, "a new scene replaces the old one")
        draft = draft.removingSkill(review.id).removingSkill("scene:日报")
        assertFalse(draft.canSend)
        assertTrue(draft.isEmpty)
    }

    @Test
    fun readsTheDesktopsSkillListAndSearchesIt() {
        val options =
            RemoteApi.readSkillOptions(
                Json.parseToJsonElement(
                    """{"skills":[{"name":"code-review","alias":"代码评审","description":"Review a diff","type":"skill","source":"builtin"},
                    {"name":"weekly","alias":"weekly","description":"写周报","type":"scene","source":"user"},
                    {"name":"broken","type":"tool"},{"type":"skill"}]}""",
                ),
            )
        assertEquals(
            listOf(
                RemoteSkillOption("code-review", "代码评审", "Review a diff", Kind.Skill, "builtin"),
                RemoteSkillOption("weekly", null, "写周报", Kind.Scene, "user"),
            ),
            options,
        )
        assertEquals(listOf("weekly"), options.matching("周报").map { it.name })
        assertEquals(listOf("code-review"), options.matching("REVIEW").map { it.name })
        assertEquals(options, options.matching("  "))
    }
}
