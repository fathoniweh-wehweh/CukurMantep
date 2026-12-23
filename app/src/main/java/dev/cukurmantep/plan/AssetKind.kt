package dev.cukurmantep.plan

/** Jenis file kampanye dan bagian tempatnya di editor. Kotlin murni. */
object AssetKind {
    enum class Kind(val label: String) {
        IMAGE("Gambar, logo, ornamen"), AUDIO("Musik dan suara"), VIDEO("Video"),
        TEXT("Teks"), FONT("Font"), DOCUMENT("Dokumen"), OTHER("Lainnya")
    }

    private val RULE_NAME = Regex("syarat|brief|prosedur|ketentuan|aturan|panduan|guide|rules|(^|[^a-z])sop([^a-z]|$)")

    fun kind(name: String, mime: String?): Kind {
        val ext = name.substringAfterLast('.', "").lowercase()
        val type = mime.orEmpty()
        return when {
            type.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "webp", "gif") -> Kind.IMAGE
            type.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "ogg", "aac") -> Kind.AUDIO
            type.startsWith("video/") || ext in setOf("mp4", "mov", "webm", "mkv") -> Kind.VIDEO
            type.startsWith("font/") || ext in setOf("ttf", "otf") -> Kind.FONT
            ext in setOf("pdf", "doc", "docx", "htm", "html") || type == "application/pdf" || type == "text/html" -> Kind.DOCUMENT
            ext in setOf("txt", "md", "srt") || type.startsWith("text/") -> Kind.TEXT
            else -> Kind.OTHER
        }
    }

    /** Tebakan awal; pengguna bisa memindahkannya sendiri. */
    fun isRequirement(name: String, mime: String?): Boolean =
        RULE_NAME.containsMatchIn(name.lowercase()) || kind(name, mime).let { it == Kind.DOCUMENT || it == Kind.TEXT }
}
