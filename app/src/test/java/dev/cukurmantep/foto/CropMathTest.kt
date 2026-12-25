package dev.cukurmantep.foto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CropMathTest {

    @Test
    fun `persegi di tengah gambar mendatar`() {
        assertEquals(Box(50f, 0f, 150f, 100f), CropMath.centered(200f, 100f, 1f))
    }

    @Test
    fun `tarikan tidak keluar dari gambar`() {
        val start = Box(10f, 10f, 90f, 90f)
        val box = CropMath.drag(start, Grip.BOTTOM_RIGHT, 500f, 500f, 200f, 100f, null, 20f)
        assertEquals(Box(10f, 10f, 200f, 100f), box)
    }

    @Test
    fun `perbandingan tetap terjaga saat ditarik`() {
        val start = Box(0f, 0f, 50f, 50f)
        val box = CropMath.drag(start, Grip.BOTTOM_RIGHT, 500f, 0f, 200f, 100f, 1f, 20f)
        assertEquals(Box(0f, 0f, 100f, 100f), box)
    }

    @Test
    fun `geser berhenti di tepi`() {
        val box = CropMath.drag(Box(10f, 10f, 60f, 60f), Grip.MOVE, -100f, 100f, 200f, 100f, null, 20f)
        assertEquals(Box(0f, 50f, 50f, 100f), box)
    }

    @Test
    fun `sentuhan di luar kotak diabaikan`() {
        assertNull(CropMath.grip(Box(100f, 100f, 200f, 200f), 10f, 10f, 20f, locked = false))
    }
}
