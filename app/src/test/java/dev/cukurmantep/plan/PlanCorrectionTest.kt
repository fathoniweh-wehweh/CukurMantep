package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanCorrectionTest {

    @Test
    fun formatMengikutiDokumentasi() {
        val msg = PlanCorrection.build(
            listOf("klip 2: end_ms melebihi durasi video", "thumbnail: at_ms di luar klip 1"),
            183_000,
        )
        assertTrue(msg.startsWith("Plan ditolak. Perbaiki dan keluarkan ulang JSON lengkap:\n"))
        assertTrue("- klip 2: end_ms melebihi durasi video\n" in msg)
        assertTrue("- thumbnail: at_ms di luar klip 1\n" in msg)
        assertTrue("video_duration_ms = 183000." in msg)
        assertTrue(msg.endsWith("tanpa penjelasan dan tanpa blok kode."))
    }

    @Test
    fun errorDuplikatDigabung() {
        val msg = PlanCorrection.build(listOf("a", "a", "b"), 1000)
        assertEquals(1, msg.lines().count { it == "- a" })
    }

    @Test
    fun errorDibatasiDuaPuluh() {
        val errors = (1..25).map { "error $it" }
        val msg = PlanCorrection.build(errors, 1000)
        assertTrue("- error 20\n" in msg)
        assertFalse("- error 21\n" in msg)
        assertTrue("- ...dan 5 error lain\n" in msg)
    }

    @Test
    fun errorPanjangDipotong() {
        val msg = PlanCorrection.build(listOf("x".repeat(1000)), 1000)
        assertTrue(msg.lines().any { it == "- " + "x".repeat(PlanCorrection.MAX_ERROR_CHARS) })
    }
}
