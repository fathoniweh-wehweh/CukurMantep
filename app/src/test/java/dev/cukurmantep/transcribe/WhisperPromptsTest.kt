package dev.cukurmantep.transcribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun promptDasarHanyaAsciiDanPendek() {
        assertTrue(WhisperPrompts.ID.all { it.code in 32..126 })
        // Batas kasar: prompt dibaca di setiap jendela, jadi harus jauh di bawah ~224 token.
        assertTrue(WhisperPrompts.ID.length < 200)
    }

    // --- glosarium ---

    @Test
    fun glosariumDitambahkanKePromptIndonesia() {
        val p = WhisperPrompts.forLanguage("id", listOf("Budi Santoso", "Cukur Mantep"))
        assertEquals(WhisperPrompts.ID + " Nama dan istilah: Budi Santoso, Cukur Mantep.", p)
    }

    @Test
    fun glosariumDiabaikanUntukBahasaLain() {
        assertEquals("", WhisperPrompts.forLanguage("en", listOf("Budi")))
    }

    @Test
    fun glosariumKosongAtauHanyaSimbolTidakMengubahPrompt() {
        assertEquals(WhisperPrompts.ID, WhisperPrompts.forLanguage("id", emptyList()))
        assertEquals(WhisperPrompts.ID, WhisperPrompts.forLanguage("id", listOf("", "   ", "!!!", "\uD83D\uDE00")))
    }

    @Test
    fun istilahDuplikatDihapus() {
        val p = WhisperPrompts.forLanguage("id", listOf("Budi", "Budi", "Ani"))
        assertEquals(WhisperPrompts.ID + " Nama dan istilah: Budi, Ani.", p)
    }

    @Test
    fun sanitizeMembuangEmojiDanSimbolTapiMempertahankanHurufNonAscii() {
        assertEquals("Kak Rina", WhisperPrompts.sanitizeTerm("Kak \uD83D\uDE00 Rina!"))
        assertEquals("Zo\u00EB", WhisperPrompts.sanitizeTerm("Zo\u00EB"))
        assertEquals("Mas Budi-san", WhisperPrompts.sanitizeTerm("  Mas   Budi-san  "))
    }

    @Test
    fun glosariumPanjangDipotongDariBelakangDanPromptTetapDiBatas() {
        val terms = List(20) { "Istilah$it-abcdef" }
        val p = WhisperPrompts.forLanguage("id", terms)

        assertTrue(p.length <= WhisperPrompts.MAX_PROMPT_CHARS)
        assertTrue(p.contains(terms.first()))
        assertFalse(p.contains(terms.last()))
    }

    @Test
    fun istilahTunggalYangTerlaluPanjangDilewati() {
        val p = WhisperPrompts.forLanguage("id", listOf("a".repeat(WhisperPrompts.MAX_GLOSSARY_CHARS + 1)))
        assertEquals(WhisperPrompts.ID, p)
    }

    @Test
    fun parseGlosariumMemecahKomaTitikKomaDanBarisBaru() {
        assertEquals(
            listOf("Budi", "Ani", "Cukur Mantep"),
            WhisperPrompts.parseGlossary("Budi, Ani;\nCukur Mantep ,,"),
        )
        assertEquals(emptyList<String>(), WhisperPrompts.parseGlossary("  \n , ; "))
    }
}
