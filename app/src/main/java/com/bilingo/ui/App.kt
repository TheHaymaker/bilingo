package com.bilingo.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bilingo.speech.Pronouncer
import com.bilingo.speech.SpanishPhonetics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bilingo.engine.PracticeMode
import com.bilingo.engine.SentencePair

// Ink colors: unread words are grey, spoken words turn full black.
private val Ink = Color(0xFF181C18)
private val Unread = Color(0xFF8E958F)
private val OffScript = Color(0xFFA84300)
private val Recording = Color(0xFFB3261E)

@Composable
fun App(vm: PracticeViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var screen by rememberSaveable { mutableStateOf("practice") }
    var showSettings by remember { mutableStateOf(false) }
    var pronounceTarget by remember { mutableStateOf<PronounceTarget?>(null) }
    var showVoiceHelp by remember { mutableStateOf(false) }
    val gloss by vm.gloss.collectAsState()
    val voice by vm.voiceStatus.collectAsState()
    val speak: (String, Boolean) -> Unit = { text, slow ->
        when (voice) {
            Pronouncer.Status.READY -> vm.pronounce(text, slow)
            Pronouncer.Status.STARTING -> Unit
            else -> showVoiceHelp = true
        }
    }
    val words = WordActions(
        gloss = gloss,
        onTap = vm::showGloss,
        onDismiss = vm::dismissGloss,
        onSpeak = speak,
        onHowToSay = { word, sentence ->
            vm.dismissGloss()
            if (SpanishPhonetics.clean(word).isNotEmpty()) pronounceTarget = PronounceTarget(word, sentence)
        }
    )

    if (screen == "library") {
        BackHandler { screen = "practice" }
        LibraryScreen(
            library = state.library,
            onBack = { screen = "practice" },
            onPracticeAll = { vm.practiceLibrary(); screen = "practice" },
            onPractice = { vm.practicePhrase(it); screen = "practice" },
            onDelete = vm::deletePhrase,
            onSpeak = { speak(it, false) },
            words = words
        )
    } else {
        PracticeScreen(
            state = state,
            vm = vm,
            onOpenLibrary = { screen = "library" },
            onOpenSettings = { showSettings = true },
            words = words
        )
    }

    if (showVoiceHelp) {
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { showVoiceHelp = false },
            title = { Text("Spanish voice needed") },
            text = {
                Text(
                    if (voice == Pronouncer.Status.MISSING_VOICE)
                        "To hear sentences, your phone needs a Spanish text-to-speech voice. It's a free one-time download and then works offline."
                    else "No text-to-speech engine was found. Install or enable \"Speech Services by Google\" to hear sentences."
                )
            },
            confirmButton = {
                TextButton(onClick = { showVoiceHelp = false; vm.installVoice(context) }) { Text("Get a voice") }
            },
            dismissButton = { TextButton(onClick = { showVoiceHelp = false }) { Text("Not now") } }
        )
    }

    pronounceTarget?.let { target ->
        PronunciationSheet(target = target, vm = vm, onDismiss = { pronounceTarget = null })
    }

    if (showSettings) {
        SettingsDialog(
            initialKey = vm.apiKey(),
            onDismiss = { showSettings = false },
            onSave = { vm.setApiKey(it); showSettings = false }
        )
    }
}

// ====================================================================== practice

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PracticeScreen(
    state: PracticeUiState,
    vm: PracticeViewModel,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
    words: WordActions
) {
    val context = LocalContext.current
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.toggleMic()
    }
    val onMic: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (state.isActive || granted || !vm.asrAvailable) vm.toggleMic()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Bilingo", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                actions = {
                    IconButton(onClick = onOpenLibrary) {
                        BadgedBox(badge = {
                            if (state.library.isNotEmpty()) Badge { Text("${state.library.size}") }
                        }) {
                            Icon(Icons.Filled.Bookmarks, contentDescription = "My phrases")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            ControlBar(
                state = state,
                onPrevious = vm::previous,
                onMic = onMic,
                onNext = vm::next
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ModeSelector(mode = state.mode, onSelect = vm::setMode)
            LessonHeader(state = state, onNewLesson = vm::newLesson)
            PromptCard(state = state, words = words)
            FeedbackCard(
                state = state,
                onSave = { vm.saveTranslation() },
                onPracticeIt = vm::practiceTranslation,
                words = words
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSelector(mode: PracticeMode, onSelect: (PracticeMode) -> Unit) {
    val options = listOf(PracticeMode.READING to "Read Spanish", PracticeMode.SPEAKING to "Speak English")
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (m, label) ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onSelect(m) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size)
            ) { Text(label) }
        }
    }
}

