package dev.cukurmantep.plan

/**
 * Subtitle sebagai teks biasa untuk halaman edit. Satu baris per subtitle: "nomor [mulai-selesai]| teks".
 * Baris "=== Klip ..." hanya penanda, baris "K| teks" di bawahnya adalah teks konteks klip. Waktu (m:ss.d, hitungan video asli) boleh diubah. Kotlin murni.
 */
object SubtitleText {
    sealed interface Result {
        data class Ok(val plan: Plan) : Result
        data class Error(val errors: List<String>) : Result
    }

    private const val HEADER = "==="
    private val LINE = Regex("^\\s*(\\d{1,6})\\s*(?:\\[([^\\]|]*)\\])?\\s*\\|(.*)$")
    // [jam:]menit:detik[.sepersepuluh]
    private val TIME = Regex("^(?:(\\d{1,2}):)?(\\d{1,3}):([0-5]?\\d)(?:[.,](\\d{1,3}))?$")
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
                sb.append(number).append(" [").append(range(s)).append("]| ").append(s.text.trim().replace(SPACES, " ")).append('\n')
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
        val times = HashMap<Int, String>()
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
            match.groups[2]?.let { times[number] = it.value.replace(" ", "") }
            current = StringBuilder(match.groupValues[3])
            texts[number] = current
        }

        val missing = (1..total).filter { it !in texts }
        if (missing.isNotEmpty()) {
            return error(
                "nomor ${missing.take(5).joinToString(", ")} hilang. Untuk membuang subtitle, " +
                    "kosongkan teksnya saja dan biarkan \"nomor|\"",
            )
        }

        // Waktu diperiksa di sini supaya pesannya menyebut nomor baris, bukan milidetik.
        var number = 0
        val timed = HashMap<Int, Subtitle>()
        for (clip in sorted) {
            var previous: Pair<Int, Subtitle>? = null
            val kept = ArrayList<Pair<Int, Subtitle>>()
            for (s in clip.subtitles) {
                number++
                val typed = times[number]
                // Waktu yang tidak disentuh dipertahankan sampai milidetiknya.
                val new = if (typed == null || typed == range(s)) {
                    s
                } else {
                    val parts = typed.split('-')
                    val start = parts.getOrNull(0)?.let(::parseTime)
                    val end = parts.getOrNull(1)?.let(::parseTime)
                    if (parts.size != 2 || start == null || end == null) {
                        return error("nomor $number: tulis waktu seperti [0:22-0:33]")
                    }
                    if (end <= start) return error("nomor $number: waktu selesai harus setelah waktu mulai")
                    if (start < clip.startMs || end > clip.endMs) {
                        return error("nomor $number: waktu harus di antara ${time(clip.startMs)} dan ${time(clip.endMs)}")
                    }
                    s.copy(startMs = start, endMs = end)
                }
                timed[number] = new
                if (texts.getValue(number).isNotBlank()) kept += number to new
            }
            for (item in kept.sortedBy { it.second.startMs }) {
                val before = previous
                if (before != null && item.second.startMs < before.second.endMs) {
                    return error("nomor ${before.first} dan ${item.first}: waktunya tumpang tindih")
                }
                previous = item
            }
        }

        number = 0
        val clips = sorted.mapIndexed { index, clip ->
            clip.copy(
                contextText = contexts[index]?.toString()?.trim()?.replace(SPACES, " ") ?: clip.contextText,
                subtitles = clip.subtitles.mapNotNull { s ->
                    number++
                    val text = texts.getValue(number).toString().trim().replace(SPACES, " ")
                    if (text.isEmpty()) null else timed.getValue(number).copy(text = text)
                }.sortedBy { it.startMs },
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
            val start = LINE.find(line)?.groups?.get(3)?.range?.first
                ?: CONTEXT.find(line)?.groups?.get(1)?.range?.first ?: 0
            line.substring(0, start) + pattern.replace(line.substring(start)) {
                count++
                replacement
            }
        }
        return result to count
    }

    private fun range(s: Subtitle) = "${time(s.startMs)}-${time(s.endMs)}"

    private fun time(ms: Long) = "${PlanSummary.clock(ms)}.${ms % 1000 / 100}"

    private fun parseTime(text: String): Long? {
        val g = TIME.find(text)?.groupValues ?: return null
        val seconds = (g[1].toLongOrNull() ?: 0L) * 3600 + g[2].toLong() * 60 + g[3].toLong()
        return seconds * 1000 + g[4].padEnd(3, '0').toLong()
    }

    private fun error(message: String) = Result.Error(listOf(message))
}
