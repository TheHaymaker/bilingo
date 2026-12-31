package com.bilingo.mt

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.LongBuffer

/**
 * Offline neural machine translation (Spanish <-> English) using quantized ONNX OPUS-MT models
 * (Xenova/opus-mt-es-en + opus-mt-en-es) via ONNX Runtime, plus Google SentencePiece for
 * segmentation (via [SpmBridge]).
 *
 * Marian tokenization: SentencePiece segments text into pieces; each piece string is mapped to a
 * token id through the model's `vocab.json` (the SentencePiece model alone has a 32k vocab, the
 * model uses 65001 ids). Decoding is the reverse: ids -> piece strings -> SentencePiece join.
 */
class OfflineTranslator(private val context: Context) {

    enum class Direction(val tag: String) {
        ES_TO_EN("es-en"),
        EN_TO_ES("en-es")
    }

    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val loaded = HashMap<Direction, Model>()
    private val loadLock = Any()

    val isReady: Boolean get() = SpmBridge.isLoaded

    @Volatile
    var isPrepared: Boolean = false
        private set

    /** Extracts assets and loads the model for [direction] in the background (warm-up). */
    suspend fun prepare(direction: Direction) {
        // Same lock as translate(): loading one direction evicts the other, which must
        // never happen while a translation is using it.
        runLock.withLock {
            withContext(Dispatchers.IO) {
                runCatching { ensureModel(direction) }
            }
        }
    }

    suspend fun translate(text: String, direction: Direction): String = runLock.withLock {
        withContext(Dispatchers.Default) {
            if (!SpmBridge.isLoaded || text.isBlank()) return@withContext ""
            val model = ensureModel(direction) ?: return@withContext ""
            runCatching { runTranslate(model, text) }.onFailure {
                android.util.Log.e("OfflineTranslator", "translate failed", it)
            }.getOrDefault("")
        }
    }

    private val runLock = Mutex()

    // ---------------------------------------------------------------- model lifecycle

    private fun ensureModel(direction: Direction): Model? = synchronized(loadLock) {
        loaded[direction]?.let { return it }
        // Evict the other direction to keep RAM bounded (each direction ~113 MB of ONNX weights).
        loaded.entries.firstOrNull { it.key != direction }?.let { (k, m) ->
            loaded.remove(k)
            release(m)
        }
        loadModel(direction)?.also {
            loaded[direction] = it
            isPrepared = true
        }
    }

    private fun loadModel(direction: Direction): Model? {
        return try {
            val dir = File(context.filesDir, "mt/${direction.tag}").apply { mkdirs() }
            for (name in listOf("encoder_model_quantized.onnx", "decoder_model_quantized.onnx", "source.spm", "target.spm", "vocab.json")) {
                copyAsset("mt/${direction.tag}/$name", File(dir, name))
            }
            val srcSpm = SpmBridge.nativeLoadSpm(File(dir, "source.spm").absolutePath)
            val tgtSpm = SpmBridge.nativeLoadSpm(File(dir, "target.spm").absolutePath)
            if (srcSpm == 0L || tgtSpm == 0L) {
                if (srcSpm != 0L) SpmBridge.nativeFree(srcSpm)
                if (tgtSpm != 0L) SpmBridge.nativeFree(tgtSpm)
                return null
            }
            val vocabObj = JSONObject(File(dir, "vocab.json").readText())
            val pieceToId = HashMap<String, Long>(vocabObj.length())
            val idToPiece = HashMap<Long, String>(vocabObj.length())
            val keys = vocabObj.keys()
            while (keys.hasNext()) {
                val piece = keys.next()
                val id = vocabObj.getLong(piece)
                pieceToId[piece] = id
                idToPiece[id] = piece
            }
            val unkId = pieceToId["<unk>"] ?: 0L
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val encoder = env.createSession(File(dir, "encoder_model_quantized.onnx").absolutePath, opts)
            val decoder = env.createSession(File(dir, "decoder_model_quantized.onnx").absolutePath, opts)
            Model(encoder, decoder, srcSpm, tgtSpm, pieceToId, idToPiece, unkId)
        } catch (e: Exception) {
            android.util.Log.e("OfflineTranslator", "load failed for ${direction.tag}", e)
            null
        }
    }

    private fun release(model: Model) {
        runCatching { model.encoder.close() }
        runCatching { model.decoder.close() }
        runCatching { SpmBridge.nativeFree(model.srcSpm) }
        runCatching { SpmBridge.nativeFree(model.tgtSpm) }
    }

    // ---------------------------------------------------------------- inference

    private fun runTranslate(model: Model, text: String): String {
        val pieces = SpmBridge.nativeEncodePieces(model.srcSpm, text)
        val ids = LongArray(pieces.size + 1)
        for (i in pieces.indices) ids[i] = model.pieceToId[pieces[i]] ?: model.unkId
        ids[ids.lastIndex] = EOS

        val inputIds = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong()))
        val mask = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(LongArray(ids.size) { 1L }),
            longArrayOf(1, ids.size.toLong())
        )

        var encResult: OrtSession.Result? = null
        try {
            encResult = model.encoder.run(mapOf("input_ids" to inputIds, "attention_mask" to mask))
            val hidden = encResult.get("last_hidden_state").get() as OnnxTensor

            val decIds = ArrayList<Long>()
            decIds.add(DEC_START)
            for (step in 0 until MAX_LEN) {
                val decInput = OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(decIds.toLongArray()),
                    longArrayOf(1, decIds.size.toLong())
                )
                var decResult: OrtSession.Result? = null
                val nextId: Long = try {
                    decResult = model.decoder.run(
                        mapOf(
                            "input_ids" to decInput,
                            "encoder_hidden_states" to hidden,
                            "encoder_attention_mask" to mask
                        )
                    )
                    val logits = (decResult.get("logits").get() as OnnxTensor).floatBuffer
                    val offset = (decIds.size - 1) * VOCAB
                    var bestId = 0
                    var bestScore = Float.NEGATIVE_INFINITY
                    for (j in 0 until VOCAB) {
                        val score = if (j == BAD_TOKEN) -1e9f else logits[offset + j]
                        if (score > bestScore) {
                            bestScore = score
                            bestId = j
                        }
                    }
                    bestId.toLong()
                } finally {
                    decResult?.close()
                    decInput.close()
                }
                if (nextId == EOS) break
                decIds.add(nextId)
            }

            val outPieces = decIds.drop(1).mapNotNull { model.idToPiece[it] }
            return SpmBridge.nativeDecodePieces(model.tgtSpm, outPieces.toTypedArray())
        } finally {
            encResult?.close()
            inputIds.close()
            mask.close()
        }
    }

    // ---------------------------------------------------------------- assets

    private fun copyAsset(assetName: String, target: File) {
        if (target.exists() && target.length() > 0) return
        val tmp = File(target.parentFile, "${target.name}.tmp")
        context.assets.open(assetName).use { input ->
            tmp.outputStream().use { out -> input.copyTo(out) }
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private data class Model(
        val encoder: OrtSession,
        val decoder: OrtSession,
        val srcSpm: Long,
        val tgtSpm: Long,
        val pieceToId: Map<String, Long>,
        val idToPiece: Map<Long, String>,
        val unkId: Long
    )

    companion object {
        private const val EOS = 0L
        private const val DEC_START = 65000L
        private const val BAD_TOKEN = 65000
        private const val VOCAB = 65001
        private const val MAX_LEN = 64
    }
}
