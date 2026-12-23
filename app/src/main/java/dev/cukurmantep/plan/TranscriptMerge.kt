package dev.cukurmantep.plan

import dev.cukurmantep.transcribe.Segment

/** Transkripsi dikerjakan per klip: hasil baru digabung dengan klip yang sudah jadi. Kotlin murni. */
object TranscriptMerge {
    /** Satu klip tidak boleh lebih panjang dari ini, supaya podcast utuh tidak pernah ditranskrip. */
    const val MAX_CLIP_MS = 3L * 60 * 1000 + 5_000

    /** Teks lama di dalam [cuts] diganti teks baru; teks di luar [cuts] tetap. */
    fun segments(old: List<Segment>, new: List<Segment>, cuts: List<LongRange>): List<Segment> {
        fun inside(s: Segment): Boolean {
            val middle = (s.startMs + s.endMs) / 2
            return cuts.any { middle >= it.first && middle < it.last }
        }
        return (old.filterNot(::inside) + new.filter(::inside)).sortedBy { it.startMs }
    }

    fun ranges(old: List<List<Long>>, cuts: List<LongRange>, durationMs: Long): List<List<Long>> =
        ClipRanges.prepare(old.map { it[0]..it[1] } + cuts, durationMs, padMs = 0).map { listOf(it.first, it.last) }

    fun covered(ranges: List<List<Long>>, startMs: Long, endMs: Long): Boolean =
        ranges.any { startMs >= it[0] && endMs <= it[1] }
}
