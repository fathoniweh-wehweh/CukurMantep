package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TemplateSpanTest {
    @Test fun wholeClipFollowsLength() {
        assertEquals(0L..30_000L, TemplateSpan.resolve(Span(), 30_000))
        assertEquals(0L..90_000L, TemplateSpan.resolve(TemplateSpan.of(0, 60_000, 60_000), 90_000))
    }

    @Test fun startAnchored() {
        val span = TemplateSpan.of(100, 5_000, 60_000)
        assertEquals(0L..5_000L, TemplateSpan.resolve(span, 30_000))
        assertEquals(0L..3_000L, TemplateSpan.resolve(span, 3_000))
    }

    @Test fun endAnchored() {
        val span = TemplateSpan.of(55_000, 60_000, 60_000)
        assertEquals(25_000L..30_000L, TemplateSpan.resolve(span, 30_000))
        assertEquals(0L..3_000L, TemplateSpan.resolve(span, 3_000))
    }

    @Test fun middleMayNotFit() {
        val span = TemplateSpan.of(40_000, 45_000, 60_000)
        assertNull(TemplateSpan.resolve(span, 30_000))
    }
}
