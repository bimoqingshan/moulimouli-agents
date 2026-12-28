package org.astravia.android.ui.work

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

@Composable
actual fun rememberReadAloud(): ReadAloudController {
    val context = LocalContext.current
    val controller = remember(context) { AndroidReadAloudController(context.applicationContext) }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    return controller
}

private class AndroidReadAloudController(context: android.content.Context) : ReadAloudController {
    override var speakingId by mutableStateOf<String?>(null)
        private set

    private var ready = false
    private var pending: Triple<String, String, Float>? = null
    private val tts =
        TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                configureLocale()
                pending?.let { (id, text, rate) ->
                    pending = null
                    doSpeak(id, text, rate)
                }
            }
        }

    init {
        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    speakingId = utteranceId
                }

                override fun onDone(utteranceId: String?) {
                    if (speakingId == utteranceId) speakingId = null
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (speakingId == utteranceId) speakingId = null
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (speakingId == utteranceId) speakingId = null
                }
            },
        )
    }

    private fun configureLocale() {
        val current = Locale.getDefault()
        val result = tts.setLanguage(current)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.SIMPLIFIED_CHINESE)
        }
    }

    override fun speak(id: String, text: String, rate: Float) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (speakingId == id) {
            stop()
            return
        }
        val clampedRate = rate.coerceIn(0.6f, 1.6f)
        if (!ready) {
            pending = Triple(id, clean, clampedRate)
            speakingId = id
            return
        }
        doSpeak(id, clean, clampedRate)
    }

    private fun doSpeak(id: String, text: String, rate: Float) {
        tts.setSpeechRate(rate)
        speakingId = id
        tts.speak(text.take(4000), TextToSpeech.QUEUE_FLUSH, null, id)
    }

    override fun stop() {
        pending = null
        speakingId = null
        runCatching { tts.stop() }
    }

    fun release() {
        pending = null
        speakingId = null
        runCatching {
            tts.stop()
            tts.shutdown()
        }
    }
}
