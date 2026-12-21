package dev.cukurmantep.plan

/**
 * Pesan koreksi yang dikirim balik ke AI perencana saat Plan ditolak.
 * Bentuknya mengikuti bagian "Jika Plan ditolak" di `docs/PLANNER_PROMPT.md`. Kotlin murni.
 */
object PlanCorrection {
    const val MAX_ERRORS_SHOWN = 20
    const val MAX_ERROR_CHARS = 300

    fun build(errors: List<String>, videoDurationMs: Long): String {
        val unique = errors.map { it.trim().take(MAX_ERROR_CHARS) }.filter { it.isNotEmpty() }.distinct()
        val shown = unique.take(MAX_ERRORS_SHOWN)
        val sb = StringBuilder()
        sb.append("Plan ditolak. Perbaiki dan keluarkan ulang JSON lengkap:\n")
        for (e in shown) sb.append("- ").append(e).append('\n')
        if (unique.size > shown.size) {
            sb.append("- ...dan ${unique.size - shown.size} error lain\n")
        }
        sb.append("\nvideo_duration_ms = $videoDurationMs.\n")
        sb.append("Keluarkan HANYA satu objek JSON Plan lengkap, tanpa penjelasan dan tanpa blok kode.")
        return sb.toString()
    }
}
