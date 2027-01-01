package com.realm.galaxyagent

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat

enum class WakeState { OFF, LISTENING_WAKE, LISTENING_COMMAND, CONVERSATION, PAUSED_TTS, ERROR }

/**
 * Manages SpeechRecognizer for:
 *  1) Wake-phrase detection ("Hey Galaxy") with single or two-step task capture.
 *  2) Continuous hands-free Live conversation mode (keeps listening and pauses only during TTS).
 */
class WakeWordManager(
    private val context: Context,
    private val onStateChanged: (WakeState, String) -> Unit,
    private val onCommandCaptured: (String) -> Unit
) {
    companion object {
        private const val TAG = "GalaxyWakeWord"
        const val PREF_SPEECH_LANG = "speech_lang"
        const val PREF_USE_WISPR_FLOW = "use_wispr_flow"
        const val WISPR_FLOW_PKG = "com.wispr.flowapp"
        private val WAKE_REGEX = Regex("""(?i)\b(?:hey|hi|ok|okay|yo|hello|a)\s+galax(?:y|ie|i)\b[,\s]*""")

        fun isWisprFlowInstalled(context: Context): Boolean =
            context.packageManager.getLaunchIntentForPackage(WISPR_FLOW_PKG) != null

        fun launchWisprFlow(context: Context): Boolean {
            val intent = context.packageManager.getLaunchIntentForPackage(WISPR_FLOW_PKG) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching { context.startActivity(intent); true }.getOrDefault(false)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var continuousWakeEnabled = false
    private var conversationEnabled = false
    private var pausedForTts = false
    private var mode = WakeState.OFF
    private var commandTriggeredOnce = false
    private var lastTriggerMs = 0L

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startWakeListening() {
        mainHandler.post {
            if (!checkReady()) return@post
            conversationEnabled = false
            continuousWakeEnabled = true
            pausedForTts = false
            commandTriggeredOnce = false
            mode = WakeState.LISTENING_WAKE
            onStateChanged(WakeState.LISTENING_WAKE, "Listening for \"Hey Galaxy\"...")
            restartRecognizer(delayMs = 50L)
        }
    }

    /** Continuously listens to every spoken sentence without needing a wake word (Live Assist). */
    fun startContinuousConversation() {
        mainHandler.post {
            if (!checkReady()) return@post
            continuousWakeEnabled = false
            conversationEnabled = true
            pausedForTts = false
            commandTriggeredOnce = false
            mode = WakeState.CONVERSATION
            onStateChanged(WakeState.CONVERSATION, "Live mic listening continuously...")
            restartRecognizer(delayMs = 60L)
        }
    }

    fun pauseForSpeaking() {
        mainHandler.post {
            if (!conversationEnabled && !continuousWakeEnabled) return@post
            pausedForTts = true
            mainHandler.removeCallbacks(startRunnable)
            try {
                recognizer?.cancel()
            } catch (_: Exception) {
            }
            if (conversationEnabled) {
                mode = WakeState.PAUSED_TTS
                onStateChanged(WakeState.PAUSED_TTS, "Speaking answer...")
            }
        }
    }

    fun resumeAfterSpeaking() {
        mainHandler.post {
            if (!pausedForTts) return@post
            pausedForTts = false
            if (conversationEnabled) {
                mode = WakeState.CONVERSATION
                onStateChanged(WakeState.CONVERSATION, "Live mic listening continuously...")
                restartRecognizer(delayMs = 220L)
            } else if (continuousWakeEnabled) {
                mode = WakeState.LISTENING_WAKE
                onStateChanged(WakeState.LISTENING_WAKE, "Listening for \"Hey Galaxy\"...")
                restartRecognizer(delayMs = 220L)
            }
        }
    }

    fun triggerSingleCommandCapture() {
        mainHandler.post {
            if (!checkReady()) return@post
            commandTriggeredOnce = !continuousWakeEnabled && !conversationEnabled
            pausedForTts = false
            mode = WakeState.LISTENING_COMMAND
            chimeAndVibrate()
            onStateChanged(WakeState.LISTENING_COMMAND, "Listening for your task...")
            restartRecognizer(delayMs = 160L)
        }
    }

    fun stop() {
        mainHandler.post {
            continuousWakeEnabled = false
            conversationEnabled = false
            pausedForTts = false
            commandTriggeredOnce = false
            mode = WakeState.OFF
            mainHandler.removeCallbacksAndMessages(null)
            destroyRecognizer()
            onStateChanged(WakeState.OFF, "Mic off")
        }
    }

    fun destroy() = stop()

    private fun checkReady(): Boolean {
        if (!hasMicPermission()) {
            mode = WakeState.ERROR
            onStateChanged(WakeState.ERROR, "Microphone permission required")
            return false
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            mode = WakeState.ERROR
            onStateChanged(WakeState.ERROR, "Speech recognition unavailable on device")
            return false
        }
        return true
    }

    private fun restartRecognizer(delayMs: Long) {
        mainHandler.removeCallbacks(startRunnable)
        mainHandler.postDelayed(startRunnable, delayMs)
    }

    private val startRunnable = Runnable {
        if (mode == WakeState.OFF || pausedForTts) return@Runnable
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(listener)
                }
            }
            val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            val lang = prefs.getString(PREF_SPEECH_LANG, "en-IN") ?: "en-IN"
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                if (lang != "auto") {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
                }
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            }
            recognizer?.cancel()
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            destroyRecognizer()
            if (continuousWakeEnabled || conversationEnabled) {
                restartRecognizer(delayMs = 1300L)
            } else {
                mode = WakeState.ERROR
                onStateChanged(WakeState.ERROR, "Voice error: ${e.message}")
            }
        }
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            if (mode != WakeState.LISTENING_WAKE || pausedForTts) return
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            val hit = matches.firstOrNull { WAKE_REGEX.containsMatchIn(it) } ?: return
            if (WAKE_REGEX.replaceFirst(hit, "").trim().isNotEmpty()) return
            val now = System.currentTimeMillis()
            if (now - lastTriggerMs < 1500L) return
            lastTriggerMs = now
            mode = WakeState.LISTENING_COMMAND
            chimeAndVibrate()
            onStateChanged(WakeState.LISTENING_COMMAND, "Hey Galaxy! Say your task...")
            restartRecognizer(delayMs = 260L)
        }

        override fun onResults(results: Bundle?) {
            if (pausedForTts) return
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: emptyList()
            val best = matches.firstOrNull()?.trim().orEmpty()
            Log.i(TAG, "Speech result (mode=$mode): '$best'")

            when (mode) {
                WakeState.CONVERSATION -> {
                    val cleaned = WAKE_REGEX.replaceFirst(best, "").trim()
                    if (cleaned.length >= 2) {
                        onCommandCaptured(cleaned)
                    }
                    if (conversationEnabled && !pausedForTts) {
                        restartRecognizer(delayMs = 500L)
                    }
                }
                WakeState.LISTENING_COMMAND -> {
                    val cleaned = WAKE_REGEX.replaceFirst(best, "").trim()
                    if (cleaned.isNotEmpty()) {
                        onCommandCaptured(cleaned)
                    } else {
                        onStateChanged(
                            when {
                                conversationEnabled -> WakeState.CONVERSATION
                                continuousWakeEnabled -> WakeState.LISTENING_WAKE
                                else -> WakeState.OFF
                            },
                            "Didn't catch a task"
                        )
                    }
                    if (conversationEnabled && !pausedForTts) {
                        mode = WakeState.CONVERSATION
                        restartRecognizer(delayMs = 700L)
                    } else if (continuousWakeEnabled && !commandTriggeredOnce && !pausedForTts) {
                        mode = WakeState.LISTENING_WAKE
                        restartRecognizer(delayMs = 900L)
                    } else {
                        mode = WakeState.OFF
                        commandTriggeredOnce = false
                    }
                }
                WakeState.LISTENING_WAKE -> {
                    val wakeHit = matches.firstOrNull { WAKE_REGEX.containsMatchIn(it) }
                    if (wakeHit != null) {
                        val task = WAKE_REGEX.replaceFirst(wakeHit, "").trim()
                        chimeAndVibrate()
                        if (task.length >= 2) {
                            onStateChanged(WakeState.LISTENING_WAKE, "Heard: \"$task\"")
                            onCommandCaptured(task)
                            restartRecognizer(delayMs = 1200L)
                        } else {
                            mode = WakeState.LISTENING_COMMAND
                            onStateChanged(WakeState.LISTENING_COMMAND, "Hey Galaxy! Say your task...")
                            restartRecognizer(delayMs = 250L)
                        }
                    } else if (continuousWakeEnabled) {
                        restartRecognizer(delayMs = 350L)
                    }
                }
                else -> Unit
            }
        }

        override fun onError(error: Int) {
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                continuousWakeEnabled = false
                conversationEnabled = false
                mode = WakeState.ERROR
                onStateChanged(WakeState.ERROR, "Microphone permission denied")
                return
            }
            if (mode == WakeState.OFF || pausedForTts) return
            val backoffMs = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1200L
                SpeechRecognizer.ERROR_AUDIO -> 900L
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 260L
                else -> 750L
            }
            if (mode == WakeState.LISTENING_COMMAND && !continuousWakeEnabled && !conversationEnabled) {
                mode = WakeState.OFF
                onStateChanged(WakeState.OFF, "No voice command detected")
                return
            }
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                destroyRecognizer()
            }
            if (continuousWakeEnabled || conversationEnabled || mode == WakeState.LISTENING_COMMAND) {
                if (mode == WakeState.LISTENING_COMMAND && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    mode = if (conversationEnabled) WakeState.CONVERSATION else WakeState.LISTENING_WAKE
                }
                restartRecognizer(delayMs = backoffMs)
            }
        }
    }

    private fun chimeAndVibrate() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 65)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 110)
            mainHandler.postDelayed({ tone.release() }, 240L)
        } catch (_: Exception) {
        }
        try {
            @Suppress("DEPRECATION")
            val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createOneShot(55L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(55L)
            }
        } catch (_: Exception) {
        }
    }
}
