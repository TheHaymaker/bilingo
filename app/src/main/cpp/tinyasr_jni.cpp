#include "tinyasr_jni.h"
#include "tinyasr.h"

#if !defined(_GNU_SOURCE)
#define _GNU_SOURCE
#endif

#include <android/log.h>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#if defined(__ANDROID__)
#include <sched.h>
#endif

namespace {

constexpr const char* kLogTag = "TinyAsrJni";

/**
 * Pins the calling thread to the big (fast) cores on Android and returns the number of
 * big cores found (0 = unknown / nothing pinned). Matches the guidance in tinyasr.h:
 * the extra worker threads inherit this affinity from the thread that first runs a
 * parallel step, so push/pin both need to happen on the same capture thread.
 */
int pin_to_big_cores() {
#if defined(__ANDROID__)
    int cap[CPU_SETSIZE];
    int n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE* f = fopen(path, "r");
        if (f == nullptr) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) {
        if (max > 0 && cap[i] * 10 >= max * 9) {
            CPU_SET(i, &set);
            big++;
        }
    }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
#else
    return 0;
#endif
}

int detect_big_core_count() {
#if defined(__ANDROID__)
    int cap[CPU_SETSIZE];
    int n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE* f = fopen(path, "r");
        if (f == nullptr) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    for (int i = 0; i < n; i++) {
        if (max > 0 && cap[i] * 10 >= max * 9) big++;
    }
    return big;
#else
    return 0;
#endif
}

std::mutex g_registry_mutex;
std::atomic<jlong> g_next_handle{1};
std::unordered_map<jlong, tinyasr_models*> g_models;
std::unordered_map<jlong, tinyasr_session*> g_sessions;
std::string g_last_error;

jlong next_handle() {
    jlong id = g_next_handle.fetch_add(1, std::memory_order_relaxed);
    if (id == 0) {
        id = g_next_handle.fetch_add(1, std::memory_order_relaxed);
    }
    return id;
}

tinyasr_models* find_models(jlong key) {
    if (key == 0) return nullptr;
    std::lock_guard<std::mutex> lock(g_registry_mutex);
    auto it = g_models.find(key);
    return (it != g_models.end()) ? it->second : nullptr;
}

tinyasr_session* find_session(jlong key) {
    if (key == 0) return nullptr;
    std::lock_guard<std::mutex> lock(g_registry_mutex);
    auto it = g_sessions.find(key);
    return (it != g_sessions.end()) ? it->second : nullptr;
}

