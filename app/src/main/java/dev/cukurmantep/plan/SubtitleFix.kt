package dev.cukurmantep.plan

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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

    private val TIMED = Regex("^\\s*(\\d{1,6})\\s*\\[([^\\]|-]*)-([^\\]|]*)\\]")

    /**
     * Versi JSON: waktu tiap baris ikut dikirim sebagai petunjuk urutan dan jeda, tetapi saat
     * jawaban dipasang hanya "no", "text", dan "context_text" yang dibaca. null bila tidak ada teks.
     */
    fun jsonPrompt(editorText: String, glossary: List<String>): String? {
        val lines = numbered(editorText)
        if (lines.isEmpty()) return null
        val times = editorText.lines().mapNotNull { TIMED.find(it) }
            .associate { it.groupValues[1].toInt() to (it.groupValues[2] to it.groupValues[3]) }
        val context = contexts(editorText)
        return buildString {
            append(PROMPT_HEAD).append(" Klipnya sudah dipilih dan dipotong.\n")
            append("Tugasmu HANYA memperbaiki kosa kata. Jangan memilih momen atau membuat klip baru.\n\n")
            append("Aturan:\n")
            append("- Teks berasal dari AI kecil di HP dan sering salah dengar, terutama bahasa gaul Indonesia, ")
            append("nama orang, dan istilah. Baca seluruh klip dulu, lalu perbaiki tiap baris sesuai konteksnya.\n")
            append("- Pertahankan gaya bicara (gaul, singkatan, campur bahasa). Jangan dibakukan.\n")
            append("- Jangan menambah atau mengarang ucapan. Bila ragu, biarkan teks aslinya.\n")
            val terms = glossary.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                .take(PlanRequestBuilder.MAX_GLOSSARY_TERMS)
            if (terms.isNotEmpty()) {
                append("- Tulis nama dan istilah persis seperti ini: ").append(terms.joinToString(", ")).append('\n')
            }
            append("- Jumlah item, \"no\", \"start\", dan \"end\" harus sama persis. Hanya \"text\"")
            if (context.size == 1) {
                append(" dan \"context_text\" (judul konteks, maksimal ")
                append(PlanValidator.MAX_CONTEXT_CHARS).append(" karakter)")
            }
            append(" yang boleh diubah.\n")
            append("\nBalas HANYA satu objek JSON dengan bentuk yang sama, tanpa penjelasan:\n{")
            if (context.size == 1) append("\"context_text\":").append(JsonText.quote(context[0])).append(',')
            append("\"subtitles\":[\n")
            append(
                lines.joinToString(",\n") { (number, text) ->
                    val time = times[number]?.let {
                        "\"start\":${JsonText.quote(it.first)},\"end\":${JsonText.quote(it.second)},"
                    }.orEmpty()
                    "{\"no\":$number,$time\"text\":${JsonText.quote(text)}}"
                },
            )
            append("\n]}\n")
        }
    }

    /** Jawaban JSON diubah ke bentuk baris "nomor| teks"; null bila bukan JSON subtitle. */
    private fun fromJson(answer: String): String? {
        val found = JsonExtractor.extract(answer) as? JsonExtractor.Result.Found ?: return null
        for (candidate in found.candidates) {
            val root = runCatching { Json.parseToJsonElement(candidate) }.getOrNull() as? JsonObject ?: continue
            val items = root["subtitles"] as? JsonArray ?: continue
            return buildString {
                text(root["context_text"])?.let { append("K| ").append(it).append('\n') }
                for (item in items) {
                    val o = item as? JsonObject ?: continue
                    val number = text(o["no"])?.toIntOrNull() ?: continue
                    append(number).append("| ").append(text(o["text"]).orEmpty()).append('\n')
                }
            }
        }
        return null
    }

    private fun text(value: Any?): String? =
        (value as? JsonPrimitive)?.content?.replace('\n', ' ')?.trim()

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
        // Jawaban boleh berupa JSON atau baris bernomor; dikenali otomatis.
        val reply = fromJson(answer) ?: answer
        val wanted = numbered(editorText).toMap()
        val replies = HashMap<Int, String>()
        for (line in reply.lineSequence()) {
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
        val title = reply.lineSequence().firstNotNullOfOrNull { CONTEXT.find(it) }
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
