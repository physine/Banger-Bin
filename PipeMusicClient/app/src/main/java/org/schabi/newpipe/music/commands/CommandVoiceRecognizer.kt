package org.schabi.newpipe.music.commands

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Thin wrapper over Android's SpeechRecognizer for command dictation. It reports the final
 * transcript with the recognizer's confidence; a low-confidence or partial result is still shown
 * to the UI so it can ask one short clarification before executing anything.
 */
class CommandVoiceRecognizer(private val context: Context) {

    private var recognizer: SpeechRecognizer? = null
    private var partial: String = ""
    private var stoppedByUser = false
    private var transcriptCallback: ((String, Float) -> Unit)? = null
    private var errorCallback: ((String) -> Unit)? = null
    private var listeningCallback: ((Boolean) -> Unit)? = null

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            listeningCallback?.invoke(true)
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            listeningCallback?.invoke(false)
            if (stoppedByUser) {
                stoppedByUser = false
                partial = ""
                return
            }
            val fallback = partial.trim()
            if (fallback.isNotEmpty()) {
                transcriptCallback?.invoke(fallback, LOW_CONFIDENCE)
            } else {
                errorCallback?.invoke(errorMessage(error))
            }
            partial = ""
        }

        override fun onResults(results: Bundle?) {
            listeningCallback?.invoke(false)
            if (stoppedByUser) {
                stoppedByUser = false
                partial = ""
                return
            }
            val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = texts?.firstOrNull()?.trim().orEmpty()
            if (text.isEmpty()) {
                errorCallback?.invoke("I couldn't hear that. Try again or type the command.")
                return
            }
            val confidences = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
            val rawConfidence = confidences?.firstOrNull()
            val confidence = if (rawConfidence != null && rawConfidence >= 0f) {
                rawConfidence
            } else {
                // Some recognizers report -1 when they cannot provide a score.
                1f
            }
            transcriptCallback?.invoke(text, confidence)
            partial = ""
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (stoppedByUser) {
                return
            }
            partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    fun start(
        onListening: (Boolean) -> Unit,
        onTranscript: (String, Float) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onListening(false)
            onError("Speech recognition is not available on this device. Type the command instead.")
            return
        }
        listeningCallback = onListening
        transcriptCallback = onTranscript
        errorCallback = onError
        partial = ""
        stoppedByUser = false
        val instance = recognizer ?: runCatching {
            SpeechRecognizer.createSpeechRecognizer(context)
        }.getOrNull()
        if (instance == null) {
            onListening(false)
            onError("Speech recognition could not start. Type the command instead.")
            return
        }
        recognizer = instance
        instance.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        runCatching { instance.startListening(intent) }.onFailure {
            onListening(false)
            onError("Speech recognition could not start. Type the command instead.")
            return
        }
        onListening(true)
    }

    fun stop() {
        stoppedByUser = true
        listeningCallback?.invoke(false)
        runCatching { recognizer?.stopListening() }
    }

    fun destroy() {
        listeningCallback = null
        transcriptCallback = null
        errorCallback = null
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "The microphone could not be read."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            "Microphone permission is needed for voice commands."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Voice recognition needs a network connection right now."
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            "I didn't catch that. Try again or type the command."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            "Speech recognition is busy. Try again in a moment."
        else -> "Voice recognition stopped. Try again or type the command."
    }

    private companion object {
        const val LOW_CONFIDENCE = 0.4f
    }
}
