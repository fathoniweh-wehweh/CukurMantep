package dev.cukurmantep.transcribe

import dev.cukurmantep.plan.ValidationResult

/**
 * Memvalidasi [Transcript] sebelum dipakai tahap berikutnya.
 * Kotlin murni (tanpa dependensi Android) supaya mudah diuji unit.
 * Panggil setelah [TranscriptNormalizer.normalize].
 */
object TranscriptValidator {
    const val MAX_SEGMENT_CHARS = 500

    fun validate(transcript: Transcript, audioDurationMs: Long): ValidationResult {
        val errors = mutableListOf<String>()

        if (transcript.language.isBlank()) errors += "language tidak boleh kosong"
        if (transcript.model.isBlank()) errors += "model tidak boleh kosong"
        if (transcript.segments.isEmpty()) errors += "transkrip tidak punya segmen"

        for ((i, s) in transcript.segments.withIndex()) {
            val label = "segmen ${i + 1}"
            if (s.startMs < 0) errors += "$label: start_ms negatif"
            if (s.endMs <= s.startMs) errors += "$label: end_ms harus lebih besar dari start_ms"
            if (s.endMs > audioDurationMs) errors += "$label: end_ms melebihi durasi audio"
            if (s.text.isBlank() || s.text.length > MAX_SEGMENT_CHARS) {
                errors += "$label: teks harus 1..$MAX_SEGMENT_CHARS karakter"
            }
        }
        transcript.segments.zipWithNext().forEachIndexed { i, (a, b) ->
            if (b.startMs < a.endMs) {
                errors += "segmen ${i + 1} dan ${i + 2} tumpang tindih atau tidak berurutan"
            }
        }

        return if (errors.isEmpty()) ValidationResult.Ok else ValidationResult.Rejected(errors)
    }
}
