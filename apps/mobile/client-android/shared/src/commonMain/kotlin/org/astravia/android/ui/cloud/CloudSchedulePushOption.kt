package org.astravia.android.ui.cloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.astravia.android.app.SchedulePush
import org.astravia.android.app.SchedulePushProblem
import org.astravia.android.app.showSchedulePush
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudChatStore
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.SchedulePushResult
import org.astravia.android.ui.design.form.Section
import org.astravia.android.ui.design.form.toggle
import org.astravia.android.ui.settings.NotificationAccess
import org.astravia.android.ui.settings.rememberNotificationAccess
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.cloud_files_back
import org.astravia.android.resources.cloud_push_detail
import org.astravia.android.resources.cloud_push_failed
import org.astravia.android.resources.cloud_push_limit
import org.astravia.android.resources.cloud_push_local
import org.astravia.android.resources.cloud_push_missing
import org.astravia.android.resources.cloud_push_open_failed
import org.astravia.android.resources.cloud_push_provider
import org.astravia.android.resources.cloud_push_removal
import org.astravia.android.resources.cloud_push_removed
import org.astravia.android.resources.cloud_push_retry_remove
import org.astravia.android.resources.cloud_push_title
import org.astravia.android.resources.cloud_push_view
import org.astravia.android.resources.cloud_schedule_mark_failed
import org.astravia.android.resources.files_retry
import org.astravia.android.resources.push_pending
import org.astravia.android.resources.push_permission

@Composable
internal fun SchedulePushOption(
    cloud: CloudState, push: SchedulePush,
    permission: @Composable ((Boolean) -> Unit) -> NotificationAccess = { rememberNotificationAccess(it) },
) {
    if (!cloud.showSchedulePush) return
    val registration by push.state.collectAsState()
    var permissionPending by remember(cloud.serverUrl, cloud.user?.id) { mutableStateOf(false) }
    val access = permission { granted ->
        if (permissionPending) {
            permissionPending = false
            if (granted) push.setEnabled(true) else push.denied()
        }
    }
    val detail = when {
        registration.busy -> Res.string.push_pending
        cloud.schedulePushRemoving -> Res.string.cloud_push_removal
        !push.supported -> Res.string.cloud_push_local
        else -> when (registration.problem) {
            SchedulePushProblem.Permission -> Res.string.push_permission
            SchedulePushProblem.Unavailable -> Res.string.cloud_push_local
            SchedulePushProblem.Provider -> Res.string.cloud_push_provider
            SchedulePushProblem.Failed -> Res.string.cloud_push_failed
            SchedulePushProblem.Removed -> Res.string.cloud_push_removed
            SchedulePushProblem.Limit -> Res.string.cloud_push_limit
            SchedulePushProblem.Removal -> Res.string.cloud_push_removal
            null -> Res.string.cloud_push_detail
        }
    }
    Section {
        toggle(
            stringResource(Res.string.cloud_push_title),
            cloud.schedulePushRoute != null && !cloud.schedulePushRemoving,
            onCheckedChange = { enable ->
                if (!registration.busy && !permissionPending) {
                    when {
                        cloud.schedulePushRemoving || !enable -> push.setEnabled(false)
                        !push.supported -> Unit
                        !access.granted -> { permissionPending = true; access.request() }
                        else -> push.setEnabled(true)
                    }
                }
            },
            supporting = stringResource(detail), tag = "cloud.push.toggle",
        )
    }
    if (cloud.schedulePushRemoving) TextButton(
        onClick = { push.setEnabled(false) }, enabled = !registration.busy, modifier = Modifier.testTag("cloud.push.remove"),
    ) { Text(stringResource(Res.string.cloud_push_retry_remove)) }
}

@Composable
internal fun SchedulePushDestination(cloud: CloudChatStore, push: SchedulePush) {
    val state by cloud.state.collectAsState()
    val requested by push.requested.collectAsState()
    val alert = requested ?: return
    if (!state.ready || !alert.matches(state)) return
    key(alert) {
        var loading by remember { mutableStateOf(true) }
        var problem by remember { mutableStateOf<StringResource?>(null) }
        var result by remember { mutableStateOf<SchedulePushResult?>(null) }
        LaunchedEffect(loading) {
            if (!loading) return@LaunchedEffect
            problem = null
            try {
                result = cloud.openSchedulePush(alert)
                problem = when (result?.markFailed) {
                    null -> Res.string.cloud_push_missing
                    true -> Res.string.cloud_schedule_mark_failed
                    false -> null
                }
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                problem = Res.string.cloud_push_open_failed
            } catch (error: Exception) {
                problem = if ((error as? CloudApiException)?.statusCode == 404) Res.string.cloud_push_missing
                    else Res.string.cloud_push_open_failed
            } finally {
                loading = false
            }
        }
        Dialog(onDismissRequest = push::handled, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = push::handled, modifier = Modifier.testTag("cloud.push.back")) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(Res.string.cloud_files_back))
                        }
                        Text(stringResource(Res.string.cloud_push_view), style = MaterialTheme.typography.titleMedium)
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    problem?.let {
                        Text(stringResource(it), Modifier.testTag("cloud.push.problem"), color = MaterialTheme.colorScheme.error)
                        if (it != Res.string.cloud_push_missing) TextButton(
                            onClick = { loading = true }, modifier = Modifier.testTag("cloud.push.retry"),
                        ) { Text(stringResource(Res.string.files_retry)) }
                    }
                    result?.let { loaded ->
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) { scheduleOutput(loaded.run) }
                    }
                }
            }
        }
    }
}
