package dev.cukurmantep.plan

import dev.cukurmantep.plan.Tracks.Placed
import dev.cukurmantep.plan.Tracks.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class TracksTest {
    private fun part(start: Long, end: Long, at: Long = -1, id: Int = 0) =
        EditParts.Part(start, end, at = at, id = id)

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
    fun sliceFollowsClipSpeed() {
        val fast = EditParts.Part(0, 4000, EditParts.Look(speed = 200), transition = 1)
        val cut = Tracks.slice(fast, 500, 1500)!!
        assertEquals(1000L to 3000L, cut.startMs to cut.endMs)
        assertEquals(0, cut.transition)
    }
}
