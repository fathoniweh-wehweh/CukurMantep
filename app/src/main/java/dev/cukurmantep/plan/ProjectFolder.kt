package dev.cukurmantep.plan

/** Folder khusus satu proyek di penyimpanan HP. Kotlin murni. */
object ProjectFolder {
    const val ROOT = "Download/CukurMantep"
    const val SOURCE = "video-asli"
    const val ASSETS = "aset"
    const val RULES = "syarat"
    /** Render pertama: klip yang sudah dibingkai, menunggu transkrip. */
    const val READY = "siap-transkrip"
    const val FINAL = "siap-upload"
    /** Hasil render proyek video editing; proyek kliping tetap memakai [FINAL]. */
    const val EDIT_RESULT = "hasil"
    const val ASSET_VIDEO = "aset/video"
    const val ASSET_IMAGE = "aset/gambar"
    const val ASSET_MUSIC = "aset/musik"
    const val ASSET_SOUND = "aset/sound"
    val MEDIA = listOf(ASSET_VIDEO, ASSET_IMAGE, ASSET_MUSIC, ASSET_SOUND)
    private const val MAX_NAME = 40
    private val FORBIDDEN = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    fun name(raw: String): String =
        raw.replace(FORBIDDEN, " ").replace(Regex("\\s+"), " ").trim().trim('.').trim()
            .take(MAX_NAME).trim().ifEmpty { "Tanpa nama" }

    fun path(raw: String): String = "$ROOT/${name(raw)}"
}
