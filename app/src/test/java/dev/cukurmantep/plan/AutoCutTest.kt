package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoCutTest {
    @Test
    fun titikRataDanDariDaftar() {
        assertEquals(listOf(10_000L, 20_000L), AutoCut.even(25_000, 10_000))
        assertEquals(emptyList<Long>(), AutoCut.even(25_000, 0))
        assertEquals(listOf(10_000L, 20_000L), AutoCut.fromList("00:00-00:10 | a\n00:20-01:00", 30_000))
        assertNull(AutoCut.fromList("00:10", 30_000))
    }
}
