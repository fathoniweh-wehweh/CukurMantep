package dev.cukurmantep.transcribe

/**
 * Prompt pembuka untuk decoder Whisper, per bahasa. Kotlin murni.
 *
 * Whisper meniru gaya prompt: ejaan, tanda baca, huruf kapital, dan kosakata. Tanpa prompt,
 * model kecil sering menghasilkan teks tanpa tanda baca, dengan ejaan baku yang tidak cocok
 * untuk obrolan, atau dengan nama dan istilah yang salah dengar.
 *
 * Aturan:
 * - Pendek: prompt dibaca di setiap jendela 30 detik dan berbagi anggaran token dengan teks
 *   jendela sebelumnya, jadi total dibatasi [MAX_PROMPT_CHARS].
 * - Berbentuk kalimat biasa, bukan perintah, supaya tidak "dibacakan ulang" saat audio hening.
 * - Teks dasar hanya ASCII. Glosarium boleh berisi huruf non-ASCII (nama bergaris atas, dll.)
 *   tetapi karakter di luar BMP (emoji) dan simbol dibuang oleh [sanitizeTerm], karena JNI
 *   membaca string sebagai UTF-8 termodifikasi.
 */
object WhisperPrompts {

    /**
     * Gaya obrolan podcast/vlog berbahasa gaul. Sengaja mencampur "aku/gue" dan "kamu/lu"
     * supaya tidak condong ke satu gaya; Whisper tetap mengikuti apa yang didengar.
     */
    const val ID =
        "Obrolan santai di podcast, pakai bahasa Indonesia sehari-hari. " +
            "Gue sih nggak nyangka, kamu udah coba belum? Lu juga banget, bro. Serius deh."

    /** Batas jumlah karakter daftar glosarium di dalam prompt (termasuk pemisah ", "). */
    const val MAX_GLOSSARY_CHARS = 120

    /** Batas kasar seluruh prompt; jauh di bawah anggaran ~224 token per jendela. */
    const val MAX_PROMPT_CHARS = 300

    private const val GLOSSARY_LEAD = " Nama dan istilah: "

    private val WHITESPACE = Regex("\\s+")

    /**
     * Prompt untuk [language] (kode ISO 639-1); string kosong berarti tanpa prompt.
     * [glossary] (nama pembicara, nama channel, istilah khas) ditambahkan ke prompt Indonesia
     * selama muat di [MAX_GLOSSARY_CHARS]; istilah yang tidak muat dibuang dari belakang.
     */
    fun forLanguage(language: String, glossary: List<String> = emptyList()): String {
        if (language.lowercase() != "id") return ""
        val terms = fitGlossary(glossary)
        return if (terms.isEmpty()) ID else ID + GLOSSARY_LEAD + terms.joinToString(", ") + "."
    }

    /** Memecah masukan pengguna (dipisah koma, titik koma, atau baris baru) menjadi daftar istilah. */
    fun parseGlossary(raw: String): List<String> =
        raw.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** Membersihkan satu istilah: hanya huruf, angka, spasi, titik, apostrof, dan tanda hubung. */
    fun sanitizeTerm(term: String): String =
        term.filter { it.isLetterOrDigit() || it == ' ' || it == '.' || it == '\'' || it == '-' }
            .replace(WHITESPACE, " ")
            .trim()

    private fun fitGlossary(raw: List<String>): List<String> {
        val out = ArrayList<String>()
        var used = 0
        for (term in raw.map { sanitizeTerm(it) }.filter { it.isNotEmpty() }.distinct()) {
            val cost = term.length + if (out.isEmpty()) 0 else 2
            if (used + cost > MAX_GLOSSARY_CHARS) break
            out += term
            used += cost
        }
        return out
    }
}
