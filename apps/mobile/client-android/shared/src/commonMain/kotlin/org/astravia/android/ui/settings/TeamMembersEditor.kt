package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import org.astravia.android.domain.remote.RemoteAgentProfileSummary
import org.astravia.android.domain.remote.RemoteTeamSummary
import org.astravia.android.domain.remote.TeamMembersDraft
import org.astravia.android.domain.remote.WorkspaceSaveResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.save
import org.astravia.android.resources.team_editor_add
import org.astravia.android.resources.team_editor_confirm
import org.astravia.android.resources.team_editor_confirm_action
import org.astravia.android.resources.team_editor_conflict
import org.astravia.android.resources.team_editor_copy
import org.astravia.android.resources.team_editor_copy_hint
import org.astravia.android.resources.team_editor_deletes_copy
import org.astravia.android.resources.team_editor_empty
import org.astravia.android.resources.team_editor_failed
import org.astravia.android.resources.team_editor_hint
import org.astravia.android.resources.team_editor_lead
import org.astravia.android.resources.team_editor_missing
import org.astravia.android.resources.team_editor_reference
import org.astravia.android.resources.team_editor_removal
import org.astravia.android.resources.team_editor_remove
import org.astravia.android.resources.team_editor_responsibility
import org.astravia.android.resources.team_editor_title
import org.astravia.android.resources.team_editor_create_team
import org.astravia.android.resources.team_editor_manage_team
import org.astravia.android.resources.team_editor_delete_team
import org.astravia.android.resources.team_editor_team_warning
import org.astravia.android.resources.team_editor_name
import org.astravia.android.resources.team_editor_details
import org.astravia.android.resources.team_editor_retries
import org.astravia.android.resources.teams_leader
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TeamMembersEditor(
    team: RemoteTeamSummary?,
    profiles: List<RemoteAgentProfileSummary>,
    onSave: (TeamMembersDraft, (WorkspaceSaveResult) -> Unit) -> Unit,
    manage: Boolean = false,
    onDelete: ((RemoteTeamSummary, (WorkspaceSaveResult) -> Unit) -> Unit)? = null,
    onClose: () -> Unit,
) {
    var draft by remember(team) { mutableStateOf(TeamMembersDraft(team)) }
    var deleting by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<WorkspaceSaveResult?>(null) }

    fun saveChanges() {
        if (saving) return
        confirming = false
        saving = true
        problem = null
        onSave(draft) { result ->
            saving = false
            if (result == WorkspaceSaveResult.Saved) onClose() else problem = result
        }
    }

    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        onDismissRequest = { if (!saving) onClose() },
        title = {
            Text(stringResource(when {
                team == null -> Res.string.team_editor_create_team
                manage -> Res.string.team_editor_manage_team
                else -> Res.string.team_editor_title
            }))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val warning = when {
                    problem == WorkspaceSaveResult.Conflict -> Res.string.team_editor_conflict
                    problem == WorkspaceSaveResult.Failed -> Res.string.team_editor_failed
                    draft.leader.isEmpty() -> Res.string.team_editor_missing
                    else -> null
                }
                if (warning != null) Text(stringResource(warning), color = MaterialTheme.colorScheme.error)
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (manage) {
                        OutlinedTextField(
                            draft.name, { draft = draft.copy(name = it) }, singleLine = true, enabled = !saving,
                            label = { Text(stringResource(Res.string.team_editor_name)) },
                            modifier = Modifier.fillMaxWidth().testTag("team.name"),
                        )
                        OutlinedTextField(
                            draft.description, { draft = draft.copy(description = it) }, enabled = !saving,
                            label = { Text(stringResource(Res.string.team_editor_details)) },
                            modifier = Modifier.fillMaxWidth().testTag("team.description"),
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.team_editor_retries), modifier = Modifier.weight(1f))
                            TextButton(enabled = !saving && draft.retries > 0, onClick = { draft = draft.copy(retries = draft.retries - 1) }) {
                                Text("−")
                            }
                            Text(draft.retries.toString())
                            TextButton(enabled = !saving && draft.retries < 10, onClick = { draft = draft.copy(retries = draft.retries + 1) }) {
                                Text("+")
                            }
                        }
                    } else {
                        Text(team?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    }
                    Text(stringResource(Res.string.team_editor_hint), style = MaterialTheme.typography.bodySmall)
                    draft.members.forEach { member ->
                        key(member.id) {
                            HorizontalDivider()
                            TeamMemberFields(
                                member, member.id == draft.leader, saving,
                                onLead = { draft = draft.copy(leader = member.id) },
                                onChange = { draft = draft.edit(it) },
                                onRemove = { draft = draft.remove(member.id) },
                            )
                        }
                    }
                    HorizontalDivider()
                    Text(stringResource(Res.string.team_editor_add), style = MaterialTheme.typography.titleSmall)
                    val available = profiles.filter(draft::canAdd)
                    if (available.isEmpty()) Text(stringResource(Res.string.team_editor_empty))
                    available.forEach { profile ->
                        TextButton(
                            onClick = { draft = draft.add(profile) }, enabled = !saving,
                            modifier = Modifier.testTag("team.add.${profile.id}"),
                        ) { Text("${profile.name} @${profile.libraryHandle}") }
                    }
                    if (manage && team != null && onDelete != null) {
                        TextButton(
                            onClick = { deleting = true }, enabled = !saving && problem != WorkspaceSaveResult.Conflict,
                            modifier = Modifier.testTag("team.delete"),
                        ) { Text(stringResource(Res.string.team_editor_delete_team), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !saving) { Text(stringResource(Res.string.cancel)) } },
        confirmButton = {
            TextButton(
                enabled = !saving && draft.canSave && problem != WorkspaceSaveResult.Conflict,
                onClick = { if (draft.removed.isEmpty()) saveChanges() else confirming = true },
                modifier = Modifier.testTag("team.save"),
            ) { Text(stringResource(Res.string.save)) }
        },
    )
    if (deleting && team != null && onDelete != null) {
        AstraviaConfirmDialog(
            title = team.name,
            message = stringResource(Res.string.team_editor_team_warning),
            confirmLabel = stringResource(Res.string.team_editor_delete_team),
            onConfirm = {
                deleting = false
                saving = true
                onDelete(team) { result ->
                    saving = false
                    if (result == WorkspaceSaveResult.Saved) onClose() else problem = result
                }
            },
            onDismiss = { deleting = false },
        )
    }
    if (confirming) {
        val removed = draft.removed
        val warning = if (removed.any { it.bindingKind == "copy" }) "\n" + stringResource(Res.string.team_editor_deletes_copy) else ""
        val names = removed.joinToString("\n") { "${it.name} @${it.handle}" }
        AstraviaConfirmDialog(
            title = stringResource(Res.string.team_editor_confirm),
            message = stringResource(Res.string.team_editor_removal) + warning + "\n\n" + names,
            confirmLabel = stringResource(Res.string.team_editor_confirm_action),
            onConfirm = ::saveChanges, onDismiss = { confirming = false },
        )
    }
}

