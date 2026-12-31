package com.bilingo.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bilingo.ai.GeminiClient
import com.bilingo.audio.AudioRecorder
import com.bilingo.data.BilingoStore
import com.bilingo.data.Glossary
import com.bilingo.data.LibraryStore
import com.bilingo.engine.PracticeMode
import com.bilingo.engine.SentencePair
import com.bilingo.engine.StreamingEngine
import com.bilingo.jni.TinyAsrBridge
import com.bilingo.mt.OfflineTranslator
import com.bilingo.speech.Pronouncer
import com.bilingo.speech.SpanishPhonetics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The word tooltip: what you tapped and what it means. */
data class WordGloss(
    /** Identifies the exact word on screen the tooltip is anchored to. */
    val key: String,
    val word: String,
    val sentence: String,
    val fromSpanish: Boolean,
    val meaning: String = "",
    val note: String? = null,
    val loading: Boolean = false
) {
    /** The Spanish side of this word: what plays aloud and what "How to say it" explains. */
    val spanish: String get() = if (fromSpanish) word else Glossary.firstOption(meaning)
}

/** Where the current attempt is in its short feedback loop. */
enum class Phase { IDLE, PREPARING, LISTENING, DONE }

data class PracticeUiState(
    val mode: PracticeMode = PracticeMode.READING,
    val lesson: List<SentencePair> = emptyList(),
    val index: Int = 0,
    val lessonNumber: Int = 1,
    val library: List<SentencePair> = emptyList(),
    val phase: Phase = Phase.IDLE,
    /** How many words of the prompt have been spoken correctly, in order. */
    val matchedCount: Int = 0,
    /** What TinyASR actually heard during this attempt. */
    val heard: String = "",
    /** True once the speaker clearly diverged from the prompt (sticky for the attempt). */
    val offScript: Boolean = false,
    /** Translation of what was actually said (only when off-script). */
    val translation: String = "",
    val translatedFrom: String = "",
    val isTranslating: Boolean = false,
    val translatorWarming: Boolean = false,
    val savedThisAttempt: Boolean = false,
    val error: String? = null,
    val hasApiKey: Boolean = false
) {
    val current: SentencePair? get() = lesson.getOrNull(index)
    val prompt: String get() = current?.primaryText(mode).orEmpty()
    val meaning: String get() = current?.secondaryText(mode).orEmpty()
    val promptWords: List<String> get() = prompt.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val isActive: Boolean get() = phase == Phase.PREPARING || phase == Phase.LISTENING
    val isPerfect: Boolean get() = phase == Phase.DONE && !offScript && promptWords.isNotEmpty() &&
        matchedCount >= promptWords.size
}

class PracticeViewModel(app: Application) : AndroidViewModel(app) {

    private val engine = StreamingEngine()
    private val gemini = GeminiClient()
    private val settings = BilingoStore(app)
    private val libraryStore = LibraryStore(app)
    private val recorder = AudioRecorder(app)
    private val translator = OfflineTranslator(app)
    private val pronouncer = Pronouncer(app)

    /** Spanish text-to-speech readiness, for the pronunciation sheet. */
    val voiceStatus: StateFlow<Pronouncer.Status> = pronouncer.status

    private val _gloss = MutableStateFlow<WordGloss?>(null)
    val gloss: StateFlow<WordGloss?> = _gloss.asStateFlow()
    private var glossJob: Job? = null
    private val glossCache = HashMap<String, String>()

    private val _state = MutableStateFlow(PracticeUiState())
    val state: StateFlow<PracticeUiState> = _state.asStateFlow()

    // TinyASR handles are touched from the mic thread and the main thread: guard them.
    private val asrLock = Any()
    private var asrModels = 0L
    private var asrSession = 0L
    private val committed = StringBuilder()

    private var attemptJob: Job? = null
    private var translateJob: Job? = null
    private var autoFinishJob: Job? = null
    private var lastRequestedSource = ""

    init {
        val saved = libraryStore.load()
        _state.update { it.copy(library = saved, hasApiKey = settings.hasApiKey()) }
        rollLesson(fromLibraryOnly = false)
        warmTranslator()
        // Load the speech model in the background so the first mic tap starts fast.
        viewModelScope.launch(Dispatchers.IO) { ensureAsrModels() }
    }

    val asrAvailable: Boolean get() = TinyAsrBridge.isNativeLoaded

    // ------------------------------------------------------------------ navigation

    fun setMode(mode: PracticeMode) {
        if (mode == _state.value.mode) return
        cancelAttempt()
        _state.update { it.copy(mode = mode) }
        warmTranslator()
    }

    fun next() {
        cancelAttempt()
        val s = _state.value
        if (s.index + 1 >= s.lesson.size) rollLesson(fromLibraryOnly = false)
        else _state.update { it.copy(index = it.index + 1) }
    }

