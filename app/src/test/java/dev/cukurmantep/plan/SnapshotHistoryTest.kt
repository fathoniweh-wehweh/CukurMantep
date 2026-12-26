package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SnapshotHistoryTest {
    @Test
    fun urungkanUlangiDanCabangBaru() {
        val h = SnapshotHistory<String>()
        h.reset("a")
        h.record("b")
        h.record("b")
        assertEquals("a", h.undo())
        assertEquals("b", h.redo())
        h.undo()
        h.record("c")
        assertFalse(h.canRedo)
        assertEquals("a", h.undo())
        assertNull(h.undo())
    }
}
