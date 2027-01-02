package dev.cukurmantep.plan

import java.util.Locale

/** Waktu penanda potong sampai persepuluh detik, untuk ditampilkan dan diketik. Kotlin murni. */
object MarkTime {
    fun format(ms: Long): String {
        val tenths = ms / 100
        val s = tenths / 10
        val clock = if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
        return "$clock.${tenths % 10}"
    }

    /** Menerima "12.5", "01:12.5", atau "1:01:12,5"; null bila tidak terbaca. */
    fun parse(text: String): Long? {
        val fields = text.trim().replace(',', '.').split(':')
        if (fields.size > 3) return null
        val seconds = fields.last().toBigDecimalOrNull() ?: return null
        if (seconds.signum() < 0) return null
        var big = 0L
        for (field in fields.dropLast(1)) {
            val n = field.toLongOrNull() ?: return null
            if (n < 0) return null
            big = big * 60 + n
        }
        return big * 60_000 + seconds.movePointRight(3).toLong()
    }
}
