package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualCutTest {
    private val cuts = listOf(Cut(0, 60_000, "satu"), Cut(120_000, 180_000, "dua"))

    private fun ok(input: String) = ManualCut.apply(cuts, input, 600_000) as ManualCut.Result.Ok
    private fun rejected(input: String) = ManualCut.apply(cuts, input, 600_000) is ManualCut.Result.Error

    @Test
    fun nomorYangAdaDiubahDanJudulTetap() {
        val r = ok("Clip 2 01:30-02:10")
        assertEquals(listOf(Cut(0, 60_000, "satu"), Cut(90_000, 130_000, "dua")), r.cuts)
        assertEquals(1, r.index)
        assertEquals(false, r.added)
    }

    @Test
    fun tanpaNomorAtauNomorBaruMenambah() {
        for (input in listOf("01:10-01:40", "clip 3 01:10-01:40", "( clip 3 01:10 - 01:40 )")) {
            val r = ok(input)
            assertEquals(3, r.cuts.size)
            assertEquals(1, r.index)
            assertEquals(true, r.added)
        }
    }

    @Test
    fun isianSalahDitolak() {
        for (bad in listOf("", "clip 1", "clip 1 01:0-06:72", "02:00-01:00", "09:00-11:00", "clip 9 01:00-02:00")) {
            assertTrue(bad, rejected(bad))
        }
    }

    @Test
    fun mistarTidakBerdesakan() {
        assertEquals(10_000L, Ruler.step(60_000, 360f, 60f))
        assertEquals(600_000L, Ruler.step(3_600_000, 360f, 60f))
    }
}
