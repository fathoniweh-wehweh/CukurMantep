package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class FramingTest {
    private val wide = 16f / 9f

    @Test fun `posisi 0 menempel kiri, 1 menempel kanan`() {
        assertEquals(-1f, Framing.cropArea(wide, 0f).left, 0.001f)
        assertEquals(1f, Framing.cropArea(wide, 1f).right, 0.001f)
    }

    @Test fun `hasil potong berasio 9 banding 16`() {
        val a = Framing.cropArea(wide, 0.5f)
        assertEquals(Framing.TARGET, wide * (a.right - a.left) / (a.top - a.bottom), 0.001f)
    }

    @Test fun `video lebih ramping dipotong atas bawah`() {
        val a = Framing.cropArea(0.45f, 0.5f)
        assertEquals(Framing.TARGET, 0.45f * (a.right - a.left) / (a.top - a.bottom), 0.001f)
    }
}
