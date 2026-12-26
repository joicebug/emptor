package com.emptor.app.entry

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 通用端内麦克风录音器（标准 Android AudioRecord，16kHz / 单声道 / 16-bit PCM → 标准 WAV）。
 *
 * 完全不依赖小米/谷歌/百度等第三方系统语音识别 Activity，在任意 Android 10–15 手机、平板与模拟器上通用。
 */
internal class VoiceRecorder {
    private val recording = AtomicBoolean(false)
    private var worker: Thread? = null
    private var pcmBuffer = ByteArrayOutputStream()

    val isRecording: Boolean get() = recording.get()

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (recording.get()) return false
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return false
        val bufferSize = maxOf(minBuf * 2, SAMPLE_RATE)
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (_: Exception) {
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }
        pcmBuffer = ByteArrayOutputStream()
        recording.set(true)
        try {
            record.startRecording()
        } catch (_: Exception) {
            recording.set(false)
            record.release()
            return false
        }
        worker = Thread {
            val chunk = ByteArray(4096)
            try {
                while (recording.get() && pcmBuffer.size() < MAX_PCM_BYTES) {
                    val read = record.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        synchronized(pcmBuffer) { pcmBuffer.write(chunk, 0, read) }
                    } else if (read < 0) {
                        break
                    }
                }
            } finally {
                runCatching { record.stop() }
                runCatching { record.release() }
                recording.set(false)
            }
        }.apply {
            name = "emptor-voice-recorder"
            start()
        }
        return true
    }

    fun stopAndBuildWav(): ByteArray? {
        recording.set(false)
        runCatching { worker?.join(1_500L) }
        worker = null
        val pcm = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        if (pcm.size < MIN_PCM_BYTES) return null
        return wrapAsWav(pcm)
    }

    fun cancel() {
        recording.set(false)
        runCatching { worker?.join(1_000L) }
        worker = null
        synchronized(pcmBuffer) { pcmBuffer.reset() }
    }

    private fun wrapAsWav(pcm: ByteArray): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = SAMPLE_RATE * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(SAMPLE_RATE)
            putInt(byteRate)
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()
        return ByteArray(header.size + pcm.size).apply {
            System.arraycopy(header, 0, this, 0, header.size)
            System.arraycopy(pcm, 0, this, header.size, pcm.size)
        }
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val MIN_PCM_BYTES = 16_000 / 4 * 2 // 至少 0.25 秒
        const val MAX_PCM_BYTES = 16_000 * 30 * 2 // 最多 30 秒
    }
}
