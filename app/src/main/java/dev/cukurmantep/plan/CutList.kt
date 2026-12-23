package dev.cukurmantep.plan

/** Satu blok potongan di layar potong. */
data class Cut(val startMs: Long, val endMs: Long, val title: String = "")

/** Ubah teks "Clip 1 02:10-03:05 | judul" menjadi daftar potongan, dan sebaliknya. Kotlin murni. */
object CutList {

    /** null bila ada baris dengan waktu tidak lengkap atau terbalik. */
    fun parse(raw: String): List<Cut>? {
        val out = ArrayList<Cut>()
        for (line in raw.lines()) {
            val ranges = ClipRanges.parse(line) ?: return null
            val r = ranges.firstOrNull() ?: continue
            out += Cut(r.first, r.last, line.substringAfter('|', "").trim())
        }
        return out.sortedBy { it.startMs }
    }

    fun format(cuts: List<Cut>): String = cuts.mapIndexed { i, c ->
        val title = if (c.title.isEmpty()) "" else " | ${c.title}"
        "Clip ${i + 1} ${time(c.startMs)}-${time(c.endMs)}$title"
    }.joinToString("\n")

    /**
     * Geser awal atau akhir potongan [index]. Sekat yang dipakai berdua dengan potongan sebelah
     * ikut bergeser, supaya tidak muncul celah atau tumpang tindih. Tiap potongan minimal 1 detik.
     */
    fun moveEdge(cuts: List<Cut>, index: Int, start: Boolean, ms: Long, durationMs: Long): List<Cut> {
        val c = cuts.getOrNull(index) ?: return cuts
        val out = cuts.toMutableList()
        val at = ms / 1000 * 1000 // teks hanya sampai detik
        val j = if (start) index - 1 else index + 1
        val other = cuts.getOrNull(j)?.takeIf { if (start) it.endMs == c.startMs else it.startMs == c.endMs }
        if (start) {
            val low = other?.let { it.startMs + 1000 } ?: 0L
            val new = at.coerceIn(low, maxOf(low, c.endMs - 1000))
            out[index] = c.copy(startMs = new)
            if (other != null) out[j] = other.copy(endMs = new)
        } else {
            val low = c.startMs + 1000
            val high = other?.let { it.endMs - 1000 } ?: durationMs
            val new = at.coerceIn(low, maxOf(low, high))
            out[index] = c.copy(endMs = new)
            if (other != null) out[j] = other.copy(startMs = new)
        }
        return out
    }

    fun time(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
        else "%02d:%02d".format(s / 60, s % 60)
    }
}
