package dev.cukurmantep.plan

sealed interface ValidationResult {
    object Ok : ValidationResult
    data class Rejected(val errors: List<String>) : ValidationResult
}

/**
 * Memvalidasi aturan yang tidak bisa diekspresikan oleh JSON Schema.
 * Kotlin murni (tanpa dependensi Android) supaya mudah diuji unit.
 * Parsing JSON (kotlinx.serialization) dan cek skema dilakukan sebelum ini.
 */
object PlanValidator {
    const val SUPPORTED_VERSION = 2
    /** Batas untuk jawaban AI (sama dengan skema). */
    const val MAX_AI_CLIPS = 20
    /** Batas keras; potong rata podcast panjang bisa puluhan bagian. */
    const val MAX_CLIPS = 300
    const val MAX_SUBTITLE_CHARS = 84
    const val MAX_SUBTITLES_PER_CLIP = 500
    const val MAX_CONTEXT_CHARS = 80

    fun validate(plan: Plan, videoDurationMs: Long): ValidationResult {
        val errors = mutableListOf<String>()

        if (plan.version != SUPPORTED_VERSION) {
            errors += "version harus $SUPPORTED_VERSION"
        }
        if (plan.clips.isEmpty() || plan.clips.size > MAX_CLIPS) {
            errors += "jumlah klip harus 1..$MAX_CLIPS"
        }

        plan.campaign?.let { k ->
            if (k.persistentText.length > HeaderLayout.MAX_PERSISTENT_CHARS) {
                errors += "campaign.persistent_text maksimal ${HeaderLayout.MAX_PERSISTENT_CHARS} karakter"
            }
            if (k.caption.length > 1000) errors += "campaign.caption maksimal 1000 karakter"
            if (k.hashtags.size > 20 || k.tags.size > 10 || k.todo.size > 20) {
                errors += "campaign: maksimal 20 hashtags, 10 tags, 20 todo"
            }
            if (k.minSeconds < 0 || k.maxSeconds < 0 || (k.maxSeconds > 0 && k.minSeconds > k.maxSeconds)) {
                errors += "campaign: min_seconds dan max_seconds tidak valid"
            }
        }

        val ids = plan.clips.map { it.id }
        if (ids.distinct().size != ids.size) {
            errors += "id klip tidak boleh duplikat"
        }

        for (clip in plan.clips) {
            val c = "klip ${clip.id}"
            if (clip.id < 1) errors += "$c: id harus bernilai 1 atau lebih"
            if (clip.subtitles.size > MAX_SUBTITLES_PER_CLIP) {
                errors += "$c: jumlah subtitle melebihi $MAX_SUBTITLES_PER_CLIP"
            }
            if (clip.contextText.length > MAX_CONTEXT_CHARS) {
                errors += "$c: context_text maksimal $MAX_CONTEXT_CHARS karakter (sekarang ${clip.contextText.length})"
            }
            if (clip.startMs < 0) errors += "$c: start_ms negatif"
            if (clip.endMs <= clip.startMs) errors += "$c: end_ms harus lebih besar dari start_ms (start_ms=${clip.startMs}, end_ms=${clip.endMs})"
            if (clip.endMs > videoDurationMs) errors += "$c: end_ms melebihi durasi video (end_ms=${clip.endMs}, durasi=$videoDurationMs)"

            for ((i, s) in clip.subtitles.withIndex()) {
                val label = "$c subtitle ${i + 1} (\"${s.text.take(30)}\")"
                if (s.endMs <= s.startMs) errors += "$label: end_ms harus lebih besar dari start_ms (start_ms=${s.startMs}, end_ms=${s.endMs})"
                if (s.startMs < clip.startMs || s.endMs > clip.endMs) {
                    errors += "$label: berada di luar rentang klip (subtitle ${s.startMs}-${s.endMs}, klip ${clip.startMs}-${clip.endMs})"
                }
                if (s.text.isBlank() || s.text.length > MAX_SUBTITLE_CHARS) {
                    errors += if (s.text.isBlank()) {
                        "$label: teks harus 1..$MAX_SUBTITLE_CHARS karakter (teks kosong)"
                    } else {
                        "$label: teks harus 1..$MAX_SUBTITLE_CHARS karakter " +
                            "(sekarang ${s.text.length}; pecah menjadi beberapa subtitle berurutan, bagi waktunya)"
                    }
                }
            }
            clip.subtitles.sortedBy { it.startMs }.zipWithNext().forEach { (a, b) ->
                if (b.startMs < a.endMs) errors += "$c: ada subtitle yang tumpang tindih"
            }
        }

        plan.clips.sortedBy { it.startMs }.zipWithNext().forEach { (a, b) ->
            // Boleh berbagi sedikit, tetapi tidak lebih dari separuh klip terpendek (sama dengan upload ulang).
            val shared = minOf(a.endMs, b.endMs) - b.startMs
            if (shared * 2 > minOf(a.endMs - a.startMs, b.endMs - b.startMs)) {
                errors += "klip ${a.id} dan klip ${b.id} tumpang tindih"
            }
        }

        return if (errors.isEmpty()) ValidationResult.Ok else ValidationResult.Rejected(errors)
    }
}
