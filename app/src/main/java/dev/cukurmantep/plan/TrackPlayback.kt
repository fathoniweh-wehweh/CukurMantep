package dev.cukurmantep.plan

/**
 * Hitungan daftar putar satu trek video; sama untuk semua trek. [segments] = [EditParts.segments]
 * dari [parts] trek itu. Kotlin murni.
 */
object TrackPlayback {
    /** Sidik daftar putar: berubah berarti pemutar harus dimuat ulang. Celah bersumber -1. */
    fun ranges(parts: List<EditParts.Part>, segments: List<EditParts.Segment>): List<Triple<Int, Long, Long>> =
        segments.map { s ->
            if (s.part < 0) Triple(-1, 0L, s.length)
            else parts[s.part].let { Triple(it.source, it.startMs, it.endMs) }
        }

    /** Waktu garis waktu dari posisi [inside] pada butir putar [index]; null bila di luar daftar. */
    fun timeline(parts: List<EditParts.Part>, segments: List<EditParts.Segment>, index: Int, inside: Long): Long? {
        val segment = segments.getOrNull(index) ?: return null
        if (segment.part < 0) return segment.start + inside
        val part = parts.getOrNull(segment.part) ?: return null
        return segment.start + part.toTimeline(inside)
    }

    /** Butir putar dan posisi di dalamnya untuk waktu [ms]; null bila daftarnya kosong. */
    fun target(parts: List<EditParts.Part>, segments: List<EditParts.Segment>, ms: Long): Pair<Int, Long>? {
        if (segments.isEmpty()) return null
        val i = segments.indexOfFirst { ms < it.start + it.length }.let { if (it < 0) segments.lastIndex else it }
        val segment = segments[i]
        val inside = maxOf(0L, ms - segment.start)
        return i to (parts.getOrNull(segment.part)?.toSource(inside) ?: inside)
    }
}
