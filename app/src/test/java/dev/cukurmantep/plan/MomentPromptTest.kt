package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentPromptTest {
    @Test
    fun memuatLink() {
        assertTrue(MomentPrompt.build(" https://youtu.be/abc ").contains("https://youtu.be/abc\n"))
    }

    @Test
    fun memuatSyaratDanNamaFile() {
        val prompt = MomentPrompt.build("https://youtu.be/abc", "https://contoh.id/syarat", listOf("brief.pdf", "logo.png"))

        assertTrue(prompt.contains("https://contoh.id/syarat"))
        assertTrue(prompt.contains("brief.pdf, logo.png"))
    }

    @Test
    fun jawabanSesuaiFormatTerbaca() {
        val ranges = ClipRanges.parse("Ini daftarnya:\n02:10-03:05 | tanggal tua\n1:02:00-1:03:00 | BU")
        assertEquals(listOf(130_000L..185_000L, 3_720_000L..3_780_000L), ranges)
    }
}
