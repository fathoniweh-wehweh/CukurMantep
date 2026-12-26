package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioCutTest {
    private val total = 60_000L
    /** File 10 detik, sekali putar, mulai di detik ke-5. */
    private val once = AudioPiece(Span(5000, 15_000))

    @Test fun berhentiSaatFileHabis() {
        assertEquals(Span(0, 10_000), AudioCut.shown(AudioPiece(Span()), total, 10_000, false))
        assertEquals(Span(0, total), AudioCut.shown(AudioPiece(Span()), total, 10_000, true))
    }

    @Test fun digeser() {
        assertEquals(Span(25_000, 35_000), AudioCut.edit(once, 0, 20_000, total, 10_000, false).span)
        val end = AudioCut.edit(once, 0, 999_999, total, 10_000, false)
        assertEquals(Span(5000, 15_000), AudioCut.edit(end, 0, 5000 - end.span.start, total, 10_000, false).span)
        assertEquals(Span(8000, Span.OPEN), AudioCut.edit(AudioPiece(Span()), 0, 8000, total, 10_000, true).span)
    }

    @Test fun tepiDitarikDalamBatasFile() {
        assertEquals(AudioPiece(Span(8000, 15_000), 3000), AudioCut.edit(once, 1, 3000, total, 10_000, false))
        assertEquals(AudioPiece(Span(5000, 15_000), 0), AudioCut.edit(once, 1, -4000, total, 10_000, false))
        assertEquals(Span(5000, 9000), AudioCut.edit(once, 2, -6000, total, 10_000, false).span)
        assertEquals(Span(5000, 15_000), AudioCut.edit(once, 2, 9000, total, 10_000, false).span)
    }

    @Test fun dipotongMenyambung() {
        val (a, b) = AudioCut.split(once, 9000, total, 10_000, false)!!
        assertEquals(AudioPiece(Span(5000, 9000), 0), a)
        assertEquals(AudioPiece(Span(9000, 15_000), 4000), b)
        assertNull(AudioCut.split(once, 5100, total, 10_000, false))
        assertNull(AudioCut.split(once, 20_000, total, 10_000, false))
        val (_, c) = AudioCut.split(AudioPiece(Span()), 23_000, total, 10_000, true)!!
        assertEquals(AudioPiece(Span(23_000, Span.OPEN), 3000), c)
    }

    @Test fun potonganEkspor() {
        assertEquals(5000L to listOf(0L to 10_000L), AudioCut.segments(once, 0, total, total, 10_000, false))
        assertEquals(0L to listOf(2000L to 4000L), AudioCut.segments(once, 7000, 9000, total, 10_000, false))
        assertNull(AudioCut.segments(once, 20_000, 30_000, total, 10_000, false))
        assertEquals(
            0L to listOf(8000L to 10_000L, 0L to 10_000L, 0L to 3000L),
            AudioCut.segments(AudioPiece(Span(), 8000), 0, 15_000, total, 10_000, true),
        )
    }
}
