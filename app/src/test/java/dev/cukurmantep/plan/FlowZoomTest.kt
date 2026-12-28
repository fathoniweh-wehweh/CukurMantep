package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowZoomTest {
    private fun x(ms: Long, total: Long, span: Float, view: FlowZoom.View) = ms.toFloat() / total * span * view.zoom - view.pan

    @Test
    fun bagianTengahMemenuhiLayar() {
        val view = FlowZoom.fit(20_000, 30_000, 100_000, 1000f)
        assertEquals(40f, x(20_000, 100_000, 1000f, view), 0.5f)
        assertEquals(960f, x(30_000, 100_000, 1000f, view), 0.5f)
    }

    @Test
    fun bagianDiUjungTidakMelewatiVideo() {
        val opening = FlowZoom.fit(0, 5_000, 60_000, 1000f)
        assertEquals(0f, opening.pan, 0f)
        val closing = FlowZoom.fit(55_000, 70_000, 60_000, 1000f)
        assertEquals(1000f * (closing.zoom - 1f), closing.pan, 0.5f)
    }

    @Test
    fun bagianSepanjangVideoTidakDiperkecil() {
        assertTrue(FlowZoom.fit(0, 60_000, 60_000, 1000f).zoom == 1f)
    }
}
