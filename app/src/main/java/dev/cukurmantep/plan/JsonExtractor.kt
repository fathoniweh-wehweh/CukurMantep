package dev.cukurmantep.plan

/**
 * Mengambil objek JSON dari jawaban chatbot (M4b). Chatbot sering menambah kalimat pembuka,
 * blok ```json, atau penutup meski sudah diminta HANYA JSON. Kotlin murni.
 *
 * Yang dilakukan: mencari objek `{...}` tingkat atas yang kurung kurawalnya seimbang
 * (tanda kutip dan escape di dalam string diperhatikan). Tidak ada "perbaikan" isi JSON:
 * koma sisa, kutip tunggal, dan sejenisnya tetap dianggap salah dan akan diminta ulang.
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
            out += text.substring(i, end + 1)
            i = end + 1
        }
        return if (out.isEmpty()) {
            Result.NotFound("tidak ada objek JSON (tidak ada tanda { })")
        } else {
            Result.Found(out)
        }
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
