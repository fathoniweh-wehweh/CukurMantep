package dev.cukurmantep.transcribe

import dev.cukurmantep.plan.ValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptValidatorTest {

    private val durationMs = 10_000L

    private fun valid() = Transcript(
        language = "id",
        model = "base-q5_1",
        segments = listOf(
            Segment(0, 2_000, "Halo semuanya"),
            Segment(2_000, 5_000, "Selamat datang"),
            Segment(6_000, 9_500, "Sampai jumpa"),
        ),
    )

    private fun errorsOf(t: Transcript): List<String> {
        val result = TranscriptValidator.validate(t, durationMs)
        assertTrue("Seharusnya ditolak", result is ValidationResult.Rejected)
        return (result as ValidationResult.Rejected).errors
    }

    @Test
    fun transkripValidDiterima() {
        assertEquals(ValidationResult.Ok, TranscriptValidator.validate(valid(), durationMs))
    }

    @Test
    fun segmenKosongDitolak() {
        assertTrue(errorsOf(valid().copy(segments = emptyList())).any { "tidak punya segmen" in it })
    }

    @Test
    fun languageKosongDitolak() {
        assertTrue(errorsOf(valid().copy(language = " ")).any { "language" in it })
    }

    @Test
    fun endTidakLebihBesarDariStartDitolak() {
        val t = valid().copy(segments = listOf(Segment(3_000, 3_000, "x")))
        assertTrue(errorsOf(t).any { "end_ms harus lebih besar" in it })
    }

    @Test
    fun segmenMelebihiDurasiDitolak() {
        val t = valid().copy(segments = listOf(Segment(9_000, 12_000, "x")))
        assertTrue(errorsOf(t).any { "melebihi durasi" in it })
    }

    @Test
    fun startNegatifDitolak() {
        val t = valid().copy(segments = listOf(Segment(-1, 500, "x")))
        assertTrue(errorsOf(t).any { "negatif" in it })
    }

    @Test
    fun teksKosongDitolak() {
        val t = valid().copy(segments = listOf(Segment(0, 1_000, "   ")))
        assertTrue(errorsOf(t).any { "teks harus" in it })
    }

    @Test
    fun teksTerlaluPanjangDitolak() {
        val long = "a".repeat(TranscriptValidator.MAX_SEGMENT_CHARS + 1)
        val t = valid().copy(segments = listOf(Segment(0, 1_000, long)))
        assertTrue(errorsOf(t).any { "teks harus" in it })
    }

    @Test
    fun segmenTumpangTindihDitolak() {
        val t = valid().copy(segments = listOf(Segment(0, 3_000, "a"), Segment(2_500, 4_000, "b")))
        assertTrue(errorsOf(t).any { "tumpang tindih" in it })
    }

    @Test
    fun segmenTidakBerurutanDitolak() {
        val t = valid().copy(segments = listOf(Segment(5_000, 6_000, "a"), Segment(1_000, 2_000, "b")))
        assertTrue(errorsOf(t).any { "tidak berurutan" in it })
    }

    // --- Normalizer ---

    @Test
    fun normalizerMerapikanKeluaranMentah() {
        val raw = Transcript(
            language = "id",
            model = "base-q5_1",
            segments = listOf(
                Segment(4_000, 7_000, "  kedua   segmen \n ini "),
                Segment(0, 4_500, " pertama "),
                Segment(8_000, 8_500, "   "),
                Segment(9_000, 12_000, "melewati ujung"),
                Segment(11_000, 12_000, "di luar audio"),
            ),
        )
        val n = TranscriptNormalizer.normalize(raw, durationMs)

        assertEquals(
            listOf(
                Segment(0, 4_500, "pertama"),
                Segment(4_500, 7_000, "kedua segmen ini"),
                Segment(9_000, 10_000, "melewati ujung"),
            ),
            n.segments,
        )
        assertEquals(ValidationResult.Ok, TranscriptValidator.validate(n, durationMs))
    }

    @Test
    fun normalizerMembuangSegmenYangHabisDipotong() {
        val raw = valid().copy(segments = listOf(Segment(0, 3_000, "a"), Segment(1_000, 2_500, "b")))
        val n = TranscriptNormalizer.normalize(raw, durationMs)
        assertEquals(listOf(Segment(0, 3_000, "a")), n.segments)
    }
}
