package org.astravia.android.domain.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

val RemoteTeamSummary.canEditMembers: Boolean
    get() = (editableRevision ?: 0L) > 0 && members.any { it.id == leaderMemberId } &&
        members.distinctBy { it.id }.size == members.size &&
        members.all { (it.bindingKind == "reference" || it.bindingKind == "copy") && it.responsibility != null }

data class TeamMembersDraft(
    val team: RemoteTeamSummary,
    val members: List<Member> = team.members.map {
        Member(it.id, it.name, it.handle, null, it.bindingKind == "copy", it.responsibility.orEmpty())
    },
    val leader: String = team.leaderMemberId,
) {
    data class Member(
        val id: String,
        val name: String,
        val handle: String,
        val profileId: String?,
        val teamCopy: Boolean,
        val responsibility: String,
    )

    val removed: List<RemoteTeamMemberSummary>
        get() {
            val retained = members.filter { it.profileId == null }.mapTo(mutableSetOf()) { it.id }
            return team.members.filterNot { it.id in retained }
        }

    fun canAdd(profile: RemoteAgentProfileSummary): Boolean =
        !profile.libraryHandle.isNullOrEmpty() &&
            members.none { it.handle.equals(profile.libraryHandle, ignoreCase = true) || it.profileId == profile.id }

    fun add(profile: RemoteAgentProfileSummary): TeamMembersDraft {
        val handle = profile.libraryHandle ?: return this
        if (!canAdd(profile)) return this
        return copy(members = members + Member("profile:${profile.id}", profile.name, handle, profile.id, false, ""))
    }

    fun remove(id: String) = copy(
        members = members.filterNot { it.id == id },
        leader = if (leader == id) "" else leader,
    )

    fun edit(member: Member) = copy(members = members.map { if (it.id == member.id) member else it })

    val canSave: Boolean
        get() = team.canEditMembers && members.any { it.id == leader } && members.distinctBy { it.id }.size == members.size &&
            (leader != team.leaderMemberId || members != TeamMembersDraft(team).members)

    fun payload(): JsonObject? {
        if (!canSave) return null
        val revision = team.editableRevision ?: return null
        val changes = members.map { member ->
            buildJsonObject {
                put("leader", member.id == leader)
                if (member.profileId == null) {
                    put("kind", "existing")
                    put("memberId", member.id)
                } else {
                    put("kind", "new")
                    put("agentProfileId", member.profileId)
                    put("bindingKind", if (member.teamCopy) "copy" else "reference")
                }
                val previous = team.members.find { it.id == member.id }?.responsibility.orEmpty()
                if (previous != member.responsibility) put("responsibility", member.responsibility)
            }
        }
        return buildJsonObject {
            put("teamId", team.id)
            put("expectedRevision", revision)
            put("members", JsonArray(changes))
            put("removedMemberIds", JsonArray(removed.map { JsonPrimitive(it.id) }))
        }
    }
}