@Composable
private fun TeamMemberFields(
    member: TeamMembersDraft.Member,
    leader: Boolean,
    saving: Boolean,
    onLead: () -> Unit,
    onChange: (TeamMembersDraft.Member) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${member.name} @${member.handle}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        if (leader) {
            Text(stringResource(Res.string.teams_leader), color = MaterialTheme.colorScheme.primary)
        } else {
            TextButton(onClick = onLead, enabled = !saving, modifier = Modifier.testTag("team.leader.${member.id}")) {
                Text(stringResource(Res.string.team_editor_lead))
            }
        }
    }
    OutlinedTextField(
        member.responsibility, { onChange(member.copy(responsibility = it)) },
        label = { Text(stringResource(Res.string.team_editor_responsibility)) },
        enabled = !saving, maxLines = 4, modifier = Modifier.fillMaxWidth().testTag("team.role.${member.id}"),
    )
    if (member.profileId != null) {
        Row(
            Modifier.fillMaxWidth().toggleable(member.teamCopy, enabled = !saving, role = Role.Switch) {
                onChange(member.copy(teamCopy = it))
            }.testTag("team.copy.${member.id}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.team_editor_copy), modifier = Modifier.weight(1f))
            Switch(member.teamCopy, onCheckedChange = null, enabled = !saving)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val label = when {
            !member.teamCopy -> Res.string.team_editor_reference
            member.profileId != null -> Res.string.team_editor_copy_hint
            else -> Res.string.team_editor_copy
        }
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onRemove, enabled = !saving, modifier = Modifier.testTag("team.remove.${member.id}")) {
            Text(stringResource(Res.string.team_editor_remove), color = MaterialTheme.colorScheme.error)
        }
    }
}
