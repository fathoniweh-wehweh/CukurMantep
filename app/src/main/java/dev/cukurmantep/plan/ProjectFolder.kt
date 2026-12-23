package dev.cukurmantep.plan

/** Folder khusus satu proyek di penyimpanan HP. Kotlin murni. */
object ProjectFolder {
    const val ROOT = "Download/CukurMantep"
    private const val MAX_NAME = 40
    private val FORBIDDEN = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    fun name(raw: String): String =
        raw.replace(FORBIDDEN, " ").replace(Regex("\\s+"), " ").trim().trim('.').trim()
            .take(MAX_NAME).trim().ifEmpty { "Tanpa nama" }

    fun path(raw: String): String = "$ROOT/${name(raw)}"
}
