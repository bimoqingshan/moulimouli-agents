package org.astravia.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.astravia.android.domain.remote.RemoteAutomationModel
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.work.ModelChoice
import org.astravia.android.resources.Res
import org.astravia.android.resources.task_model_title
import org.astravia.android.resources.task_model_follow
import org.astravia.android.resources.task_model_failed
import org.astravia.android.resources.task_model_empty
import org.astravia.android.resources.task_model_unavailable
import org.astravia.android.resources.task_model_hint
import org.astravia.android.resources.session_retry
import org.astravia.android.ui.work.ModelSheet
import org.astravia.android.ui.work.levelLabel
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun RemoteAutomationModel.taskLabel(): String = reasoning?.let { "$key · ${levelLabel(it)}" } ?: key

@Composable
internal fun AutomationModelField(
    selection: RemoteAutomationModel?,
    load: suspend () -> List<RemoteModelOption>?,
    enabled: Boolean,
    onChange: (RemoteAutomationModel?) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember(attempt) { mutableStateOf(true) }
    var options by remember(attempt) { mutableStateOf<List<RemoteModelOption>?>(null) }
    var showing by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        options = load()
        loading = false
    }
    val models = options.orEmpty()
    val choice = ModelChoice(selection?.key, selection?.reasoning)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.task_model_title), style = MaterialTheme.typography.labelLarge)
        OutlinedButton(
            onClick = { showing = true },
            enabled = enabled && models.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag("auto.model"),
        ) { Text(selection?.taskLabel() ?: stringResource(Res.string.task_model_follow)) }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            models.isEmpty() -> {
                Text(
                    stringResource(if (options == null) Res.string.task_model_failed else Res.string.task_model_empty),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { attempt++ }, enabled = enabled, modifier = Modifier.testTag("auto.models.retry")) {
                    Text(stringResource(Res.string.session_retry))
                }
            }
            choice.available(models) != choice -> Text(
                stringResource(Res.string.task_model_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (selection != null) {
            TextButton(onClick = { onChange(null) }, enabled = enabled, modifier = Modifier.testTag("auto.model.default")) {
                Text(stringResource(Res.string.task_model_follow))
            }
        }
        Text(stringResource(Res.string.task_model_hint), style = MaterialTheme.typography.bodySmall)
    }
    if (showing) {
        ModelSheet(
            options = models,
            initial = choice,
            onChange = { next -> onChange(next.modelKey?.let { RemoteAutomationModel(it, next.thinkingLevel) }) },
            onDismiss = { showing = false },
            offersDefault = true,
        )
    }
}
