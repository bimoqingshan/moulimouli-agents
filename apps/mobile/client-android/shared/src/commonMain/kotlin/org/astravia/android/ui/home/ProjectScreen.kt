package org.astravia.android.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.work.AutomationListLoad
import org.astravia.android.domain.work.AutomationProjectOverview
import org.astravia.android.domain.work.AutomationProjectScope
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ProjectScope
import org.astravia.android.domain.work.SessionFilter
import org.astravia.android.domain.work.SessionStatusGroup
import org.astravia.android.ui.settings.SessionAutomationEditor
import org.astravia.android.ui.work.SessionAutomationActions
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.ui.settings.listStatus
import org.astravia.android.resources.task_time_last
import org.astravia.android.resources.project_task_never
import org.astravia.android.resources.Res
import org.astravia.android.resources.task_overview_total
import org.astravia.android.resources.task_overview_running
import org.astravia.android.resources.task_overview_incomplete
import org.astravia.android.resources.task_overview_loading
import org.astravia.android.resources.task_overview_failed
import org.astravia.android.resources.task_overview_empty
import org.astravia.android.resources.automations_title
import org.astravia.android.resources.task_filter_enabled
import org.astravia.android.resources.back
import org.astravia.android.resources.work_clear_filters
import org.astravia.android.resources.work_empty
import org.astravia.android.resources.work_empty_description
import org.astravia.android.resources.work_empty_filtered
import org.astravia.android.resources.work_empty_filtered_description
import org.astravia.android.ui.design.GlassCircleButton
import org.astravia.android.ui.design.AstraviaMotion
import org.astravia.android.ui.design.edgeFade
import org.astravia.android.ui.design.springClickable
import org.astravia.android.ui.navigation.HomePage
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.WorkActions

/** Keep the session filter and scroll position only while this project remains on the stack. */
@Composable
internal fun rememberProjectPageState(path: List<HomePage>, pairingId: String?) =
    key(pairingId, path.lastOrNull { it is HomePage.Project }) { rememberSaveableStateHolder() }

