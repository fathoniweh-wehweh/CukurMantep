package dev.cukurmantep.plan

/**
 * Bantuan AI untuk subtitle SATU klip yang sudah dipotong: hanya teks yang dikirim dan diganti.
 * Momen, potongan, dan waktu subtitle tidak pernah diubah AI. Bekerja pada teks halaman edit
 * ([SubtitleText]). Kotlin murni.
 */
object SubtitleFix {
    /** Awal perintah; dipakai untuk mengenali bila yang ditempel ternyata perintahnya sendiri. */
    const val PROMPT_HEAD = "Perbaiki subtitle dari SATU klip pendek."

    sealed interface Result {
        /** [text] = isi editor yang baru; [changed] = jumlah baris yang teksnya berubah. */
        data class Ok(val text: String, val changed: Int) : Result
        data class Error(val message: String) : Result
    }

    // "3 [0:01.0-0:02.0]| teks" atau "3| teks". Tanda ** dari chatbot diabaikan.
    private val LINE = Regex("^[\\s*]*(\\d{1,6})\\s*(?:\\[[^\\]|]*\\])?\\s*\\*{0,2}\\s*\\|\\*{0,2}(.*)$")
    private val CONTEXT = Regex("^[\\s*]*[Kk]\\s*\\*{0,2}\\s*\\|\\*{0,2}(.*)$")

    /** null bila tidak ada baris subtitle berisi teks. */
    fun prompt(editorText: String, glossary: List<String>, translateToIndonesian: Boolean): String? {
        val lines = numbered(editorText)
        if (lines.isEmpty()) return null
        val context = contexts(editorText)
        return buildString {
            append(PROMPT_HEAD).append(" Klipnya sudah dipilih dan dipotong.\n")
            append("Tugasmu HANYA merapikan teks di bawah. Jangan memilih momen, jangan membuat klip, ")
            append("jangan meringkas, dan jangan membahas bagian video yang lain.\n\n")
            append("Aturan:\n")
            append("- Teks berasal dari transkripsi otomatis. Perbaiki kata yang jelas salah dengar dan ejaannya ")
            append("berdasarkan konteks kalimat di sekitarnya.\n")
            if (translateToIndonesian) {
                append("- Terjemahkan ke bahasa Indonesia sehari-hari. Artinya harus sama; nama orang dan merek tetap.\n")
            } else {
                append("- Pertahankan gaya bicara (gaul, singkatan, campur bahasa). Jangan dibakukan.\n")
            }
            append("- Jangan menambah atau mengarang ucapan. Bila ragu, biarkan teks aslinya.\n")
            append("- Jumlah dan nomor baris harus sama persis. Jangan menggabung, memecah, atau menghapus baris.\n")
            val terms = glossary.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                .take(PlanRequestBuilder.MAX_GLOSSARY_TERMS)
            if (terms.isNotEmpty()) {
                append("- Tulis nama dan istilah persis seperti ini: ").append(terms.joinToString(", ")).append('\n')
            }
            if (context.size == 1) {
                append("- Baris K| adalah judul konteks klip ini (siapa bicara, bahas apa), maksimal ")
                append(PlanValidator.MAX_CONTEXT_CHARS).append(" karakter. Bila kosong, isi dari teksnya ")
                append("tanpa mengarang nama.\n")
            }
            append("\nBalas HANYA baris-baris itu dengan format yang sama, tanpa penjelasan:\n")
            if (context.size == 1) append("K| ").append(context[0]).append('\n')
            for ((number, text) in lines) append(number).append("| ").append(text).append('\n')
        }
    }

    /** Pasang jawaban AI ke [editorText]. Semua nomor harus lengkap, kalau tidak, tidak ada yang diubah. */
    fun apply(editorText: String, answer: String): Result {
        if (answer.isBlank()) return Result.Error("Clipboard kosong. Salin dulu jawaban AI.")
        if (answer.trimStart().startsWith(PROMPT_HEAD)) {
            return Result.Error("Yang tersalin masih perintahnya. Salin jawaban AI, lalu tekan lagi.")
        }
        val wanted = numbered(editorText).toMap()
        val replies = HashMap<Int, String>()
        for (line in answer.lineSequence()) {
            val m = LINE.find(line) ?: continue
            val number = m.groupValues[1].toInt()
            val text = m.groupValues[2].trim()
            if (number !in wanted) return Result.Error("Nomor $number tidak ada di klip ini. Pastikan jawabannya untuk klip ini.")
            if (number in replies) return Result.Error("Nomor $number muncul dua kali di jawaban AI.")
            if (text.isNotEmpty()) replies[number] = text
        }
        val missing = wanted.keys.filter { it !in replies }.sorted()
        if (missing.isNotEmpty()) {
            return Result.Error("Jawaban AI tidak lengkap. Nomor yang hilang: ${missing.take(8).joinToString(", ")}")
        }
        val title = answer.lineSequence().firstNotNullOfOrNull { CONTEXT.find(it) }
            ?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= PlanValidator.MAX_CONTEXT_CHARS }
        val oneContext = contexts(editorText).size == 1
        var changed = 0
        val result = editorText.split('\n').joinToString("\n") { line ->
            val context = CONTEXT.find(line)
            if (context != null) {
                if (oneContext && title != null) "K| $title" else line
            } else {
                val m = LINE.find(line)
                val new = m?.let { replies[it.groupValues[1].toInt()] }
                if (m == null || new == null || new == m.groupValues[2].trim()) {
                    line
                } else {
                    changed++
                    line.substring(0, m.groups[2]!!.range.first) + " " + new
                }
            }
        }
        return Result.Ok(result, changed)
    }

    /** Baris subtitle yang teksnya tidak kosong (yang dikosongkan berarti akan dibuang). */
    private fun numbered(text: String): List<Pair<Int, String>> = text.lines().mapNotNull { line ->
        val m = LINE.find(line) ?: return@mapNotNull null
        val body = m.groupValues[2].trim()
        if (body.isEmpty()) null else m.groupValues[1].toInt() to body
    }

    private fun contexts(text: String): List<String> =
        text.lines().mapNotNull { CONTEXT.find(it)?.groupValues?.get(1)?.trim() }
}
