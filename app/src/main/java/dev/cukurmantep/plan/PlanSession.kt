package dev.cukurmantep.plan

/**
 * Satu sesi perencanaan (M4b): menerima jawaban AI perencana, lalu
 * ekstrak JSON -> parse -> validasi -> terima, atau buat pesan koreksi.
 *
 * Batas: [maxCorrections] pesan koreksi per sesi. Jawaban pertama + 3 koreksi = maksimal
 * 4 jawaban diperiksa; jika jawaban ke-4 masih ditolak, sesi gagal.
 * Aturannya kaku: isi Plan tidak diperbaiki otomatis. Satu-satunya pengecualian adalah
 * [SubtitleSplitter], yang hanya memecah subtitle > 84 karakter di batas kata. Kotlin murni.
 */
class PlanSession(
    private val videoDurationMs: Long,
    private val decode: (String) -> DecodeResult = PlanJson::decode,
    val maxCorrections: Int = MAX_CORRECTIONS,
    private val options: ClipOptions? = null,
    private val requireCampaign: Boolean = false,
    private val ranges: List<List<Long>> = emptyList(),
) {
    sealed interface Outcome {
        /** Jawaban kosong; tidak dihitung sebagai percobaan. */
        object Empty : Outcome

        data class Accepted(val plan: Plan, val subtitlesSplit: Int = 0) : Outcome

        /** Ditolak; kirim [message] ke AI yang sama, lalu tempel jawaban barunya. */
        data class NeedsCorrection(
            val errors: List<String>,
            val message: String,
            val number: Int,
            val max: Int,
        ) : Outcome

        /** Koreksi habis; tampilkan kegagalan ke pengguna. */
        data class Failed(val errors: List<String>, val correctionsUsed: Int) : Outcome
    }

    /** Jumlah pesan koreksi yang sudah diminta. */
    var corrections: Int = 0
        private set

    var isFinished: Boolean = false
        private set

    fun submit(raw: String): Outcome {
        check(!isFinished) { "Sesi sudah selesai; buat PlanSession baru" }
        if (raw.isBlank()) return Outcome.Empty

        val errors = when (val a = analyze(raw)) {
            is Analysis.Good -> {
                isFinished = true
                return Outcome.Accepted(a.plan, a.split)
            }
            is Analysis.Bad -> a.errors
        }

        if (corrections >= maxCorrections) {
            isFinished = true
            return Outcome.Failed(errors, corrections)
        }
        corrections++
        return Outcome.NeedsCorrection(
            errors = errors,
            message = PlanCorrection.build(errors, videoDurationMs),
            number = corrections,
            max = maxCorrections,
        )
    }

    private sealed interface Analysis {
        data class Good(val plan: Plan, val split: Int) : Analysis
        data class Bad(val errors: List<String>) : Analysis
    }

    private fun analyze(raw: String): Analysis {
        val candidates = when (val found = JsonExtractor.extract(raw)) {
            is JsonExtractor.Result.NotFound -> return Analysis.Bad(listOf(found.reason))
            is JsonExtractor.Result.Found -> found.candidates
        }
        val decoded = candidates.map { it to decode(it) }
        val ok = decoded.firstNotNullOfOrNull { (it.second as? DecodeResult.Ok)?.plan }
        if (ok == null) {
            // Kandidat terpanjang paling mungkin adalah Plan yang dimaksud.
            val worst = decoded.maxByOrNull { it.first.length }!!
            val message = (worst.second as DecodeResult.Error).message
            return Analysis.Bad(listOf("struktur JSON tidak sesuai skema: $message"))
        }
        // Subtitle terlalu panjang dipecah otomatis (tata letak saja, teks tidak diubah).
        // Kampanye yang tidak diminta dibuang, supaya tidak mengubah teks atau batas durasi.
        val fixed = SubtitleSplitter.apply(if (requireCampaign) ok else ok.copy(campaign = null))
        val v = PlanValidator.validate(fixed.plan, videoDurationMs)
        val errors = (v as? ValidationResult.Rejected)?.errors.orEmpty() +
            options?.check(fixed.plan, videoDurationMs).orEmpty() +
            fixed.plan.clips.filter { c ->
                ranges.isNotEmpty() && ranges.none { c.startMs >= it[0] && c.endMs <= it[1] }
            }.map { "klip ${it.id}: harus berada di dalam rentang yang ditranskrip" } +
            if (requireCampaign && fixed.plan.campaign == null) {
                listOf("field campaign wajib ada: baca syarat kampanye yang dilampirkan di chat ini")
            } else {
                emptyList()
            }
        return if (errors.isEmpty()) Analysis.Good(fixed.plan, fixed.splitCount) else Analysis.Bad(errors)
    }

    companion object {
        const val MAX_CORRECTIONS = 3
    }
}
