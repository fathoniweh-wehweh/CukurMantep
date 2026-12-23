package dev.cukurmantep.plan

import dev.cukurmantep.transcribe.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptMergeTest {
    @Test fun `teks klip lain tetap, teks klip yang diulang diganti`() {
        val old = listOf(Segment(1_000, 2_000, "lama 1"), Segment(61_000, 62_000, "klip 2"))
        val new = listOf(Segment(1_000, 2_000, "baru 1"), Segment(31_000, 32_000, "jeda"))
        val out = TranscriptMerge.segments(old, new, listOf(0L..30_000L))
        assertEquals(listOf("baru 1", "klip 2"), out.map { it.text })
    }

    @Test fun `rentang yang bersambung digabung`() {
        val out = TranscriptMerge.ranges(listOf(listOf(0L, 30_000L)), listOf(30_000L..56_000L), 56_000L)
        assertTrue(TranscriptMerge.covered(out, 0L, 56_000L))
    }
}
