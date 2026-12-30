package org.astravia.android.ui.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.astravia.android.domain.work.FileEditSnapshot
import org.astravia.android.domain.work.FileViewError
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.files_edit_conflict
import org.astravia.android.resources.files_edit_discard
import org.astravia.android.resources.files_edit_discard_confirm
import org.astravia.android.resources.files_edit_reload
import org.astravia.android.resources.files_edit_reload_confirm
import org.astravia.android.resources.files_edit_save_failed
import org.astravia.android.resources.files_edit_too_large
import org.astravia.android.resources.files_edit_unavailable
import org.astravia.android.resources.files_edit_disabled
import org.astravia.android.resources.save
import org.jetbrains.compose.resources.stringResource

private enum class DiscardAction { Close, Reload }

@Composable
internal fun FileEditorDialog(source: FileSource, path: String, canEdit: Boolean, onClose: (refresh: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<FileEditSnapshot?>(null) }
    var draft by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<FileViewError?>(null) }
    var conflict by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<DiscardAction?>(null) }
    val dirty = snapshot?.text?.let { it != draft } == true

    suspend fun load() {
        if (busy) return
        busy = true
        try {
            // Keep the old draft until a complete, valid replacement is available.
            val loaded = source.edit(path)
            snapshot = loaded
            draft = loaded.text
            conflict = false
            failure = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            failure = FileViewError.from(error)
        } finally {
            busy = false
        }
    }

    fun save() {
        val base = snapshot ?: return
        if (busy || !canEdit || conflict || !dirty) return
        busy = true
        scope.launch {
            try {
                source.save(base, draft)
                onClose(true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failure = FileViewError.from(error)
                conflict = failure == FileViewError.Changed
            } finally {
                busy = false
            }
        }
    }

    fun perform(action: DiscardAction) {
        confirm = null
        when (action) {
            DiscardAction.Close -> onClose(snapshot != null)
            DiscardAction.Reload -> scope.launch { load() }
        }
    }

    fun request(action: DiscardAction) {
        if (busy && snapshot != null) return
        if (dirty) confirm = action else perform(action)
    }

    LaunchedEffect(Unit) { load() }
    Dialog(onDismissRequest = { request(DiscardAction.Close) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding().navigationBarsPadding().imePadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { request(DiscardAction.Close) }, modifier = Modifier.testTag("files.editor.close")) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                }
                Text(path, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                TextButton(
                    onClick = ::save,
                    enabled = canEdit && dirty && !busy && !conflict,
                    modifier = Modifier.testTag("files.editor.save"),
                ) { Text(stringResource(Res.string.save)) }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val issue = failure
            if (!canEdit || issue != null) {
                val message = when {
                    !canEdit -> stringResource(Res.string.files_edit_disabled)
                    issue == FileViewError.Forbidden || issue == FileViewError.UnsupportedDesktop ->
                        stringResource(Res.string.files_edit_unavailable)
                    issue == FileViewError.Changed -> stringResource(Res.string.files_edit_conflict)
                    issue == FileViewError.TooLarge -> stringResource(Res.string.files_edit_too_large)
                    issue == FileViewError.Failed && snapshot != null -> stringResource(Res.string.files_edit_save_failed)
                    else -> issue?.message().orEmpty()
                }
                Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp).testTag("files.editor.error"))
            }
            if (snapshot != null) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (!busy) draft = it },
                    readOnly = busy,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp).testTag("files.editor.text"),
                )
            } else if (busy) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Loading() }
            }
            if (canEdit && (conflict || issue != null)) {
                TextButton(
                    onClick = { request(DiscardAction.Reload) },
                    enabled = !busy,
                    modifier = Modifier.align(Alignment.End).testTag("files.editor.reload"),
                ) { Text(stringResource(Res.string.files_edit_reload)) }
            }
        }
    }
    confirm?.let { action ->
        val reloading = action == DiscardAction.Reload
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(if (reloading) Res.string.files_edit_reload_confirm else Res.string.files_edit_discard_confirm)) },
            confirmButton = {
                TextButton(onClick = { perform(action) }, modifier = Modifier.testTag("files.editor.confirm")) {
                    Text(stringResource(if (reloading) Res.string.files_edit_reload else Res.string.files_edit_discard))
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
