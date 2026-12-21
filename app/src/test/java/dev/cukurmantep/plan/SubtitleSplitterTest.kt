package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleSplitterTest {

    private fun words(n: Int) = (1..n).joinToString(" ") { "kata$it" }

    private fun plan(vararg subs: Subtitle) = Plan(
        version = 1,
        clips = listOf(Clip(1, 0, 60_000, subs.toList())),
        thumbnail = Thumbnail(1, 1000, "Judul", "bottom", 1280, 720, "jpg"),
    )

    @Test
    fun pendekTidakDiubah() {
        val s = Subtitle(0, 2000, "Halo semuanya")
        assertEquals(listOf(s), SubtitleSplitter.split(s))
    }

    @Test
    fun panjangDipecahTanpaMengubahTeks() {
        val text = words(30) // > 84 karakter
        val parts = SubtitleSplitter.split(Subtitle(1000, 9000, text))
        assertTrue(parts.size >= 2)
        assertTrue(parts.all { it.text.length in 1..PlanValidator.MAX_SUBTITLE_CHARS })
        assertEquals(text, parts.joinToString(" ") { it.text })
    }

    @Test
    fun waktuBerurutanTanpaCelahDanTanpaTumpangTindih() {
        val parts = SubtitleSplitter.split(Subtitle(1000, 9000, words(40)))
        assertEquals(1000L, parts.first().startMs)
        assertEquals(9000L, parts.last().endMs)
        parts.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
        assertTrue(parts.all { it.endMs > it.startMs })
    }

    @Test
    fun kataSangatPanjangDipotongPaksa() {
        val parts = SubtitleSplitter.split(Subtitle(0, 5000, "a".repeat(200)))
        assertTrue(parts.all { it.text.length <= PlanValidator.MAX_SUBTITLE_CHARS })
        assertEquals("a".repeat(200), parts.joinToString("") { it.text })
    }

    @Test
    fun durasiTerlaluPendekTidakDipecah() {
        val s = Subtitle(0, 2, words(30))
        assertEquals(listOf(s), SubtitleSplitter.split(s))
    }

    @Test
    fun terlaluPanjangTidakDiperbaikiDanKosongTetapKosong() {
        val huge = Subtitle(0, 5000, "a ".repeat(SubtitleSplitter.MAX_AUTO_SPLIT_CHARS))
        assertEquals(listOf(huge), SubtitleSplitter.split(huge))
        val blank = Subtitle(0, 5000, "  ")
        assertEquals(listOf(blank), SubtitleSplitter.split(blank))
    }

    @Test
    fun applyMenghitungDanHasilLolosValidator() {
        val p = plan(Subtitle(1000, 9000, words(30)), Subtitle(9000, 12000, "Pendek"))
        val r = SubtitleSplitter.apply(p)
        assertEquals(1, r.splitCount)
        assertEquals(ValidationResult.Ok, PlanValidator.validate(r.plan, 60_000))
    }

    @Test
    fun applyTanpaPerubahanMengembalikanPlanSama() {
        val p = plan(Subtitle(0, 1000, "Halo"))
        val r = SubtitleSplitter.apply(p)
        assertEquals(0, r.splitCount)
        assertEquals(p, r.plan)
    }

    @Test
    fun pesanErrorMemuatPanjangSekarang() {
        val p = plan(Subtitle(0, 1000, "x".repeat(100)))
        val e = (PlanValidator.validate(p, 60_000) as ValidationResult.Rejected).errors
        assertTrue(e.any { "sekarang 100" in it })
    }
}