/** One project's sessions, filtered by status (the iPhone's `ProjectView`); New Session starts in this project. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ProjectScreen(
    cwd: String,
    state: MirrorState,
    actions: WorkActions,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
    onNewSession: () -> Unit,
    onRefresh: suspend () -> Unit,
    onRefreshAutomations: () -> Unit,
    onOpenAutomations: (AutomationProjectScope, String?) -> Unit,
    /** Off inside a sheet, which has no system bars to keep clear of and its own background. */
    edgeToEdge: Boolean = true,
) {
    var status by rememberSaveable { mutableStateOf<SessionStatusGroup?>(null) }
    val filter = SessionFilter(status, ProjectScope.Project(cwd))
    val rows = remember(cwd, state.sessions, status, state.conversationCwd) { filter.apply(state.sessions, state.conversationCwd) }
    val name =
        state.sessions.firstOrNull { it.projectCwd == cwd }?.projectName
            ?: state.projects.firstOrNull { it.cwd == cwd }?.name
            ?: cwd.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
    var deleting by remember { mutableStateOf<RemoteSessionSummary?>(null) }
    var scheduling by remember(state.desktop?.pairingId) { mutableStateOf<RemoteSessionSummary?>(null) }
    var renaming by remember { mutableStateOf<RemoteSessionSummary?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val page = MaterialTheme.astraviaExtra.pageBackground
    val listState = rememberLazyListState()
    val supportsTasks = state.paired && state.online && state.link.desktop?.automations == true
    val project = remember(cwd, supportsTasks, state.projects, state.automations) {
        if (supportsTasks) AutomationProjectScope.choices(state.projects, state.automations).firstOrNull { it.cwd == cwd } else null
    }
    val overview = remember(project, state.automations) { project?.overview(state.automations) }
    LaunchedEffect(supportsTasks, state.desktop?.pairingId, state.automationChanges) {
        if (supportsTasks) onRefreshAutomations()
    }

    Box(Modifier.fillMaxSize().then(if (edgeToEdge) Modifier.background(page) else Modifier).testTag("project.$cwd")) {
        Column(Modifier.fillMaxSize().then(if (edgeToEdge) Modifier.statusBarsPadding() else Modifier)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                GlassCircleButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.back), onClick = onBack, size = 44.dp, tag = "project.back")
            }
            Text(
                name,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() },
            )
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    scope.launch {
                        refreshing = true
                        try {
                            if (supportsTasks) onRefreshAutomations()
                            onRefresh()
                        } finally {
                            refreshing = false
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize().edgeFade(top = 0.dp, bottom = 96.dp), contentPadding = PaddingValues(bottom = 120.dp)) {
                    if (project != null && overview != null) {
                        item(key = "project.automations") {
                            ProjectTasksRow(state.automationLoad, overview) { onOpenAutomations(project, null) }
                        }
                        items(overview.featured, key = { "project.task.${it.id}" }) { task ->
                            ProjectTaskRow(task) { onOpenAutomations(project, task.id) }
                        }
                    }
                    stickyHeader(key = "filters") {
                        PinnedHeader(listState, key = "filters") { modifier ->
                        FilterBar(
                            filter = filter,
                            waitingCount = rows.count { SessionStatusGroup.of(it.status) == SessionStatusGroup.Waiting },
                            onChange = { status = it.status },
                            modifier = modifier,
                        )
                        }
                    }
                    items(rows, key = { it.id }) { session ->
                        SessionCard(
                            session = session,
                            conversationCwd = state.conversationCwd,
                            actions = actions,
                            onOpen = { onOpenSession(session.id) },
                            onDelete = { deleting = session },
                            onRename = { renaming = session },
                            onSchedule = if (actions is SessionAutomationActions && state.canSchedule(session)) ({ scheduling = session }) else null,
                            showsProject = false,
                            modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = AstraviaMotion.snappy()),
                        )
                    }
                    if (rows.isEmpty() && state.sessionsLoaded) {
                        item(key = "empty") {
                            if (status == null) {
                                Unavailable(Icons.Outlined.Inbox, stringResource(Res.string.work_empty), stringResource(Res.string.work_empty_description))
                            } else {
                                Unavailable(Icons.Outlined.FilterAltOff, stringResource(Res.string.work_empty_filtered), stringResource(Res.string.work_empty_filtered_description)) {
                                    TextButton(onClick = { status = null }) { Text(stringResource(Res.string.work_clear_filters)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        NewSessionButton(onNewSession, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
    }
    SessionDeleteDialog(deleting, actions) { deleting = null }
    if (actions is SessionAutomationActions) {
        scheduling?.let { chat -> SessionAutomationEditor(chat, state, actions) { scheduling = null } }
    }
    SessionRenameDialog(renaming, actions) { renaming = null }
}

@Composable
private fun ProjectTasksRow(load: AutomationListLoad, overview: AutomationProjectOverview, onOpen: () -> Unit) {
    val detail = when {
        load == AutomationListLoad.Failed -> stringResource(Res.string.task_overview_failed)
        load != AutomationListLoad.Ready -> stringResource(Res.string.task_overview_loading)
        overview.total == 0 -> stringResource(Res.string.task_overview_empty)
        else -> listOfNotNull(
            "${stringResource(Res.string.task_overview_total)} ${overview.total}",
            "${stringResource(Res.string.task_filter_enabled)} ${overview.enabled}",
            "${stringResource(Res.string.task_overview_running)} ${overview.running}",
            if (overview.incomplete > 0) "${stringResource(Res.string.task_overview_incomplete)} ${overview.incomplete}" else null,
        ).joinToString(" · ")
    }
    Row(
        Modifier.fillMaxWidth().springClickable(pressedScale = 0.98f, onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 12.dp).testTag("project.automations"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.automations_title), style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ProjectTaskRow(task: RemoteAutomationTask, onOpen: () -> Unit) {
    val lastRun = task.lastRunAt?.let {
        val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
        "${stringResource(Res.string.task_time_last)} · $date"
    } ?: stringResource(Res.string.project_task_never)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .springClickable(pressedScale = 0.98f, onClick = onOpen)
            .padding(start = 56.dp, end = 20.dp, top = 7.dp, bottom = 7.dp).testTag("project.task.${task.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(task.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(lastRun, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            task.listStatus() ?: stringResource(Res.string.task_overview_running),
            style = MaterialTheme.typography.labelMedium,
            color = if (task.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
