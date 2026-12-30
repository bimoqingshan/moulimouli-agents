package org.astravia.android.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.launch
import org.astravia.android.domain.remote.QueueAction
import org.astravia.android.domain.remote.QueueRecall
import org.astravia.android.domain.remote.RemoteSessionQueue
import org.astravia.android.resources.Res
import org.astravia.android.resources.follow_up_desktop
import org.astravia.android.resources.follow_up_earlier
import org.astravia.android.resources.follow_up_later
import org.astravia.android.resources.follow_up_occupied
import org.astravia.android.resources.follow_up_recall
import org.astravia.android.resources.follow_up_uncertain
import org.astravia.android.resources.queue_failed
import org.astravia.android.resources.queue_add
import org.astravia.android.resources.queue_compaction
import org.astravia.android.resources.queue_count
import org.astravia.android.resources.queue_empty
import org.astravia.android.resources.queue_follow_up
import org.astravia.android.resources.queue_guide
import org.astravia.android.resources.queue_more
import org.astravia.android.resources.queue_paused
import org.astravia.android.resources.queue_refresh
import org.astravia.android.resources.queue_remove
import org.astravia.android.resources.queue_resume
import org.astravia.android.resources.queue_steer
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionQueueBar(
    queue: RemoteSessionQueue?,
    updating: Boolean,
    canFollowUp: Boolean,
    canSend: Boolean,
    onFollowUp: () -> Unit,
    onAction: (QueueAction, String?) -> Unit,
    editing: Boolean,
    onSwap: suspend (String, String) -> Boolean,
    onRecall: suspend (String) -> QueueRecall,
) {
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<QueueRecall?>(null) }
    fun swap(first: String, second: String) {
        scope.launch { result = if (onSwap(first, second)) null else QueueRecall.Failed }
    }
    val paused = queue?.paused == true
    val title = if (paused) {
        stringResource(Res.string.queue_paused)
    } else {
        stringResource(Res.string.queue_count, queue?.entries?.size ?: 0)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(
            onClick = {
                result = null
                open = true
                if (queue == null && !updating) onAction(QueueAction.List, null)
            },
            modifier = Modifier.testTag("chat.queue"),
        ) { Text(title) }
        if (canFollowUp) {
            FilledTonalButton(
                onClick = onFollowUp,
                enabled = canSend && !updating,
                modifier = Modifier.testTag("chat.followUp"),
            ) { Text(stringResource(Res.string.queue_add)) }
        } else if (paused) {
            TextButton(
                onClick = { onAction(QueueAction.Resume, null) },
                enabled = !updating,
                modifier = Modifier.testTag("chat.resumeQueue"),
            ) { Text(stringResource(Res.string.queue_resume)) }
        }
    }
    if (updating) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (!open) return

    ModalBottomSheet(onDismissRequest = { if (!updating) open = false }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (paused) {
                TextButton(enabled = !updating, onClick = { onAction(QueueAction.Resume, null) }) {
                    Text(stringResource(Res.string.queue_resume))
                }
            }
            TextButton(enabled = !updating, onClick = { onAction(QueueAction.List, null) }, modifier = Modifier.testTag("queue.refresh")) {
                Text(stringResource(Res.string.queue_refresh))
            }
        }
        if (updating) LinearProgressIndicator(Modifier.fillMaxWidth())
        val hint = when (result) {
            QueueRecall.Occupied -> Res.string.follow_up_occupied
            QueueRecall.DesktopOnly -> Res.string.follow_up_desktop
            QueueRecall.Uncertain -> Res.string.follow_up_uncertain
            QueueRecall.Failed -> Res.string.queue_failed
            else -> null
        }
        if (hint != null) Text(stringResource(hint), Modifier.padding(horizontal = 16.dp))
        if (queue == null || !queue.visible) {
            if (!updating) Text(stringResource(Res.string.queue_empty), Modifier.padding(16.dp))
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                itemsIndexed(queue.entries, key = { _, it -> it.id }) { index, entry ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            stringResource(when {
                                entry.compaction -> Res.string.queue_compaction
                                entry.steering -> Res.string.queue_steer
                                else -> Res.string.queue_follow_up
                            }),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        if (entry.displayText.isNotBlank()) Text(entry.displayText, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        if (editing && !entry.compaction) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                val prev = queue.entries.getOrNull(index - 1)
                                val next = queue.entries.getOrNull(index + 1)
                                if (prev != null && queue.canSwap(prev.id, entry.id)) {
                                    TextButton(enabled = !updating, onClick = { swap(prev.id, entry.id) },
                                        modifier = Modifier.testTag("queue.up.${entry.id}")) { Text(stringResource(Res.string.follow_up_earlier)) }
                                }
                                if (next != null && queue.canSwap(entry.id, next.id)) {
                                    TextButton(enabled = !updating, onClick = { swap(entry.id, next.id) },
                                        modifier = Modifier.testTag("queue.down.${entry.id}")) { Text(stringResource(Res.string.follow_up_later)) }
                                }
                                TextButton(
                                    enabled = !updating,
                                    onClick = {
                                        scope.launch {
                                            result = onRecall(entry.id)
                                            if (result == QueueRecall.Restored) open = false
                                        }
                                    },
                                    modifier = Modifier.testTag("queue.recall.${entry.id}"),
                                ) { Text(stringResource(Res.string.follow_up_recall)) }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (queue.canGuide(entry)) {
                                TextButton(
                                    enabled = !updating,
                                    onClick = { onAction(QueueAction.Guide, entry.id) },
                                    modifier = Modifier.testTag("queue.guide.${entry.id}"),
                                ) { Text(stringResource(Res.string.queue_guide)) }
                            }
                            TextButton(
                                enabled = !updating,
                                onClick = { onAction(QueueAction.Remove, entry.id) },
                                modifier = Modifier.testTag("queue.remove.${entry.id}"),
                            ) { Text(stringResource(Res.string.queue_remove), color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                if (queue.hasMore) item { Text(stringResource(Res.string.queue_more), Modifier.padding(16.dp)) }
            }
        }
    }
}
