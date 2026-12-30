package org.astravia.android.ui.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import org.astravia.android.domain.remote.TimelineHit
import org.astravia.android.domain.remote.TimelinePage
import org.astravia.android.resources.Res
import org.astravia.android.resources.timeline_title
import org.astravia.android.resources.timeline_placeholder
import org.astravia.android.resources.timeline_question
import org.astravia.android.resources.timeline_answer
import org.astravia.android.resources.timeline_empty
import org.astravia.android.resources.timeline_recent
import org.astravia.android.resources.timeline_more
import org.astravia.android.resources.timeline_failed
import org.astravia.android.resources.timeline_missing
import org.astravia.android.resources.timeline_limit
import org.astravia.android.resources.timeline_locating
import org.astravia.android.resources.close
import org.astravia.android.resources.session_retry
import org.astravia.android.ui.i18n.relativeTimeLabel
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SessionTimelineDialog(
    sessionId: String,
    actions: WorkActions,
    onDismiss: () -> Unit,
    jump: (TimelineHit) -> Unit,
) {
    var query by remember(sessionId) { mutableStateOf("") }
    val term = query.trim()
    var attempt by remember(sessionId, term) { mutableIntStateOf(0) }
    var page by remember(sessionId, term) { mutableStateOf<TimelinePage?>(null) }
    var after by remember(sessionId, term) { mutableStateOf<TimelinePage?>(null) }
    var loading by remember(sessionId, term) { mutableStateOf(term.length <= 200) }
    var selected by remember(sessionId, term) { mutableStateOf<TimelineHit?>(null) }
    var problem by remember(sessionId, term) { mutableStateOf<StringResource?>(null) }
    LaunchedEffect(sessionId, term, after, attempt) {
        if (term.length > 200) return@LaunchedEffect
        loading = true
        problem = null
        if (term.isNotEmpty() && after == null && attempt == 0) delay(250)
        val result = actions.timeline(sessionId, term, after)
        if (result == null) problem = Res.string.timeline_failed else page = result
        loading = false
    }
    LaunchedEffect(sessionId, selected) {
        val hit = selected ?: return@LaunchedEffect
        if (actions.locateMessage(sessionId, hit)) jump(hit)
        else {
            selected = null
            problem = Res.string.timeline_missing
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(.88f).padding(16.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.timeline_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    enabled = selected == null,
                    singleLine = true,
                    label = { Text(stringResource(Res.string.timeline_placeholder)) },
                    modifier = Modifier.fillMaxWidth().testTag("timeline.query"),
                )
                if (loading || selected != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (selected != null) Text(stringResource(Res.string.timeline_locating))
                if (term.length > 200) Text(stringResource(Res.string.timeline_limit), color = MaterialTheme.colorScheme.error)
                problem?.let {
                    Text(stringResource(it), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { after = null; page = null; attempt++ }, modifier = Modifier.testTag("timeline.retry")) {
                        Text(stringResource(Res.string.session_retry))
                    }
                }
                val current = page
                if (current != null) {
                    if (current.hits.isEmpty()) Text(stringResource(Res.string.timeline_empty))
                    else if (term.isEmpty()) Text(stringResource(Res.string.timeline_recent), style = MaterialTheme.typography.labelMedium)
                    val enabled = selected == null && !loading
                    LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("timeline.results")) {
                        items(current.hits, key = { it.id }) { hit ->
                            Column(
                                Modifier.fillMaxWidth().testTag("timeline.hit.${hit.id}")
                                    .clickable(enabled = enabled) { selected = hit }.padding(vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    val role = if (hit.kind == TimelineHit.Kind.User) Res.string.timeline_question else Res.string.timeline_answer
                                    Text(stringResource(role), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    hit.at?.let { Text(relativeTimeLabel(it), style = MaterialTheme.typography.labelSmall) }
                                }
                                Text(hit.snippet, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            }
                            HorizontalDivider()
                        }
                        if (current.hasMore && problem == null) item {
                            TextButton(onClick = { after = current }, enabled = enabled, modifier = Modifier.testTag("timeline.more")) {
                                Text(stringResource(Res.string.timeline_more))
                            }
                        }
                    }
                }
            }
        }
    }
}
