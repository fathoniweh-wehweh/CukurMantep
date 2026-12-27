package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpanTest {
    @Test fun teksBaruDiTrekKosong() {
        assertEquals(Span(5000, 6000) to null, Span.fit(5000, 1000, emptyList(), 60_000))
        assertEquals(Span(5000, Span.OPEN) to null, Span.fit(5000, Span.OPEN, emptyList(), 60_000))
    }

    @Test fun teksBaruTidakMenumpuk() {
        // Jatuh di atas klip lain: menyambung sesudahnya.
        assertEquals(Span(3000, 4000) to null, Span.fit(1000, 1000, listOf(Span(0, 3000)), 60_000))
        // Berhenti di awal klip berikutnya.
        assertEquals(Span(1000, 1500) to null, Span.fit(1000, 1000, listOf(Span(1500, 3000)), 60_000))
        // Klip yang sampai akhir video dipendekkan.
        assertEquals(Span(9000, 10_000) to 0, Span.fit(9000, 1000, listOf(Span(0, Span.OPEN)), 60_000))
        // Dijatuhkan tepat di awalnya: klip lama disisakan 1 detik.
        assertEquals(Span(1000, 2000) to 0, Span.fit(0, 1000, listOf(Span(0, Span.OPEN)), 60_000))
    }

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
