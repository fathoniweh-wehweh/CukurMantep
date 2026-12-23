package dev.cukurmantep.plan

/** Potong rata seluruh video per [partMs]. Sisa di ujung menjadi bagian terakhir. Kotlin murni. */
object EvenSplit {
    /** Sisa yang lebih pendek dari ini tidak dibuat klip sendiri. */
    private const val MIN_LAST_MS = 1_000L

    fun cuts(durationMs: Long, partMs: Long): List<Cut> {
        if (partMs <= 0) return emptyList()
        // Waktu di editor hanya sampai detik.
        val end = durationMs / 1000 * 1000
        return (0 until end step partMs)
            .map { Cut(it, minOf(it + partMs, end)) }
            .filter { it.endMs - it.startMs >= MIN_LAST_MS }
    }
}
