package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackPlaybackTest {
    // Dua bagian dengan celah 1 detik di antaranya; bagian kedua dipercepat dua kali.
    private val parts = listOf(
        EditParts.Part(0, 2000),
        EditParts.Part(4000, 8000, at = 3000, look = EditParts.Look(speed = 200)),
    )
    private val segments = EditParts.segments(parts)

    @Test
    fun rangesMarkGaps() {
        assertEquals(
            listOf(Triple(0, 0L, 2000L), Triple(-1, 0L, 1000L), Triple(0, 4000L, 8000L)),
            TrackPlayback.ranges(parts, segments),
        )
    }

    @Test
    fun timelineFollowsSpeed() {
        assertEquals(500L, TrackPlayback.timeline(parts, segments, 0, 500))
        assertEquals(2500L, TrackPlayback.timeline(parts, segments, 1, 500))
        assertEquals(3500L, TrackPlayback.timeline(parts, segments, 2, 1000))
        assertNull(TrackPlayback.timeline(parts, segments, 3, 0))
    }

    @Test
    fun targetIsInverseOfTimeline() {
        assertEquals(0 to 500L, TrackPlayback.target(parts, segments, 500))
        assertEquals(1 to 500L, TrackPlayback.target(parts, segments, 2500))
        assertEquals(2 to 1000L, TrackPlayback.target(parts, segments, 3500))
        // Lewat ujung: tetap di butir terakhir.
        assertEquals(2, TrackPlayback.target(parts, segments, 99_000)?.first)
        assertNull(TrackPlayback.target(emptyList(), emptyList(), 0))
    }
}
