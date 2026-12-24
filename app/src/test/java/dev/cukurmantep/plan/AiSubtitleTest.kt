package dev.cukurmantep.plan

import dev.cukurmantep.transcribe.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSubtitleTest {
    private fun ok(answer: String) = AiSubtitle.parse(answer, 600_000, 630_000) as AiSubtitle.Result.Ok
    private fun rejected(answer: String) = AiSubtitle.parse(answer, 600_000, 630_000) is AiSubtitle.Result.Error
    private fun json(vararg rows: Triple<String, String, String>) = rows.joinToString(",", "{\"subtitles\":[", "]}") {
        "{\"start\":\"${it.first}\",\"end\":\"${it.second}\",\"text\":\"${it.third}\"}"
    }

    @Test
    fun perintahMenyebutLinkDanRentangKlip() {
        val prompt = AiSubtitle.prompt("https://youtu.be/x", 600_000, 630_000, emptyList())
        assertTrue("https://youtu.be/x" in prompt && "10:00 sampai 10:30" in prompt)
        assertTrue(rejected(prompt))
    }

    @Test
    fun waktuVideoDipakaiDanTumpangTindihDirapikan() {
        val r = ok(json(Triple("10:00.5", "10:03.0", "satu"), Triple("10:02.0", "10:04.0", "dua"), Triple("11:00.0", "11:02.0", "luar")))
        assertEquals(listOf(Segment(600_500, 602_000, "satu"), Segment(602_000, 604_000, "dua")), r.segments)
    }

    @Test
    fun waktuDariAwalBagianDigeser() {
        assertEquals(listOf(Segment(601_000, 603_000, "halo")), ok(json(Triple("0:01.0", "0:03.0", "halo"))).segments)
    }

    @Test
    fun jawabanTidakBergunaDitolak() {
        for (bad in listOf("", "TIDAK BISA", "maaf saya tidak tahu", json(Triple("20:00", "20:02", "x")))) {
            assertTrue(bad, rejected(bad))
        }
    }
}
