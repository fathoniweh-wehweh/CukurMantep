package dev.cukurmantep.plan

/**
 * Ruang klip di satu trek video tambahan: menggeser atau menarik klip tidak boleh menumpuk klip lain.
 * Kotlin murni. Rentang ditulis (awal, akhir) dalam milidetik.
 */
object ClipRoom {
    data class Range(val start: Long, val end: Long) {
        fun overlaps(other: Range) = start < other.end && other.start < end
    }

    /** Bagian trek yang kosong di antara [busy], dalam 0..[total]. */
    fun gaps(busy: List<Range>, total: Long): List<Range> {
        val result = ArrayList<Range>()
        var at = 0L
        for (r in busy.sortedBy { it.start }) {
            if (r.start > at) result += Range(at, minOf(r.start, total))
            at = maxOf(at, r.end)
        }
        if (at < total) result += Range(at, total)
        return result.filter { it.end > it.start }
    }

    /**
     * Awal kosong terdekat dari [wanted] yang muat [length]; null bila tidak ada.
     * Klip boleh melompati klip lain asal mendarat di tempat kosong.
     */
    fun slot(wanted: Long, length: Long, busy: List<Range>, total: Long): Long? =
        gaps(busy, total).filter { it.end - it.start >= length }
            .map { wanted.coerceIn(it.start, it.end - length) }
            .minByOrNull { kotlin.math.abs(it - wanted) }

    /** Batas kiri saat tepi awal klip [now] ditarik. */
    fun floor(now: Range, busy: List<Range>): Long = busy.filter { it.end <= now.start }.maxOfOrNull { it.end } ?: 0L

    /** Batas kanan saat tepi akhir klip [now] ditarik. */
    fun ceiling(now: Range, busy: List<Range>, total: Long): Long =
        busy.filter { it.start >= now.end }.minOfOrNull { it.start } ?: total
}
