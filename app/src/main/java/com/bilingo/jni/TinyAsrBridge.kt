package com.bilingo.jni

/**
 * Pure-Kotlin stub for the planned TinyASR JNI bridge.
 *
 * Native build/CMake integration is intentionally omitted from this milestone so the app
 * builds with zero NDK setup. When `app/src/main/cpp/tinyasr_jni.cpp` is wired into
 * Gradle via CMake, load the shared library (`System.loadLibrary("tinyasr_jni")`) and
 * replace these stub methods with their corresponding `external fun` declarations:
 *
 * ```kotlin
 * external fun nativeInit(modelPath: String): Boolean
 * external fun nativeFeed(pcm: ByteArray): String
 * external fun nativeSetLanguage(languageCode: String): Boolean
 * external fun nativeReset()
 * external fun nativeRelease()
 * ```
 */
class TinyAsrBridge {

    private var initialized: Boolean = false
    private var currentLanguage: String = "es"

    /**
     * Intended JNI signature:
     * `Java_com_bilingo_jni_TinyAsrBridge_nativeInit(JNIEnv*, jobject, jstring modelPath) -> jboolean`
     */
    fun nativeInit(modelPath: String): Boolean {
        if (modelPath.isBlank()) return false
        initialized = true
        return true
    }

    /**
     * Intended JNI signature:
     * `Java_com_bilingo_jni_TinyAsrBridge_nativeFeed(JNIEnv*, jobject, jbyteArray pcm) -> jstring`
     *
     * Expects 16 kHz mono 16-bit little-endian PCM bytes from [com.bilingo.audio.AudioRecorder].
     * Returns partial/final recognized transcript tokens once native ASR is wired.
     */
    fun nativeFeed(pcm: ByteArray): String {
        if (!initialized || pcm.isEmpty()) return ""
        return ""
    }

    /**
     * Intended JNI signature:
     * `Java_com_bilingo_jni_TinyAsrBridge_nativeSetLanguage(JNIEnv*, jobject, jstring languageCode) -> jboolean`
     *
     * Expected values: `"es"` (Spanish) or `"en"` (English).
     */
    fun nativeSetLanguage(languageCode: String): Boolean {
        if (languageCode.isBlank()) return false
        currentLanguage = languageCode
        return true
    }

    /**
     * Intended JNI signature:
     * `Java_com_bilingo_jni_TinyAsrBridge_nativeReset(JNIEnv*, jobject) -> void`
     */
    fun nativeReset() {
        // No-op in Kotlin stub.
    }

    /**
     * Intended JNI signature:
     * `Java_com_bilingo_jni_TinyAsrBridge_nativeRelease(JNIEnv*, jobject) -> void`
     */
    fun nativeRelease() {
        initialized = false
    }

    fun isInitialized(): Boolean = initialized

    fun activeLanguage(): String = currentLanguage
}
