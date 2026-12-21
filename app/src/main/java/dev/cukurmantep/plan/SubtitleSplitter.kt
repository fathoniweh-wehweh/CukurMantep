package dev.cukurmantep.plan

/**
 * Memecah subtitle yang terlalu panjang (M4d). Kotlin murni.
 *
 * Chatbot tidak bisa menghitung karakter dengan andal, jadi subtitle > 84 karakter adalah
 * kesalahan paling sering. Ini murni soal tata letak, bukan isi: teks tidak diubah (hanya
 * dipotong di batas kata) dan waktunya dibagi sebanding panjang teks. Hasilnya tetap
 * divalidasi oleh [PlanValidator] seperti biasa.
 *
 * Yang TIDAK diperbaiki (tetap ditolak validator): teks kosong, teks lebih dari
 * [MAX_AUTO_SPLIT_CHARS] (kemungkinan jawaban rusak), dan durasi terlalu pendek untuk dibagi.
 */
object SubtitleSplitter {
    const val MAX_AUTO_SPLIT_CHARS = PlanValidator.MAX_SUBTITLE_CHARS * 5

    data class Result(val plan: Plan, val splitCount: Int)

    fun apply(plan: Plan): Result {
        var splits = 0
        val clips = plan.clips.map { clip ->
            val out = ArrayList<Subtitle>(clip.subtitles.size)
            for (s in clip.subtitles) {
                val parts = split(s)
                if (parts.size > 1) splits++
                out += parts
            }
            if (out.size == clip.subtitles.size) clip else clip.copy(subtitles = out)
        }
        return if (splits == 0) Result(plan, 0) else Result(plan.copy(clips = clips), splits)
    }

    /** Satu subtitle jadi satu atau beberapa subtitle berurutan. Bila tidak aman, dikembalikan apa adanya. */
    fun split(s: Subtitle): List<Subtitle> {
        val max = PlanValidator.MAX_SUBTITLE_CHARS
        val text = s.text.trim().replace(Regex("\\s+"), " ")
        if (text.length <= max || text.length > MAX_AUTO_SPLIT_CHARS) return listOf(s)

        val chunks = chunk(text, max)
        val duration = s.endMs - s.startMs
        if (duration < chunks.size) return listOf(s) // tidak muat 1 ms per bagian

        val total = chunks.sumOf { it.length }.toLong()
        val result = ArrayList<Subtitle>(chunks.size)
        var consumed = 0L
        var cursor = s.startMs
        for ((i, c) in chunks.withIndex()) {
            consumed += c.length
            val last = i == chunks.lastIndex
            val remainingParts = chunks.size - i - 1
            val end = if (last) {
                s.endMs
            } else {
                // Sebanding panjang teks, tapi sisakan minimal 1 ms untuk tiap bagian berikutnya.
                val proportional = s.startMs + duration * consumed / total
                proportional.coerceIn(cursor + 1, s.endMs - remainingParts)
            }
            result += Subtitle(cursor, end, c)
            cursor = end
        }
        return result
    }

    /** Potong di spasi; bagian dibuat seimbang (bukan 84 + sisa pendek). Kata > max dipotong paksa. */
    private fun chunk(text: String, max: Int): List<String> {
        val parts = (text.length + max - 1) / max
        val target = (text.length + parts - 1) / parts
        val out = ArrayList<String>()
        val line = StringBuilder()
        for (rawWord in text.split(' ')) {
            var word = rawWord
            while (word.length > max) { // kata tanpa spasi yang melebihi batas
                if (line.isNotEmpty()) { out += line.toString(); line.setLength(0) }
                out += word.take(max)
                word = word.drop(max)
            }
            if (word.isEmpty()) continue
            val joined = if (line.isEmpty()) word.length else line.length + 1 + word.length
            if (line.isNotEmpty() && (joined > max || (line.length >= target && joined > target))) {
                out += line.toString()
                line.setLength(0)
            }
            if (line.isNotEmpty()) line.append(' ')
            line.append(word)
        }
        if (line.isNotEmpty()) out += line.toString()
        return out
    }
}
