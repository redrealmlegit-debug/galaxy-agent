package com.realm.galaxyagent

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.UUID

/**
 * Lightweight Android TextToSpeech wrapper used by Live Assist to speak replies aloud
 * and notify the listener when speaking starts/finishes so the mic avoids self-echo.
 */
class LiveVoiceResponder(
    context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit
) : TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "GalaxyLiveTTS"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        try {
            tts = TextToSpeech(context.applicationContext, this)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize TextToSpeech", e)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val res = engine.setLanguage(Locale.getDefault())
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.US)
            }
            engine.setSpeechRate(1.05f)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post { onSpeakingChanged(true) }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post { onSpeakingChanged(false) }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { onSpeakingChanged(false) }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.post { onSpeakingChanged(false) }
                }
            })
            ready = true
            Log.i(TAG, "TextToSpeech ready")
        } else {
            Log.w(TAG, "TextToSpeech init failed with status=$status")
        }
    }

    fun speak(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || !ready) {
            mainHandler.post { onSpeakingChanged(false) }
            return
        }
        val engine = tts ?: run {
            mainHandler.post { onSpeakingChanged(false) }
            return
        }
        val id = UUID.randomUUID().toString()
        mainHandler.post {
            onSpeakingChanged(true)
            val code = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            if (code == TextToSpeech.ERROR) {
                Log.w(TAG, "TTS speak returned ERROR")
                onSpeakingChanged(false)
            }
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
            onSpeakingChanged(false)
        }
    }

    fun shutdown() {
        mainHandler.post {
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
            tts = null
            ready = false
        }
    }
}
