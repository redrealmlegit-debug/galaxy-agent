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

enum class WakeState { OFF, LISTENING_WAKE, LISTENING_COMMAND, ERROR }

/**
 * Listens for the "Hey Galaxy" wake phrase via Android SpeechRecognizer.
 * Supports both combined utterances ("Hey Galaxy open YouTube") and two-step wake + task.
 */
class WakeWordManager(
    private val context: Context,
    private val onStateChanged: (WakeState, String) -> Unit,
    private val onCommandCaptured: (String) -> Unit
) {
    companion object {
        private const val TAG = "GalaxyWakeWord"
        private val WAKE_REGEX = Regex("""(?i)\b(?:hey|hi|ok|okay|yo|hello|a)\s+galax(?:y|ie|i)\b[,\s]*""")
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var continuousEnabled = false
    private var mode = WakeState.OFF
    private var commandTriggeredOnce = false
    private var lastTriggerMs = 0L

    fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startWakeListening() {
        mainHandler.post {
            if (!hasMicPermission()) {
                mode = WakeState.ERROR
                onStateChanged(WakeState.ERROR, "Microphone permission required for Hey Galaxy")
                return@post
            }
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                mode = WakeState.ERROR
                onStateChanged(WakeState.ERROR, "Speech recognition service unavailable on device")
                return@post
            }
            continuousEnabled = true
            commandTriggeredOnce = false
            mode = WakeState.LISTENING_WAKE
            onStateChanged(WakeState.LISTENING_WAKE, "Listening for \"Hey Galaxy\"...")
            restartRecognizer(delayMs = 50L)
        }
    }

    fun triggerSingleCommandCapture() {
        mainHandler.post {
            if (!hasMicPermission()) {
                mode = WakeState.ERROR
                onStateChanged(WakeState.ERROR, "Microphone permission required for voice task")
                return@post
            }
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                mode = WakeState.ERROR
                onStateChanged(WakeState.ERROR, "Speech recognition unavailable")
                return@post
            }
            commandTriggeredOnce = !continuousEnabled
            mode = WakeState.LISTENING_COMMAND
            chimeAndVibrate()
            onStateChanged(WakeState.LISTENING_COMMAND, "Hey Galaxy! Say your task...")
            restartRecognizer(delayMs = 180L)
        }
    }

    fun stop() {
        mainHandler.post {
            continuousEnabled = false
            commandTriggeredOnce = false
            mode = WakeState.OFF
            mainHandler.removeCallbacksAndMessages(null)
            destroyRecognizer()
            onStateChanged(WakeState.OFF, "Wake word off")
        }
    }

    fun destroy() {
        stop()
    }

    private fun restartRecognizer(delayMs: Long) {
        mainHandler.removeCallbacks(startRunnable)
        mainHandler.postDelayed(startRunnable, delayMs)
    }

    private val startRunnable = Runnable {
        if (mode == WakeState.OFF) return@Runnable
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(listener)
                }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            }
            recognizer?.cancel()
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            destroyRecognizer()
            if (continuousEnabled) {
                mode = WakeState.LISTENING_WAKE
                restartRecognizer(delayMs = 1500L)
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
            if (mode != WakeState.LISTENING_WAKE) return
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            val hit = matches.firstOrNull { WAKE_REGEX.containsMatchIn(it) } ?: return
            val remainder = WAKE_REGEX.replaceFirst(hit, "").trim()
            if (remainder.isNotEmpty()) {
                // Wait briefly for final result so we don't truncate the task mid-sentence.
                return
            }
            val now = System.currentTimeMillis()
            if (now - lastTriggerMs < 1500L) return
            lastTriggerMs = now
            Log.i(TAG, "Wake word detected (partial): $hit")
            mode = WakeState.LISTENING_COMMAND
            chimeAndVibrate()
            onStateChanged(WakeState.LISTENING_COMMAND, "Hey Galaxy! Listening for your task...")
            restartRecognizer(delayMs = 260L)
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: emptyList()
            val best = matches.firstOrNull()?.trim().orEmpty()
            Log.i(TAG, "Speech result (mode=$mode): '$best'")

            if (mode == WakeState.LISTENING_COMMAND) {
                val cleaned = WAKE_REGEX.replaceFirst(best, "").trim()
                if (cleaned.isNotEmpty()) {
                    onCommandCaptured(cleaned)
                } else {
                    onStateChanged(
                        if (continuousEnabled) WakeState.LISTENING_WAKE else WakeState.OFF,
                        "Didn't catch a task"
                    )
                }
                if (continuousEnabled && !commandTriggeredOnce) {
                    mode = WakeState.LISTENING_WAKE
                    restartRecognizer(delayMs = 900L)
                } else {
                    mode = WakeState.OFF
                    commandTriggeredOnce = false
                }
                return
            }

            if (mode == WakeState.LISTENING_WAKE) {
                val wakeHit = matches.firstOrNull { WAKE_REGEX.containsMatchIn(it) }
                if (wakeHit != null) {
                    val task = WAKE_REGEX.replaceFirst(wakeHit, "").trim()
                    if (task.length >= 2) {
                        chimeAndVibrate()
                        onStateChanged(WakeState.LISTENING_WAKE, "Heard: \"$task\"")
                        onCommandCaptured(task)
                        restartRecognizer(delayMs = 1200L)
                    } else {
                        chimeAndVibrate()
                        mode = WakeState.LISTENING_COMMAND
                        onStateChanged(WakeState.LISTENING_COMMAND, "Hey Galaxy! Say your task...")
                        restartRecognizer(delayMs = 250L)
                    }
                } else if (continuousEnabled) {
                    restartRecognizer(delayMs = 350L)
                }
            }
        }

        override fun onError(error: Int) {
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                continuousEnabled = false
                mode = WakeState.ERROR
                onStateChanged(WakeState.ERROR, "Microphone permission denied")
                return
            }
            if (mode == WakeState.OFF) return
            val backoffMs = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1300L
                SpeechRecognizer.ERROR_AUDIO -> 1000L
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 300L
                else -> 800L
            }
            if (mode == WakeState.LISTENING_COMMAND && !continuousEnabled) {
                mode = WakeState.OFF
                onStateChanged(WakeState.OFF, "No voice command detected")
                return
            }
            if (mode == WakeState.LISTENING_COMMAND && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                mode = WakeState.LISTENING_WAKE
                onStateChanged(WakeState.LISTENING_WAKE, "Listening for \"Hey Galaxy\"...")
            }
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                destroyRecognizer()
            }
            if (continuousEnabled || mode == WakeState.LISTENING_COMMAND) {
                restartRecognizer(delayMs = backoffMs)
            }
        }
    }

    private fun chimeAndVibrate() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 65)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
            mainHandler.postDelayed({ tone.release() }, 250L)
        } catch (_: Exception) {
        }
        try {
            @Suppress("DEPRECATION")
            val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createOneShot(60L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(60L)
            }
        } catch (_: Exception) {
        }
    }
}
