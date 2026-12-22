package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CutListTest {
    @Test
    fun parsesNumberedAndPlainLines() {
        val cuts = CutList.parse("Clip 2 05:00-05:30\n02:10-03:05 | gaji")
        assertEquals(listOf(Cut(130_000, 185_000, "gaji"), Cut(300_000, 330_000)), cuts)
    }

    @Test
    fun formatCanBeReadBack() {
        val cuts = listOf(Cut(130_000, 185_000, "gaji"), Cut(3_700_000, 3_760_000))
        assertEquals("Clip 1 02:10-03:05 | gaji\nClip 2 1:01:40-1:02:40", CutList.format(cuts))
        assertEquals(cuts, CutList.parse(CutList.format(cuts)))
    }

    @Test
    fun rejectsReversedTime() {
        assertNull(CutList.parse("Clip 1 03:00-02:00"))
    }
}
