package dev.cukurmantep.plan

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uji parsing nyata (kotlinx.serialization): contoh di repo harus lolos, pelanggaran kontrak harus ditolak. */
class PlanJsonTest {

    private val example = File("../examples/plan.example.json").readText()

    private fun error(text: String): String {
        val r = PlanJson.decode(text)
        assertTrue("Seharusnya error: $r", r is DecodeResult.Error)
        return (r as DecodeResult.Error).message
    }

    @Test
    fun contohDiRepoDiterimaParserDanValidator() {
        val r = PlanJson.decode(example)
        assertTrue(r is DecodeResult.Ok)
        val plan = (r as DecodeResult.Ok).plan
        assertEquals(2, plan.clips.size)
        assertEquals(ValidationResult.Ok, PlanValidator.validate(plan, 200_000))
    }

    @Test
    fun encodeLaluDecodeMenghasilkanPlanSama() {
        val plan = (PlanJson.decode(example) as DecodeResult.Ok).plan
        val again = (PlanJson.decode(PlanJson.encode(plan)) as DecodeResult.Ok).plan
        assertEquals(plan, again)
    }

    @Test
    fun fieldWajibHilangDitolak() {
        assertTrue(error(example.replace("\"version\"", "\"versi\"")).isNotBlank())
    }

    @Test
    fun thumbnailDariJawabanLamaDiabaikan() {
        val old = example.trim().dropLast(1) + ",\"thumbnail\":{\"clip_id\":\"1\"}}"
        assertTrue(PlanJson.decode(old) is DecodeResult.Ok)
    }

    @Test
    fun fieldTambahanDitolak() {
        val withExtra = example.replaceFirst("\"version\": 2,", "\"version\": 2, \"catatan\": \"hai\",")
        assertTrue(error(withExtra).isNotBlank())
    }

    @Test
    fun angkaDalamKutipDitolak() {
        assertTrue(error(example.replaceFirst("\"start_ms\": 12400", "\"start_ms\": \"12400\"")).isNotBlank())
    }

    @Test
    fun angkaDesimalUntukMilidetikDitolak() {
        assertTrue(error(example.replaceFirst("\"start_ms\": 12400", "\"start_ms\": 12400.5")).isNotBlank())
    }

    @Test
    fun pesanErrorSatuBarisDanTidakPanjang() {
        val msg = error("{\"version\":1}")
        assertTrue('\n' !in msg)
        assertTrue(msg.length <= 240)
    }

    @Test
    fun sesiNyataMenerimaJawabanBerhiasanDanMenolakYangSalah() {
        val s = PlanSession(200_000)
        val wrapped = "Berikut Plan-nya:\n```json\n$example\n```\nSemoga membantu."
        assertTrue(s.submit(wrapped) is PlanSession.Outcome.Accepted)

        val bad = PlanSession(200_000)
        val tooLong = example.replace("\"end_ms\": 47900", "\"end_ms\": 900000")
        val o = bad.submit(tooLong) as PlanSession.Outcome.NeedsCorrection
        assertTrue(o.errors.any { "melebihi durasi" in it })
    }
}
