package org.astravia.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import org.astravia.android.app.AndroidAppContainer
import org.astravia.android.app.SessionNotifier
import org.astravia.android.domain.work.LaunchTarget
import org.astravia.android.ui.work.isShareIntent
import org.astravia.android.ui.work.readShare

class MainActivity : ComponentActivity() {
    private var pendingPairingInvite by mutableStateOf<String?>(null)
    private var pendingOAuthCallback by mutableStateOf<String?>(null)
    private var pendingSession by mutableStateOf<String?>(null)
    private var pendingLaunch by mutableStateOf<LaunchTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingPairingInvite = pairingInviteFrom(intent)
        pendingOAuthCallback = oauthCallbackFrom(intent)
        // A share is read once; a recreated activity must not add it to the draft again.
        if (savedInstanceState == null) takeShare(intent)
        pendingSession = intent.getStringExtra(SessionNotifier.EXTRA_SESSION_ID)
        // A recreated activity has already gone where the shortcut asked.
        if (savedInstanceState == null) pendingLaunch = LaunchTarget.fromAction(intent.action)

        val container = AndroidAppContainer.get(this)
        val app = applicationContext
        installPush(container) { SessionNotifier.scheduleAllowed(app) }
        SessionNotifier.takeSchedulePush(intent)?.let(container.schedulePush::request)
        SessionNotifier.takePush(intent)?.let(container.push::request)
        setContent {
            App(
                container = container,
                pairingInvite = pendingPairingInvite,
                onPairingInviteHandled = ::clearHandledPairingInvite,
                oauthCallback = pendingOAuthCallback,
                onOAuthCallbackHandled = ::clearHandledOAuthCallback,
                openSession = pendingSession,
                onOpenSessionHandled = {
                    pendingSession = null
                    intent.removeExtra(SessionNotifier.EXTRA_SESSION_ID)
                },
                launchTarget = pendingLaunch,
                onLaunchTargetHandled = { pendingLaunch = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val container = AndroidAppContainer.get(this)
        SessionNotifier.takeSchedulePush(intent)?.let(container.schedulePush::request)
        SessionNotifier.takePush(intent)?.let(container.push::request)
        pendingPairingInvite = pairingInviteFrom(intent)
        oauthCallbackFrom(intent)?.let { pendingOAuthCallback = it }
        takeShare(intent)
        intent.getStringExtra(SessionNotifier.EXTRA_SESSION_ID)?.let { pendingSession = it }
        LaunchTarget.fromAction(intent.action)?.let { pendingLaunch = it }
    }

    /** Reads what another app shared, off the main thread, and hands it to the app once. */
    private fun takeShare(intent: Intent) {
        if (!isShareIntent(intent)) return
        val context = applicationContext
        AndroidAppContainer.get(context).shares.enqueue { readShare(context, intent) }
    }

    private fun clearHandledPairingInvite() {
        pendingPairingInvite = null
        if (pairingInviteFrom(intent) != null) {
            setIntent(Intent(intent).setData(null))
        }
    }

    private fun clearHandledOAuthCallback() {
        pendingOAuthCallback = null
        if (oauthCallbackFrom(intent) != null) {
            setIntent(Intent(intent).setData(null))
        }
    }
}

internal fun pairingInviteFrom(intent: Intent): String? {
    val data = intent.data ?: return null
    return data.toString().takeIf { data.scheme.equals("astravia", ignoreCase = true) && data.host.equals("pair", ignoreCase = true) }
}

internal fun oauthCallbackFrom(intent: Intent): String? {
    val data = intent.data ?: return null
    val path = data.path?.trimEnd('/').orEmpty()
    return data.toString().takeIf {
        data.scheme.equals("astravia", ignoreCase = true) &&
            data.host.equals("oauth", ignoreCase = true) &&
            path.equals("/callback", ignoreCase = true)
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
