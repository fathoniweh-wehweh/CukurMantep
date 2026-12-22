package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleCuesTest {
    private val clip = Clip(1, 10_000, 20_000, listOf(Subtitle(11_000, 12_000, "satu"), Subtitle(12_000, 13_000, "dua")))

    @Test
    fun waktuSumberDiubahKeWaktuKlip() {
        assertEquals("", SubtitleCues.textAt(clip, 999))
        assertEquals("satu", SubtitleCues.textAt(clip, 1_000))
        assertEquals("dua", SubtitleCues.textAt(clip, 2_000))
        assertEquals("", SubtitleCues.textAt(clip, 3_000))
    }
}
