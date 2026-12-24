package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFixTest {
    private val plan = Plan(
        2,
        listOf(Clip(3, 600_000, 630_000, listOf(Subtitle(600_000, 602_000, "halo budy"), Subtitle(602_000, 604_000, "apa kabr")))),
    )
    private val editor = SubtitleText.toText(plan)

    private fun ok(answer: String) = SubtitleFix.apply(editor, answer) as SubtitleFix.Result.Ok
    private fun rejected(answer: String) = SubtitleFix.apply(editor, answer) is SubtitleFix.Result.Error

    @Test
    fun perintahHanyaBerisiKlipIni() {
        val prompt = SubtitleFix.prompt(editor, listOf("Budi"), false)!!
        assertTrue(prompt.startsWith(SubtitleFix.PROMPT_HEAD))
        assertTrue("1| halo budy\n2| apa kabr\n" in prompt)
        assertTrue("Budi" in prompt)
        // Tidak ada waktu, skema, atau permintaan memilih momen.
        for (word in listOf("600000", "10:00", "video_duration_ms", "JSON")) assertTrue(word, word !in prompt)
    }

    @Test
    fun jawabanMengubahTeksTanpaMengubahWaktu() {
        val result = ok("Berikut hasilnya:\n```\nK| Budi menyapa\n1| halo Budi\n**2|** apa kabar\n```")
        assertEquals(2, result.changed)
        val applied = (SubtitleText.apply(plan, result.text, 700_000) as SubtitleText.Result.Ok).plan
        assertEquals("Budi menyapa", applied.clips[0].contextText)
        assertEquals(
            listOf(Subtitle(600_000, 602_000, "halo Budi"), Subtitle(602_000, 604_000, "apa kabar")),
            applied.clips[0].subtitles,
        )
    }

    @Test
    fun jawabanTidakCocokDitolak() {
        assertTrue(rejected(""))
        assertTrue(rejected("1| halo Budi"))
        assertTrue(rejected("1| a\n2| b\n3| c"))
        assertTrue(rejected("1| a\n1| b\n2| c"))
        assertTrue(rejected(SubtitleFix.prompt(editor, emptyList(), false)!!))
    }

    @Test
    fun barisYangDikosongkanTidakDikirim() {
        val edited = editor.replace("| apa kabr", "|")
        assertTrue("2|" !in SubtitleFix.prompt(edited, emptyList(), false)!!)
        assertTrue(SubtitleFix.apply(edited, "1| halo Budi") is SubtitleFix.Result.Ok)
    }

    @Test
    fun perintahJsonMembawaWaktuKlipIni() {
        val prompt = SubtitleFix.jsonPrompt(editor, emptyList())!!
        assertTrue("{\"no\":1,\"start\":\"10:00.0\",\"end\":\"10:02.0\",\"text\":\"halo budy\"}" in prompt)
        assertTrue(rejected(prompt))
    }

    @Test
    fun jawabanJsonHanyaMengambilTeks() {
        // Waktu yang diubah AI diabaikan.
        val result = ok(
            "```json\n{\"context_text\":\"Budi menyapa\",\"subtitles\":[" +
                "{\"no\":1,\"start\":\"0:00\",\"text\":\"halo Budi\"},{\"no\":2,\"text\":\"apa kabar\"}]}\n```",
        )
        val applied = (SubtitleText.apply(plan, result.text, 700_000) as SubtitleText.Result.Ok).plan
        assertEquals("Budi menyapa", applied.clips[0].contextText)
        assertEquals(
            listOf(Subtitle(600_000, 602_000, "halo Budi"), Subtitle(602_000, 604_000, "apa kabar")),
            applied.clips[0].subtitles,
        )
        assertTrue(rejected("{\"subtitles\":[{\"no\":1,\"text\":\"halo\"}]}"))
    }

    @Test
    fun tanpaTeksTidakAdaPerintah() {
        assertNull(SubtitleFix.prompt("K| judul", emptyList(), false))
    }
}
