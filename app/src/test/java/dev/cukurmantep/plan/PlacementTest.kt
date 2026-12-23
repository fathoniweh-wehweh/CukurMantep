package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacementTest {
    @Test fun `posisi bebas tidak keluar bingkai`() {
        assertEquals(0 to 90, Placement.free(0f, 1f, 20, 10, 100, 100))
    }

    @Test fun `titik tengah bebas`() {
        assertEquals(40 to 45, Placement.free(0.5f, 0.5f, 20, 10, 100, 100))
    }
}
