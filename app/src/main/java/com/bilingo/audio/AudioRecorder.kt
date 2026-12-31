package com.bilingo.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Skeleton 16 kHz mono 16-bit PCM audio capture helper backed by [AudioRecord].
 *
 * This class is the planned wiring point for feeding live microphone audio into
 * the TinyASR C API via JNI (`TinyAsrBridge.nativeFeed(pcmChunk)`).
 */
class AudioRecorder(
    private val context: Context
) {
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null

    @Volatile
    var isRecording: Boolean = false
        private set

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Starts streaming 16 kHz mono PCM16 frames to [onPcmChunk].
     *
     * @param scope CoroutineScope owning the background capture job.
     * @param onPcmChunk Callback receiving raw little-endian 16-bit PCM bytes and byte count.
     *                   In future TinyASR integration, pass this directly to `TinyAsrBridge.nativeFeed`.
     * @return true if capture started, false if permission is missing or AudioRecord failed to initialize.
     */
    fun start(
        scope: CoroutineScope,
        onPcmChunk: (pcm: ByteArray, bytesRead: Int) -> Unit
    ): Boolean {
        if (isRecording) return true
        if (!hasRecordPermission()) return false

        val minBufferSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            CHANNEL_CONFIG,
            AUDIO_FORMAT
        )
        if (minBufferSize <= 0) return false

        val bufferSize = maxOf(minBufferSize * 2, CHUNK_BYTES)
        val recorder = createAudioRecord(bufferSize) ?: return false

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        audioRecord = recorder
        isRecording = true

        captureJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(CHUNK_BYTES)
            try {
                recorder.startRecording()
                while (isActive && isRecording) {
                    val bytesRead = recorder.read(buffer, 0, buffer.size)
                    if (bytesRead > 0) {
                        onPcmChunk(buffer.copyOf(bytesRead), bytesRead)
                    } else if (bytesRead < 0) {
                        break
                    }
                }
            } finally {
                isRecording = false
                runCatching {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop()
                    }
                }
            }
        }

        return true
    }

    fun stop() {
        isRecording = false
        captureJob?.cancel()
        captureJob = null
        audioRecord?.let { recorder ->
            runCatching {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            }
        }
    }

    fun release() {
        stop()
        audioRecord?.release()
        audioRecord = null
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferSize: Int): AudioRecord? {
        return try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE_HZ,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT

        // 100 ms of 16 kHz mono 16-bit PCM = 1600 samples * 2 bytes = 3200 bytes.
        const val CHUNK_BYTES = 3_200
    }
}
