#include "tinyasr_jni.h"

#include <cstdint>
#include <string>

/*
 * Reference JNI implementation skeleton for TinyASR.
 *
 * Planned wiring when CMake / NDK is enabled:
 *   1. Add CMakeLists.txt referencing this file and the TinyASR static/shared library.
 *   2. Enable externalNativeBuild.cmake in app/build.gradle.kts.
 *   3. Call System.loadLibrary("tinyasr_jni") and switch TinyAsrBridge methods to `external`.
 *   4. Feed 16 kHz mono 16-bit little-endian PCM chunks from AudioRecorder into TinyASR.
 */

namespace {
bool g_initialized = false;
std::string g_model_path;
std::string g_language = "es";
} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeInit(
    JNIEnv* env,
    jobject /* thiz */,
    jstring model_path
) {
    if (model_path == nullptr) {
        return JNI_FALSE;
    }
    const char* path_chars = env->GetStringUTFChars(model_path, nullptr);
    if (path_chars == nullptr) {
        return JNI_FALSE;
    }
    g_model_path = path_chars;
    env->ReleaseStringUTFChars(model_path, path_chars);

    // Future: initialize TinyASR engine handle with g_model_path.
    g_initialized = !g_model_path.empty();
    return g_initialized ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeFeed(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray pcm
) {
    if (!g_initialized || pcm == nullptr) {
        return env->NewStringUTF("");
    }

    const jsize length = env->GetArrayLength(pcm);
    if (length <= 0) {
        return env->NewStringUTF("");
    }

    jbyte* pcm_bytes = env->GetByteArrayElements(pcm, nullptr);
    if (pcm_bytes == nullptr) {
        return env->NewStringUTF("");
    }

    // Future: reinterpret pcm_bytes as int16_t* (length / 2 samples at 16 kHz mono)
    // and stream into TinyASR, returning any newly decoded words.
    const auto* samples = reinterpret_cast<const int16_t*>(pcm_bytes);
    (void)samples;

    env->ReleaseByteArrayElements(pcm, pcm_bytes, JNI_ABORT);
    return env->NewStringUTF("");
}

JNIEXPORT jboolean JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeSetLanguage(
    JNIEnv* env,
    jobject /* thiz */,
    jstring language_code
) {
    if (language_code == nullptr) {
        return JNI_FALSE;
    }
    const char* lang_chars = env->GetStringUTFChars(language_code, nullptr);
    if (lang_chars == nullptr) {
        return JNI_FALSE;
    }
    g_language = lang_chars;
    env->ReleaseStringUTFChars(language_code, lang_chars);

    // Future: update TinyASR decoder language ("es" or "en").
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeReset(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    // Future: reset TinyASR stream state between sentences or mode flips.
}

JNIEXPORT void JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeRelease(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    // Future: destroy TinyASR engine handle and free native resources.
    g_initialized = false;
    g_model_path.clear();
}

} // extern "C"
