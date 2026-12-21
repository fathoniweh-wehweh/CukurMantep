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
    const val SUPPORTED_VERSION = 1
    const val MAX_CLIPS = 20
    const val MAX_SUBTITLE_CHARS = 84
    const val MAX_TITLE_CHARS = 60
    const val MAX_SUBTITLES_PER_CLIP = 500

    private val POSITIONS = setOf("top", "center", "bottom")
    private val FORMATS = setOf("jpg", "png")
    private val SIZES = setOf(1280 to 720, 1920 to 1080, 720 to 1280, 1080 to 1920)

    fun validate(plan: Plan, videoDurationMs: Long): ValidationResult {
        val errors = mutableListOf<String>()

        if (plan.version != SUPPORTED_VERSION) {
            errors += "version harus $SUPPORTED_VERSION"
        }
        if (plan.clips.isEmpty() || plan.clips.size > MAX_CLIPS) {
            errors += "jumlah klip harus 1..$MAX_CLIPS"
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
            if (b.startMs < a.endMs) errors += "klip ${a.id} dan klip ${b.id} tumpang tindih"
        }

        val t = plan.thumbnail
        val target = plan.clips.firstOrNull { it.id == t.clipId }
        if (target == null) {
            errors += "thumbnail: clip_id ${t.clipId} tidak ada"
        } else if (t.atMs < target.startMs || t.atMs >= target.endMs) {
            errors += "thumbnail: at_ms di luar klip ${target.id}"
        }
        if (t.title.isBlank() || t.title.length > MAX_TITLE_CHARS) {
            errors += "thumbnail: title harus 1..$MAX_TITLE_CHARS karakter"
        }
        if (t.titlePosition !in POSITIONS) errors += "thumbnail: title_position tidak dikenal"
        if (t.format !in FORMATS) errors += "thumbnail: format tidak dikenal"
        if ((t.width to t.height) !in SIZES) errors += "thumbnail: ukuran tidak didukung"

        return if (errors.isEmpty()) ValidationResult.Ok else ValidationResult.Rejected(errors)
    }
}