    fun previous() {
        cancelAttempt()
        _state.update { if (it.index > 0) it.copy(index = it.index - 1) else it }
    }

    fun newLesson() {
        cancelAttempt()
        rollLesson(fromLibraryOnly = false)
    }

    fun practiceLibrary() {
        cancelAttempt()
        rollLesson(fromLibraryOnly = true)
    }

    /** Jump straight into practicing one phrase (read it aloud in Spanish). */
    fun practicePhrase(pair: SentencePair) {
        cancelAttempt()
        val rest = (engine.sentences + _state.value.library)
            .filterNot { it.spanish == pair.spanish && it.english == pair.english }
            .shuffled()
            .take(LESSON_SIZE - 1)
        _state.update {
            it.copy(
                mode = PracticeMode.READING,
                lesson = listOf(pair) + rest,
                index = 0,
                lessonNumber = it.lessonNumber + 1
            )
        }
        warmTranslator()
    }

    private fun rollLesson(fromLibraryOnly: Boolean) {
        val library = _state.value.library
        val pool = if (fromLibraryOnly && library.isNotEmpty()) library else engine.sentences + library
        val lesson = pool.shuffled().take(LESSON_SIZE)
        _state.update {
            it.copy(
                lesson = lesson,
                index = 0,
                lessonNumber = if (it.lesson.isEmpty()) 1 else it.lessonNumber + 1
            )
        }
    }

    // ------------------------------------------------------------------ library

    /** Save "what I said" + its translation as a new practice phrase. */
    fun saveTranslation(): Boolean {
        val s = _state.value
        val source = s.translatedFrom.ifBlank { s.heard }.trim()
        val translation = s.translation.trim()
        if (source.isEmpty() || translation.isEmpty()) return false
        val (spanish, english) = if (s.mode == PracticeMode.READING) source to translation else translation to source
        val before = s.library.size
        val updated = libraryStore.add(spanish, english)
        _state.update { it.copy(library = updated, savedThisAttempt = true) }
        return updated.size > before
    }

    /** Save the translation and immediately practice saying it in Spanish. */
    fun practiceTranslation() {
        val s = _state.value
        val source = s.translatedFrom.ifBlank { s.heard }.trim()
        val translation = s.translation.trim()
        if (source.isEmpty() || translation.isEmpty()) return
        val (spanish, english) = if (s.mode == PracticeMode.READING) source to translation else translation to source
        val updated = libraryStore.add(spanish, english)
        _state.update { it.copy(library = updated) }
        val pair = updated.lastOrNull { it.spanish == spanish && it.english == english }
            ?: SentencePair(id = -1, spanish = spanish, english = english)
        practicePhrase(pair)
    }

    fun deletePhrase(id: Int) {
        val updated = libraryStore.remove(id)
        _state.update { it.copy(library = updated) }
    }

    // ------------------------------------------------------------------ settings

    fun apiKey(): String = settings.geminiApiKey.orEmpty()

    fun setApiKey(key: String) {
        settings.geminiApiKey = key
        _state.update { it.copy(hasApiKey = settings.hasApiKey()) }
    }

    // ------------------------------------------------------------------ pronunciation

    fun pronunciationGuide(word: String): SpanishPhonetics.Guide = SpanishPhonetics.guide(word)

    fun pronounce(text: String, slow: Boolean = false) {
        if (_state.value.isActive) return // never play audio into the open mic
        pronouncer.speak(text, if (slow) 0.45f else 0.9f)
    }

    fun pronounceSyllables(syllables: List<String>) {
        if (_state.value.isActive) return
        pronouncer.speakSyllables(syllables)
    }

    fun stopPronouncing() = pronouncer.stop()

    // ------------------------------------------------------------------ word tooltip

    /** Tap a word: show its meaning (curated glossary → cache → on-device translator). */
    fun showGloss(key: String, rawWord: String, sentence: String, fromSpanish: Boolean) {
        if (_state.value.isActive) return
        val word = rawWord.trim { !it.isLetterOrDigit() }
        if (word.isEmpty()) return
        if (_gloss.value?.key == key) { dismissGloss(); return }
        glossJob?.cancel()
        if (fromSpanish) pronouncer.speak(word)

        val curated = if (fromSpanish) Glossary.spanish(word) else Glossary.english(word)
        val cacheKey = (if (fromSpanish) "es:" else "en:") + Glossary.key(word)
        val base = WordGloss(key = key, word = word, sentence = sentence, fromSpanish = fromSpanish)
        when {
            curated != null -> _gloss.value = base.copy(meaning = curated.meaning, note = curated.note)
            glossCache[cacheKey] != null -> _gloss.value = base.copy(meaning = glossCache.getValue(cacheKey))
            !translator.isReady -> _gloss.value = base.copy(meaning = "No translation available offline")
            else -> {
                _gloss.value = base.copy(loading = true)
                val dir = if (fromSpanish) OfflineTranslator.Direction.ES_TO_EN else OfflineTranslator.Direction.EN_TO_ES
                glossJob = viewModelScope.launch {
                    val result = runCatching { translator.translate(word, dir) }.getOrDefault("")
                        .trim().trimEnd('.', '!', '?')
                    if (result.isNotBlank()) glossCache[cacheKey] = result
                    _gloss.update { g ->
                        if (g?.key != key) g
                        else g.copy(loading = false, meaning = result.ifBlank { "Couldn't find a translation" })
                    }
                }
            }
        }
    }

