package org.astravia.android.domain.remote

/** Finds complete @handle tokens using UTF-16 offsets from the Kotlin String. */
fun teamMessageMentions(text: String, members: List<RemoteTeamMemberSummary>): List<RemoteTeamMessageMention> {
    val matches = mutableListOf<RemoteTeamMessageMention>()
    for (member in members.sortedByDescending { it.handle.length }) {
        val token = "@${member.handle}"
        var from = 0
        while (from <= text.length) {
            val index = text.indexOf(token, from)
            if (index < 0) break
            val end = index + token.length
            if (isTeamMentionBoundary(text, index, end) && matches.none { it.start < end && index < it.end }) {
                matches += RemoteTeamMessageMention(member.id, member.handle, index, end)
            }
            from = end
        }
    }
    return matches.sortedWith(compareBy<RemoteTeamMessageMention> { it.start }.thenBy { it.end })
}

private val teamMentionWordCharacter = Regex("""[\p{L}\p{N}_]""")

private fun isTeamMentionBoundary(text: String, start: Int, end: Int): Boolean {
    // Offsets use UTF-16, but the adjacent letter or number may span two code units.
    val before = if (start >= 2 && text[start - 1].isLowSurrogate()) start - 2 else start - 1
    return (before < 0 || !teamMentionWordCharacter.matchesAt(text, before)) &&
        (end == text.length || !teamMentionWordCharacter.matchesAt(text, end))
}
