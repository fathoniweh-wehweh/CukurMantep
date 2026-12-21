package dev.cukurmantep.plan

/**
 * Satu sesi perencanaan (M4b): menerima jawaban AI perencana, lalu
 * ekstrak JSON -> parse -> validasi -> terima, atau buat pesan koreksi.
 *
 * Batas: [maxCorrections] pesan koreksi per sesi. Jawaban pertama + 3 koreksi = maksimal
 * 4 jawaban diperiksa; jika jawaban ke-4 masih ditolak, sesi gagal.
 * Aturannya kaku: tidak ada perbaikan otomatis terhadap isi Plan. Kotlin murni.
 */
class PlanSession(
    private val videoDurationMs: Long,
    private val decode: (String) -> DecodeResult = PlanJson::decode,
    val maxCorrections: Int = MAX_CORRECTIONS,
) {
    sealed interface Outcome {
        /** Jawaban kosong; tidak dihitung sebagai percobaan. */
        object Empty : Outcome

        data class Accepted(val plan: Plan) : Outcome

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
                return Outcome.Accepted(a.plan)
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
        data class Good(val plan: Plan) : Analysis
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
        return when (val v = PlanValidator.validate(ok, videoDurationMs)) {
            ValidationResult.Ok -> Analysis.Good(ok)
            is ValidationResult.Rejected -> Analysis.Bad(v.errors)
        }
    }

    companion object {
        const val MAX_CORRECTIONS = 3
    }
}
