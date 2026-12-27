package dev.cukurmantep.plan

/** Penanda alur video (opening, briefing, isi, penutup). Hanya panduan, tidak ikut dirender. */
object FlowPlan {
    data class Mark(val name: String, val start: Long, val end: Long)

    const val MIN_MS = 1000L

    /** Susunan awal; isi video mendapat sisa waktu dari target. */
    fun make(target: Long, intro: Long, briefing: Long, closing: Long): List<Mark> {
        var at = 0L
        fun next(name: String, length: Long): Mark? {
            val end = minOf(target, at + length.coerceAtLeast(0))
            if (end - at < MIN_MS) return null
            return Mark(name, at, end).also { at = end }
        }
        val opening = next("Opening", intro)
        val brief = next("Briefing", briefing)
        val content = next("Isi video", target - at - closing)
        return listOfNotNull(opening, brief, content, next("Penutup", closing))
    }

    /** [mode] 0 = geser, 1 = tepi awal, 2 = tepi akhir. */
    fun drag(mark: Mark, mode: Int, delta: Long): Mark = when (mode) {
        1 -> mark.copy(start = (mark.start + delta).coerceIn(0, maxOf(0, mark.end - MIN_MS)))
        2 -> mark.copy(end = maxOf(mark.start + MIN_MS, mark.end + delta))
        else -> {
            val start = maxOf(0, mark.start + delta)
            mark.copy(start = start, end = start + mark.end - mark.start)
        }
    }

    fun encode(marks: List<Mark>) = marks.joinToString("\n") {
        "${it.name.replace('\t', ' ').replace('\n', ' ')}\t${it.start}\t${it.end}"
    }

    fun decode(raw: String): List<Mark> = raw.lines().mapNotNull {
        val f = it.split('\t')
        val start = f.getOrNull(1)?.toLongOrNull()
        val end = f.getOrNull(2)?.toLongOrNull()
        if (f.size != 3 || start == null || end == null) null else Mark(f[0], start, end)
    }
}
