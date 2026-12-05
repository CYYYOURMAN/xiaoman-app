package com.xiaoman.app

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream

/**
 * 按住说话用：16kHz / 单声道 / 16bit PCM 录音，停止时返回带 WAV 头的字节数组
 * （AI Hub /api/asr 要求 audio/wav 原始字节，<=60 秒）。
 */
class WavRecorder {
    private val sampleRate = 16000
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private val pcm = ByteArrayOutputStream()

    @Volatile
    private var running = false

    fun start(): Boolean {
        if (running) return true
        val min = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufferSize = maxOf(min, sampleRate)
        val rec = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }
        synchronized(pcm) { pcm.reset() }
        record = rec
        running = true
        runCatching { rec.startRecording() }
        thread = Thread {
            val buffer = ByteArray(bufferSize)
            while (running) {
                val read = runCatching { rec.read(buffer, 0, buffer.size) }.getOrDefault(-1)
                if (read > 0) {
                    synchronized(pcm) { pcm.write(buffer, 0, read) }
                } else if (read < 0) {
                    break
                }
            }
        }.also { it.isDaemon = true; it.start() }
        return true
    }

    /** 停录音并返回 WAV；太短（<0.3 秒）返回 null。 */
    fun stop(): ByteArray? {
        if (!running) return null
        running = false
        thread?.let { runCatching { it.join(800) } }
        thread = null
        record?.let {
            runCatching { it.stop() }
            it.release()
        }
        record = null
        val data = synchronized(pcm) { pcm.toByteArray() }
        if (data.size < sampleRate / 2) return null
        return toWav(data)
    }

    private fun toWav(pcmData: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val total = pcmData.size + 36
        fun le32(v: Int) = byteArrayOf(
            (v and 0xff).toByte(),
            ((v shr 8) and 0xff).toByte(),
            ((v shr 16) and 0xff).toByte(),
            ((v shr 24) and 0xff).toByte(),
        )
        fun le16(v: Int) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte())
        out.write("RIFF".toByteArray())
        out.write(le32(total))
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray())
        out.write(le32(16))
        out.write(le16(1))
        out.write(le16(1))
        out.write(le32(sampleRate))
        out.write(le32(sampleRate * 2))
        out.write(le16(2))
        out.write(le16(16))
        out.write("data".toByteArray())
        out.write(le32(pcmData.size))
        out.write(pcmData)
        return out.toByteArray()
    }
}