@Composable
private fun LessonHeader(state: PracticeUiState, onNewLesson: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Lesson ${state.lessonNumber} · ${state.index + 1} of ${state.lesson.size}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(state.lesson.size) { i ->
                    Box(
                        modifier = Modifier
                            .size(if (i == state.index) 18.dp else 7.dp, 7.dp)
                            .background(
                                color = if (i <= state.index) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                    )
                }
            }
        }
        TextButton(onClick = onNewLesson) {
            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("New lesson")
        }
    }
}

/** The one thing to say, big; its meaning small and muted underneath. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptCard(state: PracticeUiState, words: WordActions) {
    val reading = state.mode == PracticeMode.READING
    val canTap = !state.isActive
    val hintColor = MaterialTheme.colorScheme.outline
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (reading) "READ THIS ALOUD · ESPAÑOL" else "SAY THIS · ENGLISH",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (reading) SentenceSpeaker(text = state.prompt, enabled = canTap, onSpeak = words.onSpeak)
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                state.promptWords.forEachIndexed { i, word ->
                    // Color-only transitions: widths never change, so lines never reflow.
                    val color by animateColorAsState(
                        targetValue = when {
                            i < state.matchedCount -> Ink
                            state.phase == Phase.LISTENING && i == state.matchedCount -> MaterialTheme.colorScheme.primary
                            else -> Unread
                        },
                        animationSpec = tween(180),
                        label = "word$i"
                    )
                    val key = "prompt:$i"
                    Box {
                        Text(
                            text = word,
                            style = MaterialTheme.typography.headlineMedium,
                            color = color,
                            modifier = Modifier.tappableWord(
                                enabled = canTap,
                                hint = hintColor,
                                selected = words.gloss?.key == key
                            ) { words.onTap(key, word, state.prompt, reading) }
                        )
                        words.gloss?.takeIf { it.key == key }?.let { GlossPopup(it, words) }
                    }
                }
            }
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (reading) "MEANING" else "IN SPANISH",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (!reading) SentenceSpeaker(text = state.meaning, enabled = canTap, onSpeak = words.onSpeak)
            }
            Spacer(Modifier.height(4.dp))
            if (reading) {
                Text(
                    text = state.meaning,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                TappableWords(
                    text = state.meaning,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = canTap,
                    keyPrefix = "meaning",
                    fromSpanish = true,
                    words = words
                )
            }
            if (canTap) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = hintColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Tap a word for its meaning",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** What you actually said, and (if you went off script) what it means. Fixed slot, no jumps. */
