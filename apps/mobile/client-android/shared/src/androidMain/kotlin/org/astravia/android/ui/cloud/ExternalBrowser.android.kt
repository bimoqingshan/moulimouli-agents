package org.astravia.android.ui.cloud

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberExternalBrowserLauncher(): (String) -> Boolean {
    val context = LocalContext.current
    return remember(context) {
        { url ->
            runCatching {
                val parsed = Uri.parse(url)
                val scheme = parsed.scheme?.lowercase()
                if (scheme != "http" && scheme != "https") return@runCatching false
                val intent =
                    Intent(Intent.ACTION_VIEW, parsed).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}