void record_error(JNIEnv* env, const char* context, const char* err_msg) {
    const char* safe_msg = (err_msg != nullptr && err_msg[0] != '\0') ? err_msg : "unknown error";
    __android_log_print(ANDROID_LOG_ERROR, kLogTag, "%s failed: %s", context, safe_msg);

    {
        std::lock_guard<std::mutex> lock(g_registry_mutex);
        g_last_error = safe_msg;
    }

    // Copy error text into a temporary JNI UTF string to validate UTF-8 encoding, then release.
    if (env != nullptr) {
        jstring err_str = env->NewStringUTF(safe_msg);
        if (err_str != nullptr) {
            env->DeleteLocalRef(err_str);
        }
    }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeLoad(
    JNIEnv* env,
    jclass /* clazz */,
    jbyteArray asr,
    jbyteArray vad
) {
    if (env == nullptr || asr == nullptr || vad == nullptr) {
        return 0;
    }

    const jsize asr_len = env->GetArrayLength(asr);
    const jsize vad_len = env->GetArrayLength(vad);
    if (asr_len <= 0 || vad_len <= 0) {
        record_error(env, "tinyasr_load", "empty model or VAD buffer");
        return 0;
    }

    jbyte* asr_bytes = env->GetByteArrayElements(asr, nullptr);
    if (asr_bytes == nullptr) {
        return 0;
    }
    jbyte* vad_bytes = env->GetByteArrayElements(vad, nullptr);
    if (vad_bytes == nullptr) {
        env->ReleaseByteArrayElements(asr, asr_bytes, JNI_ABORT);
        return 0;
    }

    char err[512] = {0};
    tinyasr_models* models = tinyasr_load(
        reinterpret_cast<const uint8_t*>(asr_bytes),
        static_cast<size_t>(asr_len),
        reinterpret_cast<const uint8_t*>(vad_bytes),
        static_cast<size_t>(vad_len),
        err,
        sizeof(err)
    );

    env->ReleaseByteArrayElements(vad, vad_bytes, JNI_ABORT);
    env->ReleaseByteArrayElements(asr, asr_bytes, JNI_ABORT);

    if (models == nullptr) {
        record_error(env, "tinyasr_load", err);
        return 0;
    }

    const jlong key = next_handle();
    {
        std::lock_guard<std::mutex> lock(g_registry_mutex);
        g_models[key] = models;
    }
    return key;
}

JNIEXPORT jlong JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeLoadFile(
    JNIEnv* env,
    jclass /* clazz */,
    jstring asrPath,
    jstring vadPath
) {
    if (env == nullptr || asrPath == nullptr || vadPath == nullptr) {
        return 0;
    }

    const char* asr_chars = env->GetStringUTFChars(asrPath, nullptr);
    if (asr_chars == nullptr) {
        return 0;
    }
    const char* vad_chars = env->GetStringUTFChars(vadPath, nullptr);
    if (vad_chars == nullptr) {
        env->ReleaseStringUTFChars(asrPath, asr_chars);
        return 0;
    }

    char err[512] = {0};
    tinyasr_models* models = tinyasr_load_file(asr_chars, vad_chars, err, sizeof(err));

    env->ReleaseStringUTFChars(vadPath, vad_chars);
    env->ReleaseStringUTFChars(asrPath, asr_chars);

    if (models == nullptr) {
        record_error(env, "tinyasr_load_file", err);
        return 0;
    }

    // Streams the .tzf one tensor at a time (low RAM) and enables big-core worker threads.
    const int big = detect_big_core_count();
    tinyasr_set_threads(models, big > 0 ? static_cast<uint32_t>(big) : 1u);

    const jlong key = next_handle();
    {
        std::lock_guard<std::mutex> lock(g_registry_mutex);
        g_models[key] = models;
    }
    return key;
}

JNIEXPORT jlong JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeNewSession(
    JNIEnv* env,
    jclass /* clazz */,
    jlong models_key,
    jstring lang
) {
    if (env == nullptr || lang == nullptr) {
        return 0;
    }

    tinyasr_models* models = find_models(models_key);
    if (models == nullptr) {
        record_error(env, "tinyasr_session_new", "invalid models handle");
        return 0;
    }

    const char* lang_chars = env->GetStringUTFChars(lang, nullptr);
    if (lang_chars == nullptr) {
        return 0;
    }
    std::string lang_copy(lang_chars);
    env->ReleaseStringUTFChars(lang, lang_chars);

    char err[512] = {0};
    tinyasr_session* session = tinyasr_session_new(
        models,
        lang_copy.c_str(),
        nullptr, /* clock */
        1,       /* beam: greedy streaming */
        0,       /* low_cpu */
        err,
        sizeof(err)
    );

    if (session == nullptr) {
        record_error(env, "tinyasr_session_new", err);
        return 0;
    }

    const jlong key = next_handle();
    {
        std::lock_guard<std::mutex> lock(g_registry_mutex);
        g_sessions[key] = session;
    }
    return key;
}

JNIEXPORT jstring JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativePush(
    JNIEnv* env,
    jclass /* clazz */,
    jlong models_key,
    jlong session_key,
    jbyteArray pcm
) {
    if (env == nullptr) {
        return nullptr;
    }
    (void)models_key;

    // Pin this capture thread (AudioRecord loop thread) to the phone's big cores once.
    static thread_local bool pinned = false;
    if (!pinned) {
        pin_to_big_cores();
        pinned = true;
    }

    tinyasr_session* session = find_session(session_key);
    if (session == nullptr || pcm == nullptr) {
        return env->NewStringUTF("[]");
    }

    const jsize byte_len = env->GetArrayLength(pcm);
    const size_t sample_count = (byte_len > 1) ? static_cast<size_t>(byte_len / 2) : 0;
    if (sample_count == 0) {
        return env->NewStringUTF("[]");
    }

    jbyte* raw = env->GetByteArrayElements(pcm, nullptr);
    if (raw == nullptr) {
        return env->NewStringUTF("[]");
    }

    // Convert 16 kHz mono signed 16-bit little-endian PCM to float [-1.0, 1.0].
    std::vector<float> floats(sample_count);
    const auto* bytes = reinterpret_cast<const uint8_t*>(raw);
    for (size_t i = 0; i < sample_count; ++i) {
        const uint16_t lo = static_cast<uint16_t>(bytes[2 * i]);
        const uint16_t hi = static_cast<uint16_t>(bytes[2 * i + 1]);
        const int16_t sample = static_cast<int16_t>(lo | (hi << 8));
        floats[i] = static_cast<float>(sample) / 32768.0f;
    }

    env->ReleaseByteArrayElements(pcm, raw, JNI_ABORT);

    const char* events = tinyasr_session_push(session, floats.data(), floats.size());
    return env->NewStringUTF(events != nullptr ? events : "[]");
}

JNIEXPORT jstring JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeFinish(
    JNIEnv* env,
    jclass /* clazz */,
    jlong session_key
) {
    if (env == nullptr) {
        return nullptr;
    }

    tinyasr_session* session = find_session(session_key);
    if (session == nullptr) {
        return env->NewStringUTF("[]");
    }

    const char* events = tinyasr_session_finish(session);
    return env->NewStringUTF(events != nullptr ? events : "[]");
}

JNIEXPORT void JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeFree(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong models_key
) {
    if (models_key == 0) {
        return;
    }

    tinyasr_models* models = nullptr;
    {
        std::lock_guard<std::mutex> lock(g_registry_mutex);
        auto it = g_models.find(models_key);
        if (it != g_models.end()) {
            models = it->second;
            g_models.erase(it);
        }
    }

    if (models != nullptr) {
        tinyasr_free(models);
    }
}

JNIEXPORT void JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeSessionFree(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong session_key
) {
    if (session_key == 0) {
        return;
    }

    tinyasr_session* session = nullptr;
    {
        std::lock_guard<std::mutex> lock(g_registry_mutex);
        auto it = g_sessions.find(session_key);
        if (it != g_sessions.end()) {
            session = it->second;
            g_sessions.erase(it);
        }
    }

    if (session != nullptr) {
        tinyasr_session_free(session);
    }
}

JNIEXPORT jstring JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeLang(
    JNIEnv* env,
    jclass /* clazz */,
    jlong models_key
) {
    if (env == nullptr) {
        return nullptr;
    }

    tinyasr_models* models = find_models(models_key);
    if (models == nullptr) {
        return env->NewStringUTF("");
    }

    const char* lang = tinyasr_lang(models, 0);
    return env->NewStringUTF(lang != nullptr ? lang : "");
}

JNIEXPORT jint JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeChunkMs(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong models_key
) {
    tinyasr_models* models = find_models(models_key);
    if (models == nullptr) {
        return 0;
    }
    return static_cast<jint>(tinyasr_chunk_ms(models));
}

} // extern "C"
