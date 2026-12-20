package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanValidatorTest {

    private val durationMs = 10_000L

    private fun validPlan() = Plan(
        version = 1,
        clips = listOf(
            Clip(
                id = 1,
                startMs = 1_000,
                endMs = 5_000,
                subtitles = listOf(Subtitle(1_000, 3_000, "Halo")),
            ),
            Clip(id = 2, startMs = 6_000, endMs = 9_000, subtitles = emptyList()),
        ),
        thumbnail = Thumbnail(
            clipId = 1,
            atMs = 2_000,
            title = "Judul",
            titlePosition = "bottom",
            width = 1280,
            height = 720,
            format = "jpg",
        ),
    )

    private fun errorsOf(plan: Plan): List<String> {
        val result = PlanValidator.validate(plan, durationMs)
        assertTrue("Seharusnya ditolak", result is ValidationResult.Rejected)
        return (result as ValidationResult.Rejected).errors
    }

    @Test
    fun planValidDiterima() {
        assertEquals(ValidationResult.Ok, PlanValidator.validate(validPlan(), durationMs))
    }

    @Test
    fun klipMelebihiDurasiDitolak() {
        val plan = validPlan()
        val bad = plan.copy(clips = listOf(plan.clips[0].copy(endMs = 20_000), plan.clips[1]))
        assertTrue(errorsOf(bad).any { "melebihi durasi" in it })
    }

    @Test
    fun klipTumpangTindihDitolak() {
        val plan = validPlan()
        val bad = plan.copy(clips = listOf(plan.clips[0], plan.clips[1].copy(startMs = 4_000)))
        assertTrue(errorsOf(bad).any { "tumpang tindih" in it })
    }

    @Test
    fun subtitleDiLuarKlipDitolak() {
        val plan = validPlan()
        val bad = plan.copy(
            clips = listOf(
                plan.clips[0].copy(subtitles = listOf(Subtitle(500, 3_000, "Halo"))),
                plan.clips[1],
            ),
        )
        assertTrue(errorsOf(bad).any { "di luar rentang klip" in it })
    }

    @Test
    fun thumbnailDiLuarKlipDitolak() {
        val plan = validPlan()
        val bad = plan.copy(thumbnail = plan.thumbnail.copy(atMs = 5_500))
        assertTrue(errorsOf(bad).any { "di luar klip" in it })
    }

    @Test
    fun posisiJudulTidakDikenalDitolak() {
        val plan = validPlan()
        val bad = plan.copy(thumbnail = plan.thumbnail.copy(titlePosition = "kiri"))
        assertTrue(errorsOf(bad).any { "title_position" in it })
    }
}
