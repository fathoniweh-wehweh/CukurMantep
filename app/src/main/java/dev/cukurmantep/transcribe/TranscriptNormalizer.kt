package dev.cukurmantep.transcribe

/**
 * Merapikan keluaran mentah Whisper sebelum divalidasi: timestamp Whisper kadang
 * sedikit tumpang tindih atau melewati ujung audio, dan di audio hening/musik Whisper
 * kadang "mengarang" teks. Kotlin murni.
 *
 * Aturan (berurutan, tanpa tebakan; teks yang lolos tidak pernah diubah isinya selain spasi):
 * 1. Segmen diurutkan menurut start_ms (urutan semula dipertahankan jika sama).
 * 2. Teks di-trim dan spasi berulang dijadikan satu; segmen yang teksnya kosong dibuang.
 * 3. Segmen yang isinya hanya anotasi non-ucapan dibuang: `[Musik]`, `(tepuk tangan)`,
 *    `♪`, `*tawa*`, atau tanda baca saja. Segmen yang ada kata ucapannya dibiarkan utuh.
 * 4. Segmen kredit subtitle yang dihafal Whisper dibuang (mengandung `amara.org`, atau diawali
 *    "Subtitle by", "Subtitled by", "Diterjemahkan oleh", "Terjemahan oleh").
 * 5. Segmen yang teksnya sama persis (tanpa memandang huruf besar-kecil dan tanda baca) dengan
 *    [MAX_IDENTICAL_RUN] segmen sebelumnya dibuang: itu pola Whisper yang macet mengulang kalimat.
 * 6. end_ms dipotong sampai durasi audio.
 * 7. start_ms dinaikkan sampai ujung segmen sebelumnya jika tumpang tindih.
 * 8. Segmen yang durasinya jadi nol atau negatif dibuang.
 */
object TranscriptNormalizer {

    /** Banyaknya segmen identik berurutan yang dipertahankan; sisanya dianggap pengulangan macet. */
    const val MAX_IDENTICAL_RUN = 2

    private val WHITESPACE = Regex("\\s+")

    // [Musik], (tepuk tangan), tanda not musik (U+266A, U+266B), dan *tawa*.
    private val ANNOTATION = Regex("\\[[^\\]]*]|\\([^)]*\\)|\\*[^*]*\\*|[\u266A\u266B]+")

    private val CREDIT = Regex(
        "amara\\.org|^(subtitles?|subtitled|subtitel)\\s+(by|oleh)\\b|^(diterjemahkan|terjemahan)\\s+oleh\\b",
        RegexOption.IGNORE_CASE,
    )

    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(transcript: Transcript, audioDurationMs: Long): Transcript {
        var cursor = 0L
        var lastKey: String? = null
        var runLength = 0
        val out = ArrayList<Segment>(transcript.segments.size)
        for (s in transcript.segments.sortedBy { it.startMs }) {
            val text = s.text.trim().replace(WHITESPACE, " ")
            if (text.isEmpty() || isNonSpeech(text) || isCredit(text)) continue

            val key = text.lowercase().replace(NON_ALNUM, " ").trim()
            val repeats = if (key == lastKey) runLength + 1 else 1
            if (repeats > MAX_IDENTICAL_RUN) continue

            val start = maxOf(s.startMs, cursor, 0L)
            val end = minOf(s.endMs, audioDurationMs)
            if (end <= start) continue

            out += Segment(start, end, text)
            cursor = end
            lastKey = key
            runLength = repeats
        }
        return transcript.copy(segments = out)
    }

    /** True jika setelah anotasi dibuang tidak tersisa satu huruf atau angka pun. */
    private fun isNonSpeech(text: String): Boolean =
        text.replace(ANNOTATION, " ").none { it.isLetterOrDigit() }

    private fun isCredit(text: String): Boolean = CREDIT.containsMatchIn(text)
}
