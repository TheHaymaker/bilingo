package com.bilingo.ai

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real-time Gemini Multimodal Live WebSocket client backed by OkHttp.
 *
 * Connects to `BidiGenerateContent`, sends the bilingual coach setup message on open,
 * streams text or 16 kHz PCM16 audio via `realtimeInput`, and dispatches incoming
 * caption text and inline PCM audio chunks to callbacks.
 */
class GeminiLiveClient(
    private val apiKey: String,
    private val onText: (String) -> Unit,
    private val onAudioPcm: (ByteArray) -> Unit,
    private val onTurnComplete: () -> Unit = {},
    private val onConnectionChanged: (Boolean) -> Unit = {},
    private val onError: (Throwable) -> Unit = {}
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    private val connected = AtomicBoolean(false)

    val isConnected: Boolean
        get() = connected.get()

    val wsUrl: String
        get() {
            val encodedKey = URLEncoder.encode(apiKey.trim(), StandardCharsets.UTF_8.name())
            return WS_URL_BASE + encodedKey
        }

    fun connect() {
        val cleanedKey = apiKey.trim()
        if (cleanedKey.isEmpty()) {
            onError(IllegalStateException("Gemini API key is required for Live WebSocket."))
            return
        }

        // Close any previous socket before opening a fresh connection.
        webSocket?.close(NORMAL_CLOSURE_STATUS, "Reconnecting")
        webSocket = null
        connected.set(false)

        val request = Request.Builder()
            .url(wsUrl)
            .build()

        webSocket = client.newWebSocket(request, LiveSocketListener())
    }

    /**
     * Sends a text turn over `realtimeInput`.
     */
    fun sendRealtimeInput(text: String?): Boolean {
        val socket = webSocket ?: return false
        val cleaned = text?.trim().orEmpty()
        if (cleaned.isEmpty()) return false

        val payload = JSONObject()
            .put("realtimeInput", JSONObject().put("text", cleaned))
            .toString()
        return socket.send(payload)
    }

    /**
     * Sends a 16 kHz mono 16-bit little-endian PCM audio chunk over `realtimeInput`.
     */
    fun sendAudio(pcm16k: ByteArray): Boolean {
        val socket = webSocket ?: return false
        if (pcm16k.isEmpty()) return false

        val base64Audio = Base64.encodeToString(pcm16k, Base64.NO_WRAP)
        val audioObj = JSONObject()
            .put("mimeType", "audio/pcm;rate=16000")
            .put("data", base64Audio)

        val payload = JSONObject()
            .put("realtimeInput", JSONObject().put("audio", audioObj))
            .toString()
        return socket.send(payload)
    }

    fun close() {
        connected.set(false)
        val socket = webSocket
        webSocket = null
        socket?.close(NORMAL_CLOSURE_STATUS, "Closed by client")
        onConnectionChanged(false)
    }

    private fun buildSetupMessage(): String {
        val modalities = JSONArray()
            .put("TEXT")
            .put("AUDIO")

        val generationConfig = JSONObject()
            .put("responseModalities", modalities)
            .put("temperature", 0.4)

        val systemInstruction = JSONObject()
            .put(
                "parts",
                JSONArray().put(JSONObject().put("text", LIVE_SYSTEM_INSTRUCTION))
            )

        val setup = JSONObject()
            .put("model", LIVE_MODEL)
            .put("generationConfig", generationConfig)
            .put("systemInstruction", systemInstruction)

        return JSONObject()
            .put("setup", setup)
            .toString()
    }

    private fun handleServerMessage(rawJson: String) {
        if (rawJson.isBlank()) return
        try {
            val root = JSONObject(rawJson)
            val serverContent = root.optJSONObject("serverContent") ?: return

            val modelTurn = serverContent.optJSONObject("modelTurn")
            val parts = modelTurn?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue

                    if (!part.isNull("text")) {
                        val text = part.optString("text", "")
                        if (text.isNotEmpty()) {
                            onText(text)
                        }
                    }

                    val inlineData = part.optJSONObject("inlineData")
                    if (inlineData != null) {
                        val mimeType = inlineData.optString("mimeType", "")
                        val data = inlineData.optString("data", "")
                        if (data.isNotEmpty() && (mimeType.isEmpty() || mimeType.startsWith("audio"))) {
                            val pcmBytes = runCatching {
                                Base64.decode(data, Base64.DEFAULT)
                            }.getOrNull()
                            if (pcmBytes != null && pcmBytes.isNotEmpty()) {
                                onAudioPcm(pcmBytes)
                            }
                        }
                    }
                }
            }

            val turnComplete = serverContent.optBoolean("turnComplete", false)
            val generationComplete = serverContent.optBoolean("generationComplete", false)
            if (turnComplete || generationComplete) {
                onTurnComplete()
            }
        } catch (e: Exception) {
            onError(e)
        }
    }

    private inner class LiveSocketListener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(buildSetupMessage())
            connected.set(true)
            onConnectionChanged(true)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            handleServerMessage(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            handleServerMessage(bytes.utf8())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            connected.set(false)
            webSocket.close(NORMAL_CLOSURE_STATUS, null)
            onConnectionChanged(false)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            connected.set(false)
            onConnectionChanged(false)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            connected.set(false)
            onConnectionChanged(false)
            onError(t)
        }
    }

    companion object {
        const val WS_URL =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="
        const val WS_URL_BASE = WS_URL
        const val LIVE_MODEL = "gemini-2.5-flash-native-audio-preview"
        const val LIVE_SYSTEM_INSTRUCTION =
            "You are a colloquial bilingual ES<->EN coach. Reply in the target language with natural phrasing; keep captions concise."
        private const val NORMAL_CLOSURE_STATUS = 1000
    }
}
