package org.astravia.android.ui.cloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudFileSave
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.CloudWorkspaceFile
import org.astravia.android.domain.cloud.CloudWorkspaceFileDetail
import org.astravia.android.domain.cloud.CloudWorkspaceFiles
import org.astravia.android.domain.cloud.FileDraftResult
import org.astravia.android.domain.cloud.runnable
import org.astravia.android.domain.cloud.validWorkspacePath
import org.astravia.android.domain.cloud.validWorkspaceText
import org.astravia.android.domain.cloud.workspaceText
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.ui.work.AttachmentPick
import org.astravia.android.ui.work.FileExport
import org.astravia.android.ui.work.rememberFileExport
import org.astravia.android.ui.work.rememberWorkspaceFilePicker
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_files_add
import org.astravia.android.resources.cloud_git_title
import org.astravia.android.resources.cloud_files_back
import org.astravia.android.resources.cloud_files_conflict
import org.astravia.android.resources.cloud_files_delete
import org.astravia.android.resources.cloud_files_delete_asset
import org.astravia.android.resources.cloud_files_delete_text
import org.astravia.android.resources.cloud_files_discard
import org.astravia.android.resources.cloud_files_discard_button
import org.astravia.android.resources.cloud_files_duplicate
import org.astravia.android.resources.cloud_files_empty
import org.astravia.android.resources.cloud_files_empty_text
import org.astravia.android.resources.cloud_files_failure
import org.astravia.android.resources.cloud_files_find
import org.astravia.android.resources.cloud_files_full
import org.astravia.android.resources.cloud_files_import
import org.astravia.android.resources.cloud_files_info
import org.astravia.android.resources.cloud_files_large
import org.astravia.android.resources.cloud_files_library
import org.astravia.android.resources.cloud_files_missing
import org.astravia.android.resources.cloud_files_new
import org.astravia.android.resources.cloud_files_no_results
import org.astravia.android.resources.cloud_files_read_failed
import org.astravia.android.resources.cloud_files_refresh
import org.astravia.android.resources.cloud_files_remove
import org.astravia.android.resources.cloud_files_root
import org.astravia.android.resources.cloud_files_save
import org.astravia.android.resources.cloud_files_share_failed
import org.astravia.android.resources.cloud_files_title
import org.astravia.android.resources.cloud_schedule_title
import org.astravia.android.resources.cloud_files_unavailable

internal data class FileEdit(
    val previous: CloudWorkspaceFileDetail? = null,
    val path: String = previous?.file?.path.orEmpty(),
    val text: String? = previous?.content,
    val local: PromptAttachment? = null,
    val assetId: String? = null,
    val restoring: Boolean = false,
) {
    val valid get() = validWorkspacePath(path) && (text == null || validWorkspaceText(text)) &&
        (previous == null || path != previous.file.path || text != previous.content)
}

internal fun Exception.fileProblem() = when {
    this !is CloudApiException -> Res.string.cloud_files_failure
    statusCode == 404 -> Res.string.cloud_files_missing
    code == 40901 -> Res.string.cloud_files_duplicate
    statusCode == 409 -> Res.string.cloud_files_conflict
    else -> Res.string.cloud_files_failure
}

// A scheduling capability update replaces only the task actions. It must not dispose an open editor.
@Composable
internal fun rememberWorkspaceFileSelection(state: CloudState) =
    remember(state.serverUrl, state.user?.id, state.authenticated, state.workspaceFiles, state.workspaceGit, state.workspaceRun,
        state.activeWorkspaceId, state.workspaceFilterId, state.activeConversationId) { mutableStateOf<String?>(null) }

