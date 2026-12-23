package dev.cukurmantep.transcribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechOnsetTest {

    /** Hening lalu suara mulai pada [fromMs]. */
    private fun audio(totalMs: Int, fromMs: Int) =
        FloatArray(totalMs * 16) { if (it >= fromMs * 16) (if (it % 2 == 0) 0.3f else -0.3f) else 0f }

    private val text = "jadi waktu itu gue belum tahu apa-apa soal bisnis"

    @Test fun heningDiAwalDilewati() {
        val a = audio(8000, 3000)
        val out = SpeechOnset.fixFirst(listOf(Segment(0, 7000, text)), a, a.size)
        assertTrue(out[0].startMs in 2700L..3000L)
        assertEquals(7000L, out[0].endMs)
    }

    @Test fun musikDiAwalDihitungDariPanjangTeks() {
        val a = audio(8000, 0)
        val out = SpeechOnset.fixFirst(listOf(Segment(0, 7000, "halo semuanya")), a, a.size)
        assertEquals(5000L, out[0].startMs)
    }

    @Test fun kalimatBerikutnyaTidakDiubah() {
        val a = audio(8000, 2000)
        val second = Segment(4000, 6000, "lanjut")
        val out = SpeechOnset.fixFirst(listOf(Segment(0, 4000, text), second), a, a.size)
        assertEquals(second, out[1])
    }

    @Test fun ucapanSejakAwalTidakDigeser() {
        val a = audio(4000, 0)
        val first = Segment(0, 3500, text)
        assertEquals(listOf(first), SpeechOnset.fixFirst(listOf(first), a, a.size))
    }
}
