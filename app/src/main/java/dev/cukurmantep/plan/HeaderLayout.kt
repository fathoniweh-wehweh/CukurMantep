package dev.cukurmantep.plan

/** Aturan teks atas (teks wajib + teks konteks). Kotlin murni. */
object HeaderLayout {
    const val MAX_PERSISTENT_CHARS = 80
    const val POSITION_BOTTOM = 0
    const val POSITION_TOP = 2

    private val SPACES = Regex("\\s+")

    /** Baris yang ditampilkan, dari atas: teks wajib lalu teks konteks. Yang kosong dibuang. */
    fun lines(persistentText: String, contextText: String): List<String> =
        listOf(persistentText.take(MAX_PERSISTENT_CHARS), contextText)
            .map { it.trim().replace(SPACES, " ") }
            .filter { it.isNotEmpty() }

    /** Subtitle tidak boleh menutupi teks atas: posisi "Atas" dialihkan ke "Bawah". */
    fun subtitlePosition(chosen: Int, hasHeader: Boolean): Int =
        if (hasHeader && chosen == POSITION_TOP) POSITION_BOTTOM else chosen
}
