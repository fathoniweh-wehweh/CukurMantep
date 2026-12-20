package dev.cukurmantep.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcStatusTest {

    private val sample = """
        Name:	dev.cukurmantep
        VmPeak:	 5120000 kB
        VmHWM:	  412344 kB
        VmRSS:	  301220 kB
        Threads:	18
    """.trimIndent()

    @Test
    fun membacaPuncakDanRssSaatIni() {
        assertEquals(412_344L, ProcStatus.parseKb(sample, "VmHWM"))
        assertEquals(301_220L, ProcStatus.parseKb(sample, "VmRSS"))
    }

    @Test
    fun kunciTidakAdaMenghasilkanNull() {
        assertEquals(null, ProcStatus.parseKb(sample, "VmSwap"))
    }

    @Test
    fun kunciHarusCocokPersisTidakSekadarAwalan() {
        // "VmHWM" tidak boleh cocok dengan baris "VmHWMX:".
        assertEquals(null, ProcStatus.parseKb("VmHWMX:\t100 kB", "VmHWM"))
    }

    @Test
    fun pembacaanFileNyataTidakMelempar() {
        // Di JVM Linux angka tersedia; di platform lain boleh null. Yang penting tidak crash.
        val peak = ProcStatus.peakRssKb()
        assertTrue(peak == null || peak > 0)
    }
}
