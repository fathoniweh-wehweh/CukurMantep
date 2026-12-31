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
        // Bagian yang dihapus meninggalkan celah, jadi durasinya tetap.
        assertEquals(10_000, EditParts.total(two))
        assertEquals(1, EditParts.indexAt(two, 3_000))
        // Belah memakai posisi garis waktu, bukan posisi video sumber.
        assertEquals(7_000, EditParts.split(two, 7_000)!![1].endMs)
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

    @Test
    fun kecepatanMengubahLamaDanTitikBelah() {
        val fast = listOf(EditParts.Part(0, 10_000, EditParts.Look(speed = 200)))
        assertEquals(5000L, EditParts.total(fast))
        val cut = EditParts.split(fast, 2000)!!
        assertEquals(4000L, cut[0].endMs)
        assertEquals(200, cut[1].look.speed)
    }

    @Test
    fun pangkasDuplikatDanGeser() {
        val parts = listOf(EditParts.Part(0, 10_000))
        assertEquals(3000L, EditParts.trimStart(parts, 3000)!![0].startMs)
        assertEquals(3000L, EditParts.trimEnd(parts, 3000)!![0].endMs)
        assertEquals(2, EditParts.duplicate(parts, 0)!!.size)
        val two = EditParts.split(parts, 4000)!!
        assertEquals(4000L, EditParts.move(two, 1, -1)!![0].startMs)
        assertEquals(null, EditParts.move(two, 0, -1))
    }

    @Test
    fun pengaturanTersimpanUtuh() {
        val parts = listOf(
            EditParts.Part(0, 1000),
            EditParts.Part(1000, 2000, EditParts.Look(50, 60, 90, true, -10, 15, -100)),
        )
        assertEquals(parts, EditParts.parse(EditParts.format(parts)))
        assertEquals(null, EditParts.merge(parts, 0))
        assertEquals(emptyList<EditParts.Part>(), EditParts.parse("0-1000@abc"))
    }

    @Test
    fun banyakVideo() {
        val parts = EditParts.insert(listOf(EditParts.Part(0, 4000)), 0, EditParts.Part(4000, 9000, source = 1))
        assertEquals(9000L, EditParts.total(parts))
        assertEquals(parts, EditParts.parse(EditParts.format(parts)))
        // Waktunya bersambung tetapi videonya beda, jadi tidak boleh digabung.
        assertEquals(null, EditParts.merge(parts, 0))
        assertEquals(1, EditParts.split(parts, 6000)!![2].source)
    }

    @Test
    fun seretUntukTukarUrutan() {
        val parts = listOf(EditParts.Part(0, 1000), EditParts.Part(1000, 3000), EditParts.Part(3000, 4000))
        assertEquals(0, EditParts.slotAt(parts, 0))
        assertEquals(2, EditParts.slotAt(parts, 2500))
        assertEquals(3, EditParts.slotAt(parts, 4000))
        assertEquals(1000L, EditParts.reorder(parts, 0, 3)!![0].startMs)
        assertEquals(3000L, EditParts.reorder(parts, 2, 0)!![0].startMs)
        assertEquals(null, EditParts.reorder(parts, 1, 2))
    }

    @Test
    fun resizeStaysInsideSourceAndMinimum() {
        val parts = listOf(EditParts.Part(2000, 5000))
        assertEquals(listOf(EditParts.Part(0, 5000)), EditParts.resize(parts, 0, -100, 5000, 10000))
        assertEquals(listOf(EditParts.Part(2000, 10000)), EditParts.resize(parts, 0, 2000, 99999, 10000))
        assertEquals(listOf(EditParts.Part(2000, 2500)), EditParts.resize(parts, 0, 2000, 2100, 10000))
        assertNull(EditParts.resize(parts, 0, 2000, 5000, 10000))
        assertNull(EditParts.resize(parts, 3, 0, 1000, 10000))
    }

    private val three = listOf(EditParts.Part(0, 1000), EditParts.Part(1000, 3000), EditParts.Part(3000, 6000))

    @Test
    fun joinKeepsPickOrderAndMovesAsOneBlock() {
        val joined = EditParts.join(three, listOf(2, 0))!!
        assertEquals(listOf(3000L, 0L, 1000L), joined.map { it.startMs })
        assertEquals(listOf(1, 1, 0), joined.map { it.group })
        assertEquals(listOf(1000L, 3000L, 0L), EditParts.reorder(joined, 0, 3)!!.map { it.startMs })
        assertNull(EditParts.reorder(joined, 0, 1))
        assertEquals(joined, EditParts.parse(EditParts.format(joined)))
    }

    @Test
    fun splitScreenKeepsLengthOfFirstPickAndCanBeUndone() {
        val split = EditParts.splitScreen(three, listOf(1, 0, 2))!!
        assertEquals(1, split.size)
        assertEquals(1000L, EditParts.total(split))
        assertEquals(listOf(0L, 3000L), split[0].cells.map { it.startMs })
        val tuned = EditParts.cellLook(split, 0, 2) { it.copy(brightness = 10, moveX = -20) }
        assertEquals(tuned, EditParts.parse(EditParts.format(tuned)))
        assertEquals(listOf(1000L, 0L, 3000L), EditParts.unsplit(split, 0)!!.map { it.startMs })
        assertNull(EditParts.splitScreen(three, listOf(0)))
        val halves = EditParts.split(split, 500)!!
        assertEquals(listOf(500L, 3500L), halves[1].cells.map { it.startMs })
    }

    @Test
    fun splitLayoutsFillTheFrameAndCropCovers() {
        for (count in 2..10) for (layout in SplitLayout.names(count).indices) {
            val area = SplitLayout.boxes(count, layout).sumOf { (it.w * it.h).toDouble() }
            assertEquals(1.0, area, 0.001)
        }
        val seen = SplitLayout.visible(2f, 1f, 100, 0, 0)
        assertEquals(0.25f, seen.x, 0.001f)
        assertEquals(0.5f, seen.w, 0.001f)
        assertEquals(1f, seen.h, 0.001f)
    }

    @Test fun waktuMulaiDisimpanDanCelahDihitung() {
        val parts = listOf(EditParts.Part(0, 1_000), EditParts.Part(1_000, 2_000, at = 3_000))
        assertEquals(3_000L, EditParts.offset(parts, 1))
        assertEquals(4_000L, EditParts.total(parts))
        assertEquals(parts, EditParts.parse(EditParts.format(parts)))
    }

    @Test fun geserMembuatCelahTanpaMenggeserBagianLain() {
        val parts = listOf(Part(0, 1_000), Part(1_000, 2_000), Part(2_000, 3_000))
        val moved = EditParts.moveTo(EditParts.moveTo(parts, 2, 5_000), 1, 2_500)
        assertEquals(2_500L, EditParts.offset(moved, 1))
        assertEquals(5_000L, EditParts.offset(moved, 2))
        assertEquals(listOf(1_000L until 2_500L, 3_500L until 5_000L), EditParts.gaps(moved))
        assertEquals(4_000L, EditParts.offset(EditParts.moveTo(moved, 1, 9_000), 1))
        assertEquals(1_000L, EditParts.offset(EditParts.moveTo(moved, 1, 0), 1))
    }

    // Tiga klip 1 detik dengan celah 2 detik sebelum klip ke-2: mulai di 0, 3000, 4000.
    private val gapped = listOf(Part(0, 1_000), Part(1_000, 2_000, at = 3_000), Part(2_000, 3_000))

    private fun starts(parts: List<Part>) = parts.indices.map { EditParts.offset(parts, it) }

    @Test fun tukarUrutanTidakMerusakCelah() {
        val swapped = EditParts.move(gapped, 1, -1)!!
        assertEquals(listOf(1_000L, 0L, 2_000L), swapped.map { it.startMs })
        assertEquals(listOf(0L, 3_000L, 4_000L), starts(swapped))
        assertEquals(listOf(0L, 3_000L, 4_000L), starts(EditParts.reorder(gapped, 2, 0)!!))
    }

    @Test fun belahDanDuplikatTidakMembawaWaktuMulai() {
        val cut = EditParts.split(gapped, 3_500)!!
        assertEquals(listOf(0L, 3_000L, 3_500L, 4_000L), starts(cut))
        assertEquals(-1L, cut[2].at)
        assertEquals(-1L, EditParts.duplicate(gapped, 1)!![2].at)
    }

    @Test fun tidakMembelahDiDalamCelah() {
        assertNull(EditParts.split(gapped, 2_000))
    }

    @Test fun satukanDitolakBilaAdaCelah() {
        assertNull(EditParts.merge(gapped, 0))
        assertEquals(2, EditParts.merge(gapped, 1)!!.size)
    }

    @Test fun klipGabunganBergeserBersama() {
        val joined = EditParts.join(gapped, listOf(1, 2))!!
        assertEquals(listOf(0L, 3_000L, 4_000L), starts(joined))
        assertEquals(listOf(0L, 6_000L, 7_000L), starts(EditParts.moveTo(joined, 2, 6_000)))
    }

    @Test fun hapusMeninggalkanCelah() {
        val parts = listOf(Part(0, 1_000), Part(1_000, 2_000), Part(2_000, 3_000))
        val middle = EditParts.delete(parts, 1)!!
        assertEquals(listOf(0L, 2_000L), starts(middle))
        assertEquals(3_000L, EditParts.total(middle))
        assertEquals(listOf(1_000L, 2_000L), starts(EditParts.delete(parts, 0)!!))
        assertEquals(2_000L, EditParts.total(EditParts.delete(parts, 2)!!))
        // Celah yang sudah ada tidak bergeser.
        assertEquals(listOf(0L, 4_000L), starts(EditParts.delete(gapped, 1)!!))
    }

    @Test fun hapusAnggotaGabunganTidakMembukaCelahDiDalamBlok() {
        val parts = listOf(Part(0, 1_000, group = 1), Part(1_000, 2_000, group = 1), Part(2_000, 3_000, group = 1), Part(3_000, 4_000))
        val cut = EditParts.delete(parts, 1)!!
        assertEquals(listOf(0L, 1_000L, 3_000L), starts(cut))
    }

    @Test fun ruasBerisiCelah() {
        assertEquals(
            listOf(
                EditParts.Segment(0, 0, 1_000), EditParts.Segment(-1, 1_000, 2_000),
                EditParts.Segment(1, 3_000, 1_000), EditParts.Segment(2, 4_000, 1_000),
            ),
            EditParts.segments(gapped),
        )
        // Render satu klip tidak membawa celah di depannya.
        assertEquals(listOf(0L), starts(EditParts.alone(gapped, 1..1)))
    }

    @Test fun geserKembaliMenempelIkutMenyambungLagi() {
        val parts = listOf(Part(0, 1_000), Part(1_000, 2_000))
        val back = EditParts.moveTo(EditParts.moveTo(parts, 0, 500), 0, 0)
        assertEquals(parts, back)
        val open = EditParts.delete(listOf(Part(0, 1_000), Part(1_000, 2_000), Part(2_000, 3_000)), 1)!!
        assertEquals(-1L, EditParts.moveTo(open, 0, 1_000)[1].at)
    }
}
