package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipOptionsTest {
    private fun plan(vararg ranges: Pair<Long, Long>) = Plan(
        1,
        ranges.mapIndexed { i, r -> Clip(i + 1, r.first, r.second, emptyList()) },
        Thumbnail(1, ranges[0].first, "judul", "bottom", 1280, 720, "jpg"),
    )

    @Test
    fun sesuaiPilihanDiterima() {
        assertEquals(0, ClipOptions(count = 1).check(plan(0L to 45_000L), 600_000).size)
    }

    @Test
    fun durasiDanJumlahSalahDitolak() {
        assertEquals(3, ClipOptions(count = 1).check(plan(0L to 10_000L, 20_000L to 90_000L), 600_000).size)
    }

    @Test
    fun otomatisMengikutiDurasi() {
        assertEquals(4..5, ClipOptions(ClipLength.custom(60, 60)).countRange(300_000))
    }

    @Test
    fun batasSendiriKetat() {
        assertEquals(ClipLength(120_000, 120_000), ClipLength.custom(120, 120))
        assertEquals(ClipLength(60_200, 89_800), ClipLength.custom(60, 90))
    }

    @Test
    fun videoPendekMenurunkanBatas() {
        val options = ClipOptions(ClipLength.MEDIUM, 5)
        assertEquals(1..1, options.countRange(20_000))
        assertEquals(0, options.check(plan(0L to 20_000L), 20_000).size)
    }
}