    fun dismissGloss() {
        glossJob?.cancel()
        _gloss.value = null
    }

    fun refreshVoice() = pronouncer.refresh()

    fun installVoice(context: android.content.Context) = pronouncer.openVoiceInstaller(context)

    // ------------------------------------------------------------------ the attempt loop

    fun toggleMic() {
        pronouncer.stop()
        dismissGloss()
        if (_state.value.isActive) finishAttempt() else startAttempt()
    }

    private fun resetAttempt(phase: Phase) {
        autoFinishJob?.cancel()
        autoFinishJob = null
        translateJob?.cancel()
        lastRequestedSource = ""
        synchronized(asrLock) { committed.clear() }
        _state.update {
            it.copy(
                phase = phase,
                matchedCount = 0,
                heard = "",
                offScript = false,
                translation = "",
                translatedFrom = "",
                isTranslating = false,
                savedThisAttempt = false,
                error = null
            )
        }
    }

    private fun startAttempt() {
        resetAttempt(Phase.PREPARING)
        if (!asrAvailable) {
            startDemoAttempt()
            return
        }
        val mode = _state.value.mode
        attemptJob = viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                ensureAsrModels()
                synchronized(asrLock) {
                    if (asrModels == 0L) return@synchronized false
                    if (asrSession != 0L) runCatching { TinyAsrBridge.nativeSessionFree(asrSession) }
                    // READING: you read Spanish aloud. SPEAKING: you speak English.
                    asrSession = TinyAsrBridge.nativeNewSession(asrModels, if (mode == PracticeMode.READING) "es" else "en")
                    asrSession != 0L
                }
            }
            if (!ok) {
                _state.update { it.copy(phase = Phase.IDLE, error = "Speech recognizer failed to start.") }
                return@launch
            }
            val started = recorder.start(viewModelScope) { pcm, _ -> onPcm(pcm) }
            _state.update {
                if (started) it.copy(phase = Phase.LISTENING)
                else it.copy(phase = Phase.IDLE, error = "Microphone unavailable.")
            }
        }
    }

    /** Runs on the mic thread for every 100 ms of audio. */
    private fun onPcm(pcm: ByteArray) {
        val text = synchronized(asrLock) {
            val session = asrSession
            if (session == 0L || asrModels == 0L) return
            val events = TinyAsrBridge.nativePush(asrModels, session, pcm)
            val (newlyCommitted, partial) = TinyAsrBridge.parseEventTranscript(events)
            if (newlyCommitted.isNotBlank()) {
                if (committed.isNotEmpty()) committed.append(' ')
                committed.append(newlyCommitted)
            }
            listOf(committed.toString(), partial).filter { it.isNotBlank() }.joinToString(" ")
        }
        if (text.isNotBlank() && text != _state.value.heard) onHeard(text, final = false)
    }

    private fun onHeard(text: String, final: Boolean) {
        val s = _state.value
        val spoken = tokenize(text)
        val target = s.promptWords.map(::normalizeWord)

        // Walk the prompt in order, allowing small skips (ASR misses a short word).
        var cursor = 0
        var matched = 0
        for (word in spoken) {
            val limit = minOf(cursor + 3, target.size)
            for (k in cursor until limit) {
                if (target[k] == word) {
                    cursor = k + 1
                    matched++
                    break
                }
            }
        }
        val unmatched = spoken.size - matched
        val divergent = unmatched >= 3 || (unmatched >= 2 && unmatched >= spoken.size * 0.4f)
        val offScript = s.offScript || divergent  // sticky: no flicker between partials

        _state.update {
            it.copy(
                heard = text,
                matchedCount = maxOf(it.matchedCount, cursor),
                offScript = offScript
            )
        }

        if (offScript) {
            scheduleTranslation(text, immediate = final)
        } else if (!final && cursor >= target.size && target.isNotEmpty() && autoFinishJob == null) {
            // Read the whole prompt: close the loop quickly.
            autoFinishJob = viewModelScope.launch {
                delay(AUTO_FINISH_MS)
                if (_state.value.phase == Phase.LISTENING) finishAttempt()
            }
        }
    }

    /** User (or auto-finish) ends the attempt: keep the result, finish the transcript. */
    private fun finishAttempt() {
        autoFinishJob?.cancel()
        autoFinishJob = null
        attemptJob?.cancel()
        recorder.stop()
        val finalText = synchronized(asrLock) {
            val session = asrSession
            asrSession = 0L
            if (session != 0L) {
                runCatching {
                    val (tail, _) = TinyAsrBridge.parseEventTranscript(TinyAsrBridge.nativeFinish(session))
                    if (tail.isNotBlank()) {
                        if (committed.isNotEmpty()) committed.append(' ')
                        committed.append(tail)
                    }
                }
                runCatching { TinyAsrBridge.nativeSessionFree(session) }
            }
            committed.toString().ifBlank { _state.value.heard }
        }
        _state.update { it.copy(phase = Phase.DONE) }
        if (finalText.isNotBlank()) onHeard(finalText, final = true)
    }

    /** Navigation / mode change: throw the attempt away. */
    private fun cancelAttempt() {
        dismissGloss()
        attemptJob?.cancel()
        recorder.stop()
        synchronized(asrLock) {
            val session = asrSession
            asrSession = 0L
            if (session != 0L) runCatching { TinyAsrBridge.nativeSessionFree(session) }
        }
        resetAttempt(Phase.IDLE)
    }

    private fun startDemoAttempt() {
        val words = _state.value.promptWords
        attemptJob = viewModelScope.launch {
            _state.update { it.copy(phase = Phase.LISTENING) }
            for (i in 1..words.size) {
                delay(350)
                _state.update { it.copy(matchedCount = i, heard = words.take(i).joinToString(" ")) }
            }
            _state.update { it.copy(phase = Phase.DONE) }
        }
    }

    private fun ensureAsrModels() {
        if (!asrAvailable) return
        synchronized(asrLock) {
            if (asrModels == 0L) asrModels = TinyAsrBridge.loadFromAssets(getApplication())
        }
    }

    // ------------------------------------------------------------------ translation

    private fun direction(mode: PracticeMode) =
        if (mode == PracticeMode.READING) OfflineTranslator.Direction.ES_TO_EN else OfflineTranslator.Direction.EN_TO_ES

    private fun warmTranslator() {
        if (!translator.isReady) return
        val dir = direction(_state.value.mode)
        viewModelScope.launch {
            _state.update { it.copy(translatorWarming = true) }
            translator.prepare(dir)
            _state.update { it.copy(translatorWarming = false) }
        }
    }

    /**
     * Debounced: partial transcripts arrive every ~100 ms; translating each one floods the CPU
     * (and fights the recognizer). Wait for a short pause unless this is the final transcript.
     * The previous translation stays on screen until the new one is ready (no flicker).
     */
    private fun scheduleTranslation(source: String, immediate: Boolean) {
        if (source == lastRequestedSource) return
        lastRequestedSource = source
        translateJob?.cancel()
        val mode = _state.value.mode
        translateJob = viewModelScope.launch {
            if (!immediate) delay(TRANSLATE_DEBOUNCE_MS)
            _state.update { it.copy(isTranslating = true) }
            try {
                val key = settings.geminiApiKey.orEmpty()
                val result = if (key.isNotBlank()) {
                    val target = if (mode == PracticeMode.READING) "English" else "natural, colloquial Spanish"
                    val buffer = StringBuilder()
                    gemini.streamCoach(
                        apiKey = key,
                        text = "Translate into $target. Output only the translation:\n$source",
                        onDelta = { delta -> buffer.append(delta) }
                    ).ifBlank { buffer.toString() }
                } else if (translator.isReady) {
                    translator.translate(source, direction(mode))
                } else ""
                if (result.isNotBlank()) {
                    _state.update { it.copy(translation = result.trim(), translatedFrom = source) }
                } else if (_state.value.translation.isBlank()) {
                    _state.update { it.copy(error = "Couldn't translate that.") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Translation failed.") }
            } finally {
                _state.update { it.copy(isTranslating = false) }
            }
        }
    }

    override fun onCleared() {
        cancelAttempt()
        pronouncer.shutdown()
        recorder.release()
        synchronized(asrLock) {
            if (asrModels != 0L) runCatching { TinyAsrBridge.nativeFree(asrModels) }
            asrModels = 0L
        }
        super.onCleared()
    }

    companion object {
        const val LESSON_SIZE = 8
        private const val TRANSLATE_DEBOUNCE_MS = 700L
        private const val AUTO_FINISH_MS = 700L

        fun normalizeWord(word: String): String =
            java.text.Normalizer.normalize(word.lowercase(), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .filter { it.isLetterOrDigit() }

        fun tokenize(text: String): List<String> =
            text.split(Regex("\\s+")).map(::normalizeWord).filter { it.isNotEmpty() }
    }
}
