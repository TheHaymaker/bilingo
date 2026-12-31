package com.bilingo.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Lightweight local preferences store for Bilingo settings.
 * When no Gemini API key is stored, the app remains in offline demo mode.
 */
class BilingoStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    var geminiApiKey: String?
        get() {
            val value = prefs.getString(KEY_GEMINI_API_KEY, null)?.trim()
            return value?.takeIf { it.isNotEmpty() }
        }
        set(apiKey) {
            val cleaned = apiKey?.trim()
            prefs.edit().apply {
                if (cleaned.isNullOrEmpty()) {
                    remove(KEY_GEMINI_API_KEY)
                } else {
                    putString(KEY_GEMINI_API_KEY, cleaned)
                }
            }.apply()
        }

    fun hasApiKey(): Boolean = geminiApiKey != null

    companion object {
        const val PREFS_FILE = "bilingo.prefs"
        const val KEY_GEMINI_API_KEY = "gemini_api_key"
    }
}
