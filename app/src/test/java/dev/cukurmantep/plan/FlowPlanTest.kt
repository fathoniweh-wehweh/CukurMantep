package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class FlowPlanTest {
    @Test
    fun isiMendapatSisaWaktu() {
        val marks = FlowPlan.make(60_000, 5_000, 10_000, 5_000)
        assertEquals(listOf("Opening", "Briefing", "Isi video", "Penutup"), marks.map { it.name })
        assertEquals(listOf(0L, 5_000L, 15_000L, 55_000L), marks.map { it.start })
        assertEquals(60_000L, marks.last().end)
        assertEquals(marks, FlowPlan.decode(FlowPlan.encode(marks)))
    }

    @Test
    fun geserDanTarikTidakKeluarBatas() {
        val mark = FlowPlan.Mark("a", 2_000, 5_000)
        assertEquals(FlowPlan.Mark("a", 0, 3_000), FlowPlan.drag(mark, 0, -9_000))
        assertEquals(4_000L, FlowPlan.drag(mark, 1, 9_000).start)
        assertEquals(3_000L, FlowPlan.drag(mark, 2, -9_000).end)
    }
}
