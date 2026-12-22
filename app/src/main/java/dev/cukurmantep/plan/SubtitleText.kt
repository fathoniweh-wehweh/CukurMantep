package dev.cukurmantep.plan

/**
 * Subtitle sebagai teks biasa untuk halaman edit. Satu baris per subtitle: "nomor| teks".
 * Baris "=== Klip ..." hanya penanda, baris "K| teks" di bawahnya adalah teks konteks klip. Waktu tidak bisa diubah dari sini. Kotlin murni.
 */
object SubtitleText {
    sealed interface Result {
        data class Ok(val plan: Plan) : Result
        data class Error(val errors: List<String>) : Result
    }

    private const val HEADER = "==="
    private val LINE = Regex("^\\s*(\\d{1,6})\\s*\\|(.*)$")
    private val CONTEXT = Regex("^\\s*[Kk]\\s*\\|(.*)$")
    private val SPACES = Regex("\\s+")

    fun toText(plan: Plan): String {
        val sb = StringBuilder()
        var number = 0
        for (clip in plan.clips.sortedBy { it.startMs }) {
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append("$HEADER Klip ${clip.id} (${PlanSummary.clock(clip.startMs)} - ${PlanSummary.clock(clip.endMs)}) $HEADER\n")
            sb.append("K| ").append(clip.contextText.trim().replace(SPACES, " ")).append('\n')
            for (s in clip.subtitles) {
                number++
                sb.append(number).append("| ").append(s.text.trim().replace(SPACES, " ")).append('\n')
            }
        }
        return sb.toString()
    }

    /**
     * Pasang teks hasil edit ke [plan] (yang dipakai untuk [toText]). Teks kosong membuang
     * subtitle itu. Baris tanpa nomor (terlanjur tekan Enter) digabung ke baris sebelumnya.
     */
    fun apply(plan: Plan, edited: String, videoDurationMs: Long): Result {
        val total = plan.clips.sumOf { it.subtitles.size }
        val texts = HashMap<Int, StringBuilder>()
        var current: StringBuilder? = null
        val sorted = plan.clips.sortedBy { it.startMs }
        // Teks konteks per posisi klip. Baris "K|" yang tidak ada = teks lama dipertahankan.
        val contexts = HashMap<Int, StringBuilder>()
        var clipIndex = -1
        for (line in edited.lineSequence()) {
            if (line.isBlank()) continue
            if (line.trimStart().startsWith(HEADER)) {
                current = null
                clipIndex++
                continue
            }
            val context = CONTEXT.find(line)
            if (context != null) {
                if (clipIndex !in sorted.indices) return error("baris K| harus di bawah penanda klip")
                if (clipIndex in contexts) return error("baris K| muncul dua kali dalam satu klip")
                current = StringBuilder(context.groupValues[1])
                contexts[clipIndex] = current
                continue
            }
            val match = LINE.find(line)
            if (match == null) {
                val target = current ?: return error("baris tanpa nomor: \"${line.trim().take(40)}\"")
                target.append(' ').append(line)
                continue
            }
            val number = match.groupValues[1].toInt()
            if (number !in 1..total) return error("nomor $number tidak dikenal")
            if (number in texts) return error("nomor $number muncul dua kali")
            current = StringBuilder(match.groupValues[2])
            texts[number] = current
        }

        val missing = (1..total).filter { it !in texts }
        if (missing.isNotEmpty()) {
            return error(
                "nomor ${missing.take(5).joinToString(", ")} hilang. Untuk membuang subtitle, " +
                    "kosongkan teksnya saja dan biarkan \"nomor|\"",
            )
        }

        var number = 0
        val clips = sorted.mapIndexed { index, clip ->
            clip.copy(
                contextText = contexts[index]?.toString()?.trim()?.replace(SPACES, " ") ?: clip.contextText,
                subtitles = clip.subtitles.mapNotNull { s ->
                    number++
                    val text = texts.getValue(number).toString().trim().replace(SPACES, " ")
                    if (text.isEmpty()) null else s.copy(text = text)
                },
            )
        }
        val fixed = SubtitleSplitter.apply(plan.copy(clips = clips)).plan
        return when (val v = PlanValidator.validate(fixed, videoDurationMs)) {
            ValidationResult.Ok -> Result.Ok(fixed)
            is ValidationResult.Rejected -> Result.Error(v.errors)
        }
    }

    /**
     * Ganti kata utuh (tanpa membedakan huruf besar/kecil) di teks subtitle saja,
     * bukan di nomor atau penanda klip. Mengembalikan teks baru dan jumlah yang diganti.
     */
    fun replaceAll(edited: String, find: String, replacement: String): Pair<String, Int> {
        val word = find.trim()
        if (word.isEmpty()) return edited to 0
        val pattern = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(word) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        var count = 0
        val result = edited.split('\n').joinToString("\n") { line ->
            if (line.trimStart().startsWith(HEADER)) return@joinToString line
            val start = LINE.find(line)?.groups?.get(2)?.range?.first
                ?: CONTEXT.find(line)?.groups?.get(1)?.range?.first ?: 0
            line.substring(0, start) + pattern.replace(line.substring(start)) {
                count++
                replacement
            }
        }
        return result to count
    }

    private fun error(message: String) = Result.Error(listOf(message))
}
