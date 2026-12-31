package com.bilingo.speech

/**
 * Rule-based Spanish pronunciation guide: syllables, stress, an English-speaker
 * "sounds like" respelling, and tips for the tricky sounds in a word.
 *
 * Spanish spelling is highly regular, so these rules are reliable for ordinary words
 * (loanwords and names may be off). Respelling assumes Latin American Spanish (seseo).
 */
object SpanishPhonetics {

    data class Guide(
        val word: String,
        val syllables: List<String>,
        val stressIndex: Int,
        val soundsLike: String,
        val tips: List<String>
    )

    private const val STRONG = "aeoáéó"
    private const val ACCENTED_WEAK = "íú"
    private const val VOWELS = "aeiouáéíóúü"
    private const val ACCENTED = "áéíóú"

    private data class Seg(val text: String, val vowel: Boolean)
    private data class Item(val text: String, val nucleus: Boolean)

    /** Lowercase letters only (keeps accents, ñ, ü). */
    fun clean(word: String): String = word.lowercase().filter { it.isLetter() }

    fun guide(rawWord: String): Guide {
        val display = rawWord.trim().trim { !it.isLetterOrDigit() }
        val word = clean(rawWord)
        if (word.isEmpty()) return Guide(display, listOf(display), 0, display, emptyList())
        val items = items(word)
        val syllables = syllablesFrom(items)
        val stress = stressIndex(word, syllables)
        return Guide(
            word = display,
            syllables = syllables,
            stressIndex = stress,
            soundsLike = soundsLike(items, syllables, stress),
            tips = tips(word, stress, syllables)
        )
    }

    fun syllabify(word: String): List<String> = syllablesFrom(items(clean(word)))

    // ------------------------------------------------------------------ units

