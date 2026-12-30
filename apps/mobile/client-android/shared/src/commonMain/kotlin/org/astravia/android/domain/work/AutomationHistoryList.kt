package org.astravia.android.domain.work

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.astravia.android.domain.remote.RemoteAutomationHistory
import org.astravia.android.domain.remote.RemoteAutomationRun
import org.astravia.android.domain.remote.RemoteDeviceStatus

sealed interface AutomationHistorySource {
    data class Task(val id: String) : AutomationHistorySource
    data class Project(val cwd: String) : AutomationHistorySource

    fun supportedBy(desktop: RemoteDeviceStatus?) = when (this) {
        is Task -> desktop?.automationManagement == true
        is Project -> desktop?.automationProjectHistory == true
    }
}

/** Retain the previous window until all its pages have been refreshed successfully. */
class AutomationHistoryList {
    data class State(
        val records: List<RemoteAutomationRun> = emptyList(),
        val hasMore: Boolean = false,
        val loading: Boolean = false,
        val failed: Boolean = false,
        val retryOlder: Boolean = false,
    )

    private val current = MutableStateFlow(State())
    val state = current.asStateFlow()
    private var pendingRefresh = false

    suspend fun load(older: Boolean = false, using: suspend (String?) -> RemoteAutomationHistory?) {
        if (current.value.loading) {
            if (!older) pendingRefresh = true
            return
        }
        current.value = current.value.copy(loading = true)
        var append = older
        try {
            do {
                pendingRefresh = false
                val page = window(append, using)
                current.value = if (page == null) {
                    current.value.copy(failed = true, retryOlder = append)
                } else {
                    State(records = page.records, hasMore = page.hasMore, loading = true)
                }
                append = false
            } while (pendingRefresh)
        } finally {
            current.value = current.value.copy(loading = false)
        }
    }

    private suspend fun window(older: Boolean, read: suspend (String?) -> RemoteAutomationHistory?): RemoteAutomationHistory? {
        // A new run can move the oldest displayed row onto another page.
        val previous = current.value.records
        val anchor = if (older) null else previous.lastOrNull()
        val rows = if (older) previous.toMutableList() else mutableListOf()
        val seen = rows.mapTo(mutableSetOf()) { it.id }
        while (true) {
            val page = read(rows.lastOrNull()?.id) ?: return null
            for ((index, row) in page.records.withIndex()) {
                if (!seen.add(row.id)) return null
                rows.add(row)
                if (row.id == anchor?.id) {
                    return RemoteAutomationHistory(rows, page.hasMore || index < page.records.lastIndex)
                }
            }
            if (!page.hasMore || anchor == null || page.records.last().startedAt < anchor.startedAt) {
                return RemoteAutomationHistory(rows, page.hasMore)
            }
        }
    }
}
