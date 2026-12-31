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
    val team: RemoteTeamSummary? = null,
    val name: String = team?.name.orEmpty(),
    val description: String = team?.description.orEmpty(),
    val retries: Int = team?.maxAutomaticRetries ?: 2,
    val members: List<Member> = team?.members.orEmpty().map {
        Member(it.id, it.name, it.handle, null, it.bindingKind == "copy", it.responsibility.orEmpty())
    },
    val leader: String = team?.leaderMemberId.orEmpty(),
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
            return team?.members.orEmpty().filterNot { it.id in retained }
        }

    fun canAdd(profile: RemoteAgentProfileSummary): Boolean =
        members.size < 32 && !profile.libraryHandle.isNullOrEmpty() &&
            members.none { it.handle.equals(profile.libraryHandle, ignoreCase = true) || it.profileId == profile.id }

    fun add(profile: RemoteAgentProfileSummary): TeamMembersDraft {
        val handle = profile.libraryHandle ?: return this
        if (!canAdd(profile)) return this
        val member = Member("profile:${profile.id}", profile.name, handle, profile.id, false, "")
        return copy(members = members + member, leader = if (team == null && members.isEmpty()) member.id else leader)
    }

    fun remove(id: String) = copy(
        members = members.filterNot { it.id == id },
        leader = if (leader == id) "" else leader,
    )

    fun edit(member: Member) = copy(members = members.map { if (it.id == member.id) member else it })

    val canSave: Boolean
        get() = members.any { it.id == leader } && members.distinctBy { it.id }.size == members.size &&
            members.all { it.responsibility.length <= 2048 } &&
            ((team != null && team.maxAutomaticRetries == null) ||
                (name.isNotBlank() && name.length <= 128 && description.length <= 64_000 && retries in 0..10)) &&
            (team == null || (team.canEditMembers && this != TeamMembersDraft(team)))

    fun payload(management: Boolean = false): JsonObject? {
        if (!canSave) return null
        if (!management && (team == null || name != team.name || description != team.description || retries != (team.maxAutomaticRetries ?: 2))) return null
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
                val previous = team?.members.orEmpty().find { it.id == member.id }?.responsibility.orEmpty()
                if (previous != member.responsibility) put("responsibility", member.responsibility)
            }
        }
        return buildJsonObject {
            put("members", JsonArray(changes))
            if (team != null) {
                put("teamId", team.id)
                put("expectedRevision", team.editableRevision)
                put("removedMemberIds", JsonArray(removed.map { JsonPrimitive(it.id) }))
            }
            if (management) {
                put("action", if (team == null) "createTeam" else "updateTeam")
                put("name", name)
                put("description", description)
                put("maxAutomaticRetries", retries)
            }
        }
    }
}

data class AgentProfileDraft(
    val original: RemoteAgentProfileSummary? = null,
    val name: String = original?.name.orEmpty(),
    val handle: String = original?.libraryHandle.orEmpty(),
    val description: String = original?.description.orEmpty(),
) {
    val canSave: Boolean
        get() = name.isNotBlank() && name.length <= 128 && handle.trim('@').isNotEmpty() &&
            handle.none { it.isWhitespace() } && handle.length <= 256 && description.length <= 64_000 &&
            (original == null || this != AgentProfileDraft(original))
}

sealed interface TeamChange {
    data class Save(val draft: AgentProfileDraft) : TeamChange
    data class DeleteAgent(val agent: RemoteAgentProfileSummary) : TeamChange
    data class DeleteTeam(val team: RemoteTeamSummary) : TeamChange

    val profile: RemoteAgentProfileSummary?
        get() = when (this) {
            is Save -> draft.original
            is DeleteAgent -> agent
            is DeleteTeam -> null
        }

    fun payload(): JsonObject? {
        val agent = profile
        if (agent != null && (agent.libraryHandle == null || agent.editableRevision == null)) return null
        return buildJsonObject {
            if (agent != null) {
                put("agentProfileId", agent.id)
                put("expectedRevision", agent.editableRevision)
            }
            when (val change = this@TeamChange) {
                is Save -> {
                    if (!change.draft.canSave) return null
                    put("action", if (agent == null) "createAgent" else "updateAgent")
                    put("name", change.draft.name)
                    put("mentionHandle", change.draft.handle)
                    put("description", change.draft.description)
                }
                is DeleteAgent -> {
                    val impact = change.agent.deleteImpact ?: return null
                    put("action", "deleteAgent")
                    put("reviewedTeams", JsonArray(impact.map { row ->
                        buildJsonObject { put("teamId", row.teamId); put("teamRevision", row.teamRevision) }
                    }))
                }
                is DeleteTeam -> {
                    if (!change.team.canEditMembers) return null
                    put("action", "deleteTeam")
                    put("teamId", change.team.id)
                    put("expectedRevision", change.team.editableRevision)
                }
            }
        }
    }
}
