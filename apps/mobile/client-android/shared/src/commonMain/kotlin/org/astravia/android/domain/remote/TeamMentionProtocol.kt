package org.astravia.android.domain.remote

data class RemoteTeamMessageMention(
    val participantId: String,
    val handle: String,
    val start: Int,
    val end: Int,
)
