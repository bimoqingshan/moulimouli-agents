package org.astravia.android.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.remote.RemoteAgentProfileSummary
import org.astravia.android.resources.Res
import org.astravia.android.resources.session_agent_select
import org.astravia.android.resources.session_agent_plain
import org.astravia.android.resources.session_agent_failed
import org.astravia.android.resources.session_agent_search
import org.astravia.android.resources.session_agent_empty
import org.astravia.android.resources.session_agent_no_match
import org.astravia.android.resources.cancel
import org.astravia.android.resources.session_retry
import org.astravia.android.ui.design.AstraviaSheet
import org.astravia.android.ui.design.GlassSurface
import org.astravia.android.ui.design.springClickable
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SessionAgentChip(
    agent: RemoteAgentProfileSummary?,
    online: Boolean,
    load: suspend () -> List<RemoteAgentProfileSummary>?,
    modifier: Modifier,
    onPick: (RemoteAgentProfileSummary?) -> Unit,
) {
    var open by remember(online) { mutableStateOf(false) }
    val title = stringResource(Res.string.session_agent_select)
    val name = agent?.name ?: title
    GlassSurface(
        modifier.height(40.dp).springClickable(enabled = online, highlight = CircleShape) { open = true }
            .semantics { contentDescription = if (agent == null) title else "$title · $name" }
            .testTag("newSession.agent"),
        shape = CircleShape,
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Person, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        }
    }
    if (open) {
        SessionAgentSheet(agent?.id, load, onDismiss = { open = false }, onPick = onPick)
    }
}

@Composable
internal fun SessionAgentSheet(
    selected: String?,
    load: suspend () -> List<RemoteAgentProfileSummary>?,
    onDismiss: () -> Unit,
    onPick: (RemoteAgentProfileSummary?) -> Unit,
) {
    val title = stringResource(Res.string.session_agent_select)
    var attempt by remember { mutableIntStateOf(0) }
    var agents by remember(attempt) { mutableStateOf<List<RemoteAgentProfileSummary>?>(null) }
    var loading by remember(attempt) { mutableStateOf(true) }
    LaunchedEffect(attempt) {
        agents = load()
        loading = false
    }
    AstraviaSheet(onDismiss = onDismiss, expanded = true, title = title) { close ->
        SessionAgentList(selected, agents, loading, { attempt++ }, close) {
            onPick(it)
            onDismiss()
        }
    }
}

@Composable
internal fun SessionAgentList(
    selected: String?,
    agents: List<RemoteAgentProfileSummary>?,
    loading: Boolean,
    retry: () -> Unit,
    close: () -> Unit,
    choose: (RemoteAgentProfileSummary?) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val matches = remember(agents, query) {
        val term = query.trim()
        agents?.filter {
            term.isEmpty() || it.name.contains(term, ignoreCase = true) || it.description.contains(term, ignoreCase = true) ||
                it.libraryHandle?.let { handle -> "@$handle".contains(term, ignoreCase = true) } == true
        }.orEmpty()
    }
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(Res.string.session_agent_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("sessionAgent.search"),
        )
        Row(
            Modifier.fillMaxWidth().testTag("sessionAgent.plain")
                .selectable(selected == null, role = Role.RadioButton) { choose(null) }
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.session_agent_plain), Modifier.weight(1f))
            if (selected == null) Icon(Icons.Filled.Check, contentDescription = null)
        }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            agents == null -> {
                Text(stringResource(Res.string.session_agent_failed), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = retry, modifier = Modifier.testTag("sessionAgent.retry")) { Text(stringResource(Res.string.session_retry)) }
            }
            matches.isEmpty() -> Text(stringResource(if (agents.isEmpty()) Res.string.session_agent_empty else Res.string.session_agent_no_match))
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(matches, key = { it.id }) { item ->
                    Row(
                        Modifier.fillMaxWidth().testTag("sessionAgent.${item.id}")
                            .selectable(item.id == selected, role = Role.RadioButton) { choose(item) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleSmall)
                            item.libraryHandle?.let { Text("@$it", style = MaterialTheme.typography.labelSmall) }
                            if (item.description.isNotEmpty()) {
                                Text(item.description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (item.id == selected) Icon(Icons.Filled.Check, contentDescription = null)
                    }
                }
            }
        }
        TextButton(onClick = close) { Text(stringResource(Res.string.cancel)) }
    }
}