    private fun units(w: String): List<Seg> {
        val out = mutableListOf<Seg>()
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val next = w.getOrNull(i + 1)
            val afterNext = w.getOrNull(i + 2)
            when {
                (c == 'c' && next == 'h') || (c == 'l' && next == 'l') || (c == 'r' && next == 'r') -> {
                    out += Seg(w.substring(i, i + 2), false); i += 2
                }
                (c == 'q' || c == 'g') && next == 'u' && afterNext != null && afterNext in "eiéí" -> {
                    out += Seg(w.substring(i, i + 2), false); i += 2
                }
                c in VOWELS -> { out += Seg(c.toString(), true); i++ }
                // "y" is a vowel at the end of a word or before a consonant (hoy, muy, y).
                c == 'y' -> { out += Seg("y", next == null || next !in VOWELS); i++ }
                else -> { out += Seg(c.toString(), false); i++ }
            }
        }
        return out
    }

    private fun hiatus(a: Char, b: Char): Boolean =
        (a in STRONG && b in STRONG) || a in ACCENTED_WEAK || b in ACCENTED_WEAK

    /** Consonant units and vowel nuclei (diphthongs/triphthongs merged), in order. */
    private fun items(w: String): List<Item> {
        val out = mutableListOf<Item>()
        for (u in units(w)) {
            val last = out.lastOrNull()
            if (u.vowel && last != null && last.nucleus && !hiatus(last.text.last(), u.text.first())) {
                out[out.lastIndex] = Item(last.text + u.text, true)
            } else {
                out += Item(u.text, u.vowel)
            }
        }
        return out
    }

    private fun inseparable(a: String, b: String): Boolean =
        a.length == 1 && b.length == 1 && a[0] in "pbfgctkd" && b[0] in "lr" && !(a == "d" && b == "l")

    private fun syllablesFrom(items: List<Item>): List<String> {
        val nuclei = items.indices.filter { items[it].nucleus }
        if (nuclei.size <= 1) return listOf(items.joinToString("") { it.text })
        val cuts = mutableListOf<Int>() // index where each new syllable starts
        for (k in 0 until nuclei.lastIndex) {
            val a = nuclei[k]
            val b = nuclei[k + 1]
            val cons = items.subList(a + 1, b).map { it.text }
            val toLeft = when (cons.size) {
                0, 1 -> 0
                2 -> if (inseparable(cons[0], cons[1])) 0 else 1
                3 -> if (inseparable(cons[1], cons[2])) 1 else 2
                else -> cons.size - 2
            }
            cuts += a + 1 + toLeft
        }
        val out = mutableListOf<String>()
        var start = 0
        for (cut in cuts) {
            out += items.subList(start, cut).joinToString("") { it.text }
            start = cut
        }
        out += items.subList(start, items.size).joinToString("") { it.text }
        return out
    }

    private fun stressIndex(word: String, syllables: List<String>): Int {
        val accented = syllables.indexOfFirst { s -> s.any { it in ACCENTED } }
        if (accented >= 0) return accented
        if (syllables.size == 1) return 0
        val last = word.last()
        return if (last in "aeiou" || last == 'n' || last == 's') syllables.size - 2 else syllables.size - 1
    }

    // ------------------------------------------------------------------ respelling

    private fun strip(s: String): String = s
        .replace('á', 'a').replace('é', 'e').replace('í', 'i')
        .replace('ó', 'o').replace('ú', 'u').replace('ü', 'u')

    private val nucleusSounds = mapOf(
        "a" to "ah", "e" to "eh", "i" to "ee", "o" to "oh", "u" to "oo", "y" to "ee",
        "ai" to "eye", "ay" to "eye", "ei" to "ay", "ey" to "ay", "oi" to "oy", "oy" to "oy",
        "au" to "ow", "eu" to "eh-oo", "ou" to "oh-oo",
        "ia" to "yah", "ie" to "yeh", "io" to "yoh", "iu" to "yoo",
        "ua" to "wah", "ue" to "weh", "ui" to "wee", "uy" to "wee", "uo" to "woh",
        "uai" to "wye", "uay" to "wye", "uei" to "way", "uey" to "way", "iai" to "yeye", "iei" to "yay"
    )

    private fun soundOf(item: Item, prev: Item?, next: Item?, isFirst: Boolean): String {
        if (item.nucleus) {
            val key = strip(item.text)
            return nucleusSounds[key] ?: key.map { nucleusSounds[it.toString()] ?: it.toString() }.joinToString("")
        }
        val soft = next != null && next.nucleus && next.text.first() in "eiéí"
        return when (item.text) {
            "ch" -> "ch"
            "ll" -> "y"
            "rr" -> "rr"
            "qu" -> "k"
            "gu" -> "g"
            "ñ" -> "ny"
            "h" -> ""
            "j" -> "h"
            "z" -> "s"
            "v" -> "b"
            "x" -> "ks"
            "y" -> "y"
            "c" -> if (soft) "s" else "k"
            "g" -> if (soft) "h" else "g"
            "r" -> if (isFirst || prev?.text == "n" || prev?.text == "l" || prev?.text == "s") "rr" else "r"
            else -> item.text
        }
    }

    private fun soundsLike(items: List<Item>, syllables: List<String>, stress: Int): String {
        // Map each item to its syllable by walking lengths.
        val parts = MutableList(syllables.size) { StringBuilder() }
        var syl = 0
        var used = 0
        items.forEachIndexed { i, item ->
            while (syl < syllables.lastIndex && used >= syllables[syl].length) { syl++; used = 0 }
            parts[syl].append(soundOf(item, items.getOrNull(i - 1), items.getOrNull(i + 1), i == 0))
            used += item.text.length
        }
        return parts.mapIndexed { i, p ->
            val s = p.toString().ifEmpty { syllables[i] }
            if (i == stress && syllables.size > 1) s.uppercase() else s
        }.joinToString("-")
    }

    // ------------------------------------------------------------------ tips

    private fun tips(w: String, stress: Int, syllables: List<String>): List<String> {
        val tips = mutableListOf<String>()
        var hasTrill = false
        var hasTap = false
        w.forEachIndexed { i, c ->
            if (c != 'r') return@forEachIndexed
            val prev = w.getOrNull(i - 1)
            val next = w.getOrNull(i + 1)
            when {
                prev == 'r' -> {} // second half of rr, already counted
                next == 'r' || prev == null || prev in "nls" -> hasTrill = true
                else -> hasTap = true
            }
        }
        if (hasTrill) tips += "rr (and r at the start of a word or after n/l/s): roll your tongue — a trill."
        if (hasTap) tips += "A single r is one quick tap of the tongue, like the \"tt\" in American \"butter\"."
        if ('ñ' in w) tips += "ñ sounds like \"ny\" in \"canyon\"."
        if ("ll" in w) tips += "ll sounds like \"y\" in \"yes\"."
        if ('j' in w || Regex("g[eiéí]").containsMatchIn(w)) tips += "j (and g before e/i) is a breathy \"h\", stronger than English h."
        if (Regex("(?<!c)h").containsMatchIn(w)) tips += "h is always silent."
        if ('v' in w) tips += "v sounds like a soft b."
        if ('z' in w || Regex("c[eiéí]").containsMatchIn(w)) tips += "z, and c before e/i, sound like \"s\"."
        if ("qu" in w) tips += "qu sounds like \"k\" — the u is silent."
        if (Regex("gu[eiéí]").containsMatchIn(w)) tips += "gu before e/i is a hard \"g\" — the u is silent."
        if (Regex("[aeiouáéíóú]d[aeiouáéíóú]|d$").containsMatchIn(w)) tips += "d between vowels (or at the end) is soft, like \"th\" in \"this\"."
        if (w.any { it in ACCENTED }) tips += "The accent mark shows the stressed syllable."
        else if (syllables.size > 1) tips += "Stress falls on \"${syllables[stress]}\"."
        tips += "Keep vowels short and pure: a = ah, e = eh, i = ee, o = oh, u = oo."
        return tips.distinct()
    }
}
