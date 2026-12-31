package com.bilingo.data

import android.content.Context
import com.bilingo.engine.SentencePair
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent library of user-saved phrases (from off-script translations).
 * Stored as a JSON array in SharedPreferences and merged into the practice rotation
 * alongside the built-in [StreamingEngine] sentences.
 */
class LibraryStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /** All saved phrases, in insertion order. */
    fun load(): List<SentencePair> {
        val raw = prefs.getString(KEY_PHRASES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val spanish = o.optString("spanish", "").trim()
                val english = o.optString("english", "").trim()
                if (spanish.isEmpty() || english.isEmpty()) null
                else SentencePair(id = o.optInt("id", 0), spanish = spanish, english = english)
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Adds a phrase (deduplicated by exact Spanish + English text) and returns the full
     * updated list. Returns the unchanged list if it is a duplicate or empty.
     */
    fun add(spanish: String, english: String): List<SentencePair> {
        val s = spanish.trim()
        val e = english.trim()
        if (s.isEmpty() || e.isEmpty()) return load()
        val list = load().toMutableList()
        if (list.any { it.spanish == s && it.english == e }) return list

        val nextId = (list.maxOfOrNull { it.id } ?: BASE_ID) + 1
        list.add(SentencePair(id = nextId, spanish = s, english = e))
        persist(list)
        return list
    }

    fun remove(id: Int): List<SentencePair> {
        val list = load().filterNot { it.id == id }
        persist(list)
        return list
    }

    private fun persist(list: List<SentencePair>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("spanish", p.spanish)
                    .put("english", p.english)
            )
        }
        prefs.edit().putString(KEY_PHRASES, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_FILE = "bilingo.library"
        private const val KEY_PHRASES = "phrases"
        private const val BASE_ID = 1000
    }
}
