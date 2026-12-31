package com.bilingo.data

/**
 * Hand-written, context-aware word glosses for the built-in practice sentences, in the
 * spirit of Duolingo's tap-a-word hints. Anything not covered here falls back to the
 * on-device translator.
 */
object Glossary {

    data class Gloss(val meaning: String, val note: String? = null)

    /** Lowercase letters only; keeps accents so "está" ≠ "esta" and "tú" ≠ "tu". */
    fun key(word: String): String = word.lowercase().filter { it.isLetter() }

    fun spanish(word: String): Gloss? = SPANISH[key(word)]
    fun english(word: String): Gloss? = ENGLISH[key(word)]

    private fun g(meaning: String, note: String? = null) = Gloss(meaning, note)

    private val SPANISH: Map<String, Gloss> = mapOf(
        // 1. Buenos días, me gustaría un café con leche por favor.
        "buenos" to g("good", "buenos días = good morning"),
        "días" to g("days", "buenos días = good morning"),
        "me" to g("me, to me, myself", "me gustaría = I would like · me encanta = I love"),
        "gustaría" to g("would like", "from gustar, literally \"would please (me)\""),
        "un" to g("a, one"),
        "café" to g("coffee"),
        "con" to g("with"),
        "leche" to g("milk", "café con leche = coffee with milk"),
        "por" to g("for, by, through", "por favor = please · por la tarde = in the afternoon"),
        "favor" to g("favor", "por favor = please"),
        // 2. ¿Dónde está la estación de tren más cercana?
        "dónde" to g("where"),
        "está" to g("is", "from estar: location or state"),
        "la" to g("the (feminine)"),
        "estación" to g("station"),
        "de" to g("of, from", "estación de tren = train station"),
        "tren" to g("train"),
        "más" to g("more, most", "más cercana = nearest · más despacio = slower"),
        "cercana" to g("near, close", "más cercana = nearest"),
        // 3. Estoy aprendiendo español practicando un poco cada día.
        "estoy" to g("I am", "from estar"),
        "aprendiendo" to g("learning", "from aprender, to learn"),
        "español" to g("Spanish"),
        "practicando" to g("practicing, by practicing"),
        "poco" to g("little, bit", "un poco = a little"),
        "cada" to g("each, every"),
        "día" to g("day", "cada día = every day"),
        // 4. El tiempo hoy está soleado y muy agradable.
        "el" to g("the (masculine)"),
        "tiempo" to g("weather, time"),
        "hoy" to g("today"),
        "soleado" to g("sunny"),
        "y" to g("and"),
        "muy" to g("very"),
        "agradable" to g("pleasant, nice"),
        // 5. ¿Podrías hablar un poco más despacio para que entienda mejor?
        "podrías" to g("could you", "from poder, informal \"you\""),
        "hablar" to g("to speak, to talk"),
        "despacio" to g("slowly", "más despacio = slower"),
        "para" to g("for, in order to", "para que = so that"),
        "que" to g("that", "para que = so that"),
        "entienda" to g("I understand", "subjunctive of entender, used after para que"),
        "mejor" to g("better, best"),
        // 6. Esta noche vamos a cenar en un restaurante cerca del parque.
        "esta" to g("this (feminine)", "esta noche = tonight"),
        "noche" to g("night", "esta noche = tonight"),
        "vamos" to g("we go, we're going", "vamos a + verb = we're going to…"),
        "a" to g("to, at"),
        "cenar" to g("to have dinner"),
        "en" to g("in, at, on"),
        "restaurante" to g("restaurant"),
        "cerca" to g("near, close", "cerca de = near"),
        "del" to g("of the", "de + el"),
        "parque" to g("park"),
        // 7. Me encanta escuchar música mientras camino por la ciudad.
        "encanta" to g("love(s)", "me encanta = I love it, literally \"it delights me\""),
        "escuchar" to g("to listen to"),
        "música" to g("music"),
        "mientras" to g("while"),
        "camino" to g("I walk", "also a noun: road, path"),
        "ciudad" to g("city"),
        // 8. Muchas gracias por tu ayuda, nos vemos mañana por la tarde.
        "muchas" to g("many, much", "muchas gracias = thank you very much"),
        "gracias" to g("thanks, thank you"),
        "tu" to g("your (informal)", "tú with an accent = you"),
        "ayuda" to g("help"),
        "nos" to g("us, each other", "nos vemos = see you"),
        "vemos" to g("we see", "nos vemos = see you"),
        "mañana" to g("tomorrow, morning"),
        "tarde" to g("afternoon, late", "por la tarde = in the afternoon")
    )

    private val ENGLISH: Map<String, Gloss> = mapOf(
        "good" to g("buenos, bueno", "good morning = buenos días"),
        "morning" to g("mañana", "good morning = buenos días"),
        "i" to g("yo"),
        "would" to g("(conditional)", "I would like = me gustaría"),
        "like" to g("gustar", "I would like = me gustaría"),
        "a" to g("un, una"),
        "coffee" to g("café"),
        "with" to g("con"),
        "milk" to g("leche"),
        "please" to g("por favor"),
        "where" to g("dónde"),
        "is" to g("está, es", "está for location/state, es for identity"),
        "the" to g("el, la, los, las"),
        "nearest" to g("más cercana, más cercano"),
        "train" to g("tren"),
        "station" to g("estación"),
        "am" to g("estoy, soy"),
        "learning" to g("aprendiendo"),
        "spanish" to g("español"),
        "by" to g("por", "by practicing = practicando"),
        "practicing" to g("practicando"),
        "little" to g("poco", "a little = un poco"),
        "every" to g("cada", "every day = cada día"),
        "day" to g("día"),
        "weather" to g("tiempo, clima"),
        "today" to g("hoy"),
        "sunny" to g("soleado"),
        "and" to g("y"),
        "very" to g("muy"),
        "pleasant" to g("agradable"),
        "could" to g("podrías", "could you…? = ¿podrías…?"),
        "you" to g("tú, usted"),
        "speak" to g("hablar"),
        "slower" to g("más despacio"),
        "so" to g("para que", "so (that) I understand = para que entienda"),
        "understand" to g("entiendo, entender"),
        "better" to g("mejor"),
        "tonight" to g("esta noche"),
        "we" to g("nosotros"),
        "are" to g("estamos, somos"),
        "having" to g("(cenar)", "having dinner = cenar"),
        "dinner" to g("cena", "to have dinner = cenar"),
        "at" to g("en, a"),
        "restaurant" to g("restaurante"),
        "near" to g("cerca de"),
        "park" to g("parque"),
        "love" to g("me encanta", "I love… = me encanta…"),
        "listening" to g("escuchar, escuchando"),
        "to" to g("a, para"),
        "music" to g("música"),
        "while" to g("mientras"),
        "walk" to g("camino, caminar"),
        "through" to g("por"),
        "city" to g("ciudad"),
        "thank" to g("gracias", "thank you very much = muchas gracias"),
        "much" to g("mucho, muchas"),
        "for" to g("por, para"),
        "your" to g("tu, su"),
        "help" to g("ayuda"),
        "see" to g("ver", "see you = nos vemos"),
        "tomorrow" to g("mañana"),
        "afternoon" to g("tarde", "in the afternoon = por la tarde")
    )

    /** First Spanish option of a gloss, for playing it aloud: "más cercana, más cercano" → "más cercana". */
    fun firstOption(meaning: String): String =
        meaning.substringBefore(',').replace(Regex("\\(.*?\\)"), "").trim()
}
