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
}
