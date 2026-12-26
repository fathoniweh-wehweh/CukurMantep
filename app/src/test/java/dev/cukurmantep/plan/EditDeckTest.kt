package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditDeckTest {
    @Test
    fun bawaanTerkunci() {
        assertFalse(EditDeck().free)
        assertTrue(EditDeck().adjustable(true).free)
    }

    @Test
    fun tombolMengikutiRuangLayar() {
        assertEquals(EditDeck.BIG, EditDeck.fit(EditDeck.BIG, 800, 3))
        assertEquals(60, EditDeck.fit(EditDeck.BIG, 800, 6))
        assertEquals(EditDeck.MIN, EditDeck.fit(EditDeck.BIG, 200, 6))
    }
}
