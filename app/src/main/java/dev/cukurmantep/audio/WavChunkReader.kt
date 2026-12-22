package dev.cukurmantep.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Membaca WAV buatan [WavWriter] (PCM 16-bit mono 16 kHz, header 44 byte) per potongan
 * sebagai float [-1, 1], supaya video panjang tidak perlu dimuat utuh ke memori.
 * Kotlin murni.
 */
class WavChunkReader(file: File, val chunkSamples: Int) : Closeable {

    private val raf = RandomAccessFile(file, "r")
    private val bytes = ByteArray(chunkSamples * 2)
    private var nextSample = 0L

    val totalSamples: Long = (file.length() - WavWriter.HEADER_SIZE).coerceAtLeast(0) / 2

    /** Posisi awal potongan berikutnya, dalam milidetik. */
    val positionMs: Long get() = nextSample * 1000 / PcmConverter.TARGET_RATE

    init {
        require(chunkSamples > 0) { "chunkSamples harus positif" }
        raf.seek(WavWriter.HEADER_SIZE.toLong())
    }

    /** Pindah ke posisi [ms] dari awal audio. */
    fun seekTo(ms: Long) {
        nextSample = (ms * PcmConverter.TARGET_RATE / 1000).coerceIn(0L, totalSamples)
        raf.seek(WavWriter.HEADER_SIZE + nextSample * 2)
    }

    /** Mengisi [out] (ukuran minimal [chunkSamples]) dan mengembalikan jumlah sample; 0 jika habis. */
    fun read(out: FloatArray, maxSamples: Int = chunkSamples): Int {
        require(out.size >= chunkSamples) { "array output lebih kecil dari chunkSamples" }
        val wanted = minOf(minOf(chunkSamples, maxSamples).toLong(), totalSamples - nextSample).toInt()
        if (wanted <= 0) return 0

        raf.readFully(bytes, 0, wanted * 2)
        for (i in 0 until wanted) {
            val lo = bytes[2 * i].toInt() and 0xFF
            val hi = bytes[2 * i + 1].toInt() // bertanda
            out[i] = ((hi shl 8) or lo).toShort() / 32768f
        }
        nextSample += wanted
        return wanted
    }

    override fun close() = raf.close()
}
