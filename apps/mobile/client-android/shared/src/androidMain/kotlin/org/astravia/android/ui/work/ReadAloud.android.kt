package org.astravia.android.ui.work

import android.content.Context
import android.os.Handler
import android.os.Looper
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

private class AndroidReadAloudController(context: Context) : ReadAloudController {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    override var speakingId by mutableStateOf<String?>(null)
        private set

    private var tts: TextToSpeech? = null
    private var initializing = false
    private var ready = false
    private var released = false
    private var pending: Triple<String, String, Float>? = null

    private fun ensureTts() {
        if (released || ready || initializing || tts != null) return
        initializing = true
        val created =
            runCatching {
                TextToSpeech(appContext) { status ->
                    mainHandler.post {
                        initializing = false
                        val engine = tts
                        if (released || engine == null || status != TextToSpeech.SUCCESS) {
                            ready = false
                            pending = null
                            speakingId = null
                            return@post
                        }
                        ready = true
                        configureLocale(engine)
                        attachListener(engine)
                        val queued = pending
                        pending = null
                        if (queued != null) {
                            doSpeak(engine, queued.first, queued.second, queued.third)
                        }
                    }
                }
            }.getOrNull()
        if (created == null) {
            initializing = false
            pending = null
            speakingId = null
        } else {
            tts = created
        }
    }

    private fun attachListener(engine: TextToSpeech) {
        runCatching {
            engine.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        mainHandler.post {
                            if (!released) speakingId = utteranceId
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            if (speakingId == utteranceId) speakingId = null
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            if (speakingId == utteranceId) speakingId = null
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        mainHandler.post {
                            if (speakingId == utteranceId) speakingId = null
                        }
                    }
                },
            )
        }
    }

    private fun configureLocale(engine: TextToSpeech) {
        runCatching {
            val current = Locale.getDefault()
            val result = engine.setLanguage(current)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.SIMPLIFIED_CHINESE)
            }
        }
    }

    override fun speak(id: String, text: String, rate: Float) {
        if (released) return
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (speakingId == id) {
            stop()
            return
        }
        val clampedRate = rate.coerceIn(0.6f, 1.6f)
        val engine = tts
        if (!ready || engine == null) {
            pending = Triple(id, clean, clampedRate)
            speakingId = id
            ensureTts()
            return
        }
        doSpeak(engine, id, clean, clampedRate)
    }

    private fun doSpeak(engine: TextToSpeech, id: String, text: String, rate: Float) {
        runCatching {
            engine.setSpeechRate(rate)
            speakingId = id
            val status = engine.speak(text.take(4000), TextToSpeech.QUEUE_FLUSH, null, id)
            if (status == TextToSpeech.ERROR) {
                speakingId = null
            }
        }.onFailure {
            speakingId = null
        }
    }

    override fun stop() {
        pending = null
        speakingId = null
        val engine = tts ?: return
        runCatching { engine.stop() }
    }

    fun release() {
        released = true
        ready = false
        initializing = false
        pending = null
        speakingId = null
        mainHandler.removeCallbacksAndMessages(null)
        val engine = tts
        tts = null
        if (engine != null) {
            runCatching {
                engine.stop()
                engine.shutdown()
            }
        }
    }
}
