package org.astravia.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.MAX_CLOUD_ATTACHMENTS
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.work.ShareInbox
import org.astravia.android.resources.Res
import org.astravia.android.resources.share_busy
import org.astravia.android.resources.share_cloud
import org.astravia.android.resources.share_computer
import org.astravia.android.resources.share_connect
import org.astravia.android.resources.share_discard
import org.astravia.android.resources.share_later
import org.astravia.android.resources.share_overflow
import org.astravia.android.resources.share_skipped
import org.astravia.android.resources.share_title
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SharedDraftPrompt(
    entry: ShareInbox.Entry,
    authenticated: Boolean,
    preparing: Boolean,
    paired: Boolean,
    online: Boolean,
    onImport: (AppMode) -> Boolean,
    onDiscard: () -> Unit,
) {
    val share = entry.share
    var expanded by remember(entry) { mutableStateOf(true) }
    var limit by remember(entry) { mutableStateOf<Int?>(null) }
    val title = stringResource(Res.string.share_title)
    if (!expanded) {
        TextButton(
            onClick = { expanded = true; limit = null },
            modifier = Modifier.fillMaxWidth().statusBarsPadding().testTag("share.pending"),
        ) { Text(title) }
        return
    }
    AlertDialog(
        onDismissRequest = { expanded = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (share.text.isNotBlank()) Text(share.text.take(150))
                for (file in share.attachments) Text(file.name)
                if (share.skipped > 0) {
                    Text(pluralStringResource(Res.plurals.share_skipped, share.skipped, share.skipped, PromptDraft.MAX_ATTACHMENTS))
                }
                if (share.hasContent) {
                    if (!online && (!authenticated || paired)) Text(stringResource(Res.string.share_connect))
                    if (authenticated) {
                        if (preparing) Text(stringResource(Res.string.share_busy))
                        Button(
                            onClick = { if (!onImport(AppMode.Cloud)) limit = MAX_CLOUD_ATTACHMENTS },
                            enabled = !preparing,
                            modifier = Modifier.fillMaxWidth().testTag("share.cloud"),
                        ) { Text(stringResource(Res.string.share_cloud)) }
                    }
                    if (paired) {
                        OutlinedButton(
                            onClick = { if (!onImport(AppMode.Computer)) limit = PromptDraft.MAX_ATTACHMENTS },
                            enabled = online,
                            modifier = Modifier.fillMaxWidth().testTag("share.computer"),
                        ) { Text(stringResource(Res.string.share_computer)) }
                    }
                    limit?.let { Text(stringResource(Res.string.share_overflow, it), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("share.limit")) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { expanded = false }, modifier = Modifier.testTag("share.later")) {
                Text(stringResource(Res.string.share_later))
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard, modifier = Modifier.testTag("share.discard")) {
                Text(stringResource(Res.string.share_discard), color = MaterialTheme.colorScheme.error)
            }
        },
    )
}
