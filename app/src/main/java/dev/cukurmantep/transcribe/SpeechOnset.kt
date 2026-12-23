package dev.cukurmantep.transcribe

import dev.cukurmantep.audio.PcmConverter
import kotlin.math.sqrt

/**
 * Membetulkan waktu mulai kalimat pertama. Whisper hampir selalu memberi kalimat pertama
 * waktu mulai 0, walaupun ucapannya baru terdengar beberapa detik kemudian (jeda awal klip,
 * intro musik). Kalimat berikutnya tidak disentuh. Kotlin murni, tanpa model tambahan.
 *
 * 1. Bagian hening di awal dilewati, dilihat dari keras suaranya.
 * 2. Bila kalimatnya masih jauh lebih lama dari yang wajar untuk panjang teksnya (awalnya
 *    berisi musik atau suara bising), waktu mulai dihitung mundur dari waktu selesainya.
 */
object SpeechOnset {

    private const val FRAME_MS = 30
    private const val PRE_ROLL_MS = 150L
    private const val MIN_SHOW_MS = 500L
    private const val MIN_LEVEL = 0.01f

    // Perkiraan lama mengucapkan teks, sengaja longgar untuk pembicara yang pelan.
    private const val BASE_MS = 700L
    private const val MS_PER_CHAR = 100L
    private const val SLACK_MS = 1_000L

    private val ANNOTATION = Regex("\\[[^\\]]*]|\\([^)]*\\)|\\*[^*]*\\*")

    /** [segments] relatif terhadap awal [samples] (16 kHz mono, [count] sample terpakai). */
    fun fixFirst(segments: List<Segment>, samples: FloatArray, count: Int): List<Segment> {
        // Anotasi seperti [Musik] bukan ucapan, jadi dilewati.
        val i = segments.indexOfFirst { s -> s.text.replace(ANNOTATION, " ").any { it.isLetterOrDigit() } }
        if (i < 0) return segments
        val s = segments[i]
        val latest = s.endMs - MIN_SHOW_MS
        if (latest <= s.startMs) return segments

        var start = s.startMs
        val onset = onsetMs(samples, count, s.startMs, s.endMs)
        if (onset != null) start = (onset - PRE_ROLL_MS).coerceIn(s.startMs, latest)

        val expected = BASE_MS + s.text.trim().length * MS_PER_CHAR
        if (s.endMs - start > expected + SLACK_MS) start = s.endMs - expected

        if (start == s.startMs) return segments
        return segments.toMutableList().also { it[i] = s.copy(startMs = start) }
    }

    /** Waktu pertama suara terdengar cukup keras di antara [fromMs] dan [toMs]; null bila tidak ada. */
    private fun onsetMs(samples: FloatArray, count: Int, fromMs: Long, toMs: Long): Long? {
        val size = PcmConverter.TARGET_RATE * FRAME_MS / 1000
        val frames = minOf(count, samples.size) / size
        if (frames == 0) return null
        val levels = FloatArray(frames) { f ->
            var sum = 0f
            for (i in f * size until (f + 1) * size) sum += samples[i] * samples[i]
            sqrt(sum / size)
        }
        // Ambang mengikuti rekamannya: di atas bising latar, tetapi jauh di bawah suara bicara.
        val sorted = levels.sortedArray()
        val noise = sorted[frames / 10]
        val loud = sorted[frames * 9 / 10]
        val threshold = maxOf(MIN_LEVEL, minOf(noise * 3, loud * 0.5f), loud * 0.15f)

        val first = (fromMs / FRAME_MS).toInt().coerceAtLeast(0)
        val last = minOf((toMs / FRAME_MS).toInt(), frames - 5)
        for (f in first..last) {
            // 4 dari 5 bingkai harus keras, supaya bunyi klik tidak dianggap ucapan.
            if (levels[f] >= threshold && (f until f + 5).count { levels[it] >= threshold } >= 4) {
                return f.toLong() * FRAME_MS
            }
        }
        return null
    }
}
