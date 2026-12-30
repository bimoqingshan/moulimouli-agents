package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.remote.RemoteKnowledgeEntry
import org.astravia.android.domain.work.KnowledgeBatch
import org.astravia.android.domain.work.KnowledgeBatchResult
import org.astravia.android.domain.work.KnowledgeChange
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.knowledge_batch_all
import org.astravia.android.resources.knowledge_batch_applied
import org.astravia.android.resources.knowledge_batch_busy
import org.astravia.android.resources.knowledge_batch_clear
import org.astravia.android.resources.knowledge_batch_confirm_sources
import org.astravia.android.resources.knowledge_batch_confirm_wiki
import org.astravia.android.resources.knowledge_batch_delete_warning
import org.astravia.android.resources.knowledge_batch_failed
import org.astravia.android.resources.knowledge_batch_limit
import org.astravia.android.resources.knowledge_batch_selected
import org.astravia.android.resources.knowledge_batch_sources
import org.astravia.android.resources.knowledge_batch_uncertain
import org.astravia.android.resources.knowledge_batch_wiki
import org.astravia.android.resources.knowledge_batch_wiki_warning
import org.astravia.android.ui.i18n.UiText
import org.astravia.android.ui.i18n.resolve
import org.astravia.android.ui.i18n.uiText
import org.jetbrains.compose.resources.stringResource

internal typealias LoadDirectory = suspend (kbId: String, relPath: String) -> List<RemoteKnowledgeEntry>?

internal class KnowledgeDirectoryState(
    private val pairingId: String?,
    private val kbId: String,
    private val relPath: String,
) {
    var entries by mutableStateOf<List<RemoteKnowledgeEntry>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var working by mutableStateOf(false)
        private set
    var selecting by mutableStateOf(false)
        private set
    var selected by mutableStateOf<Set<RemoteKnowledgeEntry>>(emptySet())
        private set
    var pending by mutableStateOf<KnowledgeBatch?>(null)
        private set
    var notice by mutableStateOf<UiText?>(null)
        private set
    var failedNames by mutableStateOf<List<String>>(emptyList())
        private set

    val selectable get() = entries.filter { it.revision != null }
    val canManage get() = pairingId != null && !loadFailed && !working && !loading

    private fun clearNotice() {
        notice = null
        failedNames = emptyList()
    }

    fun choose(select: Boolean) {
        if (working || (select && !canManage)) return
        clearNotice()
        selecting = select
        selected = emptySet()
        pending = null
    }

    fun toggle(entry: RemoteKnowledgeEntry) {
        if (!selecting || !canManage || entry.revision == null) return
        clearNotice()
        when {
            entry in selected -> selected -= entry
            selected.size >= KnowledgeBatch.LIMIT -> notice = uiText(Res.string.knowledge_batch_limit)
            else -> selected += entry
        }
    }

    fun toggleAll() {
        if (!selecting || !canManage || selectable.size > KnowledgeBatch.LIMIT) return
        clearNotice()
        selected = if (selected.size == selectable.size) emptySet() else selectable.toSet()
    }

    fun prepare(action: KnowledgeChange, entry: RemoteKnowledgeEntry? = null) {
        if (pairingId == null || !canManage) return
        val targets = selectable.filter { row ->
            (if (entry != null) entry == row else row in selected) && (action != KnowledgeChange.DeleteWiki || row.hasWiki)
        }
        if (targets.size in 1..KnowledgeBatch.LIMIT) pending = KnowledgeBatch(pairingId, kbId, relPath, action, targets)
    }

    fun cancel() {
        pending = null
    }

    suspend fun load(list: LoadDirectory) {
        if (working || loading) return
        pending = null
        clearNotice()
        reload(list)
    }

    private suspend fun reload(list: LoadDirectory) {
        loading = true
        try {
            val updated = list(kbId, relPath)
            loadFailed = updated == null
            if (updated != null) {
                entries = updated
                // A replacement at the same path must be selected and confirmed again.
                selected = selected.intersect(updated.toSet())
            }
        } finally {
            loading = false
        }
    }

    suspend fun confirm(
        apply: suspend (KnowledgeBatch) -> KnowledgeBatchResult,
        list: LoadDirectory,
        refresh: () -> Unit,
    ) {
        val batch = pending ?: return
        pending = null
        if (!canManage) return
        clearNotice()
        working = true
        try {
            when (val result = apply(batch)) {
                KnowledgeBatchResult.Busy -> {
                    notice = uiText(Res.string.knowledge_batch_busy)
                    return
                }
                KnowledgeBatchResult.Uncertain -> {
                    notice = uiText(Res.string.knowledge_batch_uncertain)
                    selected = emptySet()
                }
                is KnowledgeBatchResult.Confirmed -> {
                    selected = batch.entries.filter { it.id in result.failed }.toSet()
                    failedNames = selected.map { it.name }
                    notice = if (selected.isEmpty()) uiText(Res.string.knowledge_batch_applied, batch.entries.size)
                        else uiText(Res.string.knowledge_batch_failed, selected.size)
                }
            }
            reload(list)
            selecting = selected.isNotEmpty()
            refresh()
        } finally {
            working = false
        }
    }
}

@Composable
internal fun KnowledgeSelectionBar(state: KnowledgeDirectoryState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.knowledge_batch_selected, state.selected.size), modifier = Modifier.weight(1f))
            if (state.selectable.size <= KnowledgeBatch.LIMIT) {
                TextButton(onClick = state::toggleAll, enabled = state.canManage, modifier = Modifier.testTag("knowledge.all")) {
                    Text(stringResource(if (state.selected.size == state.selectable.size) Res.string.knowledge_batch_clear else Res.string.knowledge_batch_all))
                }
            } else {
                Text(stringResource(Res.string.knowledge_batch_limit), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { state.prepare(KnowledgeChange.DeleteWiki) },
                modifier = Modifier.weight(1f).testTag("knowledge.wiki"),
                enabled = state.canManage && state.selected.any { it.hasWiki },
            ) { Text(stringResource(Res.string.knowledge_batch_wiki)) }
            TextButton(
                onClick = { state.prepare(KnowledgeChange.DeleteEntries) },
                modifier = Modifier.weight(1f).testTag("knowledge.sources"),
                enabled = state.canManage && state.selected.isNotEmpty(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(Res.string.knowledge_batch_sources)) }
        }
    }
}

@Composable
internal fun KnowledgeDirectoryNotice(state: KnowledgeDirectoryState) {
    state.notice?.let { notice ->
        val names = state.failedNames.joinToString("\n")
        Text(
            text = notice.resolve() + if (names.isEmpty()) "" else "\n" + names,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp).testTag("knowledge.notice"),
        )
    }
}

@Composable
internal fun KnowledgeBatchDialog(batch: KnowledgeBatch, cancel: () -> Unit, confirm: () -> Unit) {
    val wiki = batch.action == KnowledgeChange.DeleteWiki
    AlertDialog(
        onDismissRequest = cancel,
        title = {
            Text(stringResource(if (wiki) Res.string.knowledge_batch_confirm_wiki else Res.string.knowledge_batch_confirm_sources, batch.entries.size))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (wiki) Res.string.knowledge_batch_wiki_warning else Res.string.knowledge_batch_delete_warning))
                Text(batch.entries.joinToString("\n") { it.name })
            }
        },
        confirmButton = {
            TextButton(onClick = confirm, modifier = Modifier.testTag("knowledge.confirm")) {
                Text(stringResource(if (wiki) Res.string.knowledge_batch_wiki else Res.string.knowledge_batch_sources), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = cancel, modifier = Modifier.testTag("knowledge.cancelConfirm")) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
