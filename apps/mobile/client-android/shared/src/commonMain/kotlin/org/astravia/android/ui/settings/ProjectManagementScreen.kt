package org.astravia.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.astravia.android.domain.work.GitFileDiff
import org.astravia.android.domain.work.GitWorkspace
import org.astravia.android.domain.work.ManagedProject
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ProjectCatalog
import org.astravia.android.domain.work.ProjectIssue
import org.astravia.android.domain.work.ProjectJob
import org.astravia.android.domain.work.ProjectJobKind
import org.astravia.android.domain.work.ProjectJobStatus
import org.astravia.android.domain.work.ProjectRequest
import org.astravia.android.domain.work.ProjectResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.back
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.project_tools_access
import org.astravia.android.resources.project_tools_applied
import org.astravia.android.resources.project_tools_busy
import org.astravia.android.resources.project_tools_cancelled
import org.astravia.android.resources.project_tools_choose
import org.astravia.android.resources.project_tools_clone
import org.astravia.android.resources.project_tools_clone_failed
import org.astravia.android.resources.project_tools_confirming
import org.astravia.android.resources.project_tools_conflict
import org.astravia.android.resources.project_tools_declined
import org.astravia.android.resources.project_tools_dirty
import org.astravia.android.resources.project_tools_done
import org.astravia.android.resources.project_tools_exists
import org.astravia.android.resources.project_tools_export_zip
import org.astravia.android.resources.project_tools_failed
import org.astravia.android.resources.project_tools_finished
import org.astravia.android.resources.project_tools_import_zip
import org.astravia.android.resources.project_tools_invalid
import org.astravia.android.resources.project_tools_missing
import org.astravia.android.resources.project_tools_missing_sources
import org.astravia.android.resources.project_tools_not_repo
import org.astravia.android.resources.project_tools_offline
import org.astravia.android.resources.project_tools_pr
import org.astravia.android.resources.project_tools_refresh
import org.astravia.android.resources.project_tools_running
import org.astravia.android.resources.project_tools_saved
import org.astravia.android.resources.project_tools_stopped
import org.astravia.android.resources.project_tools_title
import org.astravia.android.resources.project_tools_unavailable
import org.astravia.android.resources.project_tools_unresolved
import org.astravia.android.resources.project_tools_working
import org.astravia.android.ui.navigation.PlatformBackHandler
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.GitDiffBody
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal data class ProjectPrompt(
    val title: StringResource,
    val hint: StringResource,
    val subject: String? = null,
    val field: StringResource? = null,
    val initial: String = "",
    val destructive: Boolean = false,
    val request: (String) -> ProjectRequest?,
)

private val ProjectIssue.label: StringResource
    get() = when (this) {
        ProjectIssue.Busy -> Res.string.project_tools_busy
        ProjectIssue.Conflict -> Res.string.project_tools_conflict
        ProjectIssue.Dirty -> Res.string.project_tools_dirty
        ProjectIssue.Exists -> Res.string.project_tools_exists
        ProjectIssue.Missing -> Res.string.project_tools_missing
        ProjectIssue.Invalid -> Res.string.project_tools_invalid
        ProjectIssue.NotRepo -> Res.string.project_tools_not_repo
        ProjectIssue.Unavailable -> Res.string.project_tools_unavailable
        ProjectIssue.Failed -> Res.string.project_tools_failed
    }

