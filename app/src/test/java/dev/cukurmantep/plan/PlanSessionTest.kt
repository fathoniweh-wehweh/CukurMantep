package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Logika sesi diuji dengan decoder tiruan (tanpa kotlinx), supaya yang diuji murni alurnya:
 * ekstrak -> decode -> validasi -> terima / koreksi / gagal.
 */
class PlanSessionTest {

    private val duration = 10_000L

    private val goodPlan = Plan(
        version = 1,
        clips = listOf(Clip(1, 1_000, 5_000, listOf(Subtitle(1_000, 3_000, "Halo")))),
        thumbnail = Thumbnail(1, 2_000, "Judul", "bottom", 1280, 720, "jpg"),
    )

    /** Tiruan: "GOOD" -> Plan valid, "LONG" -> klip melebihi durasi, selain itu salah struktur. */
    private val fake: (String) -> DecodeResult = { text ->
        when {
            "GOOD" in text -> DecodeResult.Ok(goodPlan)
            "LONG" in text -> DecodeResult.Ok(
                goodPlan.copy(clips = listOf(goodPlan.clips[0].copy(endMs = 99_000))),
            )
            else -> DecodeResult.Error("Field 'thumbnail' is required")
        }
    }

    private fun session() = PlanSession(duration, fake)

    @Test
    fun jawabanBenarLangsungDiterima() {
        val s = session()
        val o = s.submit("Ini dia:\n```json\n{\"x\":\"GOOD\"}\n```")
        assertTrue(o is PlanSession.Outcome.Accepted)
        assertEquals(goodPlan, (o as PlanSession.Outcome.Accepted).plan)
        assertTrue(s.isFinished)
        assertEquals(0, s.corrections)
    }

    @Test
    fun jawabanKosongTidakDihitung() {
        val s = session()
        assertEquals(PlanSession.Outcome.Empty, s.submit("   \n "))
        assertEquals(0, s.corrections)
        assertFalse(s.isFinished)
    }

    @Test
    fun salahStrukturMenghasilkanKoreksi() {
        val o = session().submit("{\"x\":1}") as PlanSession.Outcome.NeedsCorrection
        assertEquals(1, o.number)
        assertEquals(3, o.max)
        assertTrue(o.errors.single().startsWith("struktur JSON tidak sesuai skema:"))
        assertTrue("Field 'thumbnail' is required" in o.message)
        assertTrue("video_duration_ms = 10000." in o.message)
    }

    @Test
    fun salahAturanValidatorMenghasilkanDaftarError() {
        val o = session().submit("{\"x\":\"LONG\"}") as PlanSession.Outcome.NeedsCorrection
        assertTrue(o.errors.any { "melebihi durasi" in it })
    }

    @Test
    fun tanpaJsonMenghasilkanKoreksi() {
        val o = session().submit("Maaf aku tidak bisa.") as PlanSession.Outcome.NeedsCorrection
        assertTrue("tidak ada objek JSON" in o.errors.single())
    }

    @Test
    fun terpotongMenghasilkanKoreksiTerpotong() {
        val o = session().submit("{\"clips\":[{\"id\":1") as PlanSession.Outcome.NeedsCorrection
        assertTrue("terpotong" in o.errors.single())
    }

    @Test
    fun koreksiLaluBenarDiterima() {
        val s = session()
        assertTrue(s.submit("{\"x\":1}") is PlanSession.Outcome.NeedsCorrection)
        assertTrue(s.submit("{\"x\":\"GOOD\"}") is PlanSession.Outcome.Accepted)
        assertEquals(1, s.corrections)
    }

    @Test
    fun tigaKoreksiLaluGagalPadaJawabanKeempat() {
        val s = session()
        for (n in 1..3) {
            val o = s.submit("{\"x\":$n}") as PlanSession.Outcome.NeedsCorrection
            assertEquals(n, o.number)
        }
        val last = s.submit("{\"x\":4}")
        assertTrue(last is PlanSession.Outcome.Failed)
        assertEquals(3, (last as PlanSession.Outcome.Failed).correctionsUsed)
        assertTrue(s.isFinished)
    }

    @Test
    fun jawabanKeempatYangBenarMasihDiterima() {
        val s = session()
        repeat(3) { s.submit("{\"x\":1}") }
        assertTrue(s.submit("{\"x\":\"GOOD\"}") is PlanSession.Outcome.Accepted)
    }

    @Test(expected = IllegalStateException::class)
    fun sesiSelesaiTidakBisaDipakaiLagi() {
        val s = session()
        s.submit("{\"x\":\"GOOD\"}")
        s.submit("{\"x\":\"GOOD\"}")
    }

    @Test
    fun beberapaObjekDalamSatuJawabanMemakaiYangValid() {
        val o = session().submit("{\"x\":1} dan ini {\"x\":\"GOOD\"}")
        assertTrue(o is PlanSession.Outcome.Accepted)
    }

    @Test
    fun kandidatTerpanjangDilaporkanSebagaiError() {
        val s = PlanSession(duration, { t -> DecodeResult.Error("len=${t.length}") })
        val o = s.submit("{\"a\":1} {\"a\":12345}") as PlanSession.Outcome.NeedsCorrection
        assertTrue("len=11" in o.errors.single())
    }

    @Test
    fun batasKoreksiBisaDiatur() {
        val s = PlanSession(duration, fake, maxCorrections = 1)
        assertTrue(s.submit("{\"x\":1}") is PlanSession.Outcome.NeedsCorrection)
        assertTrue(s.submit("{\"x\":2}") is PlanSession.Outcome.Failed)
    }
}
