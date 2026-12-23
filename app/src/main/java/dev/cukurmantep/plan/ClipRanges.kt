package dev.cukurmantep.plan

/**
 * Membaca daftar rentang klip yang ditempel pengguna, satu per baris, mis. `02:10 - 03:40`
 * atau `1:02:10-1:03:00 judul`. Baris tanpa waktu diabaikan. Kotlin murni.
 */
object ClipRanges {

    /** Jeda tambahan di awal dan akhir, karena waktu dari AI sering meleset sedikit. */
    const val PAD_MS = 3_000L

    private val TIME = Regex("(?<![\\d:])(?:(\\d{1,2}):)?(\\d{1,3}):([0-5]\\d)(?![\\d:])")

    /** Titik hanya dianggap pemisah menit bila berpasangan, mis. `00.00 sampai 01.00`. */
    private val DOTTED = Regex(
        "(?<![\\d.:])(\\d{1,3})\\.([0-5]\\d)(\\s*(?:-|\u2013|\u2014|sampai|s/d|hingga)\\s*)(\\d{1,3})\\.([0-5]\\d)(?![\\d:])",
        RegexOption.IGNORE_CASE,
    )

    /** null jika ada baris berisi waktu yang tidak lengkap atau terbalik. */
    fun parse(raw: String): List<LongRange>? {
        val out = ArrayList<LongRange>()
        for (line in raw.lines()) {
            val times = TIME.findAll(DOTTED.replace(line, "$1:$2$3$4:$5")).map { toMs(it) }.toList()
            if (times.isEmpty()) continue
            if (times.size < 2 || times[1] <= times[0]) return null
            out += times[0]..times[1]
        }
        return out
    }

    /** Diberi jeda, dipotong ke durasi video, diurutkan, yang bertumpuk digabung. */
    fun prepare(ranges: List<LongRange>, durationMs: Long, padMs: Long = PAD_MS): List<LongRange> {
        val out = ArrayList<LongRange>()
        for (r in ranges.sortedBy { it.first }) {
            if (r.first >= durationMs) continue
            val start = maxOf(0L, r.first - padMs)
            val end = minOf(durationMs, r.last + padMs)
            val last = out.lastOrNull()
            if (last != null && start <= last.last) {
                out[out.lastIndex] = last.first..maxOf(last.last, end)
            } else {
                out += start..end
            }
        }
        return out
    }

    private fun toMs(m: MatchResult): Long {
        val (h, min, sec) = m.destructured
        return ((h.toLongOrNull() ?: 0L) * 3600 + min.toLong() * 60 + sec.toLong()) * 1000
    }
}