@Composable
internal fun ProjectJobInfo(job: ProjectJob) {
    val title = when (job.kind) {
        ProjectJobKind.Choose -> Res.string.project_tools_choose
        ProjectJobKind.Import -> Res.string.project_tools_import_zip
        ProjectJobKind.Export -> Res.string.project_tools_export_zip
        ProjectJobKind.Clone -> Res.string.project_tools_clone
        ProjectJobKind.PullRequest -> Res.string.project_tools_pr
    }
    val clone = job.kind == ProjectJobKind.Clone
    val status = when (job.status) {
        ProjectJobStatus.Confirming -> Res.string.project_tools_confirming
        ProjectJobStatus.Running -> if (clone) Res.string.project_tools_running else Res.string.project_tools_working
        ProjectJobStatus.Done -> if (clone) Res.string.project_tools_done else Res.string.project_tools_finished
        ProjectJobStatus.Declined -> if (clone) Res.string.project_tools_declined else Res.string.project_tools_stopped
        ProjectJobStatus.Failed -> if (clone) Res.string.project_tools_clone_failed else Res.string.project_tools_failed
        ProjectJobStatus.Cancelled -> if (clone) Res.string.project_tools_cancelled else Res.string.project_tools_stopped
    }
    Column(Modifier.fillMaxWidth().testTag("projects.job"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(listOfNotNull(stringResource(title), job.name).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(status),
            color = if (job.status == ProjectJobStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.astraviaExtra.secondaryText,
        )
        if (job.active) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (job.missingSources != null && job.missingSources > 0) {
            Text(stringResource(Res.string.project_tools_missing_sources, job.missingSources), modifier = Modifier.testTag("projects.missingSources"))
        }
    }
}

@Composable
internal fun ProjectManagementScreen(
    workState: MirrorState,
    request: suspend (ProjectRequest) -> ProjectResult,
    onRefreshProjects: suspend () -> Unit,
    onOpenSession: (String) -> Unit,
    onBack: () -> Unit,
) {
    val allowed = workState.online && workState.paired && workState.link.desktop?.projectManagement == true
    key(workState.desktop?.desktopIdentityKey, allowed) {
        var selected by remember { mutableStateOf<ManagedProject?>(null) }
        val back = { if (selected == null) onBack() else selected = null }
        PlatformBackHandler(enabled = selected != null, onBack = back)
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.astraviaExtra.pageBackground)
                .statusBarsPadding().navigationBarsPadding(),
        ) {
            if (!allowed) {
                ProjectsHeader(stringResource(Res.string.project_tools_title), back, refresh = null)
                val message = if (workState.online) Res.string.project_tools_access else Res.string.project_tools_offline
                Text(stringResource(message), modifier = Modifier.padding(20.dp).testTag("projects.locked"))
            } else {
                key(selected?.id) {
                    ProjectPage(selected, request, onRefreshProjects, onOpenSession, { selected = it }, back)
                }
            }
        }
    }
}

@Composable
private fun ProjectPage(
    project: ManagedProject?,
    request: suspend (ProjectRequest) -> ProjectResult,
    onRefreshProjects: suspend () -> Unit,
    onOpenSession: (String) -> Unit,
    onSelect: (ManagedProject) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val remote by rememberUpdatedState(request)
    val refreshProjects by rememberUpdatedState(onRefreshProjects)
    val openSession by rememberUpdatedState(onOpenSession)
    var catalog by remember { mutableStateOf<ProjectCatalog?>(null) }
    var git by remember { mutableStateOf<GitWorkspace?>(null) }
    var busy by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<ProjectIssue?>(null) }
    var prompt by remember { mutableStateOf<ProjectPrompt?>(null) }
    var preview by remember { mutableStateOf<GitFileDiff?>(null) }
    var notice by remember { mutableStateOf<ProjectResult?>(null) }

    suspend fun load() {
        if (busy) return
        busy = true
        issue = null
        try {
            when (val result = remote(if (project == null) ProjectRequest.Catalog else ProjectRequest.Git(project.id))) {
                is ProjectResult.Catalog -> {
                    val completed = result.value.job?.status == ProjectJobStatus.Done && catalog?.job != result.value.job
                    catalog = result.value
                    if (completed) scope.launch { refreshProjects() }
                }
                is ProjectResult.Git -> git = result.value
                is ProjectResult.Problem -> {
                    git = null
                    issue = result.issue
                }
                else -> issue = ProjectIssue.Failed
            }
        } finally {
            busy = false
        }
    }

    fun send(command: ProjectRequest) {
        if (busy) return
        busy = true
        issue = null
        notice = null
        scope.launch {
            val result = try {
                remote(command)
            } finally {
                busy = false
            }
            if (result is ProjectResult.Problem) {
                issue = result.issue
                return@launch
            }
            prompt = null
            when (result) {
                is ProjectResult.Session -> openSession(result.value.id)
                is ProjectResult.Preview -> preview = result.diff
                ProjectResult.Saved, ProjectResult.Pending, is ProjectResult.Applied -> {
                    load()
                    if (issue == null) notice = result
                }
                else -> issue = ProjectIssue.Failed
            }
        }
    }

    LaunchedEffect(project?.id) { load() }
    val polling = (catalog?.job?.active == true || git?.job?.active == true) && issue == null && prompt == null
    LaunchedEffect(polling) {
        while (polling) {
            delay(2_000)
            load()
        }
    }
    ProjectsHeader(
        project?.name ?: stringResource(Res.string.project_tools_title),
        onBack,
        if (busy) null else ({ notice = null; scope.launch { load() } }),
    )
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (prompt == null) issue?.let {
        Text(stringResource(it.label), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp).testTag("projects.issue"))
    }
    when (val saved = notice) {
        is ProjectResult.Applied -> Column(Modifier.padding(horizontal = 16.dp)) {
            Text(stringResource(Res.string.project_tools_applied, saved.applied))
            if (saved.unresolved > 0) Text(stringResource(Res.string.project_tools_unresolved, saved.unresolved))
        }
        ProjectResult.Saved -> Text(stringResource(Res.string.project_tools_saved), modifier = Modifier.padding(horizontal = 16.dp))
        else -> Unit
    }
    val ask: (ProjectPrompt) -> Unit = { issue = null; prompt = it }
    if (project == null) {
        catalog?.let { ProjectCatalogContent(it, busy, onSelect, ask, ::send) }
    } else {
        git?.let { ProjectGitContent(project, it, busy || it.job?.active == true, ask, ::send) }
    }
    prompt?.let { form ->
        ProjectPromptDialog(form, busy, issue, ::send) { prompt = null; issue = null }
    }
    preview?.let { diff -> ProjectDiffDialog(diff) { preview = null } }
}

