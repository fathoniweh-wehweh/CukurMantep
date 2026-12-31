package dev.cukurmantep

import dev.cukurmantep.audio.WavWriter
import java.io.File

/** File WAV hening sepanjang [ms] di [dir]; dipakai ulang bila sudah ada. */
fun silenceFile(dir: File, ms: Long, rate: Int = 48_000, channels: Int = 2): File {
    val file = File(dir, "hening_${ms}_${rate}_$channels.wav")
    val bytes = ms * rate / 1000 * channels * 2
    if (file.length() != WavWriter.HEADER_SIZE + bytes) {
        file.outputStream().use { out ->
            out.write(WavWriter.header(bytes, rate, channels))
            val zero = ByteArray(64 * 1024)
            var left = bytes
            while (left > 0) {
                val n = minOf(left, zero.size.toLong()).toInt()
                out.write(zero, 0, n)
                left -= n
            }
        }
    }
    return file
}
