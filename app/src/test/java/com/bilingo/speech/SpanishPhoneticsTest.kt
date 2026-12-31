package com.bilingo.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpanishPhoneticsTest {

    private fun syl(w: String) = SpanishPhonetics.syllabify(w).joinToString("-")

    @Test fun syllables() {
        assertEquals("gus-ta-rí-a", syl("gustaría"))
        assertEquals("bue-nos", syl("Buenos"))
        assertEquals("dí-as", syl("días,"))
        assertEquals("le-che", syl("leche"))
        assertEquals("quie-ro", syl("quiero"))
        assertEquals("ma-ña-na", syl("mañana"))
        assertEquals("pe-rro", syl("perro"))
        assertEquals("tra-ba-jo", syl("trabajo"))
        assertEquals("hoy", syl("hoy"))
        assertEquals("ciu-dad", syl("ciudad"))
        assertEquals("ins-tan-te", syl("instante"))
        assertEquals("a-ho-ra", syl("ahora"))
        assertEquals("ca-fé", syl("café"))
        assertEquals("po-e-ta", syl("poeta"))
        assertEquals("es-toy", syl("estoy"))
        assertEquals("pa-ra", syl("para"))
        assertEquals("ha-blar", syl("hablar"))
        assertEquals("guí-a", syl("guía"))
        assertEquals("gui-ta-rra", syl("guitarra"))
    }

    @Test fun stressAndRespelling() {
        val g = SpanishPhonetics.guide("gustaría")
        assertEquals(2, g.stressIndex)
        assertEquals("goos-tah-REE-ah", g.soundsLike)

        assertEquals("BWEH-nohs", SpanishPhonetics.guide("Buenos").soundsLike)
        assertEquals("KYEH-roh", SpanishPhonetics.guide("quiero").soundsLike)
        assertEquals("mah-NYAH-nah", SpanishPhonetics.guide("mañana").soundsLike)
        assertEquals("trah-BAH-hoh", SpanishPhonetics.guide("trabajo").soundsLike)
        assertEquals("syoo-DAHD", SpanishPhonetics.guide("ciudad").soundsLike)
        assertEquals("ehs-TOY", SpanishPhonetics.guide("estoy").soundsLike)
        assertEquals("ah-OH-rah", SpanishPhonetics.guide("ahora").soundsLike)
        assertEquals("YAH-moh", SpanishPhonetics.guide("llamo").soundsLike)
        assertEquals("kah-FEH", SpanishPhonetics.guide("café").soundsLike)
        assertEquals("ah-BLAHR", SpanishPhonetics.guide("hablar").soundsLike)
        // Stress: ends in consonant other than n/s → last syllable.
        assertEquals(1, SpanishPhonetics.guide("ciudad").stressIndex)
        assertEquals(0, SpanishPhonetics.guide("leche").stressIndex)
    }

    @Test fun tips() {
        val perro = SpanishPhonetics.guide("perro").tips
        assertTrue(perro.any { it.startsWith("rr") })
        val para = SpanishPhonetics.guide("para").tips
        assertTrue(para.any { it.startsWith("A single r") })
        assertTrue(para.none { it.startsWith("rr") })
        assertTrue(SpanishPhonetics.guide("hola").tips.any { "silent" in it })
        assertTrue(SpanishPhonetics.guide("leche").tips.none { "silent" in it })
        assertTrue(SpanishPhonetics.guide("mañana").tips.any { "canyon" in it })
    }

    @Test fun punctuationAndCase() {
        val g = SpanishPhonetics.guide("¿Dónde?")
        assertEquals("Dónde", g.word)
        assertEquals(listOf("dón", "de"), g.syllables)
        assertEquals(0, g.stressIndex)
    }
}
