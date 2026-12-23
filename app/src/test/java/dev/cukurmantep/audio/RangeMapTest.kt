package dev.cukurmantep.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class RangeMapTest {
    @Test
    fun waktuKembaliKeVideoAsli() {
        val map = RangeMap(listOf(10_000L..40_000L, 100_000L..130_000L))
        assertEquals(listOf(0L..30_000L, 30_000L..60_000L), map.windows)
        assertEquals(11_000L..12_000L, map.toVideo(1_000, 2_000))
        assertEquals(100_000L..102_000L, map.toVideo(30_000, 32_000))
        assertEquals(39_000L..40_000L, map.toVideo(29_000, 31_000))
    }
}
