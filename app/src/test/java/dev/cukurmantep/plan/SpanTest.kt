package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpanTest {
    @Test fun baruSatuDetikDiPosisiPutar() {
        assertEquals(Span(5000, 6000), Span.at(5000, 60_000))
        assertEquals(Span(59_000, 60_000), Span.at(60_000, 60_000))
    }

    @Test fun tampilHanyaDalamRentang() {
        val s = Span(5000, 6000)
        assertFalse(s.visible(4000, 60_000))
        assertTrue(s.visible(5500, 60_000))
        assertFalse(s.visible(6000, 60_000))
        assertTrue(Span().visible(60_000, 60_000))
    }

    @Test fun diperpanjangDanDiperpendek() {
        val s = Span(5000, 6000)
        assertEquals(Span(5000, 20_000), s.resizeEnd(14_000, 60_000))
        assertEquals(Span(5000, Span.OPEN), s.resizeEnd(999_999, 60_000))
        assertEquals(Span(5000, 5000 + Span.MIN_MS), s.resizeEnd(-999_999, 60_000))
        assertEquals(Span(2000, 6000), s.resizeStart(-3000, 60_000))
        assertEquals(Span(6000 - Span.MIN_MS, 6000), s.resizeStart(999_999, 60_000))
        assertEquals(Span(0, 30_000), Span().resizeEnd(-30_000, 60_000))
    }

    @Test fun digeserTanpaMengubahLama() {
        assertEquals(Span(8000, 9000), Span(5000, 6000).move(3000, 60_000))
        assertEquals(Span(0, 1000), Span(5000, 6000).move(-999_999, 60_000))
        assertEquals(Span(59_000, 60_000), Span(5000, 6000).move(999_999, 60_000))
        assertEquals(Span(7000, Span.OPEN), Span().move(7000, 60_000))
    }

    @Test fun yangBertabrakanDitumpuk() {
        assertEquals(listOf(0, 1, 0), Span.lanes(listOf(Span(0, 2000), Span(1000, 3000), Span(2000, 3000)), 60_000))
    }
}
