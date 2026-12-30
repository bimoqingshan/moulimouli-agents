package org.astravia.android.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableIntStateOf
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
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.RemoteFileEntry
import org.astravia.android.domain.work.FileChanges
import org.astravia.android.domain.work.FileCommand
import org.astravia.android.domain.work.FileManagement
import org.astravia.android.domain.work.FileManagementResult
import org.astravia.android.domain.work.FileManagementResult.Problem
import org.astravia.android.domain.work.FileNames
import org.astravia.android.domain.work.FileViewException
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.confirm
import org.astravia.android.resources.file_tools_actions
import org.astravia.android.resources.file_tools_busy
import org.astravia.android.resources.file_tools_confirm_trash
import org.astravia.android.resources.file_tools_conflict
import org.astravia.android.resources.file_tools_copy
import org.astravia.android.resources.file_tools_count
import org.astravia.android.resources.file_tools_create_file
import org.astravia.android.resources.file_tools_create_folder
import org.astravia.android.resources.file_tools_destination
import org.astravia.android.resources.file_tools_exists
import org.astravia.android.resources.file_tools_failed
import org.astravia.android.resources.file_tools_invalid
import org.astravia.android.resources.file_tools_move
import org.astravia.android.resources.file_tools_name
import org.astravia.android.resources.file_tools_permission
import org.astravia.android.resources.file_tools_read_failed
import org.astravia.android.resources.file_tools_rename
import org.astravia.android.resources.file_tools_same
import org.astravia.android.resources.file_tools_size
import org.astravia.android.resources.file_tools_source
import org.astravia.android.resources.file_tools_title
import org.astravia.android.resources.file_tools_too_large
import org.astravia.android.resources.file_tools_trash
import org.astravia.android.resources.file_tools_trash_failed
import org.astravia.android.resources.file_tools_unsupported
import org.astravia.android.resources.file_tools_up
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.files_root
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal enum class FileAction(val title: StringResource, val tag: String) {
    CreateFile(Res.string.file_tools_create_file, "createFile"),
    CreateFolder(Res.string.file_tools_create_folder, "createFolder"),
    Rename(Res.string.file_tools_rename, "rename"),
    Move(Res.string.file_tools_move, "move"),
    Copy(Res.string.file_tools_copy, "copy"),
    Trash(Res.string.file_tools_trash, "trash");

    val needsName get() = this != Move && this != Trash
    val picksDirectory get() = this == Move || this == Copy
}

internal data class FileTarget(val action: FileAction, val parent: String, val entry: RemoteFileEntry?)

@Composable
internal fun FileManagementLock() {
    var show by remember { mutableStateOf(false) }
    val title = stringResource(Res.string.file_tools_title)
    IconButton({ show = true }, Modifier.testTag("files.manage.lock")) {
        Icon(Icons.Outlined.Lock, contentDescription = title)
    }
    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(title) },
            text = { Text(stringResource(Res.string.file_tools_permission)) },
            confirmButton = { TextButton({ show = false }) { Text(stringResource(Res.string.confirm)) } },
        )
    }
}

@Composable
internal fun FileActionMenu(parent: String, entry: RemoteFileEntry? = null, onPick: (FileTarget) -> Unit) {
    if (entry != null && !FileChanges.editablePath(entry.path)) return
    var open by remember(entry) { mutableStateOf(false) }
    Box {
        val tag = if (entry == null) "files.create" else "files.actions.${entry.path}"
        IconButton({ open = true }, Modifier.testTag(tag)) {
            if (entry == null) Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.file_tools_title))
            else Icon(Icons.Filled.MoreVert, contentDescription = "${stringResource(Res.string.file_tools_actions)} · ${entry.name}")
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            val choices = if (entry == null) listOf(FileAction.CreateFile, FileAction.CreateFolder)
                else listOf(FileAction.Rename, FileAction.Move, FileAction.Copy, FileAction.Trash)
            choices.forEach { action ->
                DropdownMenuItem(
                    text = {
                        if (action == FileAction.Trash) Text(stringResource(action.title), color = MaterialTheme.colorScheme.error)
                        else Text(stringResource(action.title))
                    },
                    onClick = { open = false; onPick(FileTarget(action, parent, entry)) },
                    modifier = Modifier.testTag("files.${action.tag}"),
                )
            }
        }
    }
}

private val Problem.label: StringResource
    get() = when (this) {
        Problem.Permission -> Res.string.file_tools_permission
        Problem.Unavailable -> Res.string.file_tools_unsupported
        Problem.Conflict -> Res.string.file_tools_conflict
        Problem.Exists -> Res.string.file_tools_exists
        Problem.Busy -> Res.string.file_tools_busy
        Problem.TooLarge -> Res.string.file_tools_too_large
        Problem.Failed -> Res.string.file_tools_failed
        Problem.ReadFailed -> Res.string.file_tools_read_failed
        Problem.TrashFailed -> Res.string.file_tools_trash_failed
    }

