package dev.cukurmantep.plan

import dev.cukurmantep.plan.EditParts.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TracksTest {
    private val frame = TrackMove.Frame(16f / 9, 16f / 9, false)
    private val two = listOf(Tracks.Track(1, listOf(Part(0, 4000))), Tracks.Track(2, listOf(Part(0, 4000))))

    @Test fun belahBerlakuSamaDiSemuaTrek() {
        for (id in listOf(1, 2)) {
            val next = Tracks.edit(two, id) { EditParts.split(it, 2000) }!!
            assertEquals(listOf(Part(0, 2000), Part(2000, 4000)), next.first { it.id == id }.parts)
        }
    }

    @Test fun trekBaruBernomorBerikutnya() {
        val next = Tracks.add(two)
        assertEquals("Video 3", Tracks.name(next, 3))
        assertEquals(two, Tracks.remove(next, 3))
    }

    @Test fun pindahKlipKeTrekKosong() {
        val tracks = listOf(Tracks.Track(1, listOf(Part(0, 4000))), Tracks.Track(2))
        val next = Tracks.move(tracks, 1, 0, 2, 0)!!
        assertEquals(emptyList<Part>(), next[0].parts)
        assertEquals(listOf(Part(0, 4000)), next[1].parts)
        assertNull(Tracks.move(tracks, 1, 0, 9, 0))
    }

    @Test fun simpanDanBacaLagi() {
        val tracks = two + Tracks.Track(3)
        assertEquals(tracks, Tracks.parse(Tracks.format(tracks)))
    }

    @Test fun trekBelakangMengisiDasarBergantian() {
        val pieces = Tracks.arrange(listOf(Tracks.Shown(0, 0, 4000), Tracks.Shown(1, 2000, 6000)))
        assertEquals(
            listOf(
                Tracks.Piece(0, 0, 4000, true),
                Tracks.Piece(1, 2000, 4000, false),
                Tracks.Piece(1, 4000, 6000, true),
            ),
            pieces,
        )
    }

    @Test fun klipKecilTidakJadiDasar() {
        val pieces = Tracks.arrange(listOf(Tracks.Shown(1, 0, 1000, canBase = false)))
        assertEquals(listOf(Tracks.Piece(0, 0, 1000, false)), pieces)
    }

    @Test fun klipLamaYangBertumpukDapatTrekSendiri() {
        val clip = TrackMove.toClip(Part(0, 4000), frame)
        val old = listOf(1000L, 2000L).map { Tracks.Old(10, it, clip, frame, 1, 10_000) }
        val tracks = Tracks.fromOld(listOf(Part(0, 4000)), old)
        assertEquals(3, tracks.size)
        assertEquals(1000L, EditParts.offset(tracks[1].parts, 0))
        assertEquals(2000L, EditParts.offset(tracks[2].parts, 0))
    }
}
