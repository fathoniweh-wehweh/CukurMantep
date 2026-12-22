package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextTextTest {
    private val plan = Plan(
        version = 2,
        clips = listOf(
            Clip(1, 0, 20_000, listOf(Subtitle(0, 2_000, "halo")), "Kiki curhat soal gaji"),
            Clip(2, 30_000, 50_000, listOf(Subtitle(30_000, 32_000, "iya")), ""),
        ),
    )

    private fun ok(text: String) = (SubtitleText.apply(plan, text, 60_000) as SubtitleText.Result.Ok).plan

    @Test
    fun teksKonteksBisaDiedit() {
        val result = ok(SubtitleText.toText(plan).replace("soal gaji", "soal cicilan"))
        assertEquals("Kiki curhat soal cicilan", result.clips[0].contextText)
        assertEquals("", result.clips[1].contextText)
    }

    @Test
    fun barisKonteksDihapusBerartiTidakBerubah() {
        val text = SubtitleText.toText(plan).lines().filterNot { it.startsWith("K|") }.joinToString("\n")
        assertEquals(plan, ok(text))
    }

    @Test
    fun teksKonteksTerlaluPanjangDitolak() {
        val long = plan.copy(clips = listOf(plan.clips[0].copy(contextText = "a".repeat(81))))
        assertTrue(PlanValidator.validate(long, 60_000) is ValidationResult.Rejected)
    }

    @Test
    fun teksAtas() {
        assertEquals(listOf("Nonton Full", "Kiki curhat"), HeaderLayout.lines(" Nonton  Full ", "Kiki curhat"))
        assertEquals(emptyList<String>(), HeaderLayout.lines("", "  "))
        assertEquals(HeaderLayout.POSITION_BOTTOM, HeaderLayout.subtitlePosition(HeaderLayout.POSITION_TOP, true))
        assertEquals(HeaderLayout.POSITION_TOP, HeaderLayout.subtitlePosition(HeaderLayout.POSITION_TOP, false))
    }
}
