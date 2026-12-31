package dev.cukurmantep.plan

import dev.cukurmantep.plan.ClipRoom.Range
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipRoomTest {
    private val busy = listOf(Range(5_000, 10_000))

    @Test
    fun geserBerhentiDiSisiKlipLain() {
        assertEquals(2_000L, ClipRoom.slot(3_000, 3_000, busy, 20_000))
        assertEquals(10_000L, ClipRoom.slot(8_000, 3_000, busy, 20_000))
    }

    @Test
    fun tidakAdaRuang() {
        assertNull(ClipRoom.slot(0, 6_000, busy, 12_000))
    }

    @Test
    fun batasTarikTepi() {
        assertEquals(10_000L, ClipRoom.floor(Range(12_000, 15_000), busy))
        assertEquals(5_000L, ClipRoom.ceiling(Range(0, 4_000), busy, 20_000))
        assertEquals(20_000L, ClipRoom.ceiling(Range(12_000, 15_000), busy, 20_000))
    }
}
