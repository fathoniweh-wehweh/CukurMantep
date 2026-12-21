package dev.cukurmantep.plan

/**
 * Utilitas teks JSON kecil. Kotlin murni, tanpa dependensi, supaya paket permintaan
 * bisa dirakit dan diuji tanpa Android.
 */
object JsonText {

    /** Mengubah [s] menjadi literal string JSON (lengkap dengan tanda kutip). */
    fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when {
                ch == '"' -> sb.append("\\\"")
                ch == '\\' -> sb.append("\\\\")
                ch == '\n' -> sb.append("\\n")
                ch == '\r' -> sb.append("\\r")
                ch == '\t' -> sb.append("\\t")
                ch.code < 0x20 -> sb.append("\\u").append("%04x".format(ch.code))
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /** Membuang spasi dan baris baru di luar string JSON. Isi string tidak disentuh. */
    fun compact(json: String): String {
        val sb = StringBuilder(json.length)
        var inString = false
        var escaped = false
        for (ch in json) {
            if (inString) {
                sb.append(ch)
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
            } else if (ch == '"') {
                inString = true
                sb.append(ch)
            } else if (!ch.isWhitespace()) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }
}
