package com.bilingo.data

import com.bilingo.engine.StreamingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlossaryTest {

    private fun words(s: String) = s.split(Regex("\\s+")).map(Glossary::key).filter { it.isNotEmpty() }

    @Test fun everyBuiltInWordHasAGloss() {
        val missing = mutableListOf<String>()
        for (pair in StreamingEngine().sentences) {
            words(pair.spanish).filter { Glossary.spanish(it) == null }.forEach { missing += "es:$it" }
            words(pair.english).filter { Glossary.english(it) == null }.forEach { missing += "en:$it" }
        }
        assertTrue("Missing glosses: $missing", missing.isEmpty())
    }

    @Test fun accentsDistinguishWords() {
        assertEquals("is", Glossary.spanish("está")!!.meaning)
        assertTrue(Glossary.spanish("Esta")!!.meaning.startsWith("this"))
        assertEquals("would like", Glossary.spanish("gustaría,")!!.meaning)
    }

    @Test fun firstOptionIsSpeakable() {
        assertEquals("más cercana", Glossary.firstOption("más cercana, más cercano"))
        assertEquals("", Glossary.firstOption("(conditional)"))
        assertEquals("por favor", Glossary.firstOption("por favor"))
    }
}
