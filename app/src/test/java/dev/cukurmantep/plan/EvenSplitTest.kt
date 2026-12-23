package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class EvenSplitTest {
    @Test
    fun sisaJadiBagianTerakhir() {
        assertEquals(
            listOf(Cut(0, 60_000), Cut(60_000, 120_000), Cut(120_000, 145_000)),
            EvenSplit.cuts(145_700, 60_000),
        )
    }

    @Test
    fun podcastSatuJamLolosValidasi() {
        val cuts = EvenSplit.cuts(3_600_000, 60_000)
        assertEquals(60, cuts.size)
        assertEquals(true, ManualPlan.build(cuts, 3_600_000) is ManualPlan.Result.Ok)
    }

    @Test
    fun masukanKosongAtauNol() {
        assertEquals(emptyList<Cut>(), EvenSplit.cuts(0, 60_000))
        assertEquals(emptyList<Cut>(), EvenSplit.cuts(60_000, 0))
    }

    @Test
    fun formatBertitikTerbaca() {
        assertEquals(listOf(0L..60_000L), ClipRanges.parse("potong 00.00 sampai 01.00"))
        assertEquals(listOf(130_000L..185_000L), ClipRanges.parse("Versi 2.50 | 02:10-03:05"))
    }

    @Test
    fun sekatBersamaIkutBergeser() {
        val cuts = listOf(Cut(0, 60_000), Cut(60_000, 120_000))
        assertEquals(listOf(Cut(0, 50_000), Cut(50_000, 120_000)), CutList.moveEdge(cuts, 1, true, 50_000, 120_000))
        assertEquals(listOf(Cut(0, 119_000), Cut(119_000, 120_000)), CutList.moveEdge(cuts, 0, false, 500_000, 120_000))
    }

    @Test
    fun namaFolderDibersihkan() {
        assertEquals("Download/CukurMantep/Kampanye A B", ProjectFolder.path("  Kampanye A/B  "))
        assertEquals("Download/CukurMantep/Tanpa nama", ProjectFolder.path(".."))
    }
}