@Composable
private fun FeedbackCard(
    state: PracticeUiState,
    onSave: () -> Unit,
    onPracticeIt: () -> Unit,
    words: WordActions
) {
    val reading = state.mode == PracticeMode.READING
    val total = state.promptWords.size
    val status = when (state.phase) {
        Phase.IDLE -> if (reading) "Tap the mic and read the sentence." else "Tap the mic and say it — or say anything."
        Phase.PREPARING -> "Starting the mic…"
        Phase.LISTENING -> if (state.offScript) "Off script — translating what you say" else "Listening · ${state.matchedCount} of $total words"
        Phase.DONE -> when {
            state.isPerfect -> "Perfect — all $total words!"
            state.offScript -> "Here's what you said"
            state.heard.isBlank() -> "Didn't catch that. Tap the mic to try again."
            else -> "${state.matchedCount} of $total words — tap the mic to try again"
        }
    }
    val statusColor = when {
        state.isPerfect -> MaterialTheme.colorScheme.primary
        state.phase == Phase.LISTENING -> Recording
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp)
                .animateContentSize(animationSpec = tween(200))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = status, style = MaterialTheme.typography.labelLarge, color = statusColor)

            if (state.heard.isNotBlank()) {
                Text(
                    text = "YOU SAID",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val target = state.promptWords.map(PracticeViewModel::normalizeWord).toSet()
                Text(
                    text = buildAnnotatedString {
                        state.heard.trim().split(Regex("\\s+")).forEachIndexed { i, token ->
                            if (i > 0) append(' ')
                            val matched = PracticeViewModel.normalizeWord(token) in target
                            withStyle(SpanStyle(color = if (matched) Ink else OffScript)) { append(token) }
                        }
                    },
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            if (state.offScript) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (reading) "THAT MEANS" else "IN SPANISH",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.isTranslating) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (!reading && state.translation.isNotBlank()) {
                        SentenceSpeaker(text = state.translation, enabled = !state.isActive, onSpeak = words.onSpeak)
                    }
                }
                // The previous translation stays until the next one is ready: no blanking.
                if (!reading && state.translation.isNotBlank()) {
                    // Spanish translation of what you said: tap a word to hear it.
                    TappableWords(
                        text = state.translation,
                        style = MaterialTheme.typography.titleLarge,
                        color = Ink,
                        enabled = !state.isActive,
                        keyPrefix = "translation",
                        fromSpanish = true,
                        words = words
                    )
                } else {
                    Text(
                        text = state.translation.ifBlank {
                            if (state.translatorWarming) "Getting the translator ready…" else "Translating…"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = if (state.translation.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else Ink
                    )
                }
                if (state.translation.isNotBlank() && state.phase == Phase.DONE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onSave, enabled = !state.savedThisAttempt) {
                            Icon(
                                if (state.savedThisAttempt) Icons.Filled.Check else Icons.Filled.BookmarkAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.savedThisAttempt) "Saved" else "Save phrase")
                        }
                        if (!reading) {
                            FilledTonalButton(onClick = onPracticeIt) {
                                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Practice it")
                            }
                        }
                    }
                }
            }

            state.error?.let {
                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Pinned controls: they never move, whatever happens above. */
@Composable
private fun ControlBar(
    state: PracticeUiState,
    onPrevious: () -> Unit,
    onMic: () -> Unit,
    onNext: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPrevious, enabled = state.index > 0, modifier = Modifier.size(56.dp)) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous", modifier = Modifier.size(32.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val bg by animateColorAsState(
                    targetValue = if (state.isActive) Recording else MaterialTheme.colorScheme.primary,
                    animationSpec = tween(200),
                    label = "micBg"
                )
                Surface(onClick = onMic, shape = CircleShape, color = bg, modifier = Modifier.size(72.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.phase == Phase.PREPARING) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                        } else {
                            Icon(
                                if (state.isActive) Icons.Filled.Stop else Icons.Filled.Mic,
                                contentDescription = if (state.isActive) "Stop" else "Start speaking",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        state.isActive -> "Tap to stop"
                        state.phase == Phase.DONE -> "Try again"
                        else -> "Tap to start"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next", modifier = Modifier.size(32.dp))
            }
        }
    }
}

