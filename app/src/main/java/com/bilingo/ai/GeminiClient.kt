package com.bilingo.ai

import com.bilingo.data.BilingoStore
import kotlinx.coroutines.Dispatchers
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
 * Skeleton streaming client for Gemini 2.0 Flash.
 *
 * Uses standard HttpURLConnection + org.json so no extra network or serialization
 * libraries are required. The demo path stays completely offline when no API key
 * is configured in [BilingoStore].
 */
class GeminiClient(
    private val store: BilingoStore
) {
    /**
     * Streams generated text chunks from the Gemini streamGenerateContent endpoint.
     *
     * @param prompt User prompt to send to Gemini.
     * @param onTextChunk Invoked for each parsed text chunk as it arrives.
     * @return Full accumulated response text on success, or failure if no key / HTTP error.
     */
    suspend fun streamGenerateContent(
        prompt: String,
        onTextChunk: suspend (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = store.getGeminiApiKey()
            ?: return@withContext Result.failure(
                IllegalStateException("No Gemini API key configured; staying in offline demo mode.")
            )

        val encodedKey = URLEncoder.encode(apiKey, StandardCharsets.UTF_8.name())
        val endpoint = "$BASE_ENDPOINT?key=$encodedKey"
        var connection: HttpURLConnection? = null

        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "text/event-stream, application/json")
            }

            val requestBody = buildRequestBody(prompt)
            OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(requestBody)
                writer.flush()
            }

            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                val errorText = connection.errorStream?.bufferedReader()?.use { it.readText() }
                    ?: "HTTP $statusCode"
                return@withContext Result.failure(IllegalStateException("Gemini API error ($statusCode): $errorText"))
            }

            val fullText = StringBuilder()
            val jsonBuffer = StringBuilder()
            var braceDepth = 0
            var inString = false
            var escaped = false

            BufferedReader(InputStreamReader(connection.inputStream, StandardCharsets.UTF_8)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    val trimmed = line.trim()

                    // Handle SSE "data: { ... }" payloads directly when present.
                    if (trimmed.startsWith("data:")) {
                        val payload = trimmed.removePrefix("data:").trim()
                        if (payload.isNotEmpty() && payload != "[DONE]") {
                            val chunk = extractTextFromChunk(payload)
                            if (chunk.isNotEmpty()) {
                                fullText.append(chunk)
                                onTextChunk(chunk)
                            }
                        }
                    } else {
                        // Also handle standard JSON-array streaming chunks from streamGenerateContent.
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
                                                    onTextChunk(chunk)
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

            Result.success(fullText.toString())
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    internal fun buildRequestBody(prompt: String): String {
        val part = JSONObject().put("text", prompt)
        val content = JSONObject()
            .put("role", "user")
            .put("parts", JSONArray().put(part))
        val generationConfig = JSONObject().put("temperature", 0.4)

        return JSONObject()
            .put("contents", JSONArray().put(content))
            .put("generationConfig", generationConfig)
            .toString()
    }

    internal fun extractTextFromChunk(jsonPayload: String): String {
        return try {
            val root = JSONObject(jsonPayload)
            val candidates = root.optJSONArray("candidates") ?: return ""
            val builder = StringBuilder()
            for (i in 0 until candidates.length()) {
                val candidate = candidates.optJSONObject(i) ?: continue
                val content = candidate.optJSONObject("content") ?: continue
                val parts = content.optJSONArray("parts") ?: continue
                for (j in 0 until parts.length()) {
                    val text = parts.optJSONObject(j)?.optString("text").orEmpty()
                    builder.append(text)
                }
            }
            builder.toString()
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        const val BASE_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:streamGenerateContent"
    }
}