@Composable
private fun ProjectsHeader(title: String, back: () -> Unit, refresh: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = back, modifier = Modifier.testTag("projects.back")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (refresh != null) IconButton(onClick = refresh, modifier = Modifier.testTag("projects.refresh")) {
            Icon(Icons.Filled.Refresh, contentDescription = stringResource(Res.string.project_tools_refresh))
        }
    }
}

@Composable
private fun ProjectPromptDialog(
    prompt: ProjectPrompt,
    busy: Boolean,
    issue: ProjectIssue?,
    send: (ProjectRequest) -> Unit,
    dismiss: () -> Unit,
) {
    var text by remember(prompt) { mutableStateOf(prompt.initial) }
    var invalid by remember(prompt) { mutableStateOf(false) }
    val error = if (invalid) ProjectIssue.Invalid else issue
    Dialog(onDismissRequest = { if (!busy) dismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().imePadding().padding(16.dp).heightIn(max = 640.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(prompt.title), style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    prompt.field?.let { field ->
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it; invalid = false },
                            enabled = !busy,
                            label = { Text(stringResource(field)) },
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth().testTag("projects.input"),
                        )
                    }
                    Text(stringResource(prompt.hint), style = MaterialTheme.typography.bodyMedium)
                    prompt.subject?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (error != null) Text(
                        stringResource(error.label),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("projects.formError"),
                    )
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        val request = prompt.request(text.trim())
                        if (request == null) invalid = true else send(request)
                    },
                    enabled = !busy && issue != ProjectIssue.Conflict && (prompt.field == null || text.isNotBlank()),
                    modifier = Modifier.fillMaxWidth().testTag("projects.confirm"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (prompt.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    ),
                ) { Text(stringResource(prompt.title)) }
                TextButton(onClick = dismiss, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("projects.cancel")) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        }
    }
}

@Composable
private fun ProjectDiffDialog(diff: GitFileDiff, dismiss: () -> Unit) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding().navigationBarsPadding().testTag("projects.preview"),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = dismiss, modifier = Modifier.testTag("projects.preview.close")) {
                    Icon(Icons.Filled.Close, stringResource(Res.string.close))
                }
                Text(diff.path, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
            }
            GitDiffBody(diff)
        }
    }
}
