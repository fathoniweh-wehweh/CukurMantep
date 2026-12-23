package dev.cukurmantep.plan

import dev.cukurmantep.transcribe.Segment

/** Rencana klip dari potongan buatan pengguna, tanpa AI dan tanpa jaringan. Kotlin murni. */
object ManualPlan {
    sealed interface Result {
        data class Ok(val plan: Plan) : Result
        data class Error(val errors: List<String>) : Result
    }

    /**
     * [segments] adalah hasil Whisper untuk video yang sama; boleh kosong (klip tanpa subtitle).
     * Sebuah segmen masuk ke klip bila titik tengahnya ada di dalam klip, lalu waktunya
     * dirapikan ke batas klip.
     */
    fun build(cuts: List<Cut>, videoDurationMs: Long, segments: List<Segment> = emptyList()): Result {
        if (cuts.isEmpty()) return Result.Error(listOf("belum ada potongan"))
        val clips = cuts.sortedBy { it.startMs }.mapIndexed { i, cut ->
            val subtitles = segments.mapNotNull { s ->
                val middle = (s.startMs + s.endMs) / 2
                val start = maxOf(s.startMs, cut.startMs)
                val end = minOf(s.endMs, cut.endMs)
                if (middle < cut.startMs || middle >= cut.endMs || end <= start || s.text.isBlank()) {
                    null
                } else {
                    Subtitle(start, end, s.text.trim())
                }
            }
            Clip(
                id = i + 1,
                startMs = cut.startMs,
                endMs = cut.endMs,
                subtitles = subtitles,
                contextText = cut.title.trim().take(PlanValidator.MAX_CONTEXT_CHARS),
            )
        }
        val plan = SubtitleSplitter.apply(Plan(PlanValidator.SUPPORTED_VERSION, clips)).plan
        return when (val v = PlanValidator.validate(plan, videoDurationMs)) {
            ValidationResult.Ok -> Result.Ok(plan)
            is ValidationResult.Rejected -> Result.Error(v.errors)
        }
    }
}
