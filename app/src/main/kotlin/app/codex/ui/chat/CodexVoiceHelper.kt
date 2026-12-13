package app.codex.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Lightweight zero-Media3 voice utility providing:
 * 1. Read Aloud on completed assistant replies via system [TextToSpeech].
 * 2. Live Dictation with real-time RMS audio amplitude stream via Android [SpeechRecognizer].
 */
class CodexVoiceHelper {

    data class VoiceState(
        val speakingItemId: String? = null,
        val dictating: Boolean = false,
        val rmsLevel: Float = 0f,
        val partialTranscript: String = "",
        val error: String? = null,
    )

    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null

    fun toggleReadAloud(context: Context, itemId: String, text: String) {
        if (_state.value.speakingItemId == itemId) {
            stopSpeaking()
            return
        }
        val clean = text.replace(Regex("[`*_#>]"), " ").replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return

        if (tts == null) {
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            if (_state.value.speakingItemId == utteranceId) {
                                _state.value = _state.value.copy(speakingItemId = null)
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _state.value = _state.value.copy(speakingItemId = null)
                        }
                    })
                    speakNow(itemId, clean)
                }
            }
        } else if (ttsReady) {
            speakNow(itemId, clean)
        }
    }

    private fun speakNow(itemId: String, cleanText: String) {
        val hasCjk = cleanText.any { it.code in 0x4E00..0x9FFF }
        tts?.language = if (hasCjk) Locale.SIMPLIFIED_CHINESE else Locale.US
        _state.value = _state.value.copy(speakingItemId = itemId, error = null)
        tts?.speak(cleanText.take(3500), TextToSpeech.QUEUE_FLUSH, null, itemId)
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        _state.value = _state.value.copy(speakingItemId = null)
    }

    fun startDictation(context: Context, onFinalText: (String) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = _state.value.copy(error = "Speech recognizer unavailable")
            return
        }
        stopDictation()
        val sr = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.value = _state.value.copy(dictating = true, partialTranscript = "", error = null)
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _state.value = _state.value.copy(rmsLevel = norm)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                _state.value = _state.value.copy(dictating = false, rmsLevel = 0f)
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                _state.value = _state.value.copy(dictating = false, rmsLevel = 0f, partialTranscript = "")
                if (text.isNotBlank()) onFinalText(text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                _state.value = _state.value.copy(partialTranscript = text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        }
        runCatching { sr.startListening(intent) }.onFailure {
            _state.value = _state.value.copy(dictating = false, error = it.message)
        }
    }

    fun stopDictation() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        _state.value = _state.value.copy(dictating = false, rmsLevel = 0f)
    }

    companion object {
        val shared: CodexVoiceHelper = CodexVoiceHelper()
    }
}
