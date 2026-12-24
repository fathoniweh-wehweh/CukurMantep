package dev.cukurmantep.plan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipOwnerTest {

    private val folder = "Download/CukurMantep/A"

    @Test
    fun klipHanyaMilikProyekPembuatnya() {
        val clip = RenderedClip("v", 0, 1000, file = "f", project = "1")
        assertTrue(clip.belongsTo("1", folder) { null })
        assertFalse(clip.belongsTo("2", folder) { "$folder/siap-transkrip/" })
    }

    @Test
    fun catatanLamaDikenaliDariFolderFile() {
        val clip = RenderedClip("v", 0, 1000, file = "f")
        assertTrue(clip.belongsTo("1", folder) { "$folder/siap-transkrip/" })
        assertFalse(clip.belongsTo("1", folder) { "Download/CukurMantep/B/siap-transkrip/" })
        assertFalse(clip.belongsTo("1", folder) { null })
    }
}
