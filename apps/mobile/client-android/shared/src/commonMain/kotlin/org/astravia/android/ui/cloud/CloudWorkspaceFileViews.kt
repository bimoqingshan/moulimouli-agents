package org.astravia.android.ui.cloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.astravia.android.domain.cloud.CloudResourceAsset
import org.astravia.android.domain.cloud.CloudWorkspaceFileDetail
import org.astravia.android.domain.cloud.CloudWorkspaceFiles
import org.astravia.android.domain.cloud.validWorkspacePath
import org.astravia.android.domain.cloud.validWorkspaceText
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.cloud_files_added
import org.astravia.android.resources.cloud_run_start
import org.astravia.android.resources.cloud_git_restore_hint
import org.astravia.android.resources.cloud_files_conflict
import org.astravia.android.resources.cloud_files_copy
import org.astravia.android.resources.cloud_files_delete
import org.astravia.android.resources.cloud_files_edit
import org.astravia.android.resources.cloud_files_empty_text
import org.astravia.android.resources.cloud_files_find_asset
import org.astravia.android.resources.cloud_files_inactive
import org.astravia.android.resources.cloud_files_info
import org.astravia.android.resources.cloud_files_invalid_path
import org.astravia.android.resources.cloud_files_link
import org.astravia.android.resources.cloud_files_manual
import org.astravia.android.resources.cloud_files_more
import org.astravia.android.resources.cloud_files_no_assets
import org.astravia.android.resources.cloud_files_open
import org.astravia.android.resources.cloud_files_path
import org.astravia.android.resources.cloud_files_remove
import org.astravia.android.resources.cloud_files_rename
import org.astravia.android.resources.cloud_files_search
import org.astravia.android.resources.cloud_files_share
import org.astravia.android.resources.cloud_files_size
import org.astravia.android.resources.cloud_files_text
import org.astravia.android.resources.cloud_files_upload

@Composable
internal fun FileEditor(
    form: FileEdit, busy: Boolean, problem: StringResource?, onChange: (FileEdit) -> Unit, onCopy: () -> Unit,
) {
    val invalid = form.path.isNotEmpty() && !validWorkspacePath(form.path)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (form.restoring) Text(stringResource(Res.string.cloud_git_restore_hint))
        OutlinedTextField(form.path, { onChange(form.copy(path = it)) }, singleLine = true, enabled = !busy,
            modifier = Modifier.fillMaxWidth().testTag("cloud.files.path"), label = { Text(stringResource(Res.string.cloud_files_path)) },
            isError = invalid)
        if (invalid) Text(stringResource(Res.string.cloud_files_invalid_path), color = MaterialTheme.colorScheme.error)
        if (form.text != null) {
            if (problem == Res.string.cloud_files_conflict && form.previous != null) {
                TextButton(onClick = onCopy, enabled = !busy, modifier = Modifier.testTag("cloud.files.copy")) {
                    Text(stringResource(Res.string.cloud_files_copy))
                }
            }
            OutlinedTextField(form.text, { onChange(form.copy(text = it)) }, minLines = 7, maxLines = 18, enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag("cloud.files.content"), label = { Text(stringResource(Res.string.cloud_files_text)) },
                isError = !validWorkspaceText(form.text))
            Text(stringResource(Res.string.cloud_files_size, form.text.encodeToByteArray().size), style = MaterialTheme.typography.bodySmall)
        } else Text(stringResource(if (form.local != null) Res.string.cloud_files_upload else Res.string.cloud_files_link))
    }
}

