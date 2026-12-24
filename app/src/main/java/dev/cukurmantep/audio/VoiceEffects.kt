package dev.cukurmantep.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Nilai 0..100 (persen). pitch 1 = suara asli. */
data class EffectSettings(
    val noise: Int, val bass: Int, val treble: Int, val echo: Int, val studio: Int, val pitch: Float,
    val tune: Int = 0, val root: Int = -1, val minor: Boolean = false,
)

/** Efek suara sederhana, diproses sedikit demi sedikit supaya hemat RAM. Hasilnya WAV mono 16-bit. */
object VoiceEffects {
    private const val HEADROOM = 0.25f

    private class Biquad(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
        private val c = floatArrayOf((b0 / a0).toFloat(), (b1 / a0).toFloat(), (b2 / a0).toFloat(), (a1 / a0).toFloat(), (a2 / a0).toFloat())
        private var z1 = 0f
        private var z2 = 0f
        fun run(x: Float): Float {
            val y = c[0] * x + z1
            z1 = c[1] * x - c[3] * y + z2
            z2 = c[2] * x - c[4] * y
            return y
        }
    }

    private fun highPass(rate: Int): Biquad {
        val w = 2 * Math.PI * 80 / rate
        val alpha = sin(w) / sqrt(2.0)
        val k = cos(w)
        return Biquad((1 + k) / 2, -(1 + k), (1 + k) / 2, 1 + alpha, -2 * k, 1 - alpha)
    }

    /** low = true menambah nada rendah (tebal), false menambah nada tinggi (treble). */
    private fun shelf(rate: Int, hz: Int, db: Double, low: Boolean): Biquad {
        val a = 10.0.pow(db / 40)
        val w = 2 * Math.PI * hz / rate
        val k = cos(w)
        val beta = sqrt(a) * sin(w) * sqrt(2.0)
        val s = if (low) 1.0 else -1.0
        return Biquad(
            a * ((a + 1) - s * (a - 1) * k + beta),
            s * 2 * a * ((a - 1) - s * (a + 1) * k),
            a * ((a + 1) - s * (a - 1) * k - beta),
            (a + 1) + s * (a - 1) * k + beta,
            -s * 2 * ((a - 1) + s * (a + 1) * k),
            (a + 1) + s * (a - 1) * k - beta,
        )
    }

    private class Delay(rate: Int, ms: Float) {
        val buffer = FloatArray((rate * ms / 1000).toInt().coerceAtLeast(1))
        var at = 0
        fun read() = buffer[at]
        fun push(x: Float) {
            buffer[at] = x
            at = (at + 1) % buffer.size
        }
    }

    private class Chain(rate: Int, private val s: EffectSettings) {
        private val cut = highPass(rate)
        private val low = shelf(rate, 180, s.bass * 0.09, true)
        private val high = shelf(rate, 4000, s.treble * 0.09, false)
        private val echo = Delay(rate, 250f)
        private val combs = floatArrayOf(29.7f, 37.1f, 41.1f, 43.7f).map { Delay(rate, it) }
        private val passes = floatArrayOf(5f, 1.7f).map { Delay(rate, it) }
        private val release = 1f - 1f / (rate * 0.08f)
        private val smooth = 1f / (rate * 0.01f)
        private var envelope = 0f
        private var gate = 1f

        fun run(input: Float): Float {
            var x = input
            if (s.noise > 0) {
                x = cut.run(x)
                // Bagian yang pelan (biasanya desis saat diam) dikecilkan.
                envelope = maxOf(abs(x), envelope * release)
                val quiet = envelope < 0.005f + 0.0004f * s.noise
                gate += ((if (quiet) 1f - 0.009f * s.noise else 1f) - gate) * smooth
                x *= gate
            }
            if (s.bass > 0) x = low.run(x)
            if (s.treble > 0) x = high.run(x)
            var out = x
            if (s.echo > 0) {
                val e = echo.read()
                echo.push(x + e * 0.35f)
                out += e * s.echo * 0.006f
            }
            if (s.studio > 0) {
                var room = 0f
                for (c in combs) {
                    val y = c.read()
                    c.push(x + y * 0.75f)
                    room += y * 0.25f
                }
                for (p in passes) {
                    val d = p.read()
                    val y = d - 0.7f * room
                    p.push(room + 0.7f * y)
                    room = y
                }
                out += room * s.studio * 0.0035f
            }
            return out
        }
    }

    private class Format(val rate: Int, val channels: Int, val bytes: Long)

    private fun little(input: DataInputStream, n: Int): Long {
        var v = 0L
        for (i in 0 until n) v = v or (input.readUnsignedByte().toLong() shl (8 * i))
        return v
    }

