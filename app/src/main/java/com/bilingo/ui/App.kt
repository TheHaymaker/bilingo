package com.bilingo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bilingo.data.BilingoStore
import com.bilingo.engine.PracticeMode
import com.bilingo.engine.SentencePair
import com.bilingo.engine.StreamingEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BilingoUiState(
    val mode: PracticeMode = PracticeMode.READING,
    val sentenceIndex: Int = 0,
    val sentences: List<SentencePair> = emptyList(),
    val revealedCount: Int = 0,
    val activeWordIndex: Int = -1,
    val isStreaming: Boolean = false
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
    private val engine: StreamingEngine
) : ViewModel() {

    constructor() : this(StreamingEngine())

    private val _uiState = MutableStateFlow(
        BilingoUiState(
            mode = PracticeMode.READING,
            sentenceIndex = 0,
            sentences = engine.sentences
        )
    )
    val uiState: StateFlow<BilingoUiState> = _uiState.asStateFlow()

    private var streamJob: Job? = null

    fun flipMode() {
        stopStreamingInternal()
        _uiState.update { state ->
            state.copy(
                mode = state.mode.flipped(),
                revealedCount = 0,
                activeWordIndex = -1,
                isStreaming = false
            )
        }
    }

    fun startOrStopStreaming() {
        if (_uiState.value.isStreaming) {
            stopStreamingInternal()
            _uiState.update { it.copy(isStreaming = false, activeWordIndex = -1) }
            return
        }

        val current = _uiState.value
        val pair = current.currentSentence
        val mode = current.mode

        stopStreamingInternal()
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

    fun nextSentence() {
        stepSentence(delta = 1)
    }

    fun previousSentence() {
        stepSentence(delta = -1)
    }

    private fun stepSentence(delta: Int) {
        stopStreamingInternal()
        _uiState.update { state ->
            val count = state.sentences.size
            val nextIdx = (state.sentenceIndex + delta + count) % count
            state.copy(
                sentenceIndex = nextIdx,
                revealedCount = 0,
                activeWordIndex = -1,
                isStreaming = false
            )
        }
    }

    private fun stopStreamingInternal() {
        streamJob?.cancel()
        streamJob = null
    }

    override fun onCleared() {
        stopStreamingInternal()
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

    var hasApiKey by remember { mutableStateOf(store.hasApiKey()) }
    var showApiKeyDialog by remember { mutableStateOf(false) }

    val mode = uiState.mode
    val currentPair = uiState.currentSentence
    val secondaryWords = uiState.secondaryWords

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
                        Text(
                            text = if (hasApiKey) "Gemini key saved • Demo ready" else "Offline demo mode",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { showApiKeyDialog = true }) {
                        Text(text = if (hasApiKey) "API Key ✓" else "API Key")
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
                onClick = { viewModel.flipMode() },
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

            // Top card: Primary language sentence
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.elevatedCardElevation(defaultElevation = 3.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = mode.primaryLanguageLabel,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    Text(
                        text = currentPair.primaryText(mode),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Bottom card: Secondary language streaming word-by-word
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
                                text = mode.secondaryLanguageLabel,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }

                        Text(
                            text = when {
                                uiState.isStreaming -> "Streaming…"
                                uiState.isComplete -> "Complete"
                                else -> "Tap below to reveal"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    LinearProgressIndicator(
                        progress = { uiState.progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        secondaryWords.forEachIndexed { index, word ->
                            WordChip(
                                word = word,
                                isRevealed = index < uiState.revealedCount,
                                isActive = index == uiState.activeWordIndex
                            )
                        }
                    }
                }
            }

            // Primary action button: "Read aloud" / "Start speaking"
            Button(
                onClick = { viewModel.startOrStopStreaming() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (uiState.isStreaming) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            ) {
                val buttonText = when {
                    uiState.isStreaming -> "Stop"
                    uiState.isComplete -> "Replay • ${mode.actionButtonLabel}"
                    else -> mode.actionButtonLabel
                }
                Text(
                    text = buttonText,
                    style = MaterialTheme.typography.titleMedium
                )
            }

            // Sentence navigation controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.previousSentence() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(text = "← Previous")
                }
                OutlinedButton(
                    onClick = { viewModel.nextSentence() },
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
            initialKey = store.getGeminiApiKey().orEmpty(),
            onDismiss = { showApiKeyDialog = false },
            onSave = { newKey ->
                store.setGeminiApiKey(newKey)
                hasApiKey = store.hasApiKey()
                showApiKeyDialog = false
            }
        )
    }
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
                    text = "Leave blank to stay in offline demo mode. Stored locally in SharedPreferences (bilingo.prefs).",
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
