package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrefsCodecTest {
    @Test
    fun semuaTipeKembaliUtuh() {
        val values = mapOf<String, Any>(
            "s" to "baris 1\nbaris \"2\"", "i" to 7, "l" to 8L, "f" to 0.15f, "b" to true, "a" to setOf("x", "y"),
        )
        assertEquals(values, PrefsCodec.decode(PrefsCodec.encode(values)))
    }

    @Test
    fun teksRusakDitolak() {
        assertNull(PrefsCodec.decode("{\"a\":"))
    }
}
