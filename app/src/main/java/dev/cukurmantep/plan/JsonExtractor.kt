package dev.cukurmantep.plan

/**
 * Mengambil objek JSON dari jawaban chatbot (M4b). Chatbot sering menambah kalimat pembuka,
 * blok ```json, atau penutup meski sudah diminta HANYA JSON. Kotlin murni.
 *
 * Yang dilakukan: mencari objek `{...}` tingkat atas yang kurung kurawalnya seimbang
 * (tanda kutip dan escape di dalam string diperhatikan), lalu membuang escape Markdown
 * ([stripMarkdownEscapes]). Tidak ada "perbaikan" isi JSON: koma sisa, kutip tunggal,
 * dan sejenisnya tetap dianggap salah dan akan diminta ulang.
 */
object JsonExtractor {
    const val MAX_RESPONSE_CHARS = 500_000

    sealed interface Result {
        /** Semua objek tingkat atas yang utuh, berurutan sesuai kemunculan. */
        data class Found(val candidates: List<String>) : Result
        data class NotFound(val reason: String) : Result
    }

    fun extract(raw: String): Result {
        if (raw.length > MAX_RESPONSE_CHARS) {
            return Result.NotFound("jawaban terlalu panjang (maksimal $MAX_RESPONSE_CHARS karakter)")
        }
        val text = raw.removePrefix("\uFEFF")
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            if (text[i] != '{') {
                i++
                continue
            }
            val end = balancedEnd(text, i)
            if (end < 0) {
                // Kurung tidak pernah seimbang: jawaban terpotong, atau ada tanda kutip yang
                // tidak di-escape. Objek bagian dalam sengaja tidak dicoba.
                return if (out.isEmpty()) {
                    Result.NotFound(
                        "JSON terpotong atau kurung { } tidak seimbang " +
                            "(periksa tanda kutip di dalam teks dan apakah jawaban terpotong)",
                    )
                } else {
                    Result.Found(out)
                }
            }
            out += stripMarkdownEscapes(text.substring(i, end + 1))
            i = end + 1
        }
        return if (out.isEmpty()) {
            Result.NotFound("tidak ada objek JSON (tidak ada tanda { })")
        } else {
            Result.Found(out)
        }
    }

    /** Escape yang sah di dalam string JSON: \" \\ \/ \b \f \n \r \t \uXXXX. */
    private const val VALID_ESCAPES = "\"\\/bfnrtu"

    /**
     * Menyalin dari tampilan chat sering menambah backslash gaya Markdown, mis. `\[` `\]` `\_`.
     * JSON sah tidak pernah memuatnya: di luar string backslash tidak boleh ada, dan di dalam
     * string hanya [VALID_ESCAPES] yang boleh mengikutinya. Jadi membuangnya tidak mengubah
     * arti JSON yang sah; yang dibuang hanya sisa penyalinan.
     */
    fun stripMarkdownEscapes(candidate: String): String {
        if ('\\' !in candidate) return candidate
        val sb = StringBuilder(candidate.length)
        var inString = false
        var i = 0
        while (i < candidate.length) {
            val ch = candidate[i]
            if (ch == '\\') {
                val next = candidate.getOrNull(i + 1)
                if (inString && next != null && next in VALID_ESCAPES) {
                    sb.append(ch).append(next)
                    i += 2
                } else {
                    i++ // backslash tidak sah: buang, huruf berikutnya diproses seperti biasa
                }
                continue
            }
            if (ch == '"') inString = !inString
            sb.append(ch)
            i++
        }
        return sb.toString()
    }

    /** Indeks `}` yang menutup `{` di [start], atau -1 bila tidak ada. */
    private fun balancedEnd(s: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until s.length) {
            val ch = s[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }
}
