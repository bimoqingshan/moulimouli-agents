package org.astravia.android.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.astravia.android.domain.remote.ToolCard
import org.astravia.android.domain.work.ToolOutput
import org.astravia.android.domain.work.ToolOutputException
import org.astravia.android.domain.work.ToolOutputProblem
import org.astravia.android.resources.Res
import org.astravia.android.resources.close
import org.astravia.android.resources.copied
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.task_output_empty
import org.astravia.android.resources.task_output_refresh
import org.astravia.android.resources.task_output_stale
import org.astravia.android.resources.tool_output_copy
import org.astravia.android.resources.tool_output_copy_error
import org.astravia.android.resources.tool_output_empty
import org.astravia.android.resources.tool_output_error
import org.astravia.android.resources.tool_output_missing
import org.astravia.android.resources.tool_output_none
import org.astravia.android.resources.tool_output_search
import org.astravia.android.resources.tool_output_too_large
import org.jetbrains.compose.resources.stringResource

internal fun interface ToolOutputLoader {
    suspend fun load(tool: ToolCard): ToolOutput
}

internal val LocalToolOutput = staticCompositionLocalOf<ToolOutputLoader?> { null }

@Composable
internal fun ToolOutputSheet(tool: ToolCard, loader: ToolOutputLoader, dismiss: () -> Unit) {
    OutputSheet(tool.toolName, tool.toolCallId, load = { loader.load(tool) }, dismiss = dismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OutputSheet(
    title: String,
    id: String,
    command: Boolean = false,
    load: suspend () -> ToolOutput,
    dismiss: () -> Unit,
) {
    val loadCurrent by rememberUpdatedState(load)
    var output by remember(id) { mutableStateOf<ToolOutput?>(null) }
    var failure by remember(id) { mutableStateOf<ToolOutputProblem?>(null) }
    var attempt by remember(id) { mutableStateOf(0) }
    var loading by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, attempt) {
        failure = null
        loading = true
        try {
            output = loadCurrent()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failure = (error as? ToolOutputException)?.problem ?: ToolOutputProblem.Unavailable
        } finally {
            loading = false
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.9f).imePadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (command && output != null) {
                    TextButton(
                        enabled = !loading,
                        onClick = { attempt++ },
                        modifier = Modifier.testTag("task.output.refresh"),
                    ) { Text(stringResource(Res.string.task_output_refresh)) }
                }
                TextButton(onClick = dismiss, modifier = Modifier.testTag("tool.output.close")) { Text(stringResource(Res.string.close)) }
            }
            val result = output
            when {
                result != null -> {
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failure != null) Text(stringResource(Res.string.task_output_stale), style = MaterialTheme.typography.bodySmall)
                    OutputText(result, command)
                }
                failure != null -> {
                    Text(stringResource(when (failure) {
                        ToolOutputProblem.TooLarge -> Res.string.tool_output_too_large
                        ToolOutputProblem.Missing -> Res.string.tool_output_missing
                        else -> Res.string.tool_output_error
                    }))
                    if (failure != ToolOutputProblem.TooLarge) {
                        TextButton(onClick = { attempt++ }) { Text(stringResource(Res.string.files_retry)) }
                    }
                }
                else -> LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun OutputText(output: ToolOutput, command: Boolean) {
    if (output.text.isEmpty()) {
        Text(stringResource(if (command) Res.string.task_output_empty else Res.string.tool_output_empty))
        return
    }
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf("") }
    var rows by remember(output) { mutableStateOf<List<String>?>(null) }
    var copied by remember(output) { mutableStateOf<Boolean?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(query, output) {
        rows = withContext(Dispatchers.Default) { output.rows(query) }
        list.scrollToItem(0)
    }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        label = { Text(stringResource(Res.string.tool_output_search)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("tool.output.search"),
    )
    TextButton(
        onClick = { copied = runCatching { clipboard.setText(AnnotatedString(output.text)) }.isSuccess },
        modifier = Modifier.testTag("tool.output.copy"),
    ) {
        Text(stringResource(if (copied == true) Res.string.copied else Res.string.tool_output_copy))
    }
    if (copied == false) Text(stringResource(Res.string.tool_output_copy_error))
    val lines = rows
    when {
        lines == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        lines.isEmpty() -> Text(stringResource(Res.string.tool_output_none))
        else -> LazyColumn(
            state = list,
            modifier = Modifier.fillMaxWidth().testTag("tool.output.text"),
            verticalArrangement = Arrangement.spacedBy(if (query.isEmpty()) 0.dp else 10.dp),
        ) {
            items(lines) { chunk ->
                SelectionContainer {
                    Text(chunk, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
            }
        }
    }
}
