package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConvertPlanTest {
    @Test
    fun ukuranDanNama() {
        assertEquals(720, ConvertPlan.height(1920, 1080, 720))
        assertEquals(1280, ConvertPlan.height(1080, 1920, 720))
        assertNull(ConvertPlan.height(640, 480, 720))
        assertEquals("film_konversi.mp4", ConvertPlan.name("film.mkv", "mp4"))
    }
}
