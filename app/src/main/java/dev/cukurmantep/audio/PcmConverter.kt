package dev.cukurmantep.audio

/**
 * Mengubah PCM 16-bit interleaved (kanal berapa pun, sample rate berapa pun)
 * menjadi PCM 16-bit mono pada sample rate target (default 16 kHz, format yang dipakai Whisper).
 *
 * Kotlin murni (tanpa Android) dan bekerja per potongan (streaming), jadi memori tetap kecil
 * walau videonya panjang.
 *
 * Resampling memakai rata-rata berbobot (box filter) atas rentang input yang tercakup tiap sample
 * output. Saat sample rate diturunkan, ini meredam aliasing secara sederhana.
 */
class PcmConverter(
    inputRate: Int,
    val channels: Int,
    outputRate: Int = TARGET_RATE,
) {
    init {
        require(inputRate > 0 && outputRate > 0) { "sample rate harus positif" }
        require(channels >= 1) { "jumlah kanal minimal 1" }
    }

    private val step = inputRate.toDouble() / outputRate
    private val outPerIn = outputRate.toDouble() / inputRate
    private var acc = 0.0
    private var filled = 0.0

    /** Ukuran array output yang aman untuk [feed] dengan sejumlah [frames] input. */
    fun maxOutputSize(frames: Int): Int = (frames * outPerIn).toInt() + 3

    /**
     * Memproses [length] sample dari [input] (interleaved), menulis hasil ke [output],
     * dan mengembalikan jumlah sample yang ditulis.
     */
    fun feed(input: ShortArray, length: Int, output: ShortArray): Int {
        require(length <= input.size) { "length melebihi ukuran input" }
        val frames = length / channels
        require(output.size >= maxOutputSize(frames)) { "array output terlalu kecil" }

        var n = 0
        var i = 0
        for (f in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) {
                sum += input[i++].toInt()
            }
            val mono = sum.toFloat() / (channels * 32768f)
            n = push(mono, output, n)
        }
        return n
    }

    /** Mengeluarkan sisa sample terakhir (0 atau 1 sample). Panggil sekali di akhir stream. */
    fun flush(output: ShortArray): Int {
        require(output.isNotEmpty()) { "array output terlalu kecil" }
        if (filled > FLUSH_MIN) {
            output[0] = toShort((acc / filled).toFloat())
            acc = 0.0
            filled = 0.0
            return 1
        }
        return 0
    }

    private fun push(x: Float, output: ShortArray, start: Int): Int {
        var n = start
        var left = 1.0 // bagian dari sample input ini yang belum dipakai
        while (left > EPS) {
            val need = step - filled
            if (left >= need - EPS) {
                acc += x * need
                output[n++] = toShort((acc / step).toFloat())
                acc = 0.0
                filled = 0.0
                left -= need
            } else {
                acc += x * left
                filled += left
                left = 0.0
            }
        }
        return n
    }

    private fun toShort(v: Float): Short =
        Math.round(v * 32768f).coerceIn(-32768, 32767).toShort()

    companion object {
        const val TARGET_RATE = 16_000
        private const val EPS = 1e-9
        private const val FLUSH_MIN = 1e-6
    }
}
