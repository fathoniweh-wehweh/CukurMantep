package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetKindTest {
    @Test
    fun jenisDanBagian() {
        assertEquals(AssetKind.Kind.AUDIO, AssetKind.kind("jingle.mp3", null))
        assertEquals(AssetKind.Kind.IMAGE, AssetKind.kind("logo", "image/png"))
        assertTrue(AssetKind.isRequirement("brief.pdf", "application/pdf"))
        assertTrue(AssetKind.isRequirement("Syarat kampanye.jpg", "image/jpeg"))
        assertFalse(AssetKind.isRequirement("logo_sopan.png", "image/png"))
        assertFalse(AssetKind.isRequirement("jingle.mp3", "audio/mpeg"))
    }

    @Test
    fun teksDocx() {
        assertEquals("A & B\nC\n", DocText.fromXml("<w:p><w:t>A &amp; B</w:t></w:p><w:p><w:t>C</w:t></w:p>"))
    }
}
