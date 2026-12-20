package dev.cukurmantep.audio

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Menulis WAV PCM 16-bit mono secara streaming. Header diperbaiki saat [close]. */
class WavWriter(
    private val file: File,
    private val sampleRate: Int = PcmConverter.TARGET_RATE,
) : Closeable {

    private val out = BufferedOutputStream(FileOutputStream(file), 64 * 1024)
    private var dataBytes = 0L
    private var closed = false
    private var scratch = ByteArray(0)

    init {
        out.write(ByteArray(HEADER_SIZE))
    }

    val samplesWritten: Long get() = dataBytes / 2

    fun write(samples: ShortArray, count: Int) {
        if (count <= 0) return
        if (scratch.size < count * 2) scratch = ByteArray(count * 2)
        for (i in 0 until count) {
            val s = samples[i].toInt()
            scratch[2 * i] = s.toByte()
            scratch[2 * i + 1] = (s shr 8).toByte()
        }
        out.write(scratch, 0, count * 2)
        dataBytes += count * 2L
    }

    override fun close() {
        if (closed) return
        closed = true
        out.close()
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header(dataBytes, sampleRate))
        }
    }

    companion object {
        const val HEADER_SIZE = 44

        fun header(
            dataBytes: Long,
            sampleRate: Int,
            channels: Int = 1,
            bitsPerSample: Int = 16,
        ): ByteArray {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val blockAlign = channels * bitsPerSample / 8
            val buf = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            buf.put("RIFF".toByteArray(Charsets.US_ASCII))
            buf.putInt((36 + dataBytes).toInt())
            buf.put("WAVE".toByteArray(Charsets.US_ASCII))
            buf.put("fmt ".toByteArray(Charsets.US_ASCII))
            buf.putInt(16)
            buf.putShort(1.toShort()) // PCM
            buf.putShort(channels.toShort())
            buf.putInt(sampleRate)
            buf.putInt(byteRate)
            buf.putShort(blockAlign.toShort())
            buf.putShort(bitsPerSample.toShort())
            buf.put("data".toByteArray(Charsets.US_ASCII))
            buf.putInt(dataBytes.toInt())
            return buf.array()
        }
    }
}
