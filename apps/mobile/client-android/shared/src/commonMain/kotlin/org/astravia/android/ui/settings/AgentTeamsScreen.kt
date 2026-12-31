package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.TeamMembersDraft
import org.astravia.android.domain.remote.TeamChange
import org.astravia.android.domain.remote.AgentProfileDraft
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.ui.work.Composer
import org.astravia.android.domain.remote.WorkspaceSaveResult
import org.astravia.android.domain.remote.RemoteTeamSummary
import org.astravia.android.domain.remote.canEditMembers
import org.astravia.android.resources.team_editor_title
import org.astravia.android.resources.team_editor_create_agent
import org.astravia.android.resources.team_editor_edit_agent
import org.astravia.android.resources.team_editor_create_team
import org.astravia.android.resources.team_editor_manage_team
import org.astravia.android.resources.team_editor_send_failed
import org.astravia.android.domain.remote.RemoteTeamSessionSnapshot
import org.astravia.android.domain.remote.RemoteTeamSessionSummary
import org.astravia.android.domain.remote.RemoteTeamMessageMention
import org.astravia.android.domain.remote.teamMessageMentions
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.save
import org.astravia.android.resources.teams_delete_confirm
import org.astravia.android.resources.teams_delete_session
import org.astravia.android.resources.teams_empty
import org.astravia.android.resources.teams_leader
import org.astravia.android.resources.teams_message_placeholder
import org.astravia.android.resources.teams_new_session
import org.astravia.android.resources.teams_offline
import org.astravia.android.resources.teams_rename_session
import org.astravia.android.resources.teams_send
import org.astravia.android.resources.teams_stop
import org.astravia.android.resources.teams_tab_agents
import org.astravia.android.resources.teams_tab_sessions
import org.astravia.android.resources.teams_tab_teams
import org.astravia.android.resources.teams_title
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.MouliBadgeColors
import org.astravia.android.ui.design.SettingsIconBadge
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

