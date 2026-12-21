package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanSummaryTest {

    @Test
    fun jamFormat() {
        assertEquals("0:00", PlanSummary.clock(0))
        assertEquals("1:05", PlanSummary.clock(65_000))
        assertEquals("1:01:01", PlanSummary.clock(3_661_000))
    }

    @Test
    fun ringkasanMemuatHitunganYangBenar() {
        val plan = Plan(
            version = 1,
            clips = listOf(
                Clip(1, 10_000, 40_000, listOf(Subtitle(10_000, 12_000, "a"), Subtitle(12_000, 14_000, "b"))),
                Clip(2, 60_000, 90_000, listOf(Subtitle(60_000, 62_000, "c"))),
            ),
            thumbnail = Thumbnail(1, 15_000, "Judul", "bottom", 1280, 720, "jpg"),
        )
        val text = PlanSummary.describe(plan)
        assertTrue("2 klip, total 1:00, 3 subtitle" in text)
        assertTrue("klip 1: 0:10 - 0:40, 2 subtitle" in text)
        assertTrue("Thumbnail: klip 1 @ 0:15, \"Judul\" (bottom, 1280x720 jpg)" in text)
    }
}
