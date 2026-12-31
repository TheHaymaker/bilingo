#ifndef BILINGO_TINYASR_JNI_H
#define BILINGO_TINYASR_JNI_H

#include <jni.h>

#ifdef __cplusplus
extern "C" {
#endif

JNIEXPORT jlong JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeLoad(
    JNIEnv* env,
    jclass clazz,
    jbyteArray asr,
    jbyteArray vad
);

JNIEXPORT jlong JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeLoadFile(
    JNIEnv* env,
    jclass clazz,
    jstring asrPath,
    jstring vadPath
);

JNIEXPORT jlong JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeNewSession(
    JNIEnv* env,
    jclass clazz,
    jlong models,
    jstring lang
);

JNIEXPORT jstring JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativePush(
    JNIEnv* env,
    jclass clazz,
    jlong models,
    jlong session,
    jbyteArray pcm
);

JNIEXPORT jstring JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeFinish(
    JNIEnv* env,
    jclass clazz,
    jlong session
);

JNIEXPORT void JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeFree(
    JNIEnv* env,
    jclass clazz,
    jlong models
);

JNIEXPORT void JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeSessionFree(
    JNIEnv* env,
    jclass clazz,
    jlong session
);

JNIEXPORT jstring JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeLang(
    JNIEnv* env,
    jclass clazz,
    jlong models
);

JNIEXPORT jint JNICALL
Java_com_bilingo_jni_TinyAsrBridge_nativeChunkMs(
    JNIEnv* env,
    jclass clazz,
    jlong models
);

#ifdef __cplusplus
}
#endif

#endif // BILINGO_TINYASR_JNI_H
