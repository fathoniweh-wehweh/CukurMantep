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

    fun time(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
        else "%02d:%02d".format(s / 60, s % 60)
    }
}
