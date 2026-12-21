package dev.cukurmantep.transcribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperPromptsTest {

    @Test
    fun bahasaIndonesiaPunyaPrompt() {
        assertEquals(WhisperPrompts.ID, WhisperPrompts.forLanguage("id"))
        assertEquals(WhisperPrompts.ID, WhisperPrompts.forLanguage("ID"))
    }

    @Test
    fun bahasaLainTanpaPrompt() {
        assertEquals("", WhisperPrompts.forLanguage("en"))
        assertEquals("", WhisperPrompts.forLanguage(""))
    }

    @Test
    fun promptHanyaAsciiDanPendek() {
        assertTrue(WhisperPrompts.ID.all { it.code in 32..126 })
        // Batas kasar: prompt dibaca di setiap jendela, jadi harus jauh di bawah ~224 token.
        assertTrue(WhisperPrompts.ID.length < 200)
    }
}
