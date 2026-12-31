package com.bilingo.ui

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bilingo.ai.GeminiClient
import com.bilingo.ai.GeminiLiveClient
import com.bilingo.audio.AudioRecorder
import com.bilingo.data.BilingoStore
import com.bilingo.data.LibraryStore
import com.bilingo.engine.PracticeMode
import com.bilingo.engine.SentencePair
import com.bilingo.engine.StreamingEngine
import com.bilingo.jni.TinyAsrBridge
import com.bilingo.mt.OfflineTranslator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LESSON_SIZE = 8

data class BilingoUiState(
    val mode: PracticeMode = PracticeMode.READING,
    val sentenceIndex: Int = 0,
    val sentences: List<SentencePair> = emptyList(),
    val lessonNumber: Int = 1,
    val revealedCount: Int = 0,
    val activeWordIndex: Int = -1,
    val isStreaming: Boolean = false,
    val isLiveEnabled: Boolean = false,
    val liveCoachText: String = "",
    val liveCoachComplete: Boolean = false,
    val liveError: String? = null,
    val isLiveVoiceActive: Boolean = false,
    val isLiveSocketConnected: Boolean = false,
    val liveTranscript: String = "",
    val isTinyListening: Boolean = false,
    val tinyTranscript: String = "",
    val liveTranslation: String = "",
    val isOffScript: Boolean = false,
    val isLoadingModel: Boolean = false,
    val tinyAsrAvailable: Boolean = TinyAsrBridge.isNativeLoaded
) {
    val currentSentence: SentencePair
        get() = sentences[sentenceIndex]

    val secondaryWords: List<String>
        get() = currentSentence.secondaryWords(mode)

    val isComplete: Boolean
        get() = secondaryWords.isNotEmpty() && revealedCount >= secondaryWords.size

    val progressFraction: Float
        get() {
            val total = secondaryWords.size
            if (total == 0) return 0f
            return (revealedCount.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
}

class BilingoViewModel(
    private val engine: StreamingEngine,
    private val geminiClient: GeminiClient
) : ViewModel() {

    constructor() : this(StreamingEngine(), GeminiClient())

    private val _uiState = MutableStateFlow(
        BilingoUiState(
            mode = PracticeMode.READING,
            sentenceIndex = 0,
            sentences = engine.sentences,
            tinyAsrAvailable = TinyAsrBridge.isNativeLoaded
        )
    )
    val uiState: StateFlow<BilingoUiState> = _uiState.asStateFlow()

    private var streamJob: Job? = null
    private var translateJob: Job? = null
    private var liveClient: GeminiLiveClient? = null
    private var tinyAsrModelsHandle: Long = 0L
    private var tinyAsrSessionHandle: Long = 0L
    private var lastTranslatedText: String = ""
    private var pool: List<SentencePair> = engine.sentences
    private var lessonNumber: Int = 1
    private val committedTranscript = StringBuilder()

    fun setLiveEnabled(enabled: Boolean, recorder: AudioRecorder? = null) {
        stopAllStreaming(recorder)
        _uiState.update { state ->
            state.copy(
                isLiveEnabled = enabled,
                liveCoachText = "",
                liveCoachComplete = false,
                liveError = null,
                liveTranscript = "",
                isTinyListening = false,
                tinyTranscript = "",
                liveTranslation = "",
                isOffScript = false,
                isLoadingModel = false,
                revealedCount = 0,
                activeWordIndex = -1,
                isStreaming = false,
                isLiveVoiceActive = false,
                isLiveSocketConnected = false
            )
        }
    }

    fun flipMode(recorder: AudioRecorder? = null) {
        stopAllStreaming(recorder)
        _uiState.update { state ->
            state.copy(
                mode = state.mode.flipped(),
                revealedCount = 0,
                activeWordIndex = -1,
                isStreaming = false,
                liveCoachText = "",
                liveCoachComplete = false,
                liveError = null,
                liveTranscript = "",
                isTinyListening = false,
                tinyTranscript = "",
                liveTranslation = "",
                isOffScript = false,
                isLoadingModel = false,
                isLiveVoiceActive = false,
                isLiveSocketConnected = false
            )
        }
    }

    fun startOrStopStreaming(
        apiKey: String?,
        recorder: AudioRecorder? = null,
        context: Context? = null,
        offlineTranslator: OfflineTranslator? = null
    ) {
        val current = _uiState.value
        if (current.isStreaming || current.isLiveVoiceActive || current.isTinyListening) {
            stopAllStreaming(recorder)
            _uiState.update {
                it.copy(
                    isStreaming = false,
                    isLiveVoiceActive = false,
                    isLiveSocketConnected = false,
                    isTinyListening = false,
                    activeWordIndex = -1
                )
            }
            return
        }

        val cleanedKey = apiKey?.trim().orEmpty()
        val useLiveCoach = current.isLiveEnabled &&
            cleanedKey.isNotEmpty() &&
            current.mode == PracticeMode.SPEAKING

        when {
            useLiveCoach ->
                startLiveCoachStream(cleanedKey, current.currentSentence, current.mode)

            TinyAsrBridge.isNativeLoaded && recorder != null && context != null ->
                startTinyAsrStream(recorder, context, current.currentSentence, current.mode, cleanedKey, offlineTranslator)

            else ->
                startOfflineDemoStream(current.currentSentence, current.mode)
        }
    }

    /**
     * On-device speech path: AudioRecord (16 kHz PCM) -> TinyASR streaming session.
     * READING: recognize Spanish aloud and light up the English chips as words match.
     * SPEAKING: recognize English and stream a colloquial Spanish translation underneath
     * (Gemini when a key is set, otherwise an offline best-match fit from the sentence bank).
     */
    private fun startTinyAsrStream(
        recorder: AudioRecorder,
        context: Context,
        pair: SentencePair,
        mode: PracticeMode,
        apiKey: String,
        offlineTranslator: OfflineTranslator?
    ) {
        stopAllStreaming(null)
        committedTranscript.clear()
        lastTranslatedText = ""
        _uiState.update {
            it.copy(
                revealedCount = 0,
                activeWordIndex = -1,
                isStreaming = true,
                isTinyListening = true,
                tinyTranscript = "",
                liveTranslation = "",
                isOffScript = false,
                liveCoachText = "",
                liveCoachComplete = false,
                liveError = null
            )
        }

        streamJob = viewModelScope.launch {
            val ready = withContext(Dispatchers.IO) {
                if (tinyAsrModelsHandle == 0L) {
                    tinyAsrModelsHandle = TinyAsrBridge.loadFromAssets(context)
                }
                if (tinyAsrModelsHandle != 0L) {
                    if (tinyAsrSessionHandle != 0L) {
                        TinyAsrBridge.nativeSessionFree(tinyAsrSessionHandle)
                        tinyAsrSessionHandle = 0L
                    }
                    val lang = if (mode == PracticeMode.READING) "es" else "en"
                    tinyAsrSessionHandle = TinyAsrBridge.nativeNewSession(tinyAsrModelsHandle, lang)
                }
                tinyAsrModelsHandle != 0L && tinyAsrSessionHandle != 0L
            }

            if (!ready) {
                // Native lib missing or model failed to load: fall back to the offline demo stream.
                _uiState.update { it.copy(isTinyListening = false) }
                startOfflineDemoStream(pair, mode)
                return@launch
            }

            val started = recorder.start(viewModelScope) { pcm, _ ->
                val models = tinyAsrModelsHandle
                val session = tinyAsrSessionHandle
                if (models != 0L && session != 0L) {
                    val eventsJson = TinyAsrBridge.nativePush(models, session, pcm)
                    val (committed, partial) = TinyAsrBridge.parseEventTranscript(eventsJson)
                    if (committed.isNotEmpty()) {
                        if (committedTranscript.isNotEmpty()) committedTranscript.append(' ')
                        committedTranscript.append(committed)
                    }
                    val combined = listOf(committedTranscript.toString(), partial)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    if (combined.isNotBlank()) {
                        _uiState.update { it.copy(tinyTranscript = combined) }
                        onTinyAsrTranscript(pair, mode, combined, apiKey, offlineTranslator)
                    }
                }
            }

            if (!started) {
                _uiState.update {
                    it.copy(
                        isTinyListening = false,
                        isStreaming = false,
                        liveError = "Microphone could not start (permission or AudioRecord unavailable)."
                    )
                }
            }
        }
    }

    /**
     * Unified TinyASR handler for both modes.
     *
     * The intended phrase (secondary) stays visible below as the reference. Recognized words are
     * matched against the script (the primary sentence, in the spoken language); matched words
     * light up the secondary chips. When the transcript deviates from the script, we flag
     * off-script and stream a live Gemini translation of what the user actually said.
     */
    private fun onTinyAsrTranscript(
        pair: SentencePair,
        mode: PracticeMode,
        transcript: String,
        apiKey: String,
        offlineTranslator: OfflineTranslator?
    ) {
        val spoken = tokenize(transcript)
        if (spoken.isEmpty()) return
        val target = tokenize(pair.primaryText(mode))

        var cursor = 0
        var matchedWords = 0
        for (word in spoken) {
            val limit = minOf(cursor + 3, target.size)
            for (k in cursor until limit) {
                if (target[k] == word) {
                    cursor = k + 1
                    matchedWords++
                    break
                }
            }
        }

        val total = pair.secondaryWords(mode).size
        val revealed = ((cursor.toFloat() / target.size.coerceAtLeast(1)) * total)
            .toInt()
            .coerceIn(0, total)
        if (revealed > 0) {
            _uiState.update { state ->
                state.copy(revealedCount = maxOf(state.revealedCount, revealed), activeWordIndex = revealed - 1)
            }
        }

        val offScriptWords = spoken.size - matchedWords
        val isOffScript = offScriptWords >= 2
        _uiState.update { state -> state.copy(isOffScript = isOffScript) }

        if (isOffScript) {
            val committed = committedTranscript.toString().trim()
            val effective = committed.ifEmpty { transcript.trim() }
            val committedChanged = committed.isNotEmpty() && committed != lastTranslatedText
            val newWords = effective.split(Regex("\\s+")).size - lastTranslatedText.split(Regex("\\s+")).size
            if (committedChanged || newWords >= 3) {
                lastTranslatedText = effective
                when {
                    apiKey.isNotEmpty() -> translateTranscript(apiKey, effective, mode)
                    offlineTranslator != null && offlineTranslator.isReady ->
                        translateOffline(offlineTranslator, effective, mode)
                }
            }
        }
    }

    private fun translateTranscript(apiKey: String, text: String, mode: PracticeMode) {
        translateJob?.cancel()
        _uiState.update { it.copy(liveTranslation = "", liveCoachComplete = false) }
        translateJob = viewModelScope.launch {
            try {
                val targetLang = if (mode == PracticeMode.READING) "English" else "natural, colloquial Spanish"
                val prompt = "Translate into $targetLang. Output only the translation:\n$text"
                val result = geminiClient.streamCoach(
                    apiKey = apiKey,
                    text = prompt,
                    onDelta = { delta ->
                        _uiState.update { state ->
                            state.copy(liveTranslation = state.liveTranslation + delta)
                        }
                    }
                )
                if (result.isBlank()) {
                    val fallback = geminiClient.coachOnce(apiKey = apiKey, text = prompt)
                    _uiState.update { state -> state.copy(liveTranslation = fallback) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state -> state.copy(liveError = e.message ?: "Gemini translation failed.") }
            } finally {
                _uiState.update { state -> state.copy(liveCoachComplete = state.liveTranslation.isNotBlank()) }
            }
        }
    }

    private fun translateOffline(translator: OfflineTranslator, text: String, mode: PracticeMode) {
        translateJob?.cancel()
        val firstTime = !translator.isPrepared
        _uiState.update {
            it.copy(
                liveTranslation = "",
                liveCoachComplete = false,
                isLoadingModel = firstTime
            )
        }
        translateJob = viewModelScope.launch {
            val direction = if (mode == PracticeMode.READING) {
                OfflineTranslator.Direction.ES_TO_EN
            } else {
                OfflineTranslator.Direction.EN_TO_ES
            }
            val result = translator.translate(text, direction)
            _uiState.update { state ->
                state.copy(
                    liveTranslation = result,
                    liveCoachComplete = result.isNotBlank(),
                    isLoadingModel = false
                )
            }
        }
    }

    /** Warms the offline translation model for the current mode (called in the background). */
    fun preloadTranslation(translator: OfflineTranslator, mode: PracticeMode) {
        if (!translator.isReady || translator.isPrepared) return
        val direction = if (mode == PracticeMode.READING) {
            OfflineTranslator.Direction.ES_TO_EN
        } else {
            OfflineTranslator.Direction.EN_TO_ES
        }
        viewModelScope.launch { translator.prepare(direction) }
    }

    /** Merges user-saved library phrases into the pool and starts a fresh lesson. */
    fun loadLibrary(phrases: List<SentencePair>) {
        pool = engine.sentences + phrases
        startNewLesson()
    }

    /**
     * Saves the current off-script transcript + its translation as a practice phrase.
     * READING: transcript is Spanish, translation is English. SPEAKING: the reverse.
     */
    fun saveOffScriptPhrase(library: LibraryStore): Boolean {
        val state = _uiState.value
        val source = state.tinyTranscript.trim()
        val translation = state.liveTranslation.trim()
        if (source.isEmpty() || translation.isEmpty()) return false

        val (spanish, english) = if (state.mode == PracticeMode.READING) {
            source to translation
        } else {
            translation to source
        }
        val saved = library.add(spanish, english)
        pool = engine.sentences + saved
        return true
    }

    /** Draws a fresh random lesson (up to [LESSON_SIZE] phrases) from the pool. */
    fun startNewLesson(recorder: AudioRecorder? = null) {
        stopAllStreaming(recorder)
        lessonNumber++
        val lesson = if (pool.size <= LESSON_SIZE) pool.shuffled() else pool.shuffled().take(LESSON_SIZE)
        _uiState.update { state ->
            state.copy(
                sentences = lesson,
                sentenceIndex = 0,
                lessonNumber = lessonNumber,
                revealedCount = 0,
                activeWordIndex = -1,
                isStreaming = false,
                liveCoachText = "",
                liveCoachComplete = false,
                liveError = null,
                liveTranscript = "",
                isTinyListening = false,
                tinyTranscript = "",
                liveTranslation = "",
                isOffScript = false,
                isLoadingModel = false,
                isLiveVoiceActive = false,
                isLiveSocketConnected = false
            )
        }
    }

    private fun tokenize(text: String): List<String> {
        val normalized = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        return normalized.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    }

    /**
     * Toggles bidirectional Gemini Live WebSocket + microphone streaming
     * (plus on-device TinyASR captions when `libtinyasr_jni.so` is present).
     */
    fun toggleLiveVoice(
        context: Context,
        apiKey: String?,
        recorder: AudioRecorder
    ) {
        if (_uiState.value.isLiveVoiceActive) {
            stopLiveVoice(recorder)
            return
        }

        val cleanedKey = apiKey?.trim().orEmpty()
        if (cleanedKey.isEmpty()) {
            _uiState.update { it.copy(liveError = "Add a Gemini API key to use Live voice.") }
            return
        }

        stopAllStreaming(recorder)
        committedTranscript.clear()

        val promptText = _uiState.value.currentSentence.primaryText(_uiState.value.mode)
        _uiState.update {
            it.copy(
                isLiveVoiceActive = true,
                isStreaming = true,
                liveCoachText = "",
                liveCoachComplete = false,
                liveError = null,
                liveTranscript = ""
            )
        }

        val client = GeminiLiveClient(
            apiKey = cleanedKey,
            onText = { delta ->
                _uiState.update { state ->
                    state.copy(
                        liveCoachText = state.liveCoachText + delta,
                        liveError = null
                    )
                }
            },
            onAudioPcm = { _ ->
                // PCM audio chunks from Gemini Live are delivered here for optional AudioTrack playback.
            },
            onTurnComplete = {
                _uiState.update { state ->
                    state.copy(liveCoachComplete = state.liveCoachText.isNotBlank())
                }
            },
            onConnectionChanged = { connected ->
                _uiState.update { state ->
                    state.copy(isLiveSocketConnected = connected)
                }
                if (connected) {
                    liveClient?.sendRealtimeInput(
                        "Coach me in colloquial Spanish for this English sentence: $promptText"
                    )
                }
            },
            onError = { throwable ->
                _uiState.update { state ->
                    state.copy(
                        liveError = throwable.message ?: "Live WebSocket error",
                        isLiveVoiceActive = false,
                        isLiveSocketConnected = false,
                        isStreaming = false
                    )
                }
                recorder.stop()
            }
        )
        liveClient = client
        client.connect()

        // Optionally initialize TinyASR on a background thread if libtinyasr_jni.so is installed.
        streamJob = viewModelScope.launch {
            if (TinyAsrBridge.isNativeLoaded) {
                withContext(Dispatchers.IO) {
                    if (tinyAsrModelsHandle == 0L) {
                        tinyAsrModelsHandle = TinyAsrBridge.loadFromAssets(context)
                    }
                    if (tinyAsrModelsHandle != 0L) {
                        if (tinyAsrSessionHandle != 0L) {
                            TinyAsrBridge.nativeSessionFree(tinyAsrSessionHandle)
                            tinyAsrSessionHandle = 0L
                        }
                        // READING: user reads Spanish aloud -> "es". SPEAKING: user speaks English -> "en".
                        val lang = if (_uiState.value.mode == PracticeMode.SPEAKING) "en" else "es"
                        tinyAsrSessionHandle = TinyAsrBridge.nativeNewSession(tinyAsrModelsHandle, lang)
                    }
                }
            }

            val started = recorder.start(viewModelScope) { pcm, _ ->
                liveClient?.sendAudio(pcm)
                val models = tinyAsrModelsHandle
                val session = tinyAsrSessionHandle
                if (TinyAsrBridge.isNativeLoaded && models != 0L && session != 0L) {
                    val eventsJson = TinyAsrBridge.nativePush(models, session, pcm)
                    val (committed, partial) = TinyAsrBridge.parseEventTranscript(eventsJson)
                    if (committed.isNotEmpty()) {
                        if (committedTranscript.isNotEmpty()) committedTranscript.append(' ')
                        committedTranscript.append(committed)
                    }
                    val combined = listOf(committedTranscript.toString(), partial)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    if (combined.isNotEmpty()) {
                        _uiState.update { state -> state.copy(liveTranscript = combined) }
                    }
                }
            }

            if (!started) {
                _uiState.update { state ->
                    state.copy(
                        liveError = "Microphone capture could not start; Live WebSocket text prompt is still active."
                    )
                }
            }
        }
    }

    fun stopLiveVoice(recorder: AudioRecorder? = null) {
        recorder?.stop()
        streamJob?.cancel()
        streamJob = null

        val session = tinyAsrSessionHandle
        tinyAsrSessionHandle = 0L
        if (TinyAsrBridge.isNativeLoaded && session != 0L) {
            runCatching {
                val finalEvents = TinyAsrBridge.nativeFinish(session)
                val (committed, _) = TinyAsrBridge.parseEventTranscript(finalEvents)
                if (committed.isNotEmpty()) {
                    if (committedTranscript.isNotEmpty()) committedTranscript.append(' ')
                    committedTranscript.append(committed)
                    _uiState.update { it.copy(liveTranscript = committedTranscript.toString()) }
                }
                TinyAsrBridge.nativeSessionFree(session)
            }
        }

        liveClient?.close()
        liveClient = null

        _uiState.update { state ->
            state.copy(
                isLiveVoiceActive = false,
                isLiveSocketConnected = false,
                isStreaming = false
            )
        }
    }

    fun nextSentence(recorder: AudioRecorder? = null) {
        stepSentence(delta = 1, recorder = recorder)
    }

    fun previousSentence(recorder: AudioRecorder? = null) {
        stepSentence(delta = -1, recorder = recorder)
    }

    private fun startLiveCoachStream(
        apiKey: String,
        pair: SentencePair,
        mode: PracticeMode
    ) {
        stopAllStreaming(null)
        val sourceText = pair.primaryText(mode)

        _uiState.update {
            it.copy(
                isStreaming = true,
                liveCoachText = "",
                liveCoachComplete = false,
                liveError = null
            )
        }

        streamJob = viewModelScope.launch {
            try {
                val prompt = "Translate into natural, colloquial Spanish and add a brief idiomatic note:\n$sourceText"
                val result = geminiClient.streamCoach(
                    apiKey = apiKey,
                    text = prompt,
                    onDelta = { delta ->
                        _uiState.update { state ->
                            state.copy(liveCoachText = state.liveCoachText + delta)
                        }
                    }
                )
                if (result.isBlank()) {
                    val fallback = geminiClient.coachOnce(apiKey = apiKey, text = prompt)
                    _uiState.update { state ->
                        state.copy(
                            liveCoachText = fallback,
                            liveCoachComplete = fallback.isNotBlank()
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(liveCoachComplete = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        liveError = e.message ?: "Failed to reach Gemini API.",
                        liveCoachComplete = false
                    )
                }
            } finally {
                _uiState.update { state ->
                    state.copy(isStreaming = false)
                }
            }
        }
    }

    private fun startOfflineDemoStream(
        pair: SentencePair,
        mode: PracticeMode
    ) {
        stopAllStreaming(null)
        _uiState.update {
            it.copy(
                revealedCount = 0,
                activeWordIndex = -1,
                isStreaming = true
            )
        }

        streamJob = viewModelScope.launch {
            try {
                engine.streamSecondaryWords(pair, mode).collect { token ->
                    _uiState.update { state ->
                        state.copy(
                            revealedCount = token.index + 1,
                            activeWordIndex = token.index,
                            isStreaming = !token.isLast
                        )
                    }
                }
            } finally {
                _uiState.update { state ->
                    state.copy(isStreaming = false)
                }
            }
        }
    }

    private fun stepSentence(delta: Int, recorder: AudioRecorder?) {
        stopAllStreaming(recorder)
        val count = _uiState.value.sentences.size
        val nextIdx = _uiState.value.sentenceIndex + delta

        // Going forward past the last phrase rolls a fresh lesson instead of wrapping.
        if (delta > 0 && nextIdx >= count) {
            startNewLesson()
            return
        }

        val wrapped = (nextIdx + count) % count
        _uiState.update { state ->
            state.copy(
                sentenceIndex = wrapped,
                revealedCount = 0,
                activeWordIndex = -1,
                isStreaming = false,
                liveCoachText = "",
                liveCoachComplete = false,
                liveError = null,
                liveTranscript = "",
                isTinyListening = false,
                tinyTranscript = "",
                liveTranslation = "",
                isOffScript = false,
                isLoadingModel = false,
                isLiveVoiceActive = false,
                isLiveSocketConnected = false
            )
        }
    }

    private fun stopAllStreaming(recorder: AudioRecorder?) {
        streamJob?.cancel()
        streamJob = null
        translateJob?.cancel()
        translateJob = null
        recorder?.stop()
        liveClient?.close()
        liveClient = null

        val session = tinyAsrSessionHandle
        tinyAsrSessionHandle = 0L
        if (TinyAsrBridge.isNativeLoaded && session != 0L) {
            runCatching {
                val finalEvents = TinyAsrBridge.nativeFinish(session)
                val (committed, _) = TinyAsrBridge.parseEventTranscript(finalEvents)
                if (committed.isNotBlank()) {
                    if (committedTranscript.isNotEmpty()) committedTranscript.append(' ')
                    committedTranscript.append(committed)
                    _uiState.update { it.copy(tinyTranscript = committedTranscript.toString()) }
                }
                TinyAsrBridge.nativeSessionFree(session)
            }
        }
        _uiState.update { it.copy(isTinyListening = false, isLoadingModel = false) }
    }

    override fun onCleared() {
        stopAllStreaming(null)
        val models = tinyAsrModelsHandle
        tinyAsrModelsHandle = 0L
        if (TinyAsrBridge.isNativeLoaded && models != 0L) {
            runCatching { TinyAsrBridge.nativeFree(models) }
        }
        super.onCleared()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun App(
    viewModel: BilingoViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val store = remember(context) { BilingoStore(context) }
    val audioRecorder = remember(context) { AudioRecorder(context) }
    val offlineTranslator = remember(context) { OfflineTranslator(context) }
    val libraryStore = remember(context) { LibraryStore(context) }

    var hasApiKey by remember { mutableStateOf(store.hasApiKey()) }
    var showApiKeyDialog by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.toggleLiveVoice(
                context = context,
                apiKey = store.geminiApiKey,
                recorder = audioRecorder
            )
        }
    }

    val mainMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startOrStopStreaming(
                apiKey = store.geminiApiKey,
                recorder = audioRecorder,
                context = context,
                offlineTranslator = offlineTranslator
            )
        }
    }

    DisposableEffect(audioRecorder) {
        onDispose {
            viewModel.stopLiveVoice(audioRecorder)
            audioRecorder.release()
        }
    }

    val mode = uiState.mode
    val currentPair = uiState.currentSentence
    val secondaryWords = uiState.secondaryWords
    val isLiveSpeakingActive = uiState.isLiveEnabled && hasApiKey && mode == PracticeMode.SPEAKING
    val showCoachPanel = isLiveSpeakingActive || (mode == PracticeMode.SPEAKING && uiState.liveCoachText.isNotBlank())

    val sourceWords = remember(currentPair, mode) {
        currentPair.primaryText(mode).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    }
    val targetWords = secondaryWords
    val targetRevealed = uiState.revealedCount
    val sourceRevealed = if (targetWords.isEmpty()) 0 else
        (uiState.revealedCount.toFloat() / targetWords.size * sourceWords.size)
            .toInt()
            .coerceIn(0, sourceWords.size)

    // Warm the on-device translation model for the active mode so the first translation is fast.
    LaunchedEffect(mode) {
        viewModel.preloadTranslation(offlineTranslator, mode)
    }

    // Load the saved phrase library into the practice rotation once.
    LaunchedEffect(Unit) {
        viewModel.loadLibrary(libraryStore.load())
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Bilingo",
                            style = MaterialTheme.typography.titleLarge
                        )
                        val subtitle = when {
                            uiState.isTinyListening -> "TinyASR listening on-device"
                            uiState.isLiveEnabled && hasApiKey ->
                                if (uiState.tinyAsrAvailable) "Live Gemini + TinyASR" else "Live Gemini coach"
                            uiState.isLiveEnabled -> "Live on • Add API key"
                            uiState.tinyAsrAvailable -> "Offline • TinyASR on-device"
                            hasApiKey -> "Offline demo • Key saved"
                            else -> "Offline demo mode"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Live",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (uiState.isLiveEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Switch(
                            checked = uiState.isLiveEnabled,
                            onCheckedChange = { enabled ->
                                viewModel.setLiveEnabled(enabled, audioRecorder)
                                if (enabled && !hasApiKey) {
                                    showApiKeyDialog = true
                                }
                            }
                        )
                        TextButton(onClick = { showApiKeyDialog = true }) {
                            Text(text = if (hasApiKey) "Key ✓" else "Key")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.flipMode(audioRecorder) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "⇅",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Flip",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Mode header
            ModeHeader(
                mode = mode,
                sentenceNumber = uiState.sentenceIndex + 1,
                totalSentences = uiState.sentences.size
            )

            // Prompt banner if user enabled Live without saving an API key yet
            if (uiState.isLiveEnabled && !hasApiKey) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Add a Gemini API key to stream live coaching. Running offline demo until then.",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        TextButton(onClick = { showApiKeyDialog = true }) {
                            Text("Set Key")
                        }
                    }
                }
            }

            // Unified practice surface: interlinear script strip + live echo
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Header: language pair + status
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "${mode.primaryLanguageLabel} ↓ ${mode.secondaryLanguageLabel}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }

                        Text(
                            text = when {
                                uiState.isTinyListening -> "Listening…"
                                uiState.isStreaming -> "Streaming…"
                                uiState.isComplete -> "Complete"
                                else -> "Tap \"${mode.actionButtonLabel}\""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Interlinear teleprompter: source on top, translation beneath, moving together
                    InterlinearStrip(
                        sourceWords = sourceWords,
                        targetWords = targetWords,
                        sourceRevealed = sourceRevealed,
                        targetRevealed = targetRevealed,
                        listening = uiState.isTinyListening || uiState.isStreaming
                    )

                    // Live echo: what you're actually saying (the script stays put)
                    if (uiState.isTinyListening && uiState.tinyTranscript.isNotBlank()) {
                        LiveEcho(
                            transcript = uiState.tinyTranscript,
                            scriptWords = sourceWords
                        )
                    }

                    // Off-script live translation + save
                    if (uiState.liveTranslation.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = "Translation",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = uiState.liveTranslation,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                TextButton(
                                    onClick = {
                                        val saved = viewModel.saveOffScriptPhrase(libraryStore)
                                        android.widget.Toast.makeText(
                                            context,
                                            if (saved) "Saved to your phrase library" else "Already saved",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                ) {
                                    Text(
                                        text = "＋ Save to library",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    } else if (uiState.isOffScript) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (uiState.isLoadingModel) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp),
                                    color = MaterialTheme.colorScheme.tertiary,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                                Text(
                                    text = "Loading translation model (first time)…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            } else {
                                Text(
                                    text = "Translating on-device…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }

                    // Gemini Live coach panel (Speaking + Live ON + Key)
                    if (showCoachPanel) {
                        if (uiState.isStreaming || uiState.isLiveVoiceActive) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                        if (uiState.liveTranscript.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "Heard: ${uiState.liveTranscript}",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (uiState.liveError != null) {
                            Text(
                                text = uiState.liveError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = uiState.liveCoachText.ifBlank {
                                "Tap \"Start speaking\" to stream a colloquial Spanish translation and idiomatic tip from Gemini."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (uiState.liveCoachText.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }

            // Primary action button: "Read aloud" / "Start speaking"
            Button(
                onClick = {
                    val isActive =
                        uiState.isStreaming || uiState.isLiveVoiceActive || uiState.isTinyListening
                    val needsTinyPermission = !isActive && !isLiveSpeakingActive &&
                        TinyAsrBridge.isNativeLoaded && !audioRecorder.hasRecordPermission()
                    if (needsTinyPermission) {
                        mainMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        viewModel.startOrStopStreaming(
                            apiKey = store.geminiApiKey,
                            recorder = audioRecorder,
                            context = context,
                            offlineTranslator = offlineTranslator
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (uiState.isStreaming || uiState.isLiveVoiceActive || uiState.isTinyListening) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            ) {
                val buttonText = when {
                    uiState.isTinyListening -> "Listening… tap to stop"
                    uiState.isStreaming || uiState.isLiveVoiceActive -> "Stop"
                    isLiveSpeakingActive && uiState.liveCoachComplete -> "Coach again • ${mode.actionButtonLabel}"
                    isLiveSpeakingActive -> "${mode.actionButtonLabel} (Live)"
                    uiState.isComplete -> "Replay • ${mode.actionButtonLabel}"
                    else -> mode.actionButtonLabel
                }
                Text(
                    text = buttonText,
                    style = MaterialTheme.typography.titleMedium
                )
            }

            // Optional real-time WebSocket + Mic button in Live Speaking mode
            if (isLiveSpeakingActive) {
                OutlinedButton(
                    onClick = {
                        if (uiState.isLiveVoiceActive) {
                            viewModel.stopLiveVoice(audioRecorder)
                        } else if (audioRecorder.hasRecordPermission()) {
                            viewModel.toggleLiveVoice(
                                context = context,
                                apiKey = store.geminiApiKey,
                                recorder = audioRecorder
                            )
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = if (uiState.isLiveVoiceActive) {
                            "Stop Live Voice (WebSocket)"
                        } else {
                            "Live Voice Mic (Gemini Live WS)"
                        }
                    )
                }
            }

            // Sentence navigation controls
            Text(
                text = "Lesson ${uiState.lessonNumber} · Phrase ${uiState.sentenceIndex + 1} of ${uiState.sentences.size}",
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            OutlinedButton(
                onClick = {
                    viewModel.startNewLesson(audioRecorder)
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(text = "🎲 New lesson")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.previousSentence(audioRecorder) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(text = "← Previous")
                }
                OutlinedButton(
                    onClick = { viewModel.nextSentence(audioRecorder) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(text = "Next →")
                }
            }

            // Extra clearance above the Flip FAB
            Spacer(modifier = Modifier.height(72.dp))
        }
    }

    if (showApiKeyDialog) {
        ApiKeyDialog(
            initialKey = store.geminiApiKey.orEmpty(),
            onDismiss = { showApiKeyDialog = false },
            onSave = { newKey ->
                store.geminiApiKey = newKey
                hasApiKey = store.hasApiKey()
                showApiKeyDialog = false
            }
        )
    }
}

@Composable
private fun InterlinearStrip(
    sourceWords: List<String>,
    targetWords: List<String>,
    sourceRevealed: Int,
    targetRevealed: Int,
    listening: Boolean
) {
    val scrollState = rememberScrollState()
    val activeIndex = if (listening) (sourceRevealed - 1).coerceIn(0, sourceWords.size - 1) else -1

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val viewportW = constraints.maxWidth.toFloat()
        var activeX by remember { mutableStateOf(0f) }
        var activeW by remember { mutableStateOf(0f) }

        LaunchedEffect(activeIndex, activeX, activeW) {
            if (activeIndex >= 0 && activeW > 0f) {
                val target = (activeX - viewportW / 2f + activeW / 2f)
                    .coerceIn(0f, scrollState.maxValue.toFloat())
                scrollState.animateScrollTo(target.toInt())
            }
        }

        Column(modifier = Modifier.horizontalScroll(scrollState)) {
            Row(verticalAlignment = Alignment.Bottom) {
                sourceWords.forEachIndexed { i, w ->
                    Box(
                        modifier = if (i == activeIndex) {
                            Modifier.onGloballyPositioned { c ->
                                activeX = c.positionInParent().x
                                activeW = c.size.width.toFloat()
                            }
                        } else Modifier
                    ) {
                        WordPill(
                            word = w,
                            read = i < sourceRevealed,
                            active = i == activeIndex,
                            emphasize = true
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.Top) {
                targetWords.forEachIndexed { i, w ->
                    WordPill(
                        word = w,
                        read = i < targetRevealed,
                        active = false,
                        emphasize = false
                    )
                }
            }
        }
    }
}

@Composable
private fun WordPill(
    word: String,
    read: Boolean,
    active: Boolean,
    emphasize: Boolean
) {
    val ink = if (read) Color(0xFF181C18) else Color(0xFF9AA0A6)
    Text(
        text = word,
        style = if (emphasize) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
        color = ink,
        fontWeight = if (read) FontWeight.SemiBold else FontWeight.Normal,
        textDecoration = if (active) TextDecoration.Underline else TextDecoration.None,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
    )
}

/** Live TinyASR transcript: matched words in ink, off-script words flagged in accent color. */
@Composable
private fun LiveEcho(transcript: String, scriptWords: List<String>) {
    val script = scriptWords.map { tokenizeWord(it) }.toSet()
    val tokens = transcript.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "You said:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold
        )
        tokens.forEach { t ->
            val matched = script.contains(tokenizeWord(t))
            Text(
                text = t,
                style = MaterialTheme.typography.bodyLarge,
                color = if (matched) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.tertiary,
                fontWeight = if (matched) FontWeight.Normal else FontWeight.SemiBold
            )
        }
    }
}

private fun tokenizeWord(word: String): String {
    val normalized = java.text.Normalizer.normalize(word.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
    return normalized.filter { it.isLetterOrDigit() }
}

@Composable
private fun ModeHeader(
    mode: PracticeMode,
    sentenceNumber: Int,
    totalSentences: Int
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = mode.title,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
            Text(
                text = mode.directionLabel,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Text(
            text = "$sentenceNumber / $totalSentences",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun WordChip(
    word: String,
    isRevealed: Boolean,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val mutedContainer = Color(0xFFECEFF1)
    val mutedText = Color(0xFF8C949E)

    val targetContainerColor = when {
        isActive -> MaterialTheme.colorScheme.primary
        isRevealed -> MaterialTheme.colorScheme.primaryContainer
        else -> mutedContainer
    }
    val targetContentColor = when {
        isActive -> MaterialTheme.colorScheme.onPrimary
        isRevealed -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> mutedText
    }
    val targetScale = when {
        isActive -> 1.07f
        isRevealed -> 1.02f
        else -> 0.97f
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 220),
        label = "wordChipContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(durationMillis = 220),
        label = "wordChipContent"
    )
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "wordChipScale"
    )

    Surface(
        modifier = modifier.scale(scale),
        shape = RoundedCornerShape(12.dp),
        color = containerColor
    ) {
        Text(
            text = word,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isRevealed) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor
        )
    }
}

@Composable
private fun ApiKeyDialog(
    initialKey: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var keyText by remember(initialKey) { mutableStateOf(initialKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Gemini API Key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Paste your Gemini API key to enable Live coaching and WebSocket voice. Leave blank to stay in offline demo mode (stored locally in bilingo.prefs).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = keyText,
                    onValueChange = { keyText = it },
                    label = { Text("API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(keyText) }) {
                Text("Save")
            }
        },
        dismissButton = {
            Row {
                if (initialKey.isNotEmpty()) {
                    TextButton(onClick = { onSave("") }) {
                        Text("Clear")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}
