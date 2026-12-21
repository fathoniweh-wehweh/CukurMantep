package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonExtractorTest {

    private fun found(raw: String): List<String> {
        val r = JsonExtractor.extract(raw)
        assertTrue("Seharusnya ditemukan: $r", r is JsonExtractor.Result.Found)
        return (r as JsonExtractor.Result.Found).candidates
    }

    private fun notFound(raw: String): String {
        val r = JsonExtractor.extract(raw)
        assertTrue("Seharusnya tidak ditemukan: $r", r is JsonExtractor.Result.NotFound)
        return (r as JsonExtractor.Result.NotFound).reason
    }

    @Test
    fun jsonMurni() {
        assertEquals(listOf("{\"a\":1}"), found("{\"a\":1}"))
    }

    @Test
    fun denganKalimatPembukaDanBlokKode() {
        val raw = "Tentu, ini Plan-nya:\n```json\n{\"a\": {\"b\": 2}}\n```\nSemoga membantu!"
        assertEquals(listOf("{\"a\": {\"b\": 2}}"), found(raw))
    }

    @Test
    fun kurungDanKutipDiDalamStringDiabaikan() {
        val raw = "{\"text\": \"kurung } dan { dalam teks, kutip \\\" juga\"}"
        assertEquals(listOf(raw), found(raw))
    }

    @Test
    fun kurungDiProsaSebelumJsonTidakMengganggu() {
        val raw = "Catatan {sekilas} dulu. {\"a\":1}"
        assertEquals(listOf("{sekilas}", "{\"a\":1}"), found(raw))
    }

    @Test
    fun duaObjekBerurutan() {
        assertEquals(listOf("{\"a\":1}", "{\"b\":2}"), found("{\"a\":1} lalu {\"b\":2}"))
    }

    @Test
    fun bomDiawalDibuang() {
        assertEquals(listOf("{\"a\":1}"), found("\uFEFF{\"a\":1}"))
    }

    @Test
    fun jawabanTerpotongDilaporkan() {
        val reason = notFound("{\"version\":1,\"clips\":[{\"id\":1,\"start_ms\":0")
        assertTrue("terpotong" in reason)
    }

    @Test
    fun terpotongTidakMencobaObjekDalam() {
        // Objek luar tidak pernah tertutup; objek dalam {"id":1} jangan dianggap hasil.
        notFound("{\"clips\":[{\"id\":1},{\"id\":2")
    }

    @Test
    fun tanpaKurungSamaSekali() {
        assertTrue("tidak ada" in notFound("Maaf, aku tidak bisa membuat Plan."))
    }

    @Test
    fun kosongTidakDitemukan() {
        notFound("")
    }

    @Test
    fun terlaluPanjangDitolak() {
        val reason = notFound("x".repeat(JsonExtractor.MAX_RESPONSE_CHARS + 1))
        assertTrue("terlalu panjang" in reason)
    }
}
