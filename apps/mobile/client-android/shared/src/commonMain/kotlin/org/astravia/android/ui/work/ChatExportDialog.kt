package org.astravia.android.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.astravia.android.domain.work.ToolOutputException
import org.astravia.android.domain.work.ToolOutputProblem
import org.astravia.android.domain.work.textPreview
import org.astravia.android.resources.Res
import org.astravia.android.resources.chat_export_title
import org.astravia.android.resources.chat_export_description
import org.astravia.android.resources.chat_export_untitled
import org.astravia.android.resources.chat_export_file
import org.astravia.android.resources.chat_export_share
import org.astravia.android.resources.chat_export_loading
import org.astravia.android.resources.chat_export_empty
import org.astravia.android.resources.chat_export_too_large
import org.astravia.android.resources.chat_export_failed
import org.astravia.android.resources.chat_export_share_failed
import org.astravia.android.resources.close
import org.astravia.android.resources.session_retry
import org.astravia.android.resources.timeline_answer
import org.astravia.android.resources.timeline_question
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private data class MarkdownDocument(val markdown: String, val preview: List<String>)

@Composable
internal fun ChatExportDialog(
    sessionId: String,
    title: String?,
    actions: WorkActions,
    onDismiss: () -> Unit,
    export: FileExport = rememberFileExport(),
) {
    val heading = title?.trim()?.takeIf { it.isNotEmpty() } ?: stringResource(Res.string.chat_export_untitled)
    val question = stringResource(Res.string.timeline_question)
    val answer = stringResource(Res.string.timeline_answer)
    val fileName = stringResource(Res.string.chat_export_file)
    val scope = rememberCoroutineScope()
    var attempt by remember(sessionId) { mutableIntStateOf(0) }
    var document by remember(sessionId, attempt) { mutableStateOf<MarkdownDocument?>(null) }
    var problem by remember(sessionId, attempt) { mutableStateOf<StringResource?>(null) }
    var sharing by remember(sessionId) { mutableStateOf(false) }
    LaunchedEffect(sessionId, attempt) {
        try {
            val chat = actions.exportChat(sessionId)
            document = withContext(Dispatchers.Default) {
                val markdown = chat.markdown(heading, question, answer)
                MarkdownDocument(markdown, textPreview(markdown))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = if ((error as? ToolOutputException)?.problem == ToolOutputProblem.TooLarge) {
                Res.string.chat_export_too_large
            } else Res.string.chat_export_failed
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(.88f).padding(16.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.chat_export_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("export.close")) { Text(stringResource(Res.string.close)) }
                }
                Text(stringResource(Res.string.chat_export_description), style = MaterialTheme.typography.bodySmall)
                problem?.let {
                    Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("export.problem"))
                }
                val current = document
                when {
                    current == null && problem != null ->
                        TextButton(onClick = { attempt++ }, modifier = Modifier.testTag("export.retry")) { Text(stringResource(Res.string.session_retry)) }
                    current == null -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(Res.string.chat_export_loading))
                    }
                    current.markdown.isEmpty() -> Text(stringResource(Res.string.chat_export_empty))
                    else -> {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("export.preview")) {
                            items(current.preview) { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                        }
                        Button(
                            onClick = {
                                sharing = true
                                problem = null
                                scope.launch {
                                    try {
                                        val data = withContext(Dispatchers.Default) { current.markdown.encodeToByteArray() }
                                        if (!export.share(fileName, "text/markdown", data)) problem = Res.string.chat_export_share_failed
                                    } finally {
                                        sharing = false
                                    }
                                }
                            },
                            enabled = !sharing,
                            modifier = Modifier.fillMaxWidth().testTag("export.share"),
                        ) { Text(stringResource(Res.string.chat_export_share)) }
                    }
                }
            }
        }
    }
}
