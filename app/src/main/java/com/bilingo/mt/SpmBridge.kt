package com.bilingo.mt

/**
 * JNI bridge to `libspm_jni.so` (Google SentencePiece), used for segmenting text into
 * pieces (encode) and joining pieces back into text (decode) for the offline Marian
 * translation models. The piece<->token-id mapping lives in `OfflineTranslator` via
 * each model's `vocab.json`.
 */
object SpmBridge {

    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        isLoaded = runCatching {
            System.loadLibrary("spm_jni")
            true
        }.getOrDefault(false)
    }

    @JvmStatic
    external fun nativeLoadSpm(path: String): Long

    @JvmStatic
    external fun nativeEncodePieces(handle: Long, text: String): Array<String>

    @JvmStatic
    external fun nativeDecodePieces(handle: Long, pieces: Array<String>): String

    @JvmStatic
    external fun nativeFree(handle: Long)
}