@Composable
private fun DestinationPicker(directory: String, folders: List<RemoteFileEntry>, busy: Boolean, onOpen: (String) -> Unit) {
    Text(stringResource(Res.string.file_tools_destination), style = MaterialTheme.typography.labelMedium)
    Text(directory.ifEmpty { stringResource(Res.string.files_root) }, color = MaterialTheme.colorScheme.primary)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 192.dp)) {
        if (directory.isNotEmpty()) {
            item {
                TextButton({ onOpen(FileNames.parent(directory)) }, Modifier.testTag("fileAction.up"), enabled = !busy) {
                    Text(stringResource(Res.string.file_tools_up))
                }
            }
        }
        items(folders) { folder ->
            TextButton({ onOpen(folder.path) }, Modifier.fillMaxWidth().testTag("fileAction.folder.${folder.path}"), enabled = !busy) {
                Icon(Icons.Filled.Folder, contentDescription = null)
                Text(folder.name, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
        }
    }
}

@Composable
internal fun FileOperationDialog(
    source: FileSource,
    target: FileTarget,
    onDismiss: () -> Unit,
    onChanged: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val (action, parent, entry) = target
    var busy by remember { mutableStateOf(entry != null) }
    var problem by remember { mutableStateOf<Problem?>(null) }
    var confirmed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var selection by remember { mutableStateOf<FileManagementResult.Ready?>(null) }
    var name by remember { mutableStateOf(entry?.name.orEmpty()) }
    var directory by remember { mutableStateOf(parent) }
    var folders by remember { mutableStateOf(emptyList<RemoteFileEntry>()) }

    suspend fun list(path: String) {
        busy = true
        try {
            folders = source.list(path).filter { it.isDirectory && FileChanges.editablePath(it.path) && it.path != entry?.path }
            directory = path
            problem = null
        } catch (_: FileViewException) {
            problem = Problem.ReadFailed
        } finally {
            busy = false
        }
    }

    LaunchedEffect(attempt) {
        if (entry == null) return@LaunchedEffect
        busy = true
        problem = null
        selection = null
        when (val result = source.manage(FileCommand.Inspect(entry))) {
            is FileManagementResult.Ready -> {
                selection = result
                if (action.picksDirectory) list(directory)
            }
            is Problem -> problem = result
            is FileManagementResult.Changed -> problem = Problem.ReadFailed
        }
        busy = false
    }

    val valid = !action.needsName || FileManagement.validName(name)
    val same = entry != null && action != FileAction.Trash && directory == parent && name == entry.name
    val enabled = !busy && valid && !same && (entry == null || selection != null)
    fun submit(trashConfirmed: Boolean = false) {
        if (!enabled) return
        val command = when (action) {
            FileAction.CreateFile, FileAction.CreateFolder -> FileCommand.Create(directory, name, action == FileAction.CreateFolder)
            FileAction.Move -> FileCommand.Move(selection ?: return, directory)
            FileAction.Copy -> FileCommand.Copy(selection ?: return, directory, name)
            FileAction.Rename -> FileCommand.Rename(selection ?: return, name)
            FileAction.Trash -> FileCommand.Trash(selection ?: return, trashConfirmed)
        }
        busy = true
        scope.launch {
            when (val receipt = source.manage(command)) {
                is FileManagementResult.Changed -> onChanged(receipt.path)
                is Problem -> {
                    problem = receipt
                    if (receipt == Problem.Conflict) selection = null
                }
                is FileManagementResult.Ready -> problem = Problem.Failed
            }
            busy = false
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 680.dp), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(action.title), style = MaterialTheme.typography.titleLarge)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let {
                    Text(stringResource(it.label), Modifier.testTag("fileAction.error"), color = MaterialTheme.colorScheme.error)
                    if (entry != null && (it == Problem.Busy || it == Problem.ReadFailed)) {
                        TextButton({ attempt++ }, enabled = !busy) { Text(stringResource(Res.string.files_retry)) }
                    }
                }
                Column(
                    Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (entry != null) {
                        Text(stringResource(Res.string.file_tools_source), style = MaterialTheme.typography.labelMedium)
                        Text(entry.path)
                        selection?.let { ready ->
                            if (entry.isDirectory) {
                                Text("${stringResource(Res.string.file_tools_count)} · ${ready.count}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("${stringResource(Res.string.file_tools_size)} · ${sizeLabel(ready.bytes)}", style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        Text(directory.ifEmpty { stringResource(Res.string.files_root) }, color = MaterialTheme.colorScheme.primary)
                    }
                    if (action.needsName) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it; if (problem == Problem.Exists) problem = null },
                            label = { Text(stringResource(Res.string.file_tools_name)) },
                            singleLine = true,
                            enabled = !busy,
                            isError = !valid && name.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().testTag("fileAction.name"),
                        )
                        if (!valid && name.isNotEmpty()) Text(stringResource(Res.string.file_tools_invalid), style = MaterialTheme.typography.bodySmall)
                        if (same && action == FileAction.Copy) Text(stringResource(Res.string.file_tools_same), style = MaterialTheme.typography.bodySmall)
                    }
                    if (action.picksDirectory && selection != null) {
                        DestinationPicker(directory, folders, busy) { path -> scope.launch { list(path) } }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onDismiss, Modifier.testTag("fileAction.cancel"), enabled = !busy) { Text(stringResource(Res.string.cancel)) }
                    Button(
                        { if (action == FileAction.Trash) confirmed = true else submit() },
                        Modifier.testTag("fileAction.submit"),
                        enabled = enabled,
                    ) { Text(stringResource(action.title)) }
                }
            }
        }
    }
    if (confirmed) {
        AlertDialog(
            onDismissRequest = { confirmed = false },
            title = { Text(stringResource(Res.string.file_tools_trash)) },
            text = { Text(stringResource(Res.string.file_tools_confirm_trash)) },
            confirmButton = {
                TextButton({ confirmed = false; submit(trashConfirmed = true) }, Modifier.testTag("fileAction.confirm")) {
                    Text(stringResource(Res.string.file_tools_trash), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton({ confirmed = false }, Modifier.testTag("fileAction.keep")) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}
