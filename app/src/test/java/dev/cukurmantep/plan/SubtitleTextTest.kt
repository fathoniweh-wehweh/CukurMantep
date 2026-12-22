package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleTextTest {
    private val plan = Plan(
        1,
        listOf(
            Clip(1, 0, 10_000, listOf(Subtitle(0, 2_000, "halo budi"), Subtitle(2_000, 4_000, "apa kabar"))),
            Clip(2, 20_000, 30_000, listOf(Subtitle(20_000, 22_000, "budiman dan Budi"))),
        ),
    )

    private fun ok(text: String) = (SubtitleText.apply(plan, text, 60_000) as SubtitleText.Result.Ok).plan
    private fun rejected(text: String) = SubtitleText.apply(plan, text, 60_000) is SubtitleText.Result.Error

    @Test
    fun tanpaEditSamaPersis() {
        assertEquals(plan, ok(SubtitleText.toText(plan)))
    }

    @Test
    fun editTeksTidakMengubahWaktu() {
        val result = ok(SubtitleText.toText(plan).replace("apa kabar", "apo kabar"))
        assertEquals(Subtitle(2_000, 4_000, "apo kabar"), result.clips[0].subtitles[1])
    }

    @Test
    fun teksKosongMembuangSubtitle() {
        assertEquals(1, ok(SubtitleText.toText(plan).replace("2| apa kabar", "2|")).clips[0].subtitles.size)
    }

    @Test
    fun enterTidakSengajaDigabung() {
        val result = ok(SubtitleText.toText(plan).replace("apa kabar", "apa\nkabar"))
        assertEquals("apa kabar", result.clips[0].subtitles[1].text)
    }

    @Test
    fun barisHilangGandaAtauAsingDitolak() {
        val text = SubtitleText.toText(plan)
        assertTrue(rejected(text.replace("2| apa kabar\n", "")))
        assertTrue(rejected(text.replace("2| apa", "1| apa")))
        assertTrue(rejected(text + "9| x"))
        assertTrue(rejected("tanpa nomor\n$text"))
    }

    @Test
    fun gantiKataUtuhSaja() {
        val (text, count) = SubtitleText.replaceAll(SubtitleText.toText(plan), "budi", "Budhi")
        assertEquals(2, count)
        assertTrue("halo Budhi" in text && "budiman dan Budhi" in text)
    }

    @Test
    fun gantiAngkaTidakMerusakNomorBaris() {
        val (text, count) = SubtitleText.replaceAll(SubtitleText.toText(plan), "1", "satu")
        assertEquals(0, count)
        assertEquals(SubtitleText.toText(plan), text)
    }
}
