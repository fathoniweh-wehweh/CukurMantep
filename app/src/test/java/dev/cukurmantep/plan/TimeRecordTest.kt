package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeRecordTest {
    private val fast = EditParts.Part(2_000, 4_000, look = EditParts.Look(speed = 200), at = 3_000)
    private val parts = listOf(EditParts.Part(0, 1_000), fast)

    @Test fun catatanVideo1MengikutiCelahDanKecepatan() {
        assertEquals(TimeRecord(1, 3_000, 4_000, 2_000, 200), TimeRecord.ofParts(1, parts)[1])
    }

    @Test fun bolakBalikKeTrekTambahanTidakMengubahWaktu() {
        val record = TimeRecord.ofParts(1, parts)[1]
        val piece = record.toPiece()
        assertEquals(record, TimeRecord.ofPiece(1, piece.span, piece.offset, record.speed))
    }

    @Test fun kembaliKeVideo1SamaDenganAsalnya() {
        val back = TimeRecord.ofParts(1, parts)[1].toPart()
        assertEquals(fast.startMs, back.startMs)
        assertEquals(fast.endMs, back.endMs)
        assertEquals(fast.at, back.at)
        assertEquals(fast.length, back.length)
    }

    @Test fun durasiDariKlipPalingAkhir() {
        val other = TimeRecord(2, 0, 9_000, 0)
        assertEquals(9_000L, TimeRecord.total(TimeRecord.ofParts(1, parts) + other))
    }
}
