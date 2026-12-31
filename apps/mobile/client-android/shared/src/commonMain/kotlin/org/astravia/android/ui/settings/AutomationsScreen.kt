package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import org.astravia.android.domain.remote.AutomationStopResult
import org.astravia.android.domain.remote.AutomationChatResult
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.RemoteAgentProfileSummary
import org.astravia.android.domain.remote.RemoteAutomationModel
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.remote.AutomationPreviewResult
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.remote.RemoteAutomationHistory
import org.astravia.android.domain.remote.WorkspaceSaveResult
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.astravia.android.core.nowEpochMs
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.domain.work.AutomationHistorySource
import org.astravia.android.domain.work.AutomationCountdown
import org.astravia.android.domain.work.AutomationInstruction
import org.astravia.android.domain.work.AutomationListFilter
import org.astravia.android.domain.work.AutomationListLoad
import org.astravia.android.domain.work.AutomationProjectScope
import org.astravia.android.domain.work.AutomationDate
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.upcomingRun
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.ui.chat.MarkdownContent
import org.astravia.android.resources.Res
import org.astravia.android.resources.desktop_notification_title
import org.astravia.android.domain.remote.DesktopSettingsClient
import org.astravia.android.resources.task_shortcut_hint
import org.astravia.android.resources.task_prompt_expand
import org.astravia.android.resources.task_prompt_open_preview
import org.astravia.android.resources.project_task_detail
import org.astravia.android.resources.project_task_all
import org.astravia.android.resources.project_task_missing
import org.astravia.android.resources.task_activation_enabled
import org.astravia.android.resources.task_activation_create
import org.astravia.android.resources.task_activation_failed
import org.astravia.android.resources.task_activation_paused
import org.astravia.android.resources.task_cron_fields
import org.astravia.android.resources.task_cron_title
import org.astravia.android.resources.task_overview_failed
import org.astravia.android.resources.task_overview_retry
import org.astravia.android.resources.task_overview_empty
import org.astravia.android.resources.task_start_warning
import org.astravia.android.resources.task_start_sending
import org.astravia.android.resources.task_start_accepted
import org.astravia.android.resources.task_start_unconfirmed
import org.astravia.android.resources.task_scope_history_title
import org.astravia.android.resources.task_countdown_days
import org.astravia.android.resources.task_countdown_hours
import org.astravia.android.resources.task_countdown_minutes
import org.astravia.android.resources.task_time_last
import org.astravia.android.resources.task_time_next
import org.astravia.android.resources.task_policy_title
import org.astravia.android.resources.task_policy_hint
import org.astravia.android.resources.task_filter_no_match
import org.astravia.android.resources.task_filter_reset
import org.astravia.android.resources.task_skill_title
import org.astravia.android.resources.task_skill_choose
import org.astravia.android.resources.task_skill_remove
import org.astravia.android.resources.task_skill_review
import org.astravia.android.resources.retarget_task_keep
import org.astravia.android.resources.retarget_task_failed
import org.astravia.android.resources.latest_run_open
import org.astravia.android.resources.latest_run_looking
import org.astravia.android.resources.latest_run_missing
import org.astravia.android.resources.latest_run_failed
import org.astravia.android.resources.dedicated_task_mode
import org.astravia.android.resources.dedicated_task_title
import org.astravia.android.resources.dedicated_task_hint
import org.astravia.android.resources.dedicated_task_pending
import org.astravia.android.resources.dedicated_task_failed
import org.astravia.android.resources.session_agent_plain
import org.astravia.android.resources.task_agent_title
import org.astravia.android.resources.task_agent_unavailable
import org.astravia.android.resources.task_agent_hint
import org.astravia.android.resources.task_agent_inherit
import org.astravia.android.resources.calendar_plan_choose
import org.astravia.android.resources.calendar_plan_hourly
import org.astravia.android.resources.calendar_plan_invalid_minute
import org.astravia.android.resources.calendar_plan_monthly
import org.astravia.android.resources.automation_target_reuse
import org.astravia.android.resources.automation_target_select
import org.astravia.android.resources.automation_target_new_chat
import org.astravia.android.resources.automation_target_context
import org.astravia.android.resources.automation_target_unavailable
import org.astravia.android.resources.automation_target_failed
import org.astravia.android.resources.automation_target_open
import org.astravia.android.resources.automation_target_same_session
import org.astravia.android.resources.automation_stop_action
import org.astravia.android.resources.automation_stop_incomplete
import org.astravia.android.resources.automation_stop_warning
import org.astravia.android.resources.automation_stop_requested
import org.astravia.android.resources.automation_stop_changed
import org.astravia.android.resources.automation_stop_failed
import org.astravia.android.resources.save
import org.astravia.android.resources.scheduled_conflict
import org.astravia.android.resources.scheduled_edit
import org.astravia.android.resources.scheduled_history
import org.astravia.android.resources.scheduled_keep_project
import org.astravia.android.resources.scheduled_keep_schedule
import org.astravia.android.resources.work_conversation
import org.astravia.android.resources.confirm
import org.astravia.android.resources.scheduled_once
import org.astravia.android.resources.scheduled_project
import org.astravia.android.resources.scheduled_missing
import org.astravia.android.resources.scheduled_local_time
import org.astravia.android.resources.scheduled_desktop_time
import org.astravia.android.resources.scheduled_permission
import org.astravia.android.resources.scheduled_save_failed
import org.astravia.android.resources.scheduled_invalid_time
import org.astravia.android.resources.scheduled_interval_range
import org.astravia.android.resources.scheduled_name_limit
import org.astravia.android.resources.scheduled_invalid_date
import org.astravia.android.resources.automations_create_action
import org.astravia.android.resources.automations_delete_confirm
import org.astravia.android.resources.automations_empty
import org.astravia.android.resources.automations_empty_hint
import org.astravia.android.resources.automations_interval_label
import org.astravia.android.resources.automations_name_label
import org.astravia.android.resources.automations_new
import org.astravia.android.resources.automations_not_connected
import org.astravia.android.resources.automations_prompt_label
import org.astravia.android.resources.automations_run_now
import org.astravia.android.resources.automations_running
import org.astravia.android.resources.automations_schedule_daily
import org.astravia.android.resources.automations_schedule_interval
import org.astravia.android.resources.automations_schedule_label
import org.astravia.android.resources.automations_schedule_weekly
import org.astravia.android.resources.automation_choose_days
import org.astravia.android.resources.automations_time_label
import org.astravia.android.resources.automations_title
import org.astravia.android.resources.automations_unsupported_desktop
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_drawer_pair_qr
import org.astravia.android.resources.delete
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.ui.design.withUniqueKeys
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.ComposerSkills
import org.astravia.android.ui.work.SkillSheet
import org.astravia.android.ui.work.SessionAgentSheet
import org.astravia.android.ui.work.workColors
import org.astravia.android.ui.work.workSessionTitle

