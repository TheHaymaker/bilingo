#ifndef BILINGO_TINYASR_JNI_H
#define BILINGO_TINYASR_JNI_H

/*
 * Reference JNI header for future TinyASR C API integration.
 * Not referenced by app/build.gradle.kts in this pure-Kotlin/Compose milestone.
 */

#include <jni.h>

#ifdef __cplusplus
extern "C" {
#endif

JNIEXPORT jboolean JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeInit(
    JNIEnv* env,
    jobject thiz,
    jstring model_path
);

JNIEXPORT jstring JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeFeed(
    JNIEnv* env,
    jobject thiz,
    jbyteArray pcm
);

JNIEXPORT jboolean JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeSetLanguage(
    JNIEnv* env,
    jobject thiz,
    jstring language_code
);

JNIEXPORT void JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeReset(
    JNIEnv* env,
    jobject thiz
);

JNIEXPORT void JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeRelease(
    JNIEnv* env,
    jobject thiz
);

#ifdef __cplusplus
}
#endif

#endif // BILINGO_TINYASR_JNI_H
