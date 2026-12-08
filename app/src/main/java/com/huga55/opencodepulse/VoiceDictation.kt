package com.huga55.opencodepulse

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Dictation that keeps listening until the user taps the microphone again.
 *
 * Android's [SpeechRecognizer] ends an utterance on silence. We restart it after every final
 * result or benign timeout while the user has not stopped, and keep the accumulated text in a
 * single editable transcript. The transcript is never submitted automatically.
 */
class VoiceDictation(
    private val context: Context,
    private val onText: (committed: String, partial: String) -> Unit,
    private val onError: (String) -> Unit,
) : RecognitionListener {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var intent: Intent? = null
    private var active = false
    private var committed = ""
    private var partial = ""
    private var lastFinal = ""
    private var rapidErrors = 0
    private var generation = 0

    val isListening: Boolean get() = active

    fun start(language: String) {
        if (active) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(localizedMessage("Speech recognition is not available on this device.", "На этом устройстве недоступно распознавание речи."))
            return
        }
        active = true
        generation += 1
        committed = ""
        partial = ""
        lastFinal = ""
        rapidErrors = 0
        intent = buildIntent(language)
        ensureRecognizer()
        startListening()
        onText("", "")
    }

    /** Stop listening and return the whole transcript accumulated in this dictation session. */
    fun stop(): String {
        if (!active) return join(committed, partial)
        active = false
        generation += 1
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.stopListening() }
        val finalText = join(committed, partial)
        committed = finalText
        partial = ""
        onText(committed, "")
        return finalText
    }

    fun destroy() {
        active = false
        generation += 1
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun ensureRecognizer() {
        if (recognizer != null) return
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(this)
        }
    }

    private fun buildIntent(language: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4_000)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4_000)
    }

    private fun startListening() {
        val current = intent ?: return
        if (!active) return
        try {
            recognizer?.startListening(current)
        } catch (error: Exception) {
            active = false
            onError(error.message ?: localizedMessage("Could not start speech recognition.", "Не удалось запустить распознавание речи."))
        }
    }

    private fun restartSoon() {
        if (!active) return
        val token = generation
        handler.postDelayed({
            if (active && token == generation) startListening()
        }, 300)
    }

    private fun appendFinal(text: String) {
        val cleaned = text.trim()
        if (cleaned.isBlank()) return
        if (cleaned == lastFinal) return
        lastFinal = cleaned
        committed = join(committed, cleaned)
        partial = ""
        onText(committed, partial)
    }

    private fun benignRestart() {
        rapidErrors = 0
        partial = ""
        onText(committed, partial)
        restartSoon()
    }

    private fun fatal(message: String) {
        active = false
        generation += 1
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.cancel() }
        onError(message)
    }

    override fun onReadyForSpeech(params: Bundle?) {
        rapidErrors = 0
    }

    override fun onBeginningOfSpeech() = Unit

    override fun onRmsChanged(rmsdB: Float) = Unit

    override fun onBufferReceived(buffer: ByteArray?) = Unit

    override fun onEndOfSpeech() = Unit

    override fun onError(error: Int) {
        if (!active) return
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            -> benignRestart()

            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_CLIENT,
            -> {
                rapidErrors += 1
                if (rapidErrors > 5) fatal(localizedMessage("Speech recognition stopped responding. Try again.", "Распознавание речи перестало отвечать. Попробуйте ещё раз."))
                else restartSoon()
            }

            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                fatal(localizedMessage("Microphone permission is required for voice input.", "Для голосового ввода нужен доступ к микрофону."))

            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER,
            -> fatal(localizedMessage("Speech recognition needs a network connection on this device.", "Для распознавания речи нужно подключение к интернету на телефоне."))

            else -> fatal(localizedMessage("Speech recognition error ($error). Try again.", "Ошибка распознавания речи ($error). Попробуйте ещё раз."))
        }
    }

    override fun onResults(results: Bundle?) {
        if (!active) return
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        appendFinal(text)
        rapidErrors = 0
        restartSoon()
    }

    override fun onPartialResults(partialResults: Bundle?) {
        if (!active) return
        val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        partial = text.trim()
        onText(committed, partial)
    }

    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    private fun join(vararg parts: String): String =
        parts.map(String::trim).filter(String::isNotBlank).joinToString(" ")

    private fun localizedMessage(english: String, russian: String): String =
        if (Locale.getDefault().language == "ru") russian else english
}