@Composable
fun AgentTeamsScreen(
    workState: MirrorState,
    onRefresh: () -> Unit,
    onUpdateTeam: (TeamMembersDraft, (WorkspaceSaveResult) -> Unit) -> Unit,
    onCreateSession: (teamId: String, onCreated: (RemoteTeamSessionSnapshot?) -> Unit) -> Unit,
    onLoadSession: suspend (sessionId: String, coordPath: String?) -> RemoteTeamSessionSnapshot?,
    onManageTeam: (TeamChange, (WorkspaceSaveResult) -> Unit) -> Unit,
    onSendMessage: suspend (sessionId: String, text: String, targetMemberIds: List<String>, memberMentions: List<RemoteTeamMessageMention>, attachments: List<PromptAttachment>) -> Boolean,
    onAbortSession: (sessionId: String) -> Unit,
    onRenameSession: (sessionId: String, title: String, coordPath: String?) -> Unit = { _, _, _ -> },
    onDeleteSession: (sessionId: String, coordPath: String?) -> Unit = { _, _ -> },
    onBack: () -> Unit,
) {
    val supported = workState.paired && workState.online && workState.link.desktop?.teams == true
    var tab by remember { mutableIntStateOf(0) }
    var activeSession by remember(workState.desktop) { mutableStateOf<RemoteTeamSessionSummary?>(null) }
    var renamingSession by remember { mutableStateOf<RemoteTeamSessionSummary?>(null) }
    var deletingSession by remember { mutableStateOf<RemoteTeamSessionSummary?>(null) }

    var editing by remember(workState.desktop) { mutableStateOf<RemoteTeamSummary?>(null) }
    var creating by remember(workState.desktop) { mutableStateOf(false) }
    var profileDraft by remember(workState.desktop) { mutableStateOf<AgentProfileDraft?>(null) }
    val manage = supported && workState.link.desktop.teamManagement == true
    val canEdit = manage || (supported && workState.link.desktop.teamMembers == true)
    LaunchedEffect(supported) { if (supported) onRefresh() }
    if (canEdit && (editing != null || (creating && manage))) {
        TeamMembersEditor(
            team = editing, profiles = workState.agentProfiles, onSave = onUpdateTeam, manage = manage,
            onDelete = { team, done -> onManageTeam(TeamChange.DeleteTeam(team), done) },
            onClose = { editing = null; creating = false },
        )
    }
    if (manage) profileDraft?.let { draft ->
        AgentProfileEditor(draft, onManageTeam) { profileDraft = null }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back)) }
            Text(stringResource(Res.string.teams_title), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (manage && tab != 1) {
                TextButton(
                    onClick = { if (tab == 0) creating = true else profileDraft = AgentProfileDraft() },
                    modifier = Modifier.testTag(if (tab == 0) "team.create" else "agent.create"),
                ) {
                    Text(stringResource(if (tab == 0) Res.string.team_editor_create_team else Res.string.team_editor_create_agent))
                }
            }
        }

        if (!supported) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.teams_offline), color = MaterialTheme.astraviaExtra.secondaryText)
            }
        } else {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Picker(
                    options =
                        listOf(
                            Segment(stringResource(Res.string.teams_tab_teams), tab == 0, "teams.teams") { tab = 0 },
                            Segment(stringResource(Res.string.teams_tab_sessions), tab == 1, "teams.sessions") { tab = 1 },
                            Segment(stringResource(Res.string.teams_tab_agents), tab == 2, "teams.agents") { tab = 2 },
                        ),
                )
            }
            when {
                workState.loadingTeams && workState.agentTeams.isEmpty() && workState.teamSessions.isEmpty() ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                tab == 0 ->
                    if (workState.agentTeams.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.teams_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(workState.agentTeams, key = { it.id }) { team ->
                                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(team.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            Button(onClick = { onCreateSession(team.id) { snap -> activeSession = snap?.session } }) {
                                                Text(stringResource(Res.string.teams_new_session), style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                        if (canEdit && team.canEditMembers) {
                                            TextButton(onClick = { editing = team }, modifier = Modifier.testTag("team.edit.${team.id}")) {
                                                Text(stringResource(if (manage) Res.string.team_editor_manage_team else Res.string.team_editor_title))
                                            }
                                        }
                                        if (team.description.isNotBlank()) {
                                            Text(team.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.astraviaExtra.secondaryText)
                                        }
                                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            team.members.forEach { member ->
                                                val label = if (member.isLeader) "${member.name} · ${stringResource(Res.string.teams_leader)}" else member.name
                                                Box(Modifier.background(MaterialTheme.workColors.card2, RoundedCornerShape(999.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                                    Text(label, style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                tab == 1 ->
                    if (workState.teamSessions.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.teams_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(workState.teamSessions, key = { it.id }) { session ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { activeSession = session },
                                ) {
                                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(session.title.ifBlank { session.teamName }, style = MaterialTheme.typography.titleSmall)
                                            Text(session.teamName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.astraviaExtra.secondaryText)
                                        }
                                        IconButton(onClick = { renamingSession = session }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(Res.string.teams_rename_session), modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { deletingSession = session }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(Res.string.teams_delete_session), tint = MaterialTheme.workColors.red, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                else ->
                    if (workState.agentProfiles.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.teams_empty), color = MaterialTheme.astraviaExtra.secondaryText) }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(workState.agentProfiles, key = { it.id }) { agent ->
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
                                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        SettingsIconBadge(Icons.Outlined.Person, MouliBadgeColors.Violet, size = 36.dp)
                                        Column(Modifier.weight(1f)) {
                                            Text(agent.name, style = MaterialTheme.typography.titleSmall)
                                            agent.libraryHandle?.let { Text("@$it", style = MaterialTheme.typography.labelSmall) }
                                            if (agent.description.isNotBlank()) {
                                                Text(agent.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.astraviaExtra.secondaryText)
                                            }
                                        }
                                        if (manage && agent.editableRevision != null && agent.libraryHandle != null) {
                                            IconButton(
                                                onClick = { profileDraft = AgentProfileDraft(agent) },
                                                modifier = Modifier.testTag("agent.edit.${agent.id}"),
                                            ) { Icon(Icons.Outlined.Edit, contentDescription = stringResource(Res.string.team_editor_edit_agent)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
            }
        }
    }

    renamingSession?.let { target ->
        var title by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renamingSession = null },
            title = { Text(stringResource(Res.string.teams_rename_session)) },
            text = { OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank(),
                    onClick = {
                        onRenameSession(target.id, title.trim(), target.coordinationSessionPath)
                        renamingSession = null
                    },
                ) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renamingSession = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    deletingSession?.let { target ->
        AstraviaConfirmDialog(
            title = target.title.ifBlank { target.teamName },
            message = stringResource(Res.string.teams_delete_confirm),
            confirmLabel = stringResource(Res.string.teams_delete_session),
            onConfirm = {
                onDeleteSession(target.id, target.coordinationSessionPath)
                deletingSession = null
            },
            onDismiss = { deletingSession = null },
        )
    }

    activeSession?.let { session ->
        val scope = rememberCoroutineScope()
        var snapshot by remember(session.id) { mutableStateOf<RemoteTeamSessionSnapshot?>(null) }
        var draft by remember(session.id) { mutableStateOf(PromptDraft()) }
        var failed by remember(session.id) { mutableStateOf(false) }
        var sending by remember(session.id) { mutableStateOf(false) }
        val members = remember(workState.agentTeams, session.teamId) { workState.agentTeams.firstOrNull { it.id == session.teamId }?.members.orEmpty() }

        LaunchedEffect(session.id) {
            while (true) {
                snapshot = onLoadSession(session.id, session.coordinationSessionPath)
                delay(2500L)
            }
        }

        Dialog(onDismissRequest = { activeSession = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground).statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { activeSession = null }) { Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close)) }
                    Text(session.title.ifBlank { session.teamName }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { scope.launch { snapshot = onLoadSession(session.id, session.coordinationSessionPath) } }) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                    }
                    TextButton(onClick = { onAbortSession(session.id) }) { Text(stringResource(Res.string.teams_stop)) }
                }
                val activities = snapshot?.activities.orEmpty()
                if (activities.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        activities.forEach { act ->
                            Box(Modifier.background(MaterialTheme.workColors.card2, RoundedCornerShape(999.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(
                                    "${act.memberName} · ${act.status}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (act.status == "running") MaterialTheme.astraviaExtra.accentBlue else MaterialTheme.astraviaExtra.secondaryText,
                                )
                            }
                        }
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(snapshot?.messages.orEmpty(), key = { it.id }) { msg ->
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = if (msg.role == "user") Alignment.End else Alignment.Start,
                        ) {
                            if (!msg.senderName.isNullOrBlank()) {
                                Text(msg.senderName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.astraviaExtra.secondaryText)
                            }
                            msg.attachmentNames.forEach { Text(it, style = MaterialTheme.typography.labelMedium) }
                            if (msg.content.isNotEmpty()) Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (msg.role == "user") MaterialTheme.astraviaExtra.accentBlue else MaterialTheme.workColors.card2,
                            ) {
                                Text(
                                    msg.content,
                                    color = if (msg.role == "user") Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
                if (members.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        members.forEach { member ->
                            AssistChip(
                                enabled = !sending,
                                onClick = {
                                    val prefix = if (draft.text.isEmpty() || draft.text.endsWith(" ")) "" else " "
                                    draft = draft.copy(text = draft.text + prefix + "@${member.handle} ")
                                },
                                label = { Text("@${member.handle}") },
                            )
                        }
                    }
                }
                if (failed) Text(stringResource(Res.string.team_editor_send_failed), color = MaterialTheme.colorScheme.error)
                fun submit(sent: PromptDraft) {
                    if (sending || (!sent.canSend && sent.attachments.isEmpty())) return
                    val text = sent.trimmedText
                    val mentions = teamMessageMentions(text, members)
                    val targets = mentions.map { it.participantId }
                    sending = true
                    failed = false
                    scope.launch {
                        try {
                            if (onSendMessage(session.id, text, targets, mentions, sent.attachments)) {
                                draft = PromptDraft()
                                snapshot = onLoadSession(session.id, session.coordinationSessionPath)
                            } else {
                                failed = true
                            }
                        } finally {
                            sending = false
                        }
                    }
                }
                val placeholder = stringResource(Res.string.teams_message_placeholder)
                if (workState.link.desktop?.teamAttachments == true || draft.attachments.isNotEmpty()) {
                    Composer(
                        draft = draft, onDraftChange = { if (!sending) draft = it }, placeholder = placeholder, onSend = ::submit,
                        enabled = supported && !sending, allowAttachmentOnly = true, modifier = Modifier.padding(12.dp),
                    )
                } else {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = draft.text, onValueChange = { draft = draft.copy(text = it) }, enabled = !sending,
                            placeholder = { Text(placeholder) }, modifier = Modifier.weight(1f), maxLines = 4,
                        )
                        Button(enabled = supported && !sending && draft.canSend, onClick = { submit(draft) }) {
                            Text(stringResource(Res.string.teams_send))
                        }
                    }
                }
            }
        }
    }
}
