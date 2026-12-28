package org.astravia.android.ui.work

import androidx.compose.runtime.Composable

/** Platform text-to-speech controller for reading assistant messages aloud. */
interface ReadAloudController {
    val speakingId: String?

    fun speak(id: String, text: String, rate: Float = 1.0f)

    fun stop()
}

@Composable
expect fun rememberReadAloud(): ReadAloudController
