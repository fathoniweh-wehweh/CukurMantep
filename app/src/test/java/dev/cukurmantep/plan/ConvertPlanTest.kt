package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConvertPlanTest {
    @Test
    fun bitrateMengikutiAsli() {
        assertEquals(517_500, ConvertPlan.bitrate(ConvertPlan.READY, 720, 450_000, false))
        assertEquals(292_500, ConvertPlan.bitrate(ConvertPlan.SMALL, 480, 450_000, false))
        assertEquals(4_000_000, ConvertPlan.bitrate(ConvertPlan.READY, 720, 20_000_000, false))
        assertEquals(1_500_000, ConvertPlan.bitrate(ConvertPlan.SMALL, 480, 0, false))
    }

    @Test
    fun ukuranDanNama() {
        assertEquals(720, ConvertPlan.height(1920, 1080, 720))
        assertEquals(1280, ConvertPlan.height(1080, 1920, 720))
        assertNull(ConvertPlan.height(640, 480, 720))
        assertEquals("film_konversi.mp4", ConvertPlan.name("film.mkv", "mp4"))
    }
}
