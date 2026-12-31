package com.bilingo.jni

import android.content.Context
import org.json.JSONArray
import java.io.File

/**
 * JNI bridge to the native TinyASR library (`libtinyasr_jni.so`).
 *
 * The shared library is built manually via `app/src/main/cpp/build_native.sh` and placed in
 * `app/src/main/jniLibs/arm64-v8a/libtinyasr_jni.so`. Library loading is guarded with
 * [runCatching] so the APK launches and runs offline demo mode cleanly even when the `.so`
 * has not been built yet.
 */
object TinyAsrBridge {

    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    init {
        isNativeLoaded = runCatching {
            System.loadLibrary("tinyasr_jni")
            true
        }.getOrDefault(false)
    }

    @JvmStatic
    external fun nativeLoad(asr: ByteArray, vad: ByteArray): Long

    @JvmStatic
    external fun nativeLoadFile(asrPath: String, vadPath: String): Long

    @JvmStatic
    external fun nativeNewSession(models: Long, lang: String): Long

    @JvmStatic
    external fun nativePush(models: Long, session: Long, pcm: ByteArray): String

    @JvmStatic
    external fun nativeFinish(session: Long): String

    @JvmStatic
    external fun nativeFree(models: Long)

    @JvmStatic
    external fun nativeSessionFree(session: Long)

    @JvmStatic
    external fun nativeLang(models: Long): String

    @JvmStatic
    external fun nativeChunkMs(models: Long): Int

    /**
     * Loads the bundled TinyASR recognizer (`.tzf`) and Silero VAD (`.onnx`) models from
     * Android assets and returns an opaque native handle, or `0L` if the native library is
     * absent or loading fails.
     *
     * The assets are copied once into `filesDir/tinyasr/` (streamed, not read into the
     * Java heap) and the native side loads them with `tinyasr_load_file`, which streams
     * the 37 MB `.tzf` one tensor at a time instead of holding a raw copy in RAM.
     */
    fun loadFromAssets(
        ctx: Context,
        asrName: String = DEFAULT_ASR_ASSET,
        vadName: String = DEFAULT_VAD_ASSET
    ): Long {
        if (!isNativeLoaded) return 0L
        return runCatching {
            val modelDir = File(ctx.filesDir, "tinyasr").apply { mkdirs() }
            val asrFile = File(modelDir, asrName)
            val vadFile = File(modelDir, vadName)
            copyAssetIfNeeded(ctx, asrName, asrFile)
            copyAssetIfNeeded(ctx, vadName, vadFile)
            nativeLoadFile(asrFile.absolutePath, vadFile.absolutePath)
        }.getOrDefault(0L)
    }

    /**
     * Loads already-extracted model files directly (e.g. pushed over adb for testing).
     */
    fun loadFromFiles(asrPath: String, vadPath: String): Long {
        if (!isNativeLoaded) return 0L
        return runCatching { nativeLoadFile(asrPath, vadPath) }.getOrDefault(0L)
    }

    private fun copyAssetIfNeeded(ctx: Context, assetName: String, target: File) {
        val expectedSize = runCatching {
            ctx.assets.openFd(assetName).use { it.length }
        }.getOrNull()
        if (target.exists() && (expectedSize == null && target.length() > 0 || expectedSize == target.length())) {
            return
        }
        val tmp = File(target.parentFile, "${target.name}.tmp")
        ctx.assets.open(assetName).use { input ->
            tmp.outputStream().use { out -> input.copyTo(out) }
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * Safely parses TinyASR event JSON arrays (`commit`, `replace`, `partial`) into
     * `(committedDelta, partialText)` for UI captions.
     */
    fun parseEventTranscript(eventsJson: String): Pair<String, String> {
        if (eventsJson.isBlank()) return "" to ""
        return runCatching {
            val array = JSONArray(eventsJson)
            val committed = StringBuilder()
            var partial = ""
            for (i in 0 until array.length()) {
                val event = array.optJSONObject(i) ?: continue
                when (event.optString("type")) {
                    "commit", "replace" -> {
                        val words = event.optJSONArray("words") ?: continue
                        val text = joinWords(words)
                        if (text.isNotEmpty()) {
                            if (committed.isNotEmpty()) committed.append(' ')
                            committed.append(text)
                        }
                    }
                    "partial" -> {
                        val open = joinWords(event.optJSONArray("open"))
                        val tail = joinWords(event.optJSONArray("tail"))
                        partial = listOf(open, tail)
                            .filter { it.isNotEmpty() }
                            .joinToString(" ")
                    }
                }
            }
            committed.toString() to partial
        }.getOrDefault("" to "")
    }

    private fun joinWords(words: JSONArray?): String {
        if (words == null || words.length() == 0) return ""
        val sb = StringBuilder()
        for (i in 0 until words.length()) {
            val wordObj = words.optJSONObject(i) ?: continue
            val text = wordObj.optString("text", "")
            if (text.isEmpty()) continue
            val join = wordObj.optBoolean("join", false)
            if (sb.isNotEmpty() && !join) {
                sb.append(' ')
            }
            sb.append(text)
        }
        return sb.toString().trim()
    }

    const val DEFAULT_ASR_ASSET = "en-es-it-pt.tzf"
    const val DEFAULT_VAD_ASSET = "silero_vad.onnx"
}
