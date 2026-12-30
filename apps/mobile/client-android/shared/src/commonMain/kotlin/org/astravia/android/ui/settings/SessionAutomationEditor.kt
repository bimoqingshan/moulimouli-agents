package org.astravia.android.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.remote.WorkspaceSaveResult
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.session_task_create
import org.astravia.android.ui.work.SessionAutomationActions
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ScheduleChatItem(sessionId: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(Res.string.session_task_create)) },
        leadingIcon = { Icon(Icons.Outlined.Schedule, contentDescription = null) },
        onClick = onClick,
        modifier = Modifier.testTag("session.schedule.$sessionId"),
    )
}

@Composable
internal fun SessionAutomationEditor(
    chat: RemoteSessionSummary,
    state: MirrorState,
    actions: SessionAutomationActions,
    onDismiss: () -> Unit,
) {
    AutomationEditorDialog(
        state = state,
        onLoadMoreSessions = actions::loadMoreSessions,
        onLoadSkills = actions::loadSkills,
        onLoadAgents = actions::sessionAgents,
        onLoadModels = actions::automationModels,
        onPreview = actions::automationPreview,
        editing = null,
        initialProjectCwd = chat.projectCwd.takeUnless { it == state.conversationCwd },
        initialSession = chat,
        canSave = state.paired && state.online && state.link.desktop?.automations == true,
        onSave = { request, done ->
            actions.createAutomation(request) { saved ->
                done(if (saved) WorkspaceSaveResult.Saved else WorkspaceSaveResult.Failed)
            }
        },
        onDismiss = onDismiss,
    )
}
