package com.bilingo.ai

import com.bilingo.data.BilingoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Streaming and request/response client for Gemini 2.0 Flash.
 *
 * Uses standard [HttpURLConnection] + `org.json` on [Dispatchers.IO].
 * When no API key is configured, callers remain on the offline demo engine.
 */
class GeminiClient(
    private val store: BilingoStore? = null
) {
    /**
     * Streams a colloquial bilingual translation and idiomatic coaching note from
     * Gemini 2.0 Flash via Server-Sent Events (`streamGenerateContent`).
     *
     * @param apiKey Gemini API key.
     * @param text User sentence or spoken text to translate and coach.
     * @param onDelta Invoked for each non-empty text chunk as it arrives.
     * @return The full accumulated response text.
     */
    suspend fun streamCoach(
        apiKey: String,
        text: String,
        onDelta: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val cleanedKey = apiKey.trim()
        require(cleanedKey.isNotEmpty()) { "Gemini API key must not be blank." }

        val encodedKey = URLEncoder.encode(cleanedKey, StandardCharsets.UTF_8.name())
        val endpoint = "$STREAM_ENDPOINT?alt=sse&key=$encodedKey"
        var connection: HttpURLConnection? = null

        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "text/event-stream")
            }

            val requestBody = buildCoachRequestBody(text)
            OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(requestBody)
                writer.flush()
            }

            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                val errorText = connection.errorStream?.bufferedReader(StandardCharsets.UTF_8)
                    ?.use { it.readText() }
                    ?: "HTTP $statusCode"
                throw IllegalStateException("Gemini API error ($statusCode): $errorText")
            }

            val fullText = StringBuilder()
            val jsonBuffer = StringBuilder()
            var braceDepth = 0
            var inString = false
            var escaped = false

            BufferedReader(InputStreamReader(connection.inputStream, StandardCharsets.UTF_8)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    currentCoroutineContext().ensureActive()
                    val trimmed = line.trim()

                    if (trimmed.startsWith("data:")) {
                        val payload = trimmed.removePrefix("data:").trim()
                        if (payload.isNotEmpty() && payload != "[DONE]") {
                            val chunk = extractTextFromChunk(payload)
                            if (chunk.isNotEmpty()) {
                                fullText.append(chunk)
                                onDelta(chunk)
                            }
                        }
                    } else if (trimmed.isNotEmpty() && !trimmed.startsWith("event:") && !trimmed.startsWith(":")) {
                        // Defensive fallback if the server responds with a JSON array stream instead of SSE.
                        for (ch in line) {
                            if (braceDepth == 0) {
                                if (ch == '{') {
                                    jsonBuffer.clear()
                                    jsonBuffer.append(ch)
                                    braceDepth = 1
                                    inString = false
                                    escaped = false
                                }
                            } else {
                                jsonBuffer.append(ch)
                                if (inString) {
                                    if (escaped) {
                                        escaped = false
                                    } else if (ch == '\\') {
                                        escaped = true
                                    } else if (ch == '"') {
                                        inString = false
                                    }
                                } else {
                                    when (ch) {
                                        '"' -> inString = true
                                        '{' -> braceDepth++
                                        '}' -> {
                                            braceDepth--
                                            if (braceDepth == 0) {
                                                val chunk = extractTextFromChunk(jsonBuffer.toString())
                                                if (chunk.isNotEmpty()) {
                                                    fullText.append(chunk)
                                                    onDelta(chunk)
                                                }
                                                jsonBuffer.clear()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    line = reader.readLine()
                }
            }

            fullText.toString()
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Simple non-streaming request/response fallback using `generateContent`.
     */
    suspend fun coachOnce(
        apiKey: String,
        text: String
    ): String = withContext(Dispatchers.IO) {
        val cleanedKey = apiKey.trim()
        require(cleanedKey.isNotEmpty()) { "Gemini API key must not be blank." }

        val encodedKey = URLEncoder.encode(cleanedKey, StandardCharsets.UTF_8.name())
        val endpoint = "$GENERATE_ENDPOINT?key=$encodedKey"
        var connection: HttpURLConnection? = null

        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }

            val requestBody = buildCoachRequestBody(text)
            OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(requestBody)
                writer.flush()
            }

            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                val errorText = connection.errorStream?.bufferedReader(StandardCharsets.UTF_8)
                    ?.use { it.readText() }
                    ?: "HTTP $statusCode"
                throw IllegalStateException("Gemini API error ($statusCode): $errorText")
            }

            val responseText = connection.inputStream.bufferedReader(StandardCharsets.UTF_8)
                .use { it.readText() }
            extractTextFromChunk(responseText)
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Convenience wrapper using the API key persisted in [BilingoStore].
     */
    suspend fun streamGenerateContent(
        prompt: String,
        onTextChunk: suspend (String) -> Unit
    ): Result<String> {
        val apiKey = store?.geminiApiKey
            ?: return Result.failure(
                IllegalStateException("No Gemini API key configured; staying in offline demo mode.")
            )
        val collected = mutableListOf<String>()
        return runCatching {
            val full = streamCoach(apiKey = apiKey, text = prompt) { delta ->
                collected.add(delta)
            }
            for (chunk in collected) {
                onTextChunk(chunk)
            }
            full
        }
    }

    internal fun buildCoachRequestBody(text: String): String {
        val systemInstruction = JSONObject()
            .put("parts", JSONArray().put(JSONObject().put("text", COACH_SYSTEM_INSTRUCTION)))

        val userPart = JSONObject().put("text", text)
        val userContent = JSONObject()
            .put("role", "user")
            .put("parts", JSONArray().put(userPart))

        val generationConfig = JSONObject().put("temperature", 0.4)

        return JSONObject()
            .put("systemInstruction", systemInstruction)
            .put("contents", JSONArray().put(userContent))
            .put("generationConfig", generationConfig)
            .toString()
    }

    internal fun extractTextFromChunk(jsonPayload: String): String {
        return try {
            val root = JSONObject(jsonPayload)
            val candidates = root.optJSONArray("candidates") ?: return ""
            if (candidates.length() == 0) return ""
            val firstCandidate = candidates.optJSONObject(0) ?: return ""
            val content = firstCandidate.optJSONObject("content") ?: return ""
            val parts = content.optJSONArray("parts") ?: return ""
            val builder = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (!part.isNull("text")) {
                    val piece = part.optString("text", "")
                    if (piece.isNotEmpty()) {
                        builder.append(piece)
                    }
                }
            }
            builder.toString()
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        const val STREAM_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:streamGenerateContent"
        const val GENERATE_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"

        const val COACH_SYSTEM_INSTRUCTION =
            "You are a colloquial bilingual coach. Given the user's text, output the natural, colloquial translation plus a brief note on idiomatic phrasing. Be concise."

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}
