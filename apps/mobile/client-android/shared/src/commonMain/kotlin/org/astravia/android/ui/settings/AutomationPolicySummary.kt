package org.astravia.android.ui.settings

import androidx.compose.runtime.Composable
import org.astravia.android.domain.remote.RemoteAutomationPolicy
import org.astravia.android.resources.Res
import org.astravia.android.resources.task_policy_timeout
import org.astravia.android.resources.task_policy_destinations
import org.astravia.android.resources.task_policy_always
import org.astravia.android.resources.task_policy_success
import org.astravia.android.resources.task_policy_failure
import org.astravia.android.resources.task_policy_claw
import org.astravia.android.resources.task_policy_no_check
import org.astravia.android.resources.task_policy_no_alerts
import org.astravia.android.resources.task_policy_unavailable
import org.astravia.android.resources.task_run_seconds
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun RemoteAutomationPolicy?.summary(includeDisabled: Boolean): String {
    if (this == null) return if (includeDisabled) stringResource(Res.string.task_policy_unavailable) else ""
    val lines = mutableListOf<String>()
    if (precheckTimeoutSeconds != null) {
        lines += "${stringResource(Res.string.task_policy_timeout)} · $precheckTimeoutSeconds ${stringResource(Res.string.task_run_seconds)}"
    } else if (includeDisabled) {
        lines += stringResource(Res.string.task_policy_no_check)
    }
    if (webhooks != null) {
        val delivery = when (webhooks.delivery) {
            RemoteAutomationPolicy.Delivery.Always -> Res.string.task_policy_always
            RemoteAutomationPolicy.Delivery.Success -> Res.string.task_policy_success
            RemoteAutomationPolicy.Delivery.Failure -> Res.string.task_policy_failure
        }
        lines += "${stringResource(Res.string.task_policy_destinations)} · ${webhooks.count} · ${stringResource(delivery)}"
    }
    if (notifyClaw) lines += stringResource(Res.string.task_policy_claw)
    if (includeDisabled && webhooks == null && !notifyClaw) lines += stringResource(Res.string.task_policy_no_alerts)
    return lines.joinToString("\n")
}
