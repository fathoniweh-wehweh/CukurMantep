package dev.cukurmantep.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Auto-tune sederhana: kenali nada, lalu geser ke nada terdekat (gaya PSOLA: potongan satu-dua
 * getaran disusun ulang lebih rapat atau renggang). root -1 = semua nada; 0 = C sampai 11 = B.
 */
class AutoTune(private val rate: Int, private val strength: Float, private val root: Int, private val minor: Boolean) {
    private val size = 16384
    private val mask = size - 1
    private val input = FloatArray(size)
    private val output = FloatArray(size)
    private val maxPeriod = rate / 70
    private val delay = 3 * maxPeriod
    private val step = maxOf(1, rate / 12000)
    private val slowRate = rate / step
    private val window = 512
    private val minLag = slowRate / 500
    private val maxLag = slowRate / 70
    private val frame = FloatArray(window + maxLag + 1)
    private val diff = FloatArray(maxLag + 1)
    private var n = 0
    private var synth = 0.0
    private var mark = 0.0
    private var period = rate / 200.0
    private var ratio = 1.0

    fun run(block: ShortArray, count: Int): ShortArray {
        val result = ShortArray(count)
        var made = 0
        for (i in 0 until count) {
            val skip = n < delay
            val y = next(block[i] / 32768f)
            if (!skip) result[made++] = (y * 32767).toInt().coerceIn(-32768, 32767).toShort()
        }
        return result.copyOf(made)
    }

    /** Sisa suara yang masih tertahan di dalam. */
    fun finish(): ShortArray = run(ShortArray(delay), delay)

    private fun next(x: Float): Float {
        input[n and mask] = x
        if (n % 512 == 0) analyse()
        while (synth <= n - 2 * maxPeriod) grain()
        val t = n - delay
        val y = output[t and mask]
        output[t and mask] = 0f
        n++
        return y
    }

    private fun grain() {
        val p = period
        while (mark + p / 2 < synth) mark += p
        while (mark - p / 2 > synth) mark -= p
        val half = p.toInt()
        val from = mark.roundToInt()
        val to = synth.roundToInt()
        for (k in -half until half) {
            val w = 0.5f + 0.5f * cos(PI * k / half).toFloat()
            output[(to + k) and mask] += input[(from + k) and mask] * w / ratio.toFloat()
        }
        synth += p / ratio
    }

    private fun analyse() {
        val start = n - frame.size * step
        for (i in frame.indices) {
            var sum = 0f
            for (j in 0 until step) sum += input[(start + i * step + j) and mask]
            frame[i] = sum / step
        }
        var total = 0f
        var lag = 0
        for (t in 1..maxLag) {
            var d = 0f
            for (i in 0 until window) {
                val e = frame[i] - frame[i + t]
                d += e * e
            }
            total += d
            diff[t] = if (total > 0f) d * t / total else 1f
        }
        var loud = 0f
        for (i in 0 until window) loud += abs(frame[i])
        var t = minLag
        while (t < maxLag && loud / window > 0.005f) {
            if (diff[t] < 0.15f) {
                while (t + 1 < maxLag && diff[t + 1] < diff[t]) t++
                lag = t
                break
            }
            t++
        }
        // Konsonan, desis, atau diam: jangan diubah.
        if (lag == 0) {
            period = rate / 200.0
            ratio = 1.0
            return
        }
        period = (lag * step).toDouble().coerceAtMost(maxPeriod.toDouble())
        val note = 69 + 12 * ln(rate / period / 440.0) / ln(2.0)
        val wanted = 2.0.pow((nearest(note) - note) * strength / 12)
        ratio += (wanted - ratio) * (0.15 + 0.85 * strength)
    }

    private fun nearest(note: Double): Int {
        val scale = if (minor) intArrayOf(0, 2, 3, 5, 7, 8, 10) else intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val center = note.roundToInt()
        return (center - 2..center + 2)
            .filter { root < 0 || ((it - root) % 12 + 12) % 12 in scale }
            .minByOrNull { abs(it - note) } ?: center
    }
}