@Composable
internal fun FileViewer(
    detail: CloudWorkspaceFileDetail, active: Boolean, busy: Boolean, onEdit: () -> Unit, onDelete: () -> Unit,
    onExport: (share: Boolean) -> Unit, onAttach: () -> Unit, onRun: (() -> Unit)?,
) {
    val file = detail.file
    val blank = file.isText && detail.content.isNullOrBlank()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(file.path, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("cloud.files.title"))
        Text(stringResource(Res.string.cloud_files_info, file.mimeType, file.sizeBytes, file.revision), style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton(onClick = onEdit, enabled = !busy, modifier = Modifier.testTag("cloud.files.edit")) {
                Text(stringResource(if (file.isText) Res.string.cloud_files_edit else Res.string.cloud_files_rename))
            }
            TextButton(onClick = onDelete, enabled = !busy, modifier = Modifier.testTag("cloud.files.delete")) {
                Text(stringResource(if (file.isText) Res.string.cloud_files_delete else Res.string.cloud_files_remove), color = MaterialTheme.colorScheme.error)
            }
        }
        Row {
            if (onRun != null) TextButton(onClick = onRun, enabled = !busy, modifier = Modifier.testTag("cloud.run.open")) {
                Text(stringResource(Res.string.cloud_run_start))
            }
            TextButton(onClick = { onExport(true) }, enabled = !busy, modifier = Modifier.testTag("cloud.files.share")) {
                Text(stringResource(Res.string.cloud_files_share))
            }
            if (!file.isText) TextButton(onClick = { onExport(false) }, enabled = !busy, modifier = Modifier.testTag("cloud.files.launch")) {
                Text(stringResource(Res.string.cloud_files_open))
            }
        }
        Button(onClick = onAttach, enabled = active && !busy && !blank, modifier = Modifier.fillMaxWidth().testTag("cloud.files.attach")) {
            Text(stringResource(Res.string.cloud_files_added))
        }
        Text(stringResource(when {
            !active -> Res.string.cloud_files_inactive
            blank -> Res.string.cloud_files_empty_text
            else -> Res.string.cloud_files_manual
        }), style = MaterialTheme.typography.bodySmall)
        if (!file.isText) {
            Text(stringResource(Res.string.cloud_files_link))
            Text(detail.attachment?.name.orEmpty())
        }
        val text = detail.content ?: detail.attachment?.textContent.orEmpty()
        if (text.isNotEmpty()) SelectionContainer { Text(text, modifier = Modifier.testTag("cloud.files.preview")) }
    }
}

@Composable
internal fun ResourcePicker(files: CloudWorkspaceFiles, onChoose: (CloudResourceAsset) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<CloudResourceAsset>>(emptyList()) }
    var next by remember { mutableStateOf<Int?>(null) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun load(offset: Int) {
        if (busy) return
        busy = true
        problem = null
        if (offset == 0) { submitted = query; rows = emptyList(); next = null }
        scope.launch {
            try {
                val page = files.resources(submitted, offset)
                rows = (rows + page.assets.filter { it.hasOriginal }).distinctBy { it.id }
                next = (offset + page.assets.size).takeIf { page.assets.isNotEmpty() && it < page.total }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                problem = e.fileProblem()
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(files) { load(0) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(query, { query = it }, enabled = !busy, singleLine = true,
            label = { Text(stringResource(Res.string.cloud_files_find_asset)) },
            modifier = Modifier.weight(1f).testTag("cloud.files.query"))
        TextButton(onClick = { load(0) }, enabled = !busy) { Text(stringResource(Res.string.cloud_files_search)) }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    if (!busy && problem == null && rows.isEmpty() && next == null) Text(stringResource(Res.string.cloud_files_no_assets))
    LazyColumn {
        items(rows, key = { it.id }) { asset ->
            Column(Modifier.fillMaxWidth().testTag("cloud.files.asset." + asset.id)
                .clickable(enabled = !busy) { onChoose(asset) }.padding(vertical = 12.dp)) {
                Text(asset.name)
                Text(asset.mimeType, style = MaterialTheme.typography.bodySmall)
            }
        }
        next?.let { offset ->
            item { TextButton(onClick = { load(offset) }, enabled = !busy) { Text(stringResource(Res.string.cloud_files_more)) } }
        }
    }
}

