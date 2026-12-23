package dev.cukurmantep.plan

import dev.cukurmantep.transcribe.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualPlanTest {
    private fun ok(result: ManualPlan.Result) = (result as ManualPlan.Result.Ok).plan

    @Test fun tanpaTranskripJadiKlipTanpaSubtitle() {
        val plan = ok(ManualPlan.build(listOf(Cut(60_000, 90_000, "b"), Cut(0, 30_000, "a")), 120_000))
        assertEquals(listOf("a", "b"), plan.clips.map { it.contextText })
        assertEquals(listOf(1, 2), plan.clips.map { it.id })
        assertTrue(plan.clips.all { it.subtitles.isEmpty() })
        assertEquals(null, plan.campaign)
    }

    @Test fun subtitleDiambilDariSegmenDiDalamKlip() {
        val segments = listOf(
            Segment(8_000, 10_500, "sebelum"),
            Segment(9_000, 13_000, "di batas awal"),
            Segment(19_000, 23_000, "di batas akhir"),
        )
        val plan = ok(ManualPlan.build(listOf(Cut(10_000, 20_000)), 60_000, segments))
        assertEquals(listOf(Subtitle(10_000, 13_000, "di batas awal")), plan.clips[0].subtitles)
    }

    @Test fun judulPanjangDipotong() {
        val plan = ok(ManualPlan.build(listOf(Cut(0, 10_000, "x".repeat(200))), 60_000))
        assertEquals(PlanValidator.MAX_CONTEXT_CHARS, plan.clips[0].contextText.length)
    }

    @Test fun tumpangTindihDanKosongDitolak() {
        assertTrue(ManualPlan.build(listOf(Cut(0, 20_000), Cut(10_000, 30_000)), 60_000) is ManualPlan.Result.Error)
        assertTrue(ManualPlan.build(emptyList(), 60_000) is ManualPlan.Result.Error)
    }
}
