package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkTimeTest {
    @Test
    fun formatsAndParsesTenths() {
        assertEquals("01:12.5", MarkTime.format(72_540))
        assertEquals(72_500L, MarkTime.parse("01:12.5"))
        assertEquals(12_500L, MarkTime.parse("12,5"))
        assertEquals(3_672_500L, MarkTime.parse("1:01:12.5"))
        assertEquals(null, MarkTime.parse("abc"))
    }
}
