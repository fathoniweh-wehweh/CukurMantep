package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipRangesTest {
    @Test
    fun membacaBarisRentang() {
        val got = ClipRanges.parse("Daftar klip:\n1. 02:10 - 03:40 pembuka\n1:02:00-1:03:00")
        assertEquals(listOf(130_000L..220_000L, 3_720_000L..3_780_000L), got)
    }

    @Test
    fun rentangTerbalikAtauTidakLengkapDitolak() {
        assertNull(ClipRanges.parse("03:00-02:00"))
        assertNull(ClipRanges.parse("03:00"))
    }

    @Test
    fun diberiJedaDanDigabung() {
        val got = ClipRanges.prepare(listOf(20_000L..30_000L, 1_000L..16_000L), 32_000L)
        assertEquals(listOf(0L..32_000L), got)
    }
}