private data class AutomationHistorySelection(val source: AutomationHistorySource, val title: String)

@Composable
fun AutomationsScreen(
    state: MirrorState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onRunNow: (RemoteAutomationTask, (Boolean) -> Unit) -> Unit,
    onCreate: (RemoteAutomationCreateRequest, (Boolean) -> Unit) -> Unit,
    onDelete: (String) -> Unit,
    onPair: () -> Unit,
    initialProject: AutomationProjectScope? = null,
    initialTaskId: String? = null,
    onUpdate: ((RemoteAutomationTask, RemoteAutomationCreateRequest, (WorkspaceSaveResult) -> Unit) -> Unit)? = null,
    onHistory: (suspend (AutomationHistorySource, String?) -> RemoteAutomationHistory?)? = null,
    onStopRun: (suspend (RemoteAutomationTask) -> AutomationStopResult)? = null,
    onLatestSession: (suspend (RemoteAutomationTask) -> AutomationChatResult)? = null,
    onOpenSession: (String) -> Unit = {},
    onLoadMoreSessions: () -> Unit = {},
    onLoadSkills: ((String?) -> Unit)? = null,
    onLoadAgents: (suspend () -> List<RemoteAgentProfileSummary>?)? = null,
    onLoadModels: (suspend () -> List<RemoteModelOption>?)? = null,
    onPreview: (suspend (RemoteAutomationCreateRequest) -> AutomationPreviewResult)? = null,
    settings: DesktopSettingsClient? = null,
) {
    val desktop = state.link.desktop
    val supported = desktop?.automations == true
    val canManage = state.paired && state.online && supported
    val management = desktop?.automationManagement == true
    val identity = state.desktop?.let { it.desktopIdentityKey to it.pairingId }
    var query by remember(identity) { mutableStateOf("") }
    var filter by remember(identity) { mutableStateOf(AutomationListFilter.All) }
    var selectedProject by remember(identity) { mutableStateOf(initialProject) }
    var focusedTaskId by remember(identity, initialTaskId) { mutableStateOf(initialTaskId?.takeIf { initialProject != null }) }
    var createOpen by remember(identity) { mutableStateOf(false) }
    var editing by remember(identity) { mutableStateOf<RemoteAutomationTask?>(null) }
    var history by remember(identity) { mutableStateOf<AutomationHistorySelection?>(null) }
    val canNotify = canManage && desktop?.automationNotifications == true && settings != null
    var notifying by remember(identity, canNotify) { mutableStateOf<RemoteAutomationTask?>(null) }
    notifying?.let { task ->
        if (settings != null) TaskNotificationDialog(task.id, task.name, settings, onRefresh) { notifying = null }
    }
    var deleting by remember(identity) { mutableStateOf<RemoteAutomationTask?>(null) }

    LaunchedEffect(canManage, identity, state.automationChanges) {
        if (canManage) onRefresh()
    }

    Scaffold(
        containerColor = MaterialTheme.astraviaExtra.pageBackground,
        floatingActionButton = {
            if (canManage && focusedTaskId == null) {
                FloatingActionButton(
                    onClick = { createOpen = true },
                    modifier = Modifier.testTag("auto.new"),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.automations_new))
                }
            }
        },
    ) { _ ->
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart).testTag("auto.back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
                }
                Text(
                    stringResource(if (focusedTaskId == null) Res.string.automations_title else Res.string.project_task_detail),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center),
                )
                if (canManage) {
                    IconButton(onClick = onRefresh, modifier = Modifier.align(Alignment.CenterEnd)) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                    }
                }
            }

            if (canManage) {
                val projects = remember(state.projects, state.automations) {
                    AutomationProjectScope.choices(state.projects, state.automations)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val scope = selectedProject
                    if (focusedTaskId != null && scope != null) {
                        Text(
                            scope.label(), modifier = Modifier.weight(1f).padding(start = 16.dp),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = { focusedTaskId = null }, modifier = Modifier.testTag("auto.all")) {
                            Text(stringResource(Res.string.project_task_all))
                        }
                    } else {
                        AutomationScopeMenu(projects, scope, Modifier.weight(1f)) { selectedProject = it }
                        if (scope != null && onHistory != null && desktop.automationProjectHistory == true &&
                            state.projects.any { it.cwd == scope.cwd }
                        ) {
                            val title = scope.label()
                            TextButton(
                                onClick = { history = AutomationHistorySelection(AutomationHistorySource.Project(scope.cwd), title) },
                                modifier = Modifier.testTag("auto.projectHistory"),
                            ) { Text(stringResource(Res.string.task_scope_history_title)) }
                        }
                    }
                }
            }
            when {
                !state.paired || !state.online -> {
                    EmptyNoticeCard(
                        icon = Icons.Outlined.QrCodeScanner,
                        message = stringResource(Res.string.automations_not_connected),
                        actionLabel = stringResource(Res.string.cloud_drawer_pair_qr),
                        onAction = onPair,
                    )
                }
                !supported -> {
                    EmptyNoticeCard(
                        icon = Icons.Outlined.Schedule,
                        message = stringResource(Res.string.automations_unsupported_desktop),
                    )
                }
                state.automations.isEmpty() && focusedTaskId == null -> when (state.automationLoad) {
                    AutomationListLoad.Idle, AutomationListLoad.Loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    AutomationListLoad.Failed -> EmptyNoticeCard(
                        icon = Icons.Outlined.Schedule,
                        message = stringResource(Res.string.task_overview_failed),
                        actionLabel = stringResource(Res.string.task_overview_retry),
                        onAction = onRefresh,
                    )
                    AutomationListLoad.Ready -> EmptyNoticeCard(
                        icon = Icons.Outlined.Schedule,
                        message = stringResource(if (selectedProject == null) Res.string.automations_empty else Res.string.task_overview_empty),
                        hint = stringResource(Res.string.automations_empty_hint),
                        actionLabel = stringResource(Res.string.automations_new),
                        onAction = { createOpen = true },
                    )
                }
                else -> {
                    if (state.automationLoad == AutomationListLoad.Failed) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.task_overview_failed), modifier = Modifier.weight(1f))
                            TextButton(onClick = onRefresh) { Text(stringResource(Res.string.task_overview_retry)) }
                        }
                    }
                    val focused = focusedTaskId
                    if (focused == null) {
                        AutomationSearch(query, filter, onQuery = { query = it }, onFilter = { filter = it })
                    }
                    val matches = remember(state.automations, filter, query, selectedProject, focused) {
                        val visible = if (focused == null) filter.matching(state.automations, query, selectedProject?.cwd)
                        else listOfNotNull(selectedProject?.task(focused, state.automations))
                        visible.withUniqueKeys { it.id }
                    }
                    val scroll = rememberLazyListState()
                    LaunchedEffect(filter, query, selectedProject, focused) { scroll.scrollToItem(0) }
                    LazyColumn(
                        Modifier.fillMaxSize().navigationBarsPadding().testTag("auto.list"),
                        state = scroll,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (matches.isEmpty() && focused != null) {
                            item {
                                when (state.automationLoad) {
                                    AutomationListLoad.Ready -> Text(stringResource(Res.string.project_task_missing), Modifier.testTag("auto.missing"))
                                    AutomationListLoad.Failed -> Unit
                                    else -> CircularProgressIndicator()
                                }
                            }
                        } else if (matches.isEmpty()) {
                            item {
                                Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (selectedProject != null && filter == AutomationListFilter.All && query.isEmpty()) {
                                        Text(stringResource(Res.string.task_overview_empty))
                                        TextButton(onClick = { createOpen = true }) { Text(stringResource(Res.string.automations_new)) }
                                    } else {
                                        Text(stringResource(Res.string.task_filter_no_match))
                                    }
                                    TextButton(
                                        onClick = { query = ""; filter = AutomationListFilter.All; selectedProject = null },
                                        modifier = Modifier.testTag("auto.reset"),
                                    ) { Text(stringResource(Res.string.task_filter_reset)) }
                                }
                            }
                        }
                        items(matches, key = { it.first }) { (_, task) ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                task.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                                maxLines = if (focused == null) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                                            )
                                            val meta =
                                                listOfNotNull(
                                                    task.scheduleLabel().takeIf { it.isNotBlank() },
                                                    task.listStatus(),
                                                    task.projectName.takeIf { it.isNotBlank() },
                                                ).joinToString(" · ")
                                            if (meta.isNotBlank()) {
                                                Text(
                                                    meta, style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.testTag("auto.status.${task.id}"),
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = task.enabled, onCheckedChange = { onToggle(task.id, it) },
                                            modifier = Modifier.testTag("auto.toggle.${task.id}").semantics { contentDescription = task.name },
                                        )
                                    }
                                    AutomationRunTimes(task)
                                    if (task.agentProfileId != null && task.boundSessionId == null) {
                                        Text(
                                            task.agentName ?: stringResource(Res.string.task_agent_unavailable),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.testTag("auto.agent.${task.id}"),
                                        )
                                    }
                                    task.model?.let { model ->
                                        Text(model.taskLabel(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("auto.model.${task.id}"))
                                    }
                                    val instruction = remember(task.prompt) { AutomationInstruction.read(task.prompt) }
                                    instruction.skill?.let { skill ->
                                        Text(
                                            "${stringResource(Res.string.task_skill_title)} · ${skill.name}",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.testTag("auto.skill.${task.id}"),
                                        )
                                    }
                                    if (instruction.body.isNotBlank()) {
                                        if (focused != null) {
                                            MarkdownContent(instruction.body)
                                        } else {
                                            Text(
                                                instruction.body,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    val summary = task.policy.summary(includeDisabled = false)
                                    if (summary.isNotEmpty()) {
                                        Text(
                                            summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.testTag("auto.policy.${task.id}"),
                                        )
                                    }
                                    AutomationChatLink(task, state, onLatestSession, onOpenSession)
                                    AutomationRunControls(
                                        task, task.id in state.startingAutomations, onRunNow, { deleting = task },
                                        onStopRun.takeIf { state.online && desktop.automationAbort == true },
                                        state.desktop?.pairingId,
                                    )
                                    if (canNotify) {
                                        TextButton(onClick = { notifying = task }, modifier = Modifier.testTag("auto.notify.${task.id}")) {
                                            Text(stringResource(Res.string.desktop_notification_title))
                                        }
                                    }
                                    if (management) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            if (onHistory != null) {
                                                TextButton(
                                                    onClick = { history = AutomationHistorySelection(AutomationHistorySource.Task(task.id), task.name) },
                                                    modifier = Modifier.testTag("auto.history.${task.id}"),
                                                ) {
                                                    Text(stringResource(Res.string.scheduled_history))
                                                }
                                            }
                                            if (onUpdate != null && task.updatedAt != null && task.targetMode != null) {
                                                TextButton(onClick = { editing = task }, modifier = Modifier.testTag("auto.edit.${task.id}")) {
                                                    Text(stringResource(Res.string.scheduled_edit))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(72.dp)) }
                    }
                }
            }
        }
    }

    val original = editing
    if (createOpen || original != null) {
        AutomationEditorDialog(
            state = state,
            onLoadMoreSessions = onLoadMoreSessions,
            onLoadSkills = onLoadSkills,
            onLoadAgents = onLoadAgents,
            onLoadModels = onLoadModels,
            onPreview = onPreview,
            editing = original,
            initialProjectCwd = selectedProject?.creationCwd,
            canSave = canManage && (original == null || management),
            onSave = { request, done ->
                if (original == null) {
                    onCreate(request) { saved ->
                        if (saved && !request.enabled && (filter == AutomationListFilter.Enabled || filter == AutomationListFilter.Done)) {
                            filter = AutomationListFilter.Paused
                        }
                        done(if (saved) WorkspaceSaveResult.Saved else WorkspaceSaveResult.Failed)
                    }
                } else if (onUpdate != null) {
                    onUpdate(original, request, done)
                }
            },
            onDismiss = { createOpen = false; editing = null },
        )
    }

    if (onHistory != null) {
        history?.let { target ->
            AutomationHistorySheet(
                source = target.source,
                title = target.title,
                change = if (canManage && target.source.supportedBy(desktop)) state.automationChanges else null,
                load = onHistory,
                onOpenSession = { history = null; onOpenSession(it) },
                onDismiss = { history = null },
            )
        }
    }

    deleting?.let { target ->
        AstraviaConfirmDialog(
            title = target.name,
            message = stringResource(Res.string.automations_delete_confirm),
            confirmLabel = stringResource(Res.string.delete),
            onConfirm = {
                onDelete(target.id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
internal fun AutomationRunTimes(task: RemoteAutomationTask, now: () -> Long = System::currentTimeMillis) {
    task.lastRunAt?.let { last ->
        AutomationRunTime(stringResource(Res.string.task_time_last), last, "auto.last.${task.id}")
    }
    val next = task.upcomingRun(now()) ?: return
    var current by remember(next) { mutableLongStateOf(now()) }
    LaunchedEffect(next) {
        while (current < next) {
            delay(minOf(60_000L, next - current))
            current = now()
        }
    }
    val countdown = AutomationCountdown.fromMillis(next - current) ?: return
    val unit = when (countdown.unit) {
        AutomationCountdown.Unit.Minutes -> Res.plurals.task_countdown_minutes
        AutomationCountdown.Unit.Hours -> Res.plurals.task_countdown_hours
        AutomationCountdown.Unit.Days -> Res.plurals.task_countdown_days
    }
    val relative = pluralStringResource(unit, countdown.count, countdown.count)
    AutomationRunTime("${stringResource(Res.string.task_time_next)} · $relative", next, "auto.next.${task.id}")
}

@Composable
private fun AutomationRunTime(label: String, millis: Long, tag: String) {
    val date = Date(millis)
    val local = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(date)
    val offset = SimpleDateFormat("XXX", Locale.ROOT).format(date)
    Text(
        "$label · $local $offset",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun AutomationChatLink(
    task: RemoteAutomationTask,
    state: MirrorState,
    onLatestSession: (suspend (RemoteAutomationTask) -> AutomationChatResult)?,
    onOpenSession: (String) -> Unit,
) {
    val chat = task.boundSessionId?.let(state::session)
    if (chat != null && chat.worktree?.removed != true) {
        TextButton(onClick = { onOpenSession(chat.id) }, modifier = Modifier.testTag("auto.bound.${task.id}")) {
            val open = stringResource(Res.string.automation_target_open)
            Text("$open · ${workSessionTitle(chat.title)}", maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    } else if (task.awaitingSession && state.link.desktop?.automationDedicated == true) {
        Text(
            stringResource(Res.string.dedicated_task_pending),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("auto.pending.${task.id}"),
        )
    } else if (
        state.link.desktop?.automationLatest == true && onLatestSession != null &&
        (task.boundSessionId != null || task.targetMode == "new-session" && (task.lastRunAt != null || task.running))
    ) {
        var looking by remember(state.desktop?.pairingId, task.id) { mutableStateOf(false) }
        var result by remember(state.desktop?.pairingId, task.id) { mutableStateOf<AutomationChatResult?>(null) }
        LaunchedEffect(looking, state.desktop?.pairingId, task.id) {
            if (!looking) return@LaunchedEffect
            val found = onLatestSession(task)
            looking = false
            result = found
            if (found is AutomationChatResult.Available) onOpenSession(found.id)
        }
        TextButton(
            onClick = { result = null; looking = true }, enabled = !looking,
            modifier = Modifier.testTag("auto.latest.${task.id}"),
        ) {
            val title = if (task.boundSessionId == null) Res.string.latest_run_open else Res.string.automation_target_open
            Text(stringResource(if (looking) Res.string.latest_run_looking else title))
        }
        when (result) {
            AutomationChatResult.Unavailable -> Text(
                stringResource(Res.string.latest_run_missing), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("auto.noChat.${task.id}"),
            )
            AutomationChatResult.Failed -> Text(
                stringResource(Res.string.latest_run_failed), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("auto.chatFailed.${task.id}"),
            )
            else -> Unit
        }
    } else if (task.targetMode == "same-session") {
        Text(stringResource(Res.string.automation_target_same_session), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AutomationRunControls(
    task: RemoteAutomationTask,
    starting: Boolean,
    onRunNow: (RemoteAutomationTask, (Boolean) -> Unit) -> Unit,
    onDelete: () -> Unit,
    onStopRun: (suspend (RemoteAutomationTask) -> AutomationStopResult)?,
    pairingId: String?,
) {
    val scope = rememberCoroutineScope()
    val canStop = task.running && task.runId != null && onStopRun != null
    var pending by remember(pairingId, task, canStop, starting) { mutableStateOf<RemoteAutomationTask?>(null) }
    var submitting by remember(pairingId) { mutableStateOf(false) }
    var started by remember(pairingId, task) { mutableStateOf<Boolean?>(null) }
    var outcome by remember(pairingId) { mutableStateOf<AutomationStopResult?>(null) }
    LaunchedEffect(task.runId) {
        if (task.runId != null) outcome = null
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val statusText =
            when {
                task.running -> stringResource(Res.string.automations_running)
                // Only the individual run records distinguish failure from a requested stop.
                task.lastStatus == "failed" -> stringResource(Res.string.automation_stop_incomplete)
                !task.lastStatus.isNullOrBlank() -> automationStatus(task.lastStatus)
                else -> ""
            }
        Text(
            statusText,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall,
            color = if (task.running) MaterialTheme.workColors.blue else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (canStop) {
                TextButton(
                    onClick = { pending = task },
                    enabled = !submitting,
                    modifier = Modifier.testTag("auto.stop.${task.id}"),
                ) {
                    Text(stringResource(Res.string.automation_stop_action), color = MaterialTheme.colorScheme.error)
                }
            } else TextButton(
                onClick = { pending = task },
                enabled = !task.running && !starting && !submitting,
                modifier = Modifier.testTag("auto.run.${task.id}"),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(if (starting) Res.string.task_start_sending else Res.string.automations_run_now))
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(Res.string.delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
    val feedback = when (outcome) {
        AutomationStopResult.Requested -> Res.string.automation_stop_requested
        AutomationStopResult.Changed -> Res.string.automation_stop_changed
        AutomationStopResult.Failed -> Res.string.automation_stop_failed
        null -> null
    }
    if (feedback != null) Text(stringResource(feedback), style = MaterialTheme.typography.bodySmall)
    started?.let { accepted ->
        Text(
            stringResource(if (accepted) Res.string.task_start_accepted else Res.string.task_start_unconfirmed),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val target = pending ?: return
    if (!target.running) {
        val project = listOf(target.projectName, target.projectCwd).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        val warning = stringResource(Res.string.task_start_warning)
        AstraviaConfirmDialog(
            title = target.name,
            message = if (project.isEmpty()) warning else "$project\n\n$warning",
            confirmLabel = stringResource(Res.string.automations_run_now),
            onDismiss = { pending = null },
            onConfirm = {
                pending = null
                outcome = null
                started = null
                onRunNow(target) { started = it }
            },
        )
    } else if (onStopRun != null) {
        AstraviaConfirmDialog(
            title = target.name,
            message = stringResource(Res.string.automation_stop_warning),
            confirmLabel = stringResource(Res.string.automation_stop_action),
            onDismiss = { pending = null },
            onConfirm = {
                pending = null
                submitting = true
                scope.launch {
                    try {
                        outcome = onStopRun(target)
                    } finally {
                        submitting = false
                    }
                }
            },
        )
    }
}

@Composable
private fun EmptyNoticeCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
    hint: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(message, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                hint?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (actionLabel != null && onAction != null) {
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onAction, shape = RoundedCornerShape(22.dp)) {
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}

private enum class TaskConversation { Keep, Fresh, Dedicated, Existing }

private data class TaskSaveProblem(val result: WorkspaceSaveResult, val message: StringResource)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AutomationEditorDialog(
    state: MirrorState,
    onLoadMoreSessions: () -> Unit,
    onLoadSkills: ((String?) -> Unit)?,
    onLoadAgents: (suspend () -> List<RemoteAgentProfileSummary>?)?,
    onLoadModels: (suspend () -> List<RemoteModelOption>?)?,
    onPreview: (suspend (RemoteAutomationCreateRequest) -> AutomationPreviewResult)?,
    editing: RemoteAutomationTask?,
    initialProjectCwd: String?,
    initialSession: RemoteSessionSummary? = null,
    canSave: Boolean,
    onSave: (RemoteAutomationCreateRequest, (WorkspaceSaveResult) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val projects = state.projects
    val timing = editing?.timing
    val initialName = if (initialSession == null) editing?.name.orEmpty() else workSessionTitle(initialSession.title)
    var name by remember { mutableStateOf(initialName) }
    var enabled by remember { mutableStateOf(true) }
    var scheduleKind by remember { mutableStateOf(editing?.scheduleKind ?: "daily") }
    var timeText by remember {
        mutableStateOf(if (timing?.hour != null) "%02d:%02d".format(timing.hour, timing.minute) else "09:00")
    }
    var minuteText by remember { mutableStateOf((timing?.minute ?: 0).toString()) }
    var monthDays by remember { mutableStateOf(timing?.monthDays.orEmpty().toSet()) }
    var lastDay by remember { mutableStateOf(timing?.lastDay == true) }
    val supportsCalendar = state.link.desktop?.automationCalendar == true
    val supportsCron = supportsCalendar && state.link.desktop.automationCron == true && onPreview != null
    var cronText by remember { mutableStateOf(timing?.cron) }
    var intervalText by remember { mutableStateOf((timing?.everyMinutes ?: 60).toString()) }
    var weekdays by remember { mutableStateOf(timing?.weekdays?.toSet() ?: setOf(1)) }
    val originalProject = editing?.projectCwd?.takeUnless { dir -> projects.any { it.isConversation && it.cwd == dir } }
    var projectCwd by remember { mutableStateOf(if (editing == null) initialProjectCwd else originalProject) }
    var instruction by remember { mutableStateOf(AutomationInstruction.read(editing?.prompt.orEmpty(), originalProject)) }
    var pickingSkill by remember { mutableStateOf(false) }
    var promptMode by remember { mutableStateOf<TaskPromptMode?>(null) }
    val reviewSkill = instruction.needsReview(projectCwd)
    val supportsAgents = state.link.desktop?.automationAgents == true && state.link.desktop.sessionAgents == true
    var agentId by remember { mutableStateOf(editing?.agentProfileId) }
    var agentName by remember { mutableStateOf(editing?.agentName) }
    var pickingAgent by remember(supportsAgents) { mutableStateOf(false) }
    val supportsModels = state.link.desktop?.automationModels == true
    var taskModel by remember { mutableStateOf(editing?.model) }
    val supportsBinding = state.link.desktop?.automationBinding == true
    val project = projectCwd ?: state.conversationCwd
    val supportsDedicated = state.link.desktop?.automationDedicated == true
    val supportsRetarget = state.link.desktop?.automationRetarget == true
    val fixedTarget = editing?.targetMode == "same-session"
    var target by remember {
        mutableStateOf(when {
            initialSession != null -> TaskConversation.Existing
            fixedTarget -> TaskConversation.Keep
            else -> TaskConversation.Fresh
        })
    }
    val keepingBound = target == TaskConversation.Keep && editing?.boundSessionId != null
    val retarget = editing != null && target != TaskConversation.Keep &&
        (fixedTarget || target != TaskConversation.Fresh || supportsRetarget && projectCwd != originalProject)
    val reuse = target == TaskConversation.Existing
    val dedicated = target == TaskConversation.Dedicated
    var selectedId by remember { mutableStateOf(initialSession?.id) }
    var picking by remember(project) { mutableStateOf(false) }
    var confirming by remember(project, target, selectedId) { mutableStateOf(false) }
    val selected = selectedId?.let { id ->
        val chat = if (editing == null) state.session(id) else state.sessions.firstOrNull { it.id == id }
        chat?.takeIf { it.allowsAutomation(project) }
    }
    fun changeTarget(next: TaskConversation, cwd: String? = projectCwd) {
        if (target != next || projectCwd != cwd) selectedId = null
        target = next
        projectCwd = cwd
    }
    val originalDue = remember { timing?.at?.let { AutomationDate.from(it) } }
    var due by remember { mutableStateOf(originalDue ?: AutomationDate.from(nowEpochMs() + 3_600_000L)) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<TaskSaveProblem?>(null) }
    val timed = scheduleKind == "daily" || scheduleKind == "weekly" || scheduleKind == "monthly"
    val clock = timeText.split(":")
    val request = RemoteAutomationCreateRequest(
        name = name.trim(),
        prompt = instruction.prompt,
        scheduleKind = scheduleKind,
        cron = cronText.orEmpty(),
        hour = if (timed) clock.first().toIntOrNull() ?: -1 else 0,
        minute = when {
            scheduleKind == "hourly" -> minuteText.toIntOrNull() ?: -1
            timed -> clock.takeIf { it.size == 2 }?.last()?.toIntOrNull() ?: -1
            else -> 0
        },
        monthDays = monthDays.sorted(),
        lastDay = lastDay,
        weekdays = weekdays.sorted(),
        everyMinutes = intervalText.toIntOrNull() ?: 0,
        at = when {
            scheduleKind != "once" -> null
            due == originalDue -> timing?.at
            else -> due.instant()
        },
        projectCwd = if (reuse || retarget) project else projectCwd,
        enabled = enabled,
        boundSessionId = if (reuse) selectedId else null,
        dedicated = dedicated,
        retarget = retarget,
        agentProfileId = when {
            reuse -> null
            keepingBound -> editing?.agentProfileId
            else -> agentId
        },
        model = taskModel,
    )
    val plan = request.timing?.takeIf {
        it.isCalendar && supportsCalendar && state.online && onPreview != null && (scheduleKind != "custom" || supportsCron)
    }
    var previewAttempt by remember(plan) { mutableStateOf(0) }
    var preview by remember(plan, previewAttempt) { mutableStateOf<AutomationPreviewResult?>(null) }
    LaunchedEffect(plan, previewAttempt) {
        if (plan == null || onPreview == null) return@LaunchedEffect
        delay(200)
        preview = onPreview(request)
    }
    val needsCronPreview = scheduleKind == "custom" && request.needsCalendarSupport(editing)
    val ready = canSave && !saving && !reviewSkill && problem?.result != WorkspaceSaveResult.Conflict && request.isValid(projects, editing) &&
        request.canSendTiming(state.link.desktop, editing) && (!needsCronPreview || preview is AutomationPreviewResult.Ready) &&
        (!dedicated || supportsDedicated) &&
        (!retarget || supportsRetarget) &&
        (supportsAgents || reuse || request.agentProfileId == editing?.agentProfileId) &&
        (supportsModels || taskModel == editing?.model) && (!reuse || supportsBinding && selected != null)
    fun submit() {
        if (!ready) return
        saving = true
        problem = null
        onSave(request) { outcome ->
            saving = false
            if (outcome == WorkspaceSaveResult.Saved) {
                onDismiss()
            } else {
                val message = when {
                    outcome == WorkspaceSaveResult.Conflict -> Res.string.scheduled_conflict
                    !request.enabled -> Res.string.task_activation_failed
                    retarget -> Res.string.retarget_task_failed
                    dedicated -> Res.string.dedicated_task_failed
                    reuse -> Res.string.automation_target_failed
                    else -> Res.string.scheduled_save_failed
                }
                problem = TaskSaveProblem(outcome, message)
            }
        }
    }
    val editorScroll = rememberScrollState()
    val taskSkills = onLoadSkills?.let { load ->
        val catalog = state.skillCatalog(projectCwd)
        ComposerSkills(remember(catalog) { catalog.forAutomation }, { load(projectCwd) })
    }
    promptMode?.let { mode ->
        TaskPromptDialog(
            instruction = instruction, initialMode = mode, cwd = projectCwd, skills = taskSkills.takeIf { state.online },
            onDismiss = { promptMode = null },
            onDone = { updated ->
                instruction = updated
                promptMode = null
            },
        )
        return
    }
    if (pickingSkill && taskSkills != null) {
        SkillSheet(
            skills = taskSkills,
            picked = if (reviewSkill) emptyList() else listOfNotNull(instruction.skill),
            onPick = { instruction = instruction.withSkill(it, projectCwd) },
            onDismiss = { pickingSkill = false },
        )
        return
    }
    if (pickingAgent && onLoadAgents != null) {
        SessionAgentSheet(agentId, onLoadAgents, onDismiss = { pickingAgent = false }) {
            agentId = it?.id
            agentName = it?.name
        }
        return
    }
    if (picking) {
        AutomationChatPicker(state, project, onLoadMoreSessions, onDismiss = { picking = false }) {
            selectedId = it
            picking = false
        }
        return
    }
    if (confirming) {
        ConfirmChatBinding(
            request, selected, projectCwd == null, agentName, ready, policy = editing?.policy,
            onDismiss = { confirming = false },
        ) {
            confirming = false
            submit()
        }
        return
    }
    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editing == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.automations_new), modifier = Modifier.weight(1f))
                        AutomationTemplates(enabled = !saving, onApply = { draft ->
                            name = draft.name
                            instruction = instruction.copy(body = draft.prompt)
                            scheduleKind = draft.scheduleKind
                            timeText = "%02d:%02d".format(draft.hour, draft.minute)
                            if (draft.scheduleKind == "weekly") weekdays = draft.weekdays.toSet()
                            cronText = null
                        })
                    }
                } else Text(stringResource(Res.string.scheduled_edit))
                problem?.let {
                    Text(stringResource(it.message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(editorScroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(Res.string.automations_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("auto.name"),
                )
                if (editing == null) {
                    Row(
                        Modifier.fillMaxWidth().testTag("auto.enabled")
                            .toggleable(enabled, enabled = !saving, role = Role.Switch) { enabled = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(Res.string.task_activation_enabled), modifier = Modifier.weight(1f))
                        Switch(checked = enabled, onCheckedChange = null, enabled = !saving)
                    }
                }
                val selectedSkill = instruction.skill
                OutlinedTextField(
                    value = instruction.body,
                    onValueChange = { instruction = instruction.copy(body = it) },
                    label = { Text(stringResource(Res.string.automations_prompt_label)) },
                    supportingText = if (selectedSkill != null) ({
                        Text("${stringResource(Res.string.task_skill_title)} · ${selectedSkill.name}")
                    }) else null,
                    placeholder = { if (taskSkills != null && state.online) Text(stringResource(Res.string.task_shortcut_hint)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("auto.prompt"),
                )
                if (!saving && state.online) {
                    TaskSkillSuggestions(instruction.body, projectCwd, taskSkills) { instruction = it }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(
                        onClick = { promptMode = TaskPromptMode.Edit },
                        enabled = !saving, modifier = Modifier.testTag("auto.prompt.expand"),
                    ) { Text(stringResource(Res.string.task_prompt_expand)) }
                    TextButton(
                        onClick = { promptMode = TaskPromptMode.Preview },
                        enabled = !saving && instruction.body.isNotBlank(), modifier = Modifier.testTag("auto.prompt.preview"),
                    ) { Text(stringResource(Res.string.task_prompt_open_preview)) }
                }
                Text(stringResource(Res.string.automations_schedule_label), style = MaterialTheme.typography.labelMedium)
                if (editing != null && (timing == null || editing.scheduleKind == "custom" && !supportsCron)) {
                    Text(editing.scheduleSummary)
                    Text(stringResource(Res.string.scheduled_keep_schedule), style = MaterialTheme.typography.bodySmall)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        buildList {
                            add("once" to Res.string.scheduled_once)
                            if (supportsCalendar) add("hourly" to Res.string.calendar_plan_hourly)
                            add("daily" to Res.string.automations_schedule_daily)
                            add("weekly" to Res.string.automations_schedule_weekly)
                            if (supportsCalendar) add("monthly" to Res.string.calendar_plan_monthly)
                            add("interval" to Res.string.automations_schedule_interval)
                            if (supportsCron) add("custom" to Res.string.task_cron_title)
                        }.forEach { (kind, label) ->
                            FilterChip(
                                selected = scheduleKind == kind,
                                onClick = {
                                    if (kind == "custom" && cronText == null) cronText = request.timing?.cronDraft.orEmpty()
                                    scheduleKind = kind
                                },
                                label = { Text(stringResource(label)) },
                                modifier = Modifier.testTag("auto.$kind"),
                            )
                        }
                    }
                    if (scheduleKind == "weekly") {
                        Text(stringResource(Res.string.automation_choose_days), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (day in listOf(1, 2, 3, 4, 5, 6, 0)) {
                                val label = automationWeekdays[day]
                                FilterChip(
                                    selected = day in weekdays,
                                    onClick = { weekdays = if (day in weekdays) weekdays - day else weekdays + day },
                                    label = { Text(stringResource(label)) },
                                    modifier = Modifier.testTag("auto.day.$day"),
                                )
                            }
                        }
                    }
                    if (scheduleKind == "monthly") {
                        MonthDays(monthDays, lastDay, onDays = { monthDays = it }, onLastDay = { lastDay = it })
                    }
                    if (scheduleKind == "custom") {
                        CronField(cronText.orEmpty(), request.timing == null || preview == AutomationPreviewResult.Invalid) { cronText = it }
                    } else if (scheduleKind == "once") {
                        AutomationDateTime(due) { due = it }
                    } else if (scheduleKind == "hourly") {
                        HourlyMinute(minuteText) { minuteText = it }
                    } else if (scheduleKind == "interval") {
                        OutlinedTextField(
                            value = intervalText,
                            onValueChange = { intervalText = it.filter(Char::isDigit) },
                            label = { Text(stringResource(Res.string.automations_interval_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        OutlinedTextField(
                            value = timeText,
                            onValueChange = { timeText = it },
                            label = { Text(stringResource(Res.string.automations_time_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("auto.clock"),
                        )
                    }
                    val error = when {
                        request.name.length > 200 -> Res.string.scheduled_name_limit
                        scheduleKind == "custom" && !cronText.isNullOrBlank() && request.timing == null -> Res.string.task_cron_fields
                        scheduleKind == "hourly" && request.minute !in 0..59 -> Res.string.calendar_plan_invalid_minute
                        scheduleKind == "monthly" && monthDays.isEmpty() && !lastDay -> Res.string.calendar_plan_choose
                        timed && (request.hour !in 0..23 || request.minute !in 0..59) -> Res.string.scheduled_invalid_time
                        scheduleKind == "interval" && request.everyMinutes !in 1..10_080 -> Res.string.scheduled_interval_range
                        scheduleKind == "once" && request.at == null -> Res.string.scheduled_invalid_date
                        scheduleKind == "once" && (request.at ?: 0) <= nowEpochMs() -> Res.string.scheduled_local_time
                        else -> null
                    }
                    if (error != null) {
                        Text(stringResource(error), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    } else if (timed || scheduleKind == "once") {
                        Text(
                            stringResource(if (timed) Res.string.scheduled_desktop_time else Res.string.scheduled_local_time),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (plan != null) {
                        CalendarPreview(preview, custom = scheduleKind == "custom") { previewAttempt++ }
                    }
                    if (scheduleKind == "custom") {
                        CronFieldPicker(cronText.orEmpty(), { cronText = it }, Modifier.fillMaxWidth())
                    }
                }
                if (target == TaskConversation.Keep && editing != null) {
                    Text(editing.projectName)
                    val pending = editing.awaitingSession && supportsDedicated
                    Text(
                        stringResource(if (pending) Res.string.dedicated_task_pending else Res.string.scheduled_keep_project),
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    AutomationProjectPicker(projects, projectCwd) { changeTarget(target, it) }
                }
                if (onLoadSkills != null) {
                    val skill = selectedSkill
                    val option = state.skillCatalog(projectCwd).options?.firstOrNull { it.id == skill?.id }
                    val title = if (reviewSkill) skill?.name else option?.displayName ?: skill?.name
                    Text(stringResource(Res.string.task_skill_title), style = MaterialTheme.typography.labelLarge)
                    OutlinedButton(
                        onClick = { pickingSkill = true },
                        enabled = !saving && state.online,
                        modifier = Modifier.fillMaxWidth().testTag("auto.skill"),
                    ) {
                        Text(title ?: stringResource(Res.string.task_skill_choose))
                    }
                    if (reviewSkill) {
                        Text(
                            stringResource(Res.string.task_skill_review),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("auto.reviewSkill"),
                        )
                    }
                    if (skill != null) {
                        TextButton(
                            onClick = { instruction = instruction.withSkill(null, projectCwd) },
                            enabled = !saving, modifier = Modifier.testTag("auto.removeSkill"),
                        ) { Text(stringResource(Res.string.task_skill_remove)) }
                    }
                }
                val canChooseTarget = if (editing == null) supportsBinding || supportsDedicated || target != TaskConversation.Fresh else supportsRetarget
                if (canChooseTarget) {
                    Text(stringResource(Res.string.dedicated_task_mode), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (fixedTarget) {
                            FilterChip(
                                selected = target == TaskConversation.Keep,
                                onClick = { changeTarget(TaskConversation.Keep, originalProject) },
                                label = { Text(stringResource(Res.string.retarget_task_keep)) },
                                enabled = !saving, modifier = Modifier.testTag("auto.keep"),
                            )
                        }
                        FilterChip(
                            selected = target == TaskConversation.Fresh,
                            onClick = { changeTarget(TaskConversation.Fresh) },
                            label = { Text(stringResource(Res.string.automation_target_new_chat)) },
                            enabled = !saving, modifier = Modifier.testTag("auto.fresh"),
                        )
                        if (supportsDedicated || dedicated) {
                            FilterChip(
                                selected = dedicated,
                                onClick = { changeTarget(TaskConversation.Dedicated) },
                                label = { Text(stringResource(Res.string.dedicated_task_title)) },
                                enabled = supportsDedicated && !saving, modifier = Modifier.testTag("auto.dedicated"),
                            )
                        }
                        if (supportsBinding || reuse) {
                            FilterChip(
                                selected = reuse,
                                onClick = { changeTarget(TaskConversation.Existing) },
                                label = { Text(stringResource(Res.string.automation_target_reuse)) },
                                enabled = supportsBinding && !saving, modifier = Modifier.testTag("auto.reuse"),
                            )
                        }
                    }
                    if (reuse) {
                        TextButton(
                            onClick = { picking = true },
                            enabled = !saving && supportsBinding && project != null,
                            modifier = Modifier.fillMaxWidth().testTag("auto.select"),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(Res.string.automation_target_select))
                                if (selected != null) AutomationChatLabel(selected)
                            }
                        }
                        if ((selectedId != null && selected == null) || !supportsBinding || project == null) {
                            Text(stringResource(Res.string.automation_target_unavailable), color = MaterialTheme.colorScheme.error)
                        }
                        Text(stringResource(Res.string.automation_target_context), style = MaterialTheme.typography.bodySmall)
                    } else if (dedicated) {
                        Text(stringResource(Res.string.dedicated_task_hint), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (supportsAgents && onLoadAgents != null) {
                    if (reuse || keepingBound) {
                        Text(stringResource(Res.string.task_agent_inherit), style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(stringResource(Res.string.task_agent_title), style = MaterialTheme.typography.labelLarge)
                        OutlinedButton(
                            onClick = { pickingAgent = true },
                            enabled = !saving && state.online,
                            modifier = Modifier.fillMaxWidth().testTag("auto.agent"),
                        ) {
                            Text(
                                if (agentId == null) stringResource(Res.string.session_agent_plain)
                                else agentName ?: stringResource(Res.string.task_agent_unavailable),
                            )
                        }
                        Text(stringResource(Res.string.task_agent_hint), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (supportsModels && onLoadModels != null) {
                    AutomationModelField(taskModel, onLoadModels, !saving) { taskModel = it }
                }
                if (editing != null) {
                    Text(stringResource(Res.string.task_policy_title), style = MaterialTheme.typography.titleSmall)
                    Text(editing.policy.summary(includeDisabled = true), modifier = Modifier.testTag("auto.policy"))
                    if (editing.policy != null) {
                        Text(stringResource(Res.string.task_policy_hint), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    stringResource(if (enabled) Res.string.scheduled_permission else Res.string.task_activation_paused),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                modifier = Modifier.testTag(if (editing == null) "auto.create" else "auto.save"),
                onClick = { if (reuse || dedicated || retarget) confirming = true else submit() },
            ) {
                val label = when {
                    editing != null -> Res.string.save
                    !enabled -> Res.string.task_activation_create
                    else -> Res.string.automations_create_action
                }
                Text(stringResource(label))
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable
private fun AutomationProjectPicker(projects: List<RemoteProjectSummary>, cwd: String?, select: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val project = projects.firstOrNull { it.cwd == cwd }
    Text(stringResource(Res.string.scheduled_project), style = MaterialTheme.typography.labelMedium)
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("auto.project")) {
            Text(
                when {
                    cwd == null -> stringResource(Res.string.work_conversation)
                    project == null -> stringResource(Res.string.scheduled_missing)
                    else -> "${project.name} · ${project.cwd}"
                },
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.work_conversation)) },
                onClick = { select(null); open = false },
            )
            projects.filterNot { it.isConversation }.forEach { item ->
                DropdownMenuItem(
                    text = { Text("${item.name} · ${item.cwd}") },
                    onClick = { select(item.cwd); open = false },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutomationDateTime(due: AutomationDate, onChange: (AutomationDate) -> Unit) {
    var dateOpen by remember { mutableStateOf(false) }
    var timeOpen by remember { mutableStateOf(false) }
    val dayLabel = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = TimeZone.getTimeZone("UTC") }
    Row {
        TextButton(onClick = { dateOpen = true }, modifier = Modifier.testTag("auto.date")) {
            Text(dayLabel.format(Date(due.dayUtc)))
        }
        TextButton(onClick = { timeOpen = true }, modifier = Modifier.testTag("auto.time")) {
            Text("%02d:%02d".format(due.hour, due.minute))
        }
    }
    if (dateOpen) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = due.dayUtc)
        DatePickerDialog(
            onDismissRequest = { dateOpen = false },
            confirmButton = {
                TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    picker.selectedDateMillis?.let { onChange(due.copy(dayUtc = it)) }
                    dateOpen = false
                }) { Text(stringResource(Res.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { dateOpen = false }) { Text(stringResource(Res.string.cancel)) } },
        ) { DatePicker(state = picker) }
    }
    if (timeOpen) {
        val picker = rememberTimePickerState(initialHour = due.hour, initialMinute = due.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { timeOpen = false },
            text = { TimePicker(picker) },
            confirmButton = {
                TextButton(onClick = {
                    onChange(due.copy(hour = picker.hour, minute = picker.minute))
                    timeOpen = false
                }) { Text(stringResource(Res.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { timeOpen = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
