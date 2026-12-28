package org.astravia.android.ui.cloud

import androidx.compose.runtime.Composable

/** Launches a trusted URL in the system browser; returns false if no handler is available. */
@Composable
expect fun rememberExternalBrowserLauncher(): (String) -> Boolean
