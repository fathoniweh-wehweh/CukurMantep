package dev.cukurmantep.plan

/**
 * Potong otomatis: menentukan titik belah lalu membelah. Semua rekaman tetap ada.
 * Kotlin murni, bisa dipakai jenis proyek mana pun.
 */
object AutoCut {
    /** Lebih dari ini garis waktu jadi terlalu padat untuk diedit. */
    const val MAX_POINTS = 300

    /** Titik belah untuk potong rata tiap [everyMs]. */
    fun even(totalMs: Long, everyMs: Long): List<Long> = EvenSplit.cuts(totalMs, everyMs).drop(1).map { it.startMs }

    /** Titik belah dari daftar "00:00-01:00 | judul" per baris; null bila ada baris yang salah tulis. */
    fun fromList(raw: String, totalMs: Long): List<Long>? =
        CutList.parse(raw)?.flatMap { listOf(it.startMs, it.endMs) }
            ?.filter { it > 0 && it < totalMs }?.distinct()?.sorted()

    /** Hasil belahan dan banyaknya titik yang benar-benar dibelah. */
    fun apply(parts: List<EditParts.Part>, points: List<Long>): Pair<List<EditParts.Part>, Int> {
        var now = parts
        var made = 0
        for (point in points) {
            EditParts.split(now, point)?.let {
                now = it
                made++
            }
        }
        return now to made
    }
}
