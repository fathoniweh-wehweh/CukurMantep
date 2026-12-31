package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackLengthTest {
    private fun piece(start: Long, end: Long = Span.OPEN, offset: Long = 0) = AudioPiece(Span(start, end), offset)

    @Test fun ujungKlipMenentukanPanjang() {
        assertEquals(9_000L, TrackLength.end(piece(2_000, 9_000), 0, true))
        // Sekali putar berhenti saat filenya habis.
        assertEquals(5_000L, TrackLength.end(piece(2_000, 9_000), 3_000, false))
        assertEquals(4_000L, TrackLength.end(piece(2_000, offset = 1_000), 3_000, false))
        // "Sampai akhir" tidak memanjangkan video sepanjang filenya bila diulang.
        assertEquals(3_000L, TrackLength.end(piece(2_000), 60_000, true))
    }

    @Test fun klipBisaDigeserDanDitarikMelewatiUjung() {
        val moved = TrackLength.edit(piece(1_000, 2_000), 0, 20_000, 10_000, 10_000, 0, true)
        assertEquals(Span(21_000, 22_000), moved.span)
        val longer = TrackLength.edit(piece(1_000, 2_000), 2, 15_000, 10_000, 10_000, 0, true)
        assertEquals(Span(1_000, 17_000), longer.span)
    }

    @Test fun dilepasDekatUjungVideoJadiSampaiAkhir() {
        val near = TrackLength.edit(piece(1_000, 2_000), 2, 7_900, 10_000, 10_000, 0, true)
        assertEquals(Span(1_000, Span.OPEN), near.span)
        // Trek lain lebih panjang dari Video 1: tidak menempel otomatis.
        val fixed = TrackLength.edit(piece(1_000, 2_000), 2, 7_900, 20_000, 10_000, 0, true)
        assertEquals(Span(1_000, 9_900), fixed.span)
    }

    @Test fun sisaSesudahVideoSatuDiisiHitam() {
        val parts = listOf(EditParts.Part(0, 1_000))
        assertEquals(
            listOf(EditParts.Segment(0, 0, 1_000), EditParts.Segment(-1, 1_000, 2_000)),
            EditParts.segments(parts, 3_000),
        )
        assertEquals(listOf(EditParts.Segment(-1, 0, 3_000)), EditParts.segments(emptyList(), 3_000))
        assertEquals(emptyList<EditParts.Part>(), EditParts.parse(EditParts.format(emptyList())))
    }
}
