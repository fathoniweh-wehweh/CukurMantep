package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class PlanCarryTest {
    private fun clip(id: Int, start: Long, end: Long, context: String = "") =
        Clip(id, start, end, emptyList(), context)

    @Test fun editKlipLamaDipertahankan() {
        val old = Plan(2, listOf(clip(1, 60_000, 90_000, "hasil edit")))
        val fresh = Plan(2, listOf(clip(1, 0, 30_000), clip(2, 60_000, 90_000, "asli")))
        val merged = PlanCarry.merge(fresh, old)
        assertEquals(listOf("", "hasil edit"), merged.clips.map { it.contextText })
        assertEquals(listOf(1, 2), merged.clips.map { it.id })
    }
}
