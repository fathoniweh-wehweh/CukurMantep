package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsedAreasTest {
    private val old = listOf(RenderedClip("v", 0, 180_000, file = "a"))

    @Test fun separuhMasihBoleh() {
        assertTrue(UsedAreas.conflicts(90_000, 270_000, old).isEmpty())
        assertTrue(UsedAreas.conflicts(180_000, 360_000, old).isEmpty())
    }

    @Test fun lebihDariSeparuhDitolak() {
        assertEquals(old, UsedAreas.conflicts(30_000, 210_000, old))
        // Klip baru panjang yang menelan seluruh klip lama juga upload ulang.
        assertEquals(old, UsedAreas.conflicts(0, 600_000, old))
    }

    @Test fun areaBertumpukTidakDihitungDuaKali() {
        assertEquals(0.5, UsedAreas.fraction(0, 100, listOf(0L..50L, 10L..40L)), 0.001)
    }
}
