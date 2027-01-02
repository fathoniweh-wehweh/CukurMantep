package dev.cukurmantep.plan

import dev.cukurmantep.plan.Tracks.Placed
import dev.cukurmantep.plan.Tracks.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class TracksTest {
    private fun part(start: Long, end: Long, at: Long = -1, id: Int = 0) =
        EditParts.Part(start, end, at = at, id = id)

    @Test
    fun stackMovesLaterPicksAboveTheFirstAndKeepsTheGap() {
        val tracks = listOf(Track(2, listOf(part(0, 5000), part(0, 3000), part(0, 2000))))
        val expected = listOf(
            Track(2, listOf(part(0, 5000), part(0, 2000, at = 8000))),
            Track(-1, listOf(part(0, 3000))),
        )
        assertEquals(expected, Tracks.stack(tracks, 2, listOf(0, 1), 3))
        assertEquals(null, Tracks.stack(tracks, 2, listOf(0, 1), 1))
    }

    @Test
    fun formatThenParseKeepsEveryTrackAndClipId() {
        val tracks = listOf(
            Track(2, listOf(part(0, 5000))),
            Track(10, listOf(part(1000, 3000, id = 10), part(0, 1000, at = 4000, id = 11))),
            Track(3),
        )
        assertEquals(tracks, Tracks.parse(Tracks.format(tracks)))
    }

    @Test
    fun settleMovesOverlappingClipToNewTrackWithoutShiftingTime() {
        val main = Track(2, listOf(part(0, 5000)))
        val items = listOf(
            Placed(10, 1000, part(0, 2000, id = 10)),
            Placed(10, 2000, part(0, 2000, id = 11)),
        )
        val result = Tracks.settle(listOf(main), 2, items) { 99 }
        assertEquals(listOf(2, 10, 99), result.map { it.id })
        assertEquals(main, result[0])
        assertEquals(listOf(1000L, 2000L), Tracks.placed(result.drop(1)).map { it.start })
    }

    @Test
    fun settleKeepsTouchingClipsTogetherAndDropsEmptyTracks() {
        val old = listOf(Track(10, listOf(part(0, 1000, id = 10))), Track(11, listOf(part(0, 1000, id = 11))))
        val items = listOf(Placed(10, 1999, part(0, 1000, id = 12)), Placed(10, 0, part(0, 2000, id = 10)))
        val result = Tracks.settle(old, 2, items) { 99 }
        assertEquals(listOf(10), result.map { it.id })
        assertEquals(listOf(10, 12), result[0].parts.map { it.id })
        assertEquals(3000L, EditParts.total(result[0].parts))
    }

    @Test
    fun renderTreatsEveryTrackAlike() {
        val tracks = listOf(
            Track(2, listOf(part(0, 2000))),
            Track(10, listOf(part(5000, 8000, at = 1000, id = 10))),
        )
        val result = Tracks.render(tracks) { true }
        // Sesudah Video 1 habis, trek atas melanjutkan sebagai gambar dasar dari titik yang sama.
        assertEquals(listOf(2, 10), result.baseTracks)
        assertEquals(6000L to 8000L, result.base[1].startMs to result.base[1].endMs)
        assertEquals(4000L, EditParts.total(result.base))
        assertEquals(listOf(Placed(10, 1000, part(5000, 6000, at = 1000, id = 10))), result.above)
    }

    @Test
    fun renderLeavesGapBlackAndKeepsUnfitClipOnTop() {
        val tracks = listOf(Track(2), Track(10, listOf(part(0, 1000, at = 500, id = 10))))
        val result = Tracks.render(tracks) { false }
        assertEquals(emptyList<EditParts.Part>(), result.base)
        assertEquals(500L, result.above.single().start)
    }

    @Test
    fun windowCutsEveryTrackAlike() {
        val tracks = listOf(
            Track(2, listOf(part(0, 4000), part(0, 4000))),
            Track(1002, listOf(part(1000, 9000, at = 2000))),
            Track(1012, listOf(part(0, 1000))),
        )
        val result = Tracks.window(tracks, 3000, 6000)
        assertEquals(listOf(2, 1002, 1012), result.map { it.id })
        assertEquals(listOf(part(3000, 4000, at = 0), part(0, 2000, at = 1000)), result[0].parts)
        assertEquals(listOf(part(2000, 5000, at = 0)), result[1].parts)
        assertEquals(emptyList<EditParts.Part>(), result[2].parts)
    }

    @Test
    fun windowOverEverythingKeepsClipTimes() {
        val tracks = listOf(Track(2, listOf(part(0, 2000))), Track(1002, listOf(part(0, 1000, at = 3000))))
        val result = Tracks.window(tracks, 0, 4000)
        assertEquals(listOf(0L, 3000L), Tracks.placed(result).map { it.start })
    }

    @Test
    fun newerTrackStaysInFrontAndLowerGapLetsItBecomeBase() {
        val tracks = listOf(
            Track(2, listOf(part(0, 2000), part(0, 2000, at = 4000))),
            Track(1002, listOf(part(0, 6000))),
        )
        val result = Tracks.render(tracks) { true }
        assertEquals(listOf(2, 1002, 2), result.baseTracks)
        assertEquals(listOf(0L, 4000L), result.above.map { it.start })
        assertEquals(6000L, EditParts.total(result.base))
    }

    @Test
    fun originGivesTransitionOnlyAtClipEdges() {
        val parts = listOf(part(0, 2000), part(0, 3000).copy(transition = 1), part(0, 1000).copy(transition = 2))
        assertEquals(Tracks.Origin(2000, parts[1], 1, 2), Tracks.origin(parts, 2000, 3000))
        assertEquals(Tracks.Origin(2000, parts[1], 0, 0), Tracks.origin(parts, 3000, 1000))
        assertEquals(Tracks.Origin(0, parts[0], 0, 1), Tracks.origin(parts, 0, 2000))
    }

    @Test
    fun sliceFollowsClipSpeed() {
        val fast = EditParts.Part(0, 4000, EditParts.Look(speed = 200), transition = 1)
        val cut = Tracks.slice(fast, 500, 1500)!!
        assertEquals(1000L to 3000L, cut.startMs to cut.endMs)
        assertEquals(0, cut.transition)
    }
}
