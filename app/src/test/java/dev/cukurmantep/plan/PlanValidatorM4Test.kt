package dev.cukurmantep.plan

import org.junit.Assert.assertTrue
import org.junit.Test

/** Aturan skema yang ditambahkan ke validator pada M4 (id minimal 1, maksimal 500 subtitle per klip). */
class PlanValidatorM4Test {

    private fun plan(clip: Clip) = Plan(
        version = 1,
        clips = listOf(clip),
        thumbnail = Thumbnail(clip.id, clip.startMs, "Judul", "bottom", 1280, 720, "jpg"),
    )

    private fun errors(plan: Plan): List<String> {
        val r = PlanValidator.validate(plan, 100_000)
        assertTrue("Seharusnya ditolak", r is ValidationResult.Rejected)
        return (r as ValidationResult.Rejected).errors
    }

    @Test
    fun idNolDitolak() {
        assertTrue(errors(plan(Clip(0, 0, 1_000, emptyList()))).any { "id harus" in it })
    }

    @Test
    fun idNegatifDitolak() {
        assertTrue(errors(plan(Clip(-3, 0, 1_000, emptyList()))).any { "id harus" in it })
    }

    @Test
    fun subtitleLebihDari500Ditolak() {
        val subs = (0 until 501).map { Subtitle(it * 10L, it * 10L + 5, "x") }
        val clip = Clip(1, 0, 10_000, subs)
        assertTrue(errors(plan(clip)).any { "melebihi 500" in it })
    }

    @Test
    fun subtitleTepat500Diterima() {
        val subs = (0 until 500).map { Subtitle(it * 10L, it * 10L + 5, "x") }
        val clip = Clip(1, 0, 10_000, subs)
        assertTrue(PlanValidator.validate(plan(clip), 100_000) == ValidationResult.Ok)
    }
}