// ====================================================================== library

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(
    library: List<SentencePair>,
    onBack: () -> Unit,
    onPracticeAll: () -> Unit,
    onPractice: (SentencePair) -> Unit,
    onDelete: (Int) -> Unit,
    onSpeak: (String) -> Unit,
    words: WordActions
) {
    var pendingDelete by remember { mutableStateOf<SentencePair?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("My phrases") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        if (library.isEmpty()) {
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Filled.Bookmarks,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text("No saved phrases yet", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "While practicing, say something of your own. When the translation appears, tap Save phrase. It shows up here and in future lessons.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        text = "${library.size} saved · mixed into every new lesson",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onPracticeAll, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Practice my phrases")
                    }
                    Spacer(Modifier.height(6.dp))
                }
                items(library.asReversed(), key = { it.id }) { phrase ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                TappableWords(
                                    text = phrase.spanish,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Ink,
                                    enabled = true,
                                    keyPrefix = "library:${phrase.id}",
                                    fromSpanish = true,
                                    words = words
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    phrase.english,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onSpeak(phrase.spanish) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Hear it", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { onPractice(phrase) }) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Practice", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { pendingDelete = phrase }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { phrase ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete phrase?") },
            text = { Text("\"${phrase.spanish}\" will be removed from your library.") },
            confirmButton = {
                TextButton(onClick = { onDelete(phrase.id); pendingDelete = null }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

// ====================================================================== settings

@Composable
private fun SettingsDialog(initialKey: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var key by remember(initialKey) { mutableStateOf(initialKey) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Speech recognition and translation run on your phone, with no internet needed. " +
                        "Optionally, add a Gemini API key for richer, more colloquial translations (needs internet).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Gemini API key (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(key) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (initialKey.isNotEmpty()) TextButton(onClick = { onSave("") }) { Text("Remove key") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

// ====================================================================== pronunciation

data class PronounceTarget(val word: String, val sentence: String)

/** Everything a tappable word needs: the open tooltip plus the actions it can trigger. */
class WordActions(
    val gloss: WordGloss?,
    val onTap: (key: String, word: String, sentence: String, fromSpanish: Boolean) -> Unit,
    val onDismiss: () -> Unit,
    val onSpeak: (text: String, slow: Boolean) -> Unit,
    val onHowToSay: (word: String, sentence: String) -> Unit
)

/** Tap target with a subtle dashed underline that says "you can tap me". */
@Composable
private fun Modifier.tappableWord(enabled: Boolean, hint: Color, selected: Boolean = false, onTap: () -> Unit): Modifier {
    if (!enabled) return this
    val highlight = MaterialTheme.colorScheme.primaryContainer
    return this
        .clip(RoundedCornerShape(6.dp))
        .then(if (selected) Modifier.background(highlight) else Modifier)
        .clickable(onClick = onTap)
        .drawBehind {
            val y = size.height - 2.dp.toPx()
            drawLine(
                color = hint.copy(alpha = 0.7f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
            )
        }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TappableWords(
    text: String,
    style: TextStyle,
    color: Color,
    enabled: Boolean,
    keyPrefix: String,
    fromSpanish: Boolean,
    words: WordActions
) {
    val hint = MaterialTheme.colorScheme.outline
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEachIndexed { i, word ->
            val key = "$keyPrefix:$i"
            Box {
                Text(
                    text = word,
                    style = style,
                    color = color,
                    modifier = Modifier.tappableWord(enabled = enabled, hint = hint, selected = words.gloss?.key == key) {
                        words.onTap(key, word, text, fromSpanish)
                    }
                )
                words.gloss?.takeIf { it.key == key }?.let { GlossPopup(it, words) }
            }
        }
    }
}

/** Speaker + slow speaker for a whole Spanish sentence (Duolingo-style). */
@Composable
private fun SentenceSpeaker(text: String, enabled: Boolean, onSpeak: (String, Boolean) -> Unit) {
    Row {
        IconButton(onClick = { onSpeak(text, false) }, enabled = enabled && text.isNotBlank(), modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = "Hear the sentence",
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            )
        }
        IconButton(onClick = { onSpeak(text, true) }, enabled = enabled && text.isNotBlank(), modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Filled.Speed,
                contentDescription = "Hear it slowly",
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            )
        }
    }
}

/** Places the tooltip centered above the word (below it if there's no room), inside the screen. */
private class AboveAnchorPositionProvider(private val gap: Int, private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(margin, maxX)
        val above = anchorBounds.top - popupContentSize.height - gap
        val y = if (above >= margin) above else anchorBounds.bottom + gap
        return IntOffset(x, y)
    }
}

@Composable
private fun GlossPopup(gloss: WordGloss, words: WordActions) {
    val density = LocalDensity.current
    val provider = remember(density) {
        with(density) { AboveAnchorPositionProvider(gap = 6.dp.roundToPx(), margin = 12.dp.roundToPx()) }
    }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = words.onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.widthIn(min = 160.dp, max = 300.dp)
        ) {
            Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 4.dp)) {
                val spanish = gloss.spanish
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = gloss.word,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Ink,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (spanish.isNotBlank() && !gloss.loading) {
                        IconButton(onClick = { words.onSpeak(spanish, false) }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Hear $spanish",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Spacer(Modifier.size(36.dp))
                    }
                }
                if (gloss.loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp, bottom = 6.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Looking it up…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Text(
                        text = gloss.meaning,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Ink,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                gloss.note?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                val sayable = !gloss.loading && spanish.isNotBlank() && !spanish.contains(' ') &&
                    SpanishPhonetics.clean(spanish).isNotEmpty()
                if (sayable) {
                    TextButton(
                        onClick = { words.onHowToSay(spanish, if (gloss.fromSpanish) gloss.sentence else spanish) },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                    ) {
                        Text("How to say it")
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                } else {
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PronunciationSheet(target: PronounceTarget, vm: PracticeViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val voice by vm.voiceStatus.collectAsState()
    val guide = remember(target.word) { vm.pronunciationGuide(target.word) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Say the word as soon as the sheet opens (and again once a voice becomes ready).
    LaunchedEffect(target.word, voice) {
        if (voice == Pronouncer.Status.READY) vm.pronounce(guide.word)
    }
    // Coming back from the voice-download screen: re-check for a Spanish voice.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshVoice()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ModalBottomSheet(
        onDismissRequest = { vm.stopPronouncing(); onDismiss() },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(text = guide.word, style = MaterialTheme.typography.displaySmall, color = Ink)

            // Syllables, stressed one emphasized: gus · ta · RÍ · a
            FlowRow(verticalArrangement = Arrangement.Center) {
                guide.syllables.forEachIndexed { i, syl ->
                    if (i > 0) Text(
                        text = "  ·  ",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.outline
                    )
                    val stressed = i == guide.stressIndex && guide.syllables.size > 1
                    Text(
                        text = if (stressed) syl.uppercase() else syl,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = if (stressed) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = if (stressed) MaterialTheme.colorScheme.primary else Ink
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "SOUNDS LIKE",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(text = guide.soundsLike, style = MaterialTheme.typography.titleMedium, color = Ink)
            }

            when (voice) {
                Pronouncer.Status.READY -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = { vm.pronounce(guide.word) }) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hear it")
                        }
                        FilledTonalButton(onClick = { vm.pronounce(guide.word, slow = true) }) {
                            Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Slowly")
                        }
                        if (guide.syllables.size > 1) {
                            FilledTonalButton(onClick = { vm.pronounceSyllables(guide.syllables) }) {
                                Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("By syllable")
                            }
                        }
                    }
                    if (target.sentence.trim() != guide.word) {
                        TextButton(onClick = { vm.pronounce(target.sentence) }) {
                            Text("Hear the whole sentence")
                        }
                    }
                }
                Pronouncer.Status.STARTING -> Text(
                    text = "Loading the Spanish voice…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Pronouncer.Status.MISSING_VOICE, Pronouncer.Status.UNAVAILABLE -> {
                    Text(
                        text = if (voice == Pronouncer.Status.MISSING_VOICE)
                            "Your phone needs a Spanish voice to play audio. It's a free one-time download and then works offline."
                        else "No text-to-speech engine found. Install or enable \"Speech Services by Google\" to hear words.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(onClick = { vm.installVoice(context) }) {
                        Text("Get a Spanish voice")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            Text(
                text = "HOW TO SAY IT",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            guide.tips.forEach { tip ->
                Row {
                    Text("•  ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text(tip, style = MaterialTheme.typography.bodyMedium, color = Ink)
                }
            }
            Text(
                text = "\"Sounds like\" is an approximation for English speakers (Latin American accent). The voice is the real reference.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