@Composable
internal fun CloudWorkspaceFilesDialog(
    files: CloudWorkspaceFiles, spaceName: String, active: Boolean, onAdded: () -> Unit, onDismiss: () -> Unit,
    export: FileExport = rememberFileExport(), unread: Int = 0, alerts: (@Composable () -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var gitOpen by remember { mutableStateOf(false) }
    var schedulesOpen by remember(files.schedules != null) { mutableStateOf(false) }
    var runOpen by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<CloudWorkspaceFile>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var pickingResource by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<CloudWorkspaceFileDetail?>(null) }
    var edit by remember { mutableStateOf<FileEdit?>(null) }
    var delete by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    val picker = rememberWorkspaceFilePicker { pick ->
        busy = false
        if (pick == null) return@rememberWorkspaceFilePicker
        val source = (pick as? AttachmentPick.Picked)?.attachments?.singleOrNull()
        when {
            source != null -> {
                val text = source.workspaceText()
                edit = FileEdit(path = source.name, text = text, local = if (text == null) source else null)
            }
            pick is AttachmentPick.TooLarge -> problem = Res.string.cloud_files_large
            else -> problem = Res.string.cloud_files_read_failed
        }
    }
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                problem = e.fileProblem()
            } finally {
                busy = false
            }
        }
    }
    fun refresh() = perform { rows = files.list() }
    LaunchedEffect(files.workspaceId) { refresh() }

    val item = detail
    val editor = edit
    val root = editor == null && item == null && !pickingResource
    fun back() {
        if (busy) return
        if (editor != null) { discard = true; return }
        problem = null
        when {
            pickingResource -> pickingResource = false
            item != null -> detail = null
            else -> onDismiss()
        }
    }
    fun save(form: FileEdit) = perform {
        // Keep the uploaded ID if linking fails, e.g. because another device took this path.
        val asset = if (form.local != null) {
            val uploaded = files.upload(form.local)
            edit = form.copy(local = null, assetId = uploaded.assetId)
            uploaded.assetId
        } else form.assetId
        val updated = files.save(CloudFileSave(
            form.path, form.text?.takeIf { it != form.previous?.content }, asset, form.previous?.file,
        ))
        rows = rows.filterNot { it.id == updated.id } + updated
        edit = null
        detail = null
        search = ""
    }
    fun sendToApp(source: CloudWorkspaceFileDetail, share: Boolean) = perform {
        val file = source.file
        val bytes = source.content?.encodeToByteArray() ?: files.download(file)
        val mime = file.mimeType.substringBefore(';')
        val sent = if (share) export.share(file.name, mime, bytes) else export.open(file.name, mime, bytes)
        if (!sent) problem = Res.string.cloud_files_share_failed
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::back, enabled = !busy, modifier = Modifier.testTag("cloud.files.back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(Res.string.cloud_files_back))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (pickingResource) Res.string.cloud_files_library else Res.string.cloud_files_title),
                            style = MaterialTheme.typography.titleMedium)
                        Text(spaceName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                    if (root) {
                        if (files.git != null) {
                            TextButton(onClick = { gitOpen = true }, enabled = !busy, modifier = Modifier.testTag("cloud.git.open")) {
                                Text(stringResource(Res.string.cloud_git_title))
                            }
                        }
                        IconButton(onClick = ::refresh, enabled = !busy, modifier = Modifier.testTag("cloud.files.refresh")) {
                            Icon(Icons.Outlined.Refresh, stringResource(Res.string.cloud_files_refresh))
                        }
                        IconButton(onClick = { menu = true }, enabled = !busy, modifier = Modifier.testTag("cloud.files.add")) {
                            Icon(Icons.Outlined.Add, stringResource(Res.string.cloud_files_add))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(Res.string.cloud_files_new)) },
                                modifier = Modifier.testTag("cloud.files.new"), onClick = { menu = false; problem = null; edit = FileEdit(text = "") })
                            DropdownMenuItem(text = { Text(stringResource(Res.string.cloud_files_import)) },
                                modifier = Modifier.testTag("cloud.files.import"), onClick = { menu = false; problem = null; busy = true; picker() })
                            DropdownMenuItem(text = { Text(stringResource(Res.string.cloud_files_library)) },
                                modifier = Modifier.testTag("cloud.files.library"), onClick = { menu = false; problem = null; pickingResource = true })
                        }
                    } else if (editor != null) {
                        TextButton(onClick = { save(editor) }, enabled = !busy && editor.valid, modifier = Modifier.testTag("cloud.files.save")) {
                            Text(stringResource(Res.string.cloud_files_save))
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("cloud.files.problem")) }
                when {
                    editor != null -> FileEditor(editor, busy, problem, onChange = { edit = it },
                        onCopy = { edit = editor.copy(previous = null, path = ""); problem = null })
                    pickingResource -> ResourcePicker(files, onChoose = {
                        pickingResource = false
                        edit = FileEdit(path = it.name, assetId = it.id)
                    })
                    item != null -> FileViewer(item, active, busy, onEdit = { edit = FileEdit(item); problem = null },
                        onDelete = { delete = true }, onExport = { sendToApp(item, it) },
                        onRun = if (item.file.runnable && files.runner != null) ({ runOpen = true }) else null,
                        onAttach = {
                            problem = when (files.attach(item)) {
                                FileDraftResult.Added -> { onAdded(); null }
                                FileDraftResult.Full -> Res.string.cloud_files_full
                                FileDraftResult.Unavailable -> Res.string.cloud_files_unavailable
                                FileDraftResult.Empty -> Res.string.cloud_files_empty_text
                            }
                        })
                    else -> {
                        if (files.schedules != null) TextButton(onClick = { schedulesOpen = true },
                            modifier = Modifier.testTag("cloud.schedule.open")) {
                            Text(stringResource(Res.string.cloud_schedule_title))
                            ScheduleUnread(unread, Modifier.padding(start = 10.dp).testTag("cloud.schedule.count"))
                        }
                        OutlinedTextField(search, { search = it }, singleLine = true, label = { Text(stringResource(Res.string.cloud_files_find)) },
                            modifier = Modifier.fillMaxWidth().testTag("cloud.files.search"))
                        val groups = remember(rows, search) {
                            rows.filter { it.path.contains(search.trim(), ignoreCase = true) }.sortedBy { it.path }.groupBy { it.directory }
                        }
                        if (!busy && problem == null && groups.isEmpty()) {
                            Text(stringResource(if (rows.isEmpty()) Res.string.cloud_files_empty else Res.string.cloud_files_no_results))
                        }
                        LazyColumn {
                            groups.forEach { (dir, entries) ->
                                item {
                                    Text(dir.ifEmpty { stringResource(Res.string.cloud_files_root) },
                                        Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                                items(entries, key = { it.id }) { file ->
                                    Column(Modifier.fillMaxWidth().testTag("cloud.files.row." + file.id)
                                        .clickable(enabled = !busy) { perform { detail = files.read(file.id) } }.padding(vertical = 12.dp)) {
                                        Text(file.name)
                                        Text(stringResource(Res.string.cloud_files_info, file.mimeType, file.sizeBytes, file.revision),
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
        if (schedulesOpen) files.schedules?.let {
            CloudSchedulesDialog(it, spaceName, onDismiss = { schedulesOpen = false }, alerts = alerts)
        }
        if (runOpen && item != null) files.runner?.let { runner ->
            CloudWorkspaceRunDialog(
                runner, item.file, rows, schedules = files.schedules,
                onSave = { text ->
                    runOpen = false
                    problem = null
                    edit = FileEdit(text = text, restoring = true)
                },
                onRefresh = { runOpen = false; detail = null; refresh() },
                onDismiss = { runOpen = false },
            )
        }
        if (gitOpen) files.git?.let { git ->
            CloudWorkspaceGitDialog(git, spaceName, export,
                onRestore = { content ->
                    gitOpen = false
                    problem = null
                    edit = FileEdit(text = content, restoring = true)
                },
                onDismiss = { gitOpen = false })
        }
        if (delete && item != null || discard) {
            val file = item?.file
            val remove = if (file?.isText == false) Res.string.cloud_files_remove else Res.string.cloud_files_delete
            val dismiss = { delete = false; discard = false }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(stringResource(if (discard) Res.string.cloud_files_discard else remove)) },
                text = {
                    if (!discard && file != null) Text(stringResource(
                        if (file.isText) Res.string.cloud_files_delete_text else Res.string.cloud_files_delete_asset, file.path))
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (discard) { edit = null; problem = null }
                        else if (file != null) perform {
                            files.delete(file)
                            rows = rows.filterNot { it.id == file.id }
                            detail = null
                        }
                        dismiss()
                    }, modifier = Modifier.testTag("cloud.files.confirm")) {
                        Text(stringResource(if (discard) Res.string.cloud_files_discard_button else remove))
                    }
                },
                dismissButton = { TextButton(onClick = dismiss, modifier = Modifier.testTag("cloud.files.cancel")) { Text(stringResource(Res.string.cancel)) } },
            )
        }
    }
}

