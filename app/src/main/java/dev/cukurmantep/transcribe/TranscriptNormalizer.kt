package dev.cukurmantep.transcribe

/**
 * Merapikan keluaran mentah Whisper sebelum divalidasi: timestamp Whisper kadang
 * sedikit tumpang tindih atau melewati ujung audio. Kotlin murni.
 *
 * Aturan (berurutan, tanpa tebakan):
 * 1. Segmen diurutkan menurut start_ms (urutan semula dipertahankan jika sama).
 * 2. Teks di-trim dan spasi berulang dijadikan satu; segmen yang teksnya kosong dibuang.
 * 3. end_ms dipotong sampai durasi audio.
 * 4. start_ms dinaikkan sampai ujung segmen sebelumnya jika tumpang tindih.
 * 5. Segmen yang durasinya jadi nol atau negatif dibuang.
 */
object TranscriptNormalizer {

    private val WHITESPACE = Regex("\\s+")

    fun normalize(transcript: Transcript, audioDurationMs: Long): Transcript {
        var cursor = 0L
        val out = ArrayList<Segment>(transcript.segments.size)
        for (s in transcript.segments.sortedBy { it.startMs }) {
            val text = s.text.trim().replace(WHITESPACE, " ")
            if (text.isEmpty()) continue
            val start = maxOf(s.startMs, cursor, 0L)
            val end = minOf(s.endMs, audioDurationMs)
            if (end <= start) continue
            out += Segment(start, end, text)
            cursor = end
        }
        return transcript.copy(segments = out)
    }
}
