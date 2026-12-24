package dev.cukurmantep.plan

import dev.cukurmantep.plan.EditParts.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditPartsTest {

    private val whole = listOf(Part(0, 10_000))

    @Test
    fun belahHapusLaluPosisiGarisWaktu() {
        val three = EditParts.split(EditParts.split(whole, 3_000)!!, 6_000)!!
        assertEquals(listOf(Part(0, 3_000), Part(3_000, 6_000), Part(6_000, 10_000)), three)
        val two = EditParts.delete(three, 1)!!
        assertEquals(7_000, EditParts.total(two))
        assertEquals(1, EditParts.indexAt(two, 3_000))
        // Belah memakai posisi garis waktu, bukan posisi video sumber.
        assertEquals(Part(6_000, 7_000), EditParts.split(two, 4_000)!![1])
    }

    @Test
    fun tidakMembelahDiTepiDanTidakMenghapusBagianTerakhir() {
        assertNull(EditParts.split(whole, 100))
        assertNull(EditParts.delete(whole, 0))
    }

    @Test
    fun gabungHanyaBagianYangBersambung() {
        val two = EditParts.split(whole, 5_000)!!
        assertEquals(whole, EditParts.merge(two, 0))
        assertNull(EditParts.merge(listOf(Part(0, 1_000), Part(2_000, 3_000)), 0))
    }

    @Test
    fun undoRedoDanSimpanan() {
        val h = EditParts.History(whole)
        h.change(EditParts.split(h.parts, 5_000)!!)
        val two = h.parts
        h.undo()
        assertEquals(whole, h.parts)
        h.redo()
        assertEquals(two, h.parts)
        assertEquals(two, EditParts.parse(EditParts.format(two)))
        assertEquals(emptyList<Part>(), EditParts.parse("rusak"))
    }
}
