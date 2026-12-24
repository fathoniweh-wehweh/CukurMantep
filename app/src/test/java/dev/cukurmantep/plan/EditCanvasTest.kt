package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class EditCanvasTest {
    @Test
    fun ukuranHasil() {
        assertEquals(null, EditCanvas.size(EditCanvas.Choice(), 1920, 1080, rotated = false))
        assertEquals(1920 to 1080, EditCanvas.size(EditCanvas.Choice(), 1920, 1080, rotated = true))
        assertEquals(720 to 1280, EditCanvas.size(EditCanvas.Choice(ratio = 1), 1920, 1080, false))
        assertEquals(1920 to 1080, EditCanvas.size(EditCanvas.Choice(ratio = 2, resolution = 1080), 640, 360, false))
        assertEquals(480 to 480, EditCanvas.size(EditCanvas.Choice(ratio = 3, resolution = 480), 1920, 1080, false))
    }

    @Test
    fun potonganSamaDenganBingkaiLama() {
        for (ratio in listOf(16f / 9f, 0.4f)) {
            assertEquals(Framing.cropArea(ratio, 0.3f), EditCanvas.cropArea(ratio, Framing.TARGET, 0.3f))
        }
    }
}
