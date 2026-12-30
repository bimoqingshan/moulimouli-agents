package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import org.astravia.android.domain.remote.KnowledgeRecordResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.knowledge_records_title
import org.astravia.android.resources.knowledge_records_scope
import org.astravia.android.resources.knowledge_records_empty
import org.astravia.android.resources.knowledge_records_no_details
import org.astravia.android.resources.knowledge_records_failed
import org.astravia.android.resources.knowledge_records_latest
import org.astravia.android.resources.knowledge_records_older
import org.astravia.android.resources.knowledge_records_newer
import org.astravia.android.resources.knowledge_records_truncated
import org.astravia.android.resources.knowledge_records_reply
import org.astravia.android.resources.knowledge_records_tool
import org.astravia.android.resources.knowledge_records_auth
import org.astravia.android.resources.knowledge_records_billing
import org.astravia.android.resources.knowledge_records_rate
import org.astravia.android.resources.knowledge_records_context
import org.astravia.android.resources.knowledge_records_model
import org.astravia.android.resources.knowledge_records_network
import org.astravia.android.resources.knowledge_records_timeout
import org.astravia.android.resources.knowledge_records_aborted
import org.astravia.android.resources.knowledge_records_error
import org.astravia.android.resources.close
import org.astravia.android.resources.files_retry
import org.astravia.android.ui.design.AstraviaSheet
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun KnowledgeRecordsLink(pairingId: String?, load: suspend (String?) -> KnowledgeRecordResult) {
    var showing by remember(pairingId) { mutableStateOf(false) }
    TextButton(onClick = { showing = true }, modifier = Modifier.padding(horizontal = 8.dp).testTag("knowledge.records")) {
        Icon(Icons.Outlined.History, contentDescription = null)
        Text(stringResource(Res.string.knowledge_records_title), modifier = Modifier.padding(start = 8.dp))
    }
    if (showing) KnowledgeRecordsSheet(load, onDismiss = { showing = false })
}

@Composable
private fun KnowledgeRecordsSheet(load: suspend (String?) -> KnowledgeRecordResult, onDismiss: () -> Unit) {
    var cursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf<KnowledgeRecordResult.Record?>(null) }
    fun show(id: String?) {
        cursor = id
        failed = false
        loading = true
    }
    LaunchedEffect(loading) {
        if (!loading) return@LaunchedEffect
        when (val result = load(cursor)) {
            KnowledgeRecordResult.Failed -> failed = true
            KnowledgeRecordResult.Empty -> current = null
            is KnowledgeRecordResult.Record -> current = result
        }
        loading = false
    }
    AstraviaSheet(onDismiss = onDismiss, expanded = true, title = stringResource(Res.string.knowledge_records_title)) { close ->
        val record = current
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { show(record?.olderId) }, enabled = !loading && record?.olderId != null, modifier = Modifier.testTag("knowledge.records.older")) {
                Text(stringResource(Res.string.knowledge_records_older))
            }
            TextButton(onClick = { show(null) }, enabled = !loading, modifier = Modifier.testTag("knowledge.records.latest")) {
                Text(stringResource(Res.string.knowledge_records_latest))
            }
            TextButton(onClick = { show(record?.newerId) }, enabled = !loading && record?.newerId != null, modifier = Modifier.testTag("knowledge.records.newer")) {
                Text(stringResource(Res.string.knowledge_records_newer))
            }
            TextButton(onClick = close, modifier = Modifier.testTag("knowledge.records.close")) {
                Text(stringResource(Res.string.close))
            }
        }
        if (loading) CircularProgressIndicator(Modifier.padding(12.dp))
        if (failed) {
            Column(Modifier.padding(horizontal = 18.dp)) {
                Text(stringResource(Res.string.knowledge_records_failed), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { show(cursor) }, modifier = Modifier.testTag("knowledge.records.retry")) {
                    Text(stringResource(Res.string.files_retry))
                }
            }
        }
        key(record?.id) {
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text(stringResource(Res.string.knowledge_records_scope), style = MaterialTheme.typography.bodySmall) }
                if (record != null) {
                    item {
                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(record.updatedAt)))
                        if (record.truncated) Text(stringResource(Res.string.knowledge_records_truncated), style = MaterialTheme.typography.bodySmall)
                        if (record.items.isEmpty()) Text(stringResource(Res.string.knowledge_records_no_details))
                    }
                    items(record.items) { item -> KnowledgeLine(item) }
                } else if (!failed && !loading) {
                    item { Text(stringResource(Res.string.knowledge_records_empty)) }
                }
            }
        }
    }
}

@Composable
private fun KnowledgeLine(item: KnowledgeRecordResult.Item) {
    val label = when (item.kind) {
        KnowledgeRecordResult.Kind.Reply -> Res.string.knowledge_records_reply
        KnowledgeRecordResult.Kind.Tool -> Res.string.knowledge_records_tool
        KnowledgeRecordResult.Kind.Auth -> Res.string.knowledge_records_auth
        KnowledgeRecordResult.Kind.Billing -> Res.string.knowledge_records_billing
        KnowledgeRecordResult.Kind.Rate -> Res.string.knowledge_records_rate
        KnowledgeRecordResult.Kind.Context -> Res.string.knowledge_records_context
        KnowledgeRecordResult.Kind.Model -> Res.string.knowledge_records_model
        KnowledgeRecordResult.Kind.Network -> Res.string.knowledge_records_network
        KnowledgeRecordResult.Kind.Timeout -> Res.string.knowledge_records_timeout
        KnowledgeRecordResult.Kind.Aborted -> Res.string.knowledge_records_aborted
        KnowledgeRecordResult.Kind.Error -> Res.string.knowledge_records_error
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.titleSmall,
            color = if (item.kind == KnowledgeRecordResult.Kind.Reply) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        if (item.text.isNotEmpty()) SelectionContainer { Text(item.text) }
    }
}
