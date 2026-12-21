package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class JsonTextTest {

    @Test
    fun quoteMelakukanEscape() {
        assertEquals("\"a\\\"b\\\\c\\nd\\te\\r\"", JsonText.quote("a\"b\\c\nd\te\r"))
        assertEquals("\"\\u0001\"", JsonText.quote("\u0001"))
    }

    @Test
    fun quoteMembiarkanHurufNonAscii() {
        assertEquals("\"Café ñ 日本\"", JsonText.quote("Café ñ 日本"))
    }

    @Test
    fun compactBuangSpasiDiLuarStringSaja() {
        val src = "{\n  \"a\": \"x  y\",\n  \"b\": [1, 2]\n}"
        assertEquals("{\"a\":\"x  y\",\"b\":[1,2]}", JsonText.compact(src))
    }

    @Test
    fun compactMenanganiKutipTerescape() {
        val src = "{ \"a\" : \"he said \\\"hi  there\\\"\" }"
        assertEquals("{\"a\":\"he said \\\"hi  there\\\"\"}", JsonText.compact(src))
    }
}
