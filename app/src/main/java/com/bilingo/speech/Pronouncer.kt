package com.bilingo.speech

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** Thin wrapper over the phone's built-in text-to-speech, set to Spanish. */
class Pronouncer(context: Context) : TextToSpeech.OnInitListener {

    enum class Status { STARTING, READY, MISSING_VOICE, UNAVAILABLE }

    private val appContext = context.applicationContext
    private val _status = MutableStateFlow(Status.STARTING)
    val status: StateFlow<Status> = _status.asStateFlow()

    private var tts: TextToSpeech? = TextToSpeech(appContext, this)
    private var utterance = 0

    override fun onInit(result: Int) {
        if (result != TextToSpeech.SUCCESS) {
            Log.e(TAG, "TTS init failed: $result")
            _status.value = Status.UNAVAILABLE
            return
        }
        chooseVoice()
    }

    /** Re-check after the user installs a Spanish voice. */
    fun refresh() {
        if (_status.value == Status.MISSING_VOICE) chooseVoice()
        if (_status.value == Status.UNAVAILABLE) {
            tts?.shutdown()
            _status.value = Status.STARTING
            tts = TextToSpeech(appContext, this)
        }
    }

    private fun chooseVoice() {
        val engine = tts ?: return
        // Latin American first (matches the "sounds like" hints), then Spain, then any Spanish.
        val chosen = listOf("es-MX", "es-US", "es-419", "es-ES", "es")
            .map(Locale::forLanguageTag)
            .firstOrNull { runCatching { engine.isLanguageAvailable(it) }.getOrDefault(-2) >= TextToSpeech.LANG_AVAILABLE }
        val set = chosen?.let { engine.setLanguage(it) } ?: TextToSpeech.LANG_NOT_SUPPORTED
        _status.value = if (set >= TextToSpeech.LANG_AVAILABLE) Status.READY else Status.MISSING_VOICE
    }

    /** rate: 1.0 = normal, 0.5 = half speed. */
    fun speak(text: String, rate: Float = 0.9f) {
        val engine = tts ?: return
        if (_status.value != Status.READY || text.isBlank()) return
        engine.setSpeechRate(rate)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u${utterance++}")
    }

    /** Each syllable on its own with a short pause between: "gus … ta … rí … a". */
    fun speakSyllables(syllables: List<String>, rate: Float = 0.7f) {
        val engine = tts ?: return
        if (_status.value != Status.READY || syllables.isEmpty()) return
        engine.setSpeechRate(rate)
        syllables.forEachIndexed { i, s ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (i > 0) engine.playSilentUtterance(350, TextToSpeech.QUEUE_ADD, "p${utterance++}")
            engine.speak(s, mode, null, "u${utterance++}")
        }
    }

    fun stop() {
        tts?.stop()
    }

    /** Opens the system screen for downloading TTS voice data. */
    fun openVoiceInstaller(context: Context) {
        runCatching {
            context.startActivity(
                Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            runCatching {
                context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private companion object {
        const val TAG = "Pronouncer"
    }
}
