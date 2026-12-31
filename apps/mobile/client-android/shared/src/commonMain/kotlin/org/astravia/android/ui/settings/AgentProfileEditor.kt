package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.remote.AgentProfileDraft
import org.astravia.android.domain.remote.TeamChange
import org.astravia.android.domain.remote.WorkspaceSaveResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.save
import org.astravia.android.resources.team_editor_agent_hint
import org.astravia.android.resources.team_editor_agent_warning
import org.astravia.android.resources.team_editor_conflict
import org.astravia.android.resources.team_editor_create_agent
import org.astravia.android.resources.team_editor_delete_agent
import org.astravia.android.resources.team_editor_details
import org.astravia.android.resources.team_editor_edit_agent
import org.astravia.android.resources.team_editor_failed
import org.astravia.android.resources.team_editor_handle
import org.astravia.android.resources.team_editor_name
import org.astravia.android.resources.team_editor_new_leader
import org.astravia.android.resources.team_editor_will_delete
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AgentProfileEditor(
    initial: AgentProfileDraft,
    onChange: (TeamChange, (WorkspaceSaveResult) -> Unit) -> Unit,
    onClose: () -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    var deleting by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<WorkspaceSaveResult?>(null) }
    val profile = initial.original
    val ready = !saving && problem != WorkspaceSaveResult.Conflict
    fun submit(change: TeamChange) {
        if (!ready) return
        saving = true
        onChange(change) { result ->
            saving = false
            if (result == WorkspaceSaveResult.Saved) onClose() else problem = result
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = { Text(stringResource(if (profile == null) Res.string.team_editor_create_agent else Res.string.team_editor_edit_agent)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    draft.name, { draft = draft.copy(name = it) }, singleLine = true, enabled = !saving,
                    label = { Text(stringResource(Res.string.team_editor_name)) },
                    modifier = Modifier.fillMaxWidth().testTag("agent.name"),
                )
                OutlinedTextField(
                    draft.handle, { draft = draft.copy(handle = it) }, singleLine = true, enabled = !saving,
                    label = { Text(stringResource(Res.string.team_editor_handle)) },
                    modifier = Modifier.fillMaxWidth().testTag("agent.handle"),
                )
                OutlinedTextField(
                    draft.description, { draft = draft.copy(description = it) }, enabled = !saving,
                    label = { Text(stringResource(Res.string.team_editor_details)) },
                    modifier = Modifier.fillMaxWidth().testTag("agent.description"),
                )
                Text(stringResource(Res.string.team_editor_agent_hint), style = MaterialTheme.typography.bodySmall)
                if (problem != null) {
                    val warning = if (problem == WorkspaceSaveResult.Conflict) Res.string.team_editor_conflict else Res.string.team_editor_failed
                    Text(stringResource(warning), color = MaterialTheme.colorScheme.error)
                }
                if (profile?.deleteImpact != null) {
                    TextButton(onClick = { deleting = true }, enabled = ready, modifier = Modifier.testTag("agent.delete")) {
                        Text(stringResource(Res.string.team_editor_delete_agent), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ready && draft.canSave, onClick = { submit(TeamChange.Save(draft)) }, modifier = Modifier.testTag("agent.save")) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !saving) { Text(stringResource(Res.string.cancel)) } },
    )
    if (deleting && profile?.deleteImpact != null) {
        val teamRemoved = stringResource(Res.string.team_editor_will_delete)
        val newLeader = stringResource(Res.string.team_editor_new_leader)
        val impact = profile.deleteImpact.joinToString("\n") { team ->
            when {
                team.deletesTeam -> "${team.teamName} · $teamRemoved"
                team.nextLeaderName != null -> "${team.teamName} · $newLeader ${team.nextLeaderName}"
                else -> team.teamName
            }
        }
        AstraviaConfirmDialog(
            title = profile.name,
            message = stringResource(Res.string.team_editor_agent_warning) + "\n" + impact,
            confirmLabel = stringResource(Res.string.team_editor_delete_agent),
            onConfirm = { deleting = false; submit(TeamChange.DeleteAgent(profile)) },
            onDismiss = { deleting = false },
        )
    }
}
