package dev.cukurmantep.audio

/**
 * Audio potongan disambung rapat dalam satu WAV. Objek ini menerjemahkan waktu di WAV itu
 * kembali ke waktu video asli. Kotlin murni.
 */
class RangeMap(private val ranges: List<LongRange>) {

    /** Letak tiap rentang di dalam WAV sambungan. */
    val windows: List<LongRange> = run {
        var start = 0L
        ranges.map { r ->
            val window = start..(start + r.last - r.first)
            start = window.last
            window
        }
    }

    /** Awal dan akhir satu kalimat; akhirnya tidak boleh menyeberang ke potongan berikutnya. */
    fun toVideo(startMs: Long, endMs: Long): LongRange {
        val i = windows.indexOfLast { startMs >= it.first }.coerceAtLeast(0)
        val shift = ranges[i].first - windows[i].first
        return (startMs + shift)..(minOf(endMs, windows[i].last) + shift)
    }
}
