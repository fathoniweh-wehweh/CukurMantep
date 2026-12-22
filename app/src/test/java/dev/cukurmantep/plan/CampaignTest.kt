package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CampaignTest {
    private val campaign = Campaign(
        "Nonton Full di YouTube Paraswara", "Nonton episode full!",
        listOf("#ParaWarga", "Paraswara"), listOf("@weareparaswara"),
        listOf("Views organik"), "", 15, 0,
    )
    private fun plan(endMs: Long, k: Campaign? = campaign) =
        Plan(2, listOf(Clip(1, 0, endMs, emptyList(), "Kiki curhat")), k)

    @Test
    fun captionBerisiTagDanHashtag() {
        assertEquals("Nonton episode full!\n\n@weareparaswara\n\n#ParaWarga #Paraswara", CaptionText.post(campaign))
        assertTrue("[ ] Views organik" in CaptionText.file(plan(20_000)))
        assertEquals("", CaptionText.file(plan(20_000, null)))
    }

    @Test
    fun durasiKampanyeMenggantikanPilihanLayar() {
        val options = ClipOptions(ClipLength.MEDIUM)
        assertTrue(options.check(plan(20_000), 600_000).isEmpty())
        assertTrue(options.check(plan(10_000), 600_000).isNotEmpty())
        assertTrue(options.check(plan(20_000, null), 600_000).isNotEmpty())
        assertTrue(options.check(plan(120_000, campaign.copy(minSeconds = 90)), 600_000).isEmpty())
    }

    @Test
    fun campaignTidakValidDitolak() {
        val bad = plan(20_000, campaign.copy(persistentText = "a".repeat(81)))
        assertTrue(PlanValidator.validate(bad, 60_000) is ValidationResult.Rejected)
    }
}
