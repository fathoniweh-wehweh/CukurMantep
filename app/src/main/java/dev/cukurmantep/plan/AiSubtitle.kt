package dev.cukurmantep.plan

import dev.cukurmantep.transcribe.Segment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Subtitle satu klip dibuat AI langsung dari link video, tanpa transkripsi di HP.
 * Semua waktu memakai hitungan video asli, sama seperti di aplikasi. Kotlin murni.
 */
object AiSubtitle {
    const val PROMPT_HEAD = "Buat subtitle dari video di link ini."
    private const val REFUSAL = "TIDAK BISA"

    sealed interface Result {
        /** [coverage] = bagian klip yang tertutup subtitle, 0..1. */
        data class Ok(val segments: List<Segment>, val coverage: Double) : Result
        data class Error(val message: String) : Result
    }

    fun prompt(url: String, startMs: Long, endMs: Long, glossary: List<String>): String = buildString {
        val from = CutList.time(startMs)
        val to = CutList.time(endMs)
        append(PROMPT_HEAD).append('\n').append(url.trim()).append("\n\n")
        append("Dengarkan HANYA bagian ").append(from).append(" sampai ").append(to)
        append(" lalu tulis semua ucapannya sebagai subtitle.\n\n")
        append("Aturan:\n")
        append("- Bila kamu tidak bisa membuka video atau mendengar suaranya, balas hanya: ").append(REFUSAL)
        append(". Jangan mengarang dan jangan menebak dari judul atau deskripsi.\n")
        append("- Waktu dihitung dari awal video (bukan dari awal bagian), format menit:detik.sepersepuluh.\n")
        append("- Tiap baris pendek, maksimal 84 karakter, urut, tidak tumpang tindih.\n")
        append("- Tulis ucapan apa adanya (gaul, singkatan, campur bahasa). Jangan diringkas atau dibakukan.\n")
        val terms = glossary.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .take(PlanRequestBuilder.MAX_GLOSSARY_TERMS)
        if (terms.isNotEmpty()) append("- Ejaan nama dan istilah: ").append(terms.joinToString(", ")).append('\n')
        append("\nBalas HANYA JSON berbentuk ini, tanpa penjelasan:\n")
        append("{\"subtitles\":[{\"start\":\"").append(from).append(".0\",\"end\":\"")
        append(CutList.time(startMs + 2000)).append(".0\",\"text\":\"...\"}]}\n")
    }

    fun parse(answer: String, startMs: Long, endMs: Long): Result {
        val trimmed = answer.trim()
        if (trimmed.isEmpty()) return Result.Error("Clipboard kosong. Salin dulu jawaban AI.")
        if (trimmed.startsWith(PROMPT_HEAD)) {
            return Result.Error("Yang tersalin masih perintahnya. Salin jawaban AI, lalu tekan lagi.")
        }
        if (trimmed.length < 200 && REFUSAL in trimmed.uppercase()) {
            return Result.Error("AI ini tidak bisa membuka videonya. Coba AI lain, atau transkrip di HP.")
        }
        var items = read(trimmed) ?: return Result.Error("Jawaban bukan JSON subtitle. Minta AI membalas sesuai format.")
        // Sebagian AI menghitung dari awal bagian (0:00), bukan dari awal video.
        val length = endMs - startMs
        if (items.isNotEmpty() && items.all { it.endMs <= length + SLACK_MS && it.endMs <= startMs }) {
            items = items.map { it.copy(startMs = it.startMs + startMs, endMs = it.endMs + startMs) }
        }
        val inside = items.filter {
            val middle = (it.startMs + it.endMs) / 2
            it.endMs > it.startMs && it.text.isNotEmpty() && middle >= startMs && middle < endMs
        }.sortedBy { it.startMs }
        val clean = inside.mapIndexedNotNull { i, s ->
            val start = maxOf(s.startMs, startMs)
            val end = minOf(s.endMs, endMs, inside.getOrNull(i + 1)?.startMs ?: endMs)
            if (end > start) s.copy(startMs = start, endMs = end) else null
        }
        if (clean.isEmpty()) {
            return Result.Error("Tidak ada subtitle di rentang ${CutList.time(startMs)}-${CutList.time(endMs)}.")
        }
        val covered = clean.sumOf { it.endMs - it.startMs }
        return Result.Ok(clean, covered.toDouble() / length.coerceAtLeast(1))
    }

    private fun read(answer: String): List<Segment>? {
        val found = JsonExtractor.extract(answer) as? JsonExtractor.Result.Found ?: return null
        for (candidate in found.candidates) {
            val root = runCatching { Json.parseToJsonElement(candidate) }.getOrNull() as? JsonObject ?: continue
            val list = root["subtitles"] as? JsonArray ?: continue
            return list.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                fun field(name: String) = (o[name] as? JsonPrimitive)?.content?.trim().orEmpty()
                val start = time(field("start")) ?: return@mapNotNull null
                val end = time(field("end")) ?: return@mapNotNull null
                Segment(start, end, field("text").replace('\n', ' '))
            }
        }
        return null
    }

    // [jam:]menit:detik[.sepersepuluh]
    private val TIME = Regex("^(?:(\\d{1,2}):)?(\\d{1,3}):([0-5]?\\d)(?:[.,](\\d{1,3}))?$")
    private const val SLACK_MS = 3_000L

    private fun time(text: String): Long? {
        val g = TIME.find(text)?.groupValues ?: return null
        val seconds = (g[1].toLongOrNull() ?: 0L) * 3600 + g[2].toLong() * 60 + g[3].toLong()
        return seconds * 1000 + g[4].padEnd(3, '0').toLong()
    }
}
