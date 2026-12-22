package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipOptionsTest {
    private fun plan(vararg ranges: Pair<Long, Long>) = Plan(
        1,
        ranges.mapIndexed { i, r -> Clip(i + 1, r.first, r.second, emptyList()) },
    )

    @Test
    fun lebihSedikitDariPerkiraanDiterima() {
        assertEquals(0, ClipOptions().check(plan(0L to 45_000L), 600_000).size)
    }

    @Test
    fun durasiSalahDitolak() {
        assertEquals(2, ClipOptions().check(plan(0L to 10_000L, 20_000L to 90_000L), 600_000).size)
    }

    @Test
    fun terlaluBanyakKlipDitolak() {
        val two = plan(0L to 30_000L, 30_000L to 60_000L)
        assertEquals(1, ClipOptions().check(two, 59_000).size)
    }

    @Test
    fun perkiraanMengikutiDurasi() {
        assertEquals(4..5, ClipOptions(ClipLength.custom(60, 60)).countRange(300_000))
    }

    @Test
    fun batasSendiriKetat() {
        assertEquals(ClipLength(120_000, 120_000), ClipLength.custom(120, 120))
        assertEquals(ClipLength(60_200, 89_800), ClipLength.custom(60, 90))
    }

    @Test
    fun videoPendekMenurunkanBatas() {
        val options = ClipOptions()
        assertEquals(1..1, options.countRange(20_000))
        assertEquals(0, options.check(plan(0L to 20_000L), 20_000).size)
    }
}
