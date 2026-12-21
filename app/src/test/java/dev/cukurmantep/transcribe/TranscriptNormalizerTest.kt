package dev.cukurmantep.transcribe

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptNormalizerTest {

    private fun normalize(vararg segments: Segment, durationMs: Long = 100_000): List<Segment> =
        TranscriptNormalizer.normalize(Transcript("id", "m", segments.toList()), durationMs).segments

    private fun seg(start: Long, end: Long, text: String) = Segment(start, end, text)

    // --- aturan lama ---

    @Test
    fun diurutkanTrimDanSpasiDirapikan() {
        val r = normalize(seg(5_000, 6_000, "  b   c "), seg(0, 1_000, "a"))
        assertEquals(listOf(seg(0, 1_000, "a"), seg(5_000, 6_000, "b c")), r)
    }

    @Test
    fun teksKosongDibuang() {
        assertEquals(emptyList<Segment>(), normalize(seg(0, 1_000, "   ")))
    }

    @Test
    fun ujungDipotongKeDurasiDanTumpangTindihDihilangkan() {
        val r = normalize(seg(0, 4_000, "a"), seg(3_900, 11_000, "b"), durationMs = 10_000)
        assertEquals(listOf(seg(0, 4_000, "a"), seg(4_000, 10_000, "b")), r)
    }

    @Test
    fun segmenYangDurasinyaNolDibuang() {
        assertEquals(listOf(seg(0, 1_000, "a")), normalize(seg(0, 1_000, "a"), seg(500, 900, "b")))
    }

    // --- anotasi non-ucapan ---

    @Test
    fun anotasiSajaDibuang() {
        val r = normalize(
            seg(0, 1_000, "[Musik]"),
            seg(1_000, 2_000, "(tepuk tangan)"),
            seg(2_000, 3_000, "\u266A \u266A"),
            seg(3_000, 4_000, "*tawa*"),
            seg(4_000, 5_000, "..."),
            seg(5_000, 6_000, "[Musik] (tepuk tangan)"),
        )
        assertEquals(emptyList<Segment>(), r)
    }

    @Test
    fun anotasiYangBersamaUcapanDibiarkanUtuh() {
        val r = normalize(seg(0, 1_000, "[Musik] Halo semuanya [tepuk tangan]"), seg(1_000, 2_000, "Ya (hehe) betul."))
        assertEquals(
            listOf(seg(0, 1_000, "[Musik] Halo semuanya [tepuk tangan]"), seg(1_000, 2_000, "Ya (hehe) betul.")),
            r,
        )
    }

    @Test
    fun angkaDihitungSebagaiUcapan() {
        assertEquals(listOf(seg(0, 1_000, "2024")), normalize(seg(0, 1_000, "2024")))
    }

    // --- kredit subtitle yang dihafal Whisper ---

    @Test
    fun kreditSubtitleDibuang() {
        val r = normalize(
            seg(0, 1_000, "Subtitle by the Amara.org community"),
            seg(1_000, 2_000, "Subtitles by Someone"),
            seg(2_000, 3_000, "Diterjemahkan oleh komunitas"),
            seg(3_000, 4_000, "Terjemahan oleh Budi"),
        )
        assertEquals(emptyList<Segment>(), r)
    }

    @Test
    fun kalimatBiasaYangMemuatKataTerjemahanTidakDibuang() {
        val r = normalize(seg(0, 1_000, "Aku suka terjemahan oleh penerbit itu."))
        assertEquals(listOf(seg(0, 1_000, "Aku suka terjemahan oleh penerbit itu.")), r)
    }

    // --- pengulangan macet ---

    @Test
    fun pengulanganIdentikBerurutanDipotongSampaiDua() {
        val r = normalize(
            seg(0, 1_000, "Terima kasih."),
            seg(1_000, 2_000, "terima kasih"),
            seg(2_000, 3_000, "Terima kasih!"),
            seg(3_000, 4_000, "Terima kasih."),
            seg(4_000, 5_000, "Sampai jumpa."),
        )
        assertEquals(
            listOf(seg(0, 1_000, "Terima kasih."), seg(1_000, 2_000, "terima kasih"), seg(4_000, 5_000, "Sampai jumpa.")),
            r,
        )
    }

    @Test
    fun kalimatSamaYangTidakBerurutanDipertahankan() {
        val r = normalize(seg(0, 1_000, "Ya."), seg(1_000, 2_000, "Betul."), seg(2_000, 3_000, "Ya."), seg(3_000, 4_000, "Betul."))
        assertEquals(4, r.size)
    }

    @Test
    fun segmenYangDibuangTidakMenggeserKursorWaktu() {
        val r = normalize(seg(0, 1_000, "a"), seg(1_000, 9_000, "[Musik]"), seg(1_500, 2_500, "b"))
        assertEquals(listOf(seg(0, 1_000, "a"), seg(1_500, 2_500, "b")), r)
    }
}
