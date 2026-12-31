package org.astravia.android.ui.work

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import org.astravia.android.ui.components.AstraviaConfirmDialog
import org.astravia.android.resources.terminal_confirm_end
import org.astravia.android.resources.terminal_warning_end
import org.astravia.android.resources.terminal_closing
import org.astravia.android.resources.terminal_close_failed
import org.astravia.android.domain.remote.SessionTerminal
import org.astravia.android.domain.remote.TerminalPhase
import org.astravia.android.domain.remote.TerminalState
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.close
import org.astravia.android.resources.terminal_busy
import org.astravia.android.resources.terminal_cancelled
import org.astravia.android.resources.terminal_closed
import org.astravia.android.resources.terminal_ctrl_c
import org.astravia.android.resources.terminal_data
import org.astravia.android.resources.terminal_down
import org.astravia.android.resources.terminal_end
import org.astravia.android.resources.terminal_enter
import org.astravia.android.resources.terminal_escape
import org.astravia.android.resources.terminal_exited
import org.astravia.android.resources.terminal_failed
import org.astravia.android.resources.terminal_input_limit
import org.astravia.android.resources.terminal_left
import org.astravia.android.resources.terminal_local
import org.astravia.android.resources.terminal_open
import org.astravia.android.resources.terminal_opening
import org.astravia.android.resources.terminal_permission
import org.astravia.android.resources.terminal_right
import org.astravia.android.resources.terminal_send
import org.astravia.android.resources.terminal_ssh_helper
import org.astravia.android.resources.terminal_ssh_tty
import org.astravia.android.resources.terminal_tab
import org.astravia.android.resources.terminal_title
import org.astravia.android.resources.terminal_truncated
import org.astravia.android.resources.terminal_up
import org.astravia.android.resources.terminal_width
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SessionTerminalDialog(terminal: SessionTerminal?, project: String?, onDismiss: () -> Unit) {
    val state = terminal?.state?.collectAsState()?.value ?: TerminalState(phase = TerminalPhase.Failed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(terminal, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) terminal?.close() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            terminal?.close()
        }
    }
    var confirm by remember(terminal) { mutableStateOf(false) }
    val dismiss: () -> Unit = {
        when (state.phase) {
            TerminalPhase.Running -> confirm = true
            TerminalPhase.Opening -> terminal?.close()
            else -> onDismiss()
        }
    }
    LaunchedEffect(state.phase) {
        if (state.phase == TerminalPhase.Closed) onDismiss()
        if (state.phase != TerminalPhase.Running) confirm = false
    }
    if (confirm) AstraviaConfirmDialog(
        title = stringResource(Res.string.terminal_confirm_end),
        message = stringResource(Res.string.terminal_warning_end),
        confirmLabel = stringResource(Res.string.terminal_end),
        onConfirm = { confirm = false; terminal?.close() },
        onDismiss = { confirm = false },
    )
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(.95f).imePadding().padding(10.dp),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.terminal_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    val endLabel = when (state.phase) {
                        TerminalPhase.Running -> Res.string.terminal_end
                        TerminalPhase.Opening, TerminalPhase.Idle -> Res.string.cancel
                        else -> Res.string.close
                    }
                    TextButton(onClick = dismiss, modifier = Modifier.testTag("terminal.close")) { Text(stringResource(endLabel)) }
                }
                when (state.phase) {
                    TerminalPhase.Idle -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (!project.isNullOrBlank()) Text(project, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(Res.string.terminal_permission))
                        Button(onClick = { terminal?.open() }, modifier = Modifier.testTag("terminal.open")) {
                            Text(stringResource(Res.string.terminal_open))
                        }
                    }
                    TerminalPhase.Closing -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(Res.string.terminal_closing))
                    }
                    TerminalPhase.Opening -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(Res.string.terminal_opening), Modifier.testTag("terminal.pending"))
                    }
                    else -> {
                        val message = when (state.phase) {
                            TerminalPhase.CloseFailed -> Res.string.terminal_close_failed
                            TerminalPhase.Closed -> Res.string.terminal_closed
                            TerminalPhase.Exited -> Res.string.terminal_exited
                            TerminalPhase.Busy -> Res.string.terminal_busy
                            TerminalPhase.Cancelled -> Res.string.terminal_cancelled
                            TerminalPhase.Failed -> Res.string.terminal_failed
                            else -> when (state.backend) {
                                "ssh-helper" -> Res.string.terminal_ssh_helper
                                "ssh-tty" -> Res.string.terminal_ssh_tty
                                else -> Res.string.terminal_local
                            }
                        }
                        Text(stringResource(message), Modifier.testTag("terminal.status"), style = MaterialTheme.typography.labelMedium)
                        if (state.truncated) Text(stringResource(Res.string.terminal_truncated), style = MaterialTheme.typography.bodySmall)
                        TerminalOutput(state.text, Modifier.weight(1f).fillMaxWidth())
                        if (terminal != null && state.phase == TerminalPhase.Running) {
                            TerminalInput(terminal, state)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalOutput(text: String, modifier: Modifier) {
    val scroll = rememberScrollState()
    var previousMax by remember { mutableIntStateOf(0) }
    LaunchedEffect(scroll.maxValue) {
        if (scroll.value >= previousMax) scroll.scrollTo(scroll.maxValue)
        previousMax = scroll.maxValue
    }
    Text(
        text, modifier.verticalScroll(scroll).horizontalScroll(rememberScrollState()).testTag("terminal.output"),
        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, softWrap = false,
    )
}

@Composable
private fun TerminalInput(terminal: SessionTerminal, state: TerminalState) {
    val scope = rememberCoroutineScope()
    var draft by remember(terminal) { mutableStateOf("") }
    fun submit(enter: Boolean) {
        val before = draft
        scope.launch {
            if (terminal.write(if (enter) before + "\r" else before) && draft == before) draft = ""
        }
    }
    val ready = !state.sending
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val keys = listOf(
            Triple("interrupt", Res.string.terminal_ctrl_c, "\u0003"),
            Triple("tab", Res.string.terminal_tab, "\t"),
            Triple("up", Res.string.terminal_up, "\u001B[A"),
            Triple("down", Res.string.terminal_down, "\u001B[B"),
            Triple("left", Res.string.terminal_left, "\u001B[D"),
            Triple("right", Res.string.terminal_right, "\u001B[C"),
            Triple("escape", Res.string.terminal_escape, "\u001B"),
        )
        keys.forEach { (name, label, data) ->
            TextButton(
                enabled = ready, onClick = { scope.launch { terminal.write(data) } },
                modifier = Modifier.testTag("terminal.$name"),
            ) { Text(stringResource(label)) }
        }
        if (state.resizable) SessionTerminal.widths.forEach { columns ->
            FilterChip(
                selected = columns == state.columns, enabled = ready && columns != state.columns,
                onClick = { scope.launch { terminal.resize(columns) } },
                label = { Text(stringResource(Res.string.terminal_width, columns)) },
                modifier = Modifier.testTag("terminal.width.$columns"),
            )
        }
    }
    val tooLong = draft.length > SessionTerminal.MAX_INPUT
    OutlinedTextField(
        value = draft, onValueChange = { draft = it }, maxLines = 3, isError = tooLong,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        label = { Text(stringResource(Res.string.terminal_data)) },
        modifier = Modifier.fillMaxWidth().testTag("terminal.input"),
    )
    if (draft.length >= SessionTerminal.MAX_INPUT) {
        Text(stringResource(Res.string.terminal_input_limit), style = MaterialTheme.typography.bodySmall)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(enabled = ready && !tooLong && draft.isNotEmpty(), onClick = { submit(false) },
            modifier = Modifier.testTag("terminal.write")) { Text(stringResource(Res.string.terminal_send)) }
        Button(enabled = ready && draft.length < SessionTerminal.MAX_INPUT, onClick = { submit(true) },
            modifier = Modifier.testTag("terminal.enter")) { Text(stringResource(Res.string.terminal_enter)) }
    }
}
