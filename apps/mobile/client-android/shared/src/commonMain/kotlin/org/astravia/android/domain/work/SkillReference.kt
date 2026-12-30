package org.astravia.android.domain.work

import org.astravia.android.domain.remote.RemoteSkillOption

/**
 * A skill or scene the prompt refers to (port of the iPhone's `SkillReference`).
 * On the wire it is a token at the start of the text, `@skill:name` or
 * `@scene:name`, the same form the desktop composer writes; the desktop turns a scene
 * into its prompt resource.
 */
data class SkillReference(val kind: RemoteSkillOption.Kind, val name: String) {
    val id: String
        get() = "${kind.wire}:$name"

    /** Names without whitespace or quotes go bare; anything else is quoted, quotes dropped. */
    val token: String
        get() {
            val bare = name.isNotEmpty() && name.none { it.isWhitespace() || it == '"' }
            return "@${kind.wire}:" + if (bare) name else "\"${name.replace("\"", "")}\""
        }
}

object SkillTokens {
    /** The prompt the desktop receives: the references first, then what the user typed. */
    fun prompt(skills: List<SkillReference>, text: String): String = (skills.map { it.token } + listOfNotNull(text.ifEmpty { null })).joinToString(" ")

    /**
     * The references a message starts with, and the text after them. Tokens later in the
     * text are left as they are: pulling them out mid-sentence would leave a hole.
     */
    fun split(text: String): Pair<List<SkillReference>, String> {
        var rest = text
        val skills = mutableListOf<SkillReference>()
        while (true) {
            val (skill, after) = leadingToken(rest.trimStart()) ?: break
            if (skill !in skills) skills += skill
            rest = after
        }
        if (skills.isEmpty()) return emptyList<SkillReference>() to text
        return skills to rest.trimStart()
    }

    /** Characters that end a bare name, as the desktop's parser has them. */
    private val BARE_STOP = setOf('"', '。', '，', '、', '；', '：', '！', '？', '（', '）', '【', '】', '「', '」', '『', '』')

    private fun leadingToken(text: String): Pair<SkillReference, String>? {
        if (!text.startsWith("@")) return null
        val afterAt = text.substring(1)
        for (kind in RemoteSkillOption.Kind.entries) {
            val prefix = "${kind.wire}:"
            if (!afterAt.startsWith(prefix)) continue
            val value = afterAt.substring(prefix.length)
            val name: String
            val after: String
            if (value.startsWith("\"")) {
                val close = value.indexOf('"', 1)
                if (close < 0) return null
                name = value.substring(1, close)
                after = value.substring(close + 1)
            } else {
                val end = value.indexOfFirst { it.isWhitespace() || it in BARE_STOP }.let { if (it < 0) value.length else it }
                name = value.substring(0, end)
                after = value.substring(end)
            }
            if (name.isEmpty()) return null
            return SkillReference(kind, name) to after
        }
        return null
    }
}

/**
 * Only the first @skill token is a selection in the desktop scheduler. Preserve
 * its separator when the user edits another field, including a multiline body.
 */
data class AutomationInstruction(
    val body: String = "",
    val skill: SkillReference? = null,
    private val skillCwd: String? = null,
    private val prefix: String = "",
) {
    val prompt: String get() = (prefix + body).trim()

    fun needsReview(cwd: String?): Boolean = skill != null && cwd != skillCwd

    fun withSkill(reference: SkillReference?, cwd: String?) =
        copy(skill = reference, skillCwd = cwd, prefix = reference?.let { "${it.token} " }.orEmpty())

    companion object {
        // JVM \s alone misses separators such as the full-width space from a Chinese keyboard.
        private val leading = Regex("""^@skill:(?:"([^"]+)"|([^\s\p{Z}"]+))(?:[\s\p{Z}]+|$)""")

        fun read(prompt: String, cwd: String? = null): AutomationInstruction {
            val match = leading.find(prompt) ?: return AutomationInstruction(body = prompt)
            val name = match.groupValues[1].ifEmpty { match.groupValues[2] }
            return AutomationInstruction(
                body = prompt.drop(match.value.length),
                skill = SkillReference(RemoteSkillOption.Kind.Skill, name),
                skillCwd = cwd,
                prefix = if (match.value.last().isWhitespace()) match.value else "${match.value} ",
            )
        }
    }
}

/** Keep the original body, including Markdown whitespace, until a suggestion is picked. */
class TaskSkillShortcut private constructor(val query: String, private val suffix: String) {
    fun selecting(option: RemoteSkillOption, cwd: String?): AutomationInstruction =
        AutomationInstruction.read(SkillReference(option.kind, option.name).token + suffix, cwd)

    companion object {
        fun read(text: String): TaskSkillShortcut? {
            if (!text.startsWith('/')) return null
            val end = text.indexOfFirst { it.isWhitespace() }.let { if (it < 0) text.length else it }
            val key = text.substring(1, end)
            if ('/' in key || '\\' in key) return null
            return TaskSkillShortcut(key, text.substring(end))
        }
    }
}

/** One project's skill list as the picker shows it. */
data class SkillCatalog(
    /** Null until the first list arrives. */
    val options: List<RemoteSkillOption>? = null,
    val loading: Boolean = false,
    /** The last fetch failed; [options] still holds the list before it, if any. */
    val failed: Boolean = false,
) {
    val forAutomation: SkillCatalog
        get() = copy(
            options = if (failed || loading) null else options?.filter { it.enabled && it.kind == RemoteSkillOption.Kind.Skill }?.distinctBy { it.id },
        )
}

/** The picker's search: name, display name or description, ignoring case; the desktop's order is kept. */
fun List<RemoteSkillOption>.matching(query: String): List<RemoteSkillOption> {
    val needle = query.trim()
    if (needle.isEmpty()) return this
    return filter { option -> listOf(option.name, option.alias.orEmpty(), option.description).any { it.contains(needle, ignoreCase = true) } }
}
