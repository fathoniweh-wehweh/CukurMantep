package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetLayoutTest {
    @Test
    fun logoSelaluDiDalamVideo() {
        for (corner in AssetLayout.CORNERS.indices) for (size in AssetLayout.SIZES.indices) {
            for ((w, h) in listOf(1920 to 1080, 720 to 1280)) {
                val b = AssetLayout.logo(w, h, 100, 900, corner, size)
                assertTrue(b.left >= 0 && b.top >= 0 && b.left + b.width <= w && b.top + b.height <= h)
            }
        }
    }

    @Test
    fun sudutDanUkuran() {
        assertEquals(AssetLayout.Box(740, 40, 220, 110), AssetLayout.logo(1000, 1000, 200, 100, 0, 1))
        assertEquals(AssetLayout.Box(40, 850, 220, 110), AssetLayout.logo(1000, 1000, 200, 100, 3, 1))
    }

    @Test
    fun cubitanMembesarkanSampaiSelebarVideo() {
        // Sedang = 220 px; dua kali lipat = 440 px.
        assertEquals(440, AssetLayout.logo(1000, 1000, 200, 100, 0, 1, zoom = 2f).width)
        assertEquals(1000, AssetLayout.logo(1000, 1000, 200, 100, AssetLayout.FREE, 1, zoom = 40f).width)
    }

    @Test
    fun cubitanDibatasiDanMenempelDiUkuranAsli() {
        assertEquals(1f, AssetLayout.pinch(1f, 1.03f), 0f)
        assertEquals(AssetLayout.MAX_ZOOM, AssetLayout.pinch(3f, 3f), 0f)
        assertEquals(AssetLayout.MIN_ZOOM, AssetLayout.pinch(1f, 0.01f), 0f)
        assertEquals(0.5f, AssetLayout.snap(0.51f), 0f)
        assertEquals(0.6f, AssetLayout.snap(0.6f), 0f)
    }
}
