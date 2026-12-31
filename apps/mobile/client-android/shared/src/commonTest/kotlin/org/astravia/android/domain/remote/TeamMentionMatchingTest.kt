package org.astravia.android.domain.remote

import kotlin.test.Test
import kotlin.test.assertEquals

class TeamMentionMatchingTest {
    @Test
    fun matchesCompleteTokensWithoutSelectingPrefixHandles() {
        val members = listOf(
            RemoteTeamMemberSummary("short", "dev", "Dev"),
            RemoteTeamMemberSummary("long", "developer", "Developer"),
        )
        val mentions = teamMessageMentions("Please ask @developer, then @dev.", members)
        assertEquals(listOf("long", "short"), mentions.map { it.participantId })
        assertEquals(listOf(11, 28), mentions.map { it.start })
    }

    @Test
    fun ignoresEmbeddedHandles() {
        val member = RemoteTeamMemberSummary("dev", "dev", "Dev")
        assertEquals(emptyList(), teamMessageMentions("email@dev and @devops", listOf(member)))
    }

    @Test
    fun usesExactTextAndUnicodeBoundariesWithUtf16Offsets() {
        val dev = RemoteTeamMemberSummary("dev", "dev", "Dev")
        val cafe = RemoteTeamMemberSummary("cafe", "café", "Cafe")
        assertEquals(emptyList(), teamMessageMentions("@cafe\u0301", listOf(cafe)))
        val text = "𐐀@dev @dev𐐀 @devⅣ 🪐@dev"
        val mentions = teamMessageMentions(text, listOf(dev))
        assertEquals(listOf(text.length - 4), mentions.map { it.start })
        assertEquals(listOf(text.length), mentions.map { it.end })
    }
}
