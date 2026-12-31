package com.bilingo.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

enum class PracticeMode(
    val title: String,
    val directionLabel: String,
    val primaryLanguageLabel: String,
    val secondaryLanguageLabel: String,
    val actionButtonLabel: String
) {
    READING(
        title = "Reading",
        directionLabel = "Spanish → English",
        primaryLanguageLabel = "ESPAÑOL",
        secondaryLanguageLabel = "ENGLISH",
        actionButtonLabel = "Read aloud"
    ),
    SPEAKING(
        title = "Speaking",
        directionLabel = "English → Spanish",
        primaryLanguageLabel = "ENGLISH",
        secondaryLanguageLabel = "ESPAÑOL",
        actionButtonLabel = "Start speaking"
    );

    fun flipped(): PracticeMode = when (this) {
        READING -> SPEAKING
        SPEAKING -> READING
    }
}

data class SentencePair(
    val id: Int,
    val spanish: String,
    val english: String
) {
    fun primaryText(mode: PracticeMode): String = when (mode) {
        PracticeMode.READING -> spanish
        PracticeMode.SPEAKING -> english
    }

    fun secondaryText(mode: PracticeMode): String = when (mode) {
        PracticeMode.READING -> english
        PracticeMode.SPEAKING -> spanish
    }

    fun secondaryWords(mode: PracticeMode): List<String> =
        secondaryText(mode)
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
}

data class StreamToken(
    val index: Int,
    val word: String,
    val isLast: Boolean
)

/**
 * Pure-Kotlin offline simulated streaming engine for demo mode.
 * Emits word tokens one-by-one at a steady cadence to drive the stacked
 * bilingual reveal animation without requiring network access or an API key.
 */
class StreamingEngine(
    private val wordDelayMs: Long = 350L
) {
    val sentences: List<SentencePair> = listOf(
        SentencePair(
            id = 1,
            spanish = "Buenos días, me gustaría un café con leche por favor.",
            english = "Good morning, I would like a coffee with milk please."
        ),
        SentencePair(
            id = 2,
            spanish = "¿Dónde está la estación de tren más cercana?",
            english = "Where is the nearest train station?"
        ),
        SentencePair(
            id = 3,
            spanish = "Estoy aprendiendo español practicando un poco cada día.",
            english = "I am learning Spanish by practicing a little every day."
        ),
        SentencePair(
            id = 4,
            spanish = "El tiempo hoy está soleado y muy agradable.",
            english = "The weather today is sunny and very pleasant."
        ),
        SentencePair(
            id = 5,
            spanish = "¿Podrías hablar un poco más despacio para que entienda mejor?",
            english = "Could you speak a little slower so I understand better?"
        ),
        SentencePair(
            id = 6,
            spanish = "Esta noche vamos a cenar en un restaurante cerca del parque.",
            english = "Tonight we are having dinner at a restaurant near the park."
        ),
        SentencePair(
            id = 7,
            spanish = "Me encanta escuchar música mientras camino por la ciudad.",
            english = "I love listening to music while I walk through the city."
        ),
        SentencePair(
            id = 8,
            spanish = "Muchas gracias por tu ayuda, nos vemos mañana por la tarde.",
            english = "Thank you very much for your help, see you tomorrow afternoon."
        )
    )

    fun streamSecondaryWords(
        pair: SentencePair,
        mode: PracticeMode
    ): Flow<StreamToken> = flow {
        val words = pair.secondaryWords(mode)
        words.forEachIndexed { index, word ->
            if (index > 0) {
                delay(wordDelayMs)
            } else {
                delay(150L)
            }
            emit(
                StreamToken(
                    index = index,
                    word = word,
                    isLast = index == words.lastIndex
                )
            )
        }
    }
}