    private fun skip(input: DataInputStream, n: Long) {
        var left = n
        while (left > 0) {
            val k = input.skip(left)
            if (k <= 0) error("File suara rusak")
            left -= k
        }
    }

    private fun header(input: DataInputStream): Format {
        skip(input, 12)
        var rate = 0
        var channels = 0
        while (true) {
            val id = String(ByteArray(4).also { input.readFully(it) })
            val size = little(input, 4)
            if (id == "data") {
                check(rate > 0 && channels > 0) { "Format tidak dikenali" }
                return Format(rate, channels, size)
            }
            if (id == "fmt ") {
                little(input, 2)
                channels = little(input, 2).toInt()
                rate = little(input, 4).toInt()
                skip(input, 6)
                check(little(input, 2) == 16L) { "Hanya WAV 16-bit" }
                skip(input, size - 16 + (size and 1))
            } else {
                skip(input, size + (size and 1))
            }
        }
    }

    fun process(source: InputStream, output: File, s: EffectSettings) {
        val temp = File(output.path + ".tmp")
        var peak = 0f
        var rate = 0
        try {
            DataInputStream(BufferedInputStream(source)).use { input ->
                val f = header(input)
                rate = f.rate
                val chain = Chain(rate, s)
                WavWriter(temp, rate).use { wav ->
                    var samples = ShortArray(8192)
                    fun emit(block: ShortArray, count: Int) {
                        if (samples.size < count) samples = ShortArray(count)
                        for (i in 0 until count) {
                            val y = chain.run(block[i] / 32768f)
                            peak = maxOf(peak, abs(y))
                            samples[i] = (y * HEADROOM * 32767).toInt().coerceIn(-32768, 32767).toShort()
                        }
                        wav.write(samples, count)
                    }
                    val sonic = if (s.pitch == 1f) null else SonicAudioProcessor().apply {
                        setPitch(s.pitch)
                        configure(AudioProcessor.AudioFormat(rate, 1, C.ENCODING_PCM_16BIT))
                        flush()
                    }
                    fun drain(p: SonicAudioProcessor) {
                        while (true) {
                            val out = p.output
                            if (!out.hasRemaining()) return
                            val view = out.order(ByteOrder.nativeOrder()).asShortBuffer()
                            val block = ShortArray(view.remaining()).also { view.get(it) }
                            out.position(out.limit())
                            emit(block, block.size)
                        }
                    }
                    fun shift(block: ShortArray, count: Int) {
                        if (sonic == null) return emit(block, count)
                        val buffer = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder())
                        buffer.asShortBuffer().put(block, 0, count)
                        while (buffer.hasRemaining()) {
                            sonic.queueInput(buffer)
                            drain(sonic)
                        }
                    }
                    val tuner = if (s.tune == 0) null else AutoTune(rate, s.tune / 100f, s.root, s.minor)
                    fun feed(block: ShortArray, count: Int) {
                        if (tuner == null) return shift(block, count)
                        val tuned = tuner.run(block, count)
                        if (tuned.isNotEmpty()) shift(tuned, tuned.size)
                    }
                    val frame = 2 * f.channels
                    val raw = ByteArray(2048 * frame)
                    val mono = ShortArray(2048)
                    var left = f.bytes
                    while (left >= frame) {
                        val count = (minOf(left, raw.size.toLong()) / frame).toInt()
                        input.readFully(raw, 0, count * frame)
                        left -= count * frame
                        val data = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until count) {
                            var sum = 0
                            for (c in 0 until f.channels) sum += data.getShort(i * frame + 2 * c)
                            mono[i] = (sum / f.channels).toShort()
                        }
                        feed(mono, count)
                    }
                    if (tuner != null) {
                        val rest = tuner.finish()
                        shift(rest, rest.size)
                    }
                    if (sonic != null) {
                        sonic.queueEndOfStream()
                        while (!sonic.isEnded) drain(sonic)
                    }
                    // Sisa gema di ujung rekaman.
                    if (s.echo > 0 || s.studio > 0) repeat(rate * 3 / 2 / 2048) { emit(ShortArray(2048), 2048) }
                }
            }
            // Putaran kedua: ratakan volume tanpa membuat suara pecah.
            val gain = if (peak > 0f) minOf(0.89f / peak, 8f) / HEADROOM else 1f
            DataInputStream(BufferedInputStream(temp.inputStream())).use { input ->
                var left = header(input).bytes / 2
                WavWriter(output, rate).use { wav ->
                    val block = ShortArray(4096)
                    while (left > 0) {
                        val n = minOf(left, block.size.toLong()).toInt()
                        for (i in 0 until n) {
                            block[i] = (little(input, 2).toShort() * gain).toInt().coerceIn(-32768, 32767).toShort()
                        }
                        wav.write(block, n)
                        left -= n
                    }
                }
            }
        } finally {
            temp.delete()
        }
    }
}
