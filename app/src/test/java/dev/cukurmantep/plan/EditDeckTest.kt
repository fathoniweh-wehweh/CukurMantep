package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EditDeckTest {
    /** Pembanding angka pecahan yang tidak bergantung pada overload assertEquals di JUnit. */
    private fun close(expected: Float, actual: Float, what: String = "") {
        assertTrue("$what diharapkan $expected, ternyata $actual", abs(expected - actual) <= 0.001f)
    }

    @Test
    fun bawaanTerkunciDiTempatnya() {
        val deck = EditDeck()
        assertFalse(deck.free)
        close(0f, deck.x, "x")
        close(0f, deck.y, "y")
        close(1f, deck.scale, "skala")
        assertEquals(100, deck.height)
    }

    @Test
    fun geserDijagaSebagianTetapDiLayar() {
        val deck = EditDeck(free = true)
        val lebar = 400f
        val tinggi = 300f
        val batasX = EditDeck.limit(lebar)
        val batasY = EditDeck.limit(tinggi)
        assertTrue(batasX > 0f && batasX < lebar)
        close(batasX, deck.moved(9999f, 0f, lebar, tinggi).x, "geser kanan")
        close(-batasX, deck.moved(-9999f, 0f, lebar, tinggi).x, "geser kiri")
        close(batasY, deck.moved(0f, 9999f, lebar, tinggi).y, "geser bawah")
        // Dek yang belum digambar (lebar nol) tidak boleh meloncat atau melempar.
        val kosong = deck.moved(50f, 50f, 0f, 0f)
        close(0f, kosong.x, "x saat lebar nol")
        close(0f, kosong.y, "y saat lebar nol")
    }

    @Test
    fun geserMenumpukDariPosisiSebelumnya() {
        val deck = EditDeck(free = true, x = 10f, y = -5f)
        val next = deck.moved(4f, 3f, 400f, 300f)
        close(14f, next.x, "x")
        close(-2f, next.y, "y")
    }

    @Test
    fun cubitDibatasi() {
        val deck = EditDeck(free = true)
        close(EditDeck.MAX_SCALE, deck.scaled(9f).scale, "cubit besar")
        close(EditDeck.MIN_SCALE, deck.scaled(0.01f).scale, "cubit kecil")
        close(1.5f, deck.scaled(1.5f).scale, "cubit 1,5x")
        // Dua cubitan kecil setara satu cubitan besar.
        close(1.44f, deck.scaled(1.2f).scaled(1.2f).scale, "dua cubitan 1,2x")
    }

    @Test
    fun tinggiTrekDibatasi() {
        val deck = EditDeck(free = true)
        assertEquals(EditDeck.MAX_HEIGHT, deck.taller(900).height)
        assertEquals(EditDeck.MIN_HEIGHT, deck.taller(1).height)
        assertEquals(160, deck.taller(160).height)
    }

    @Test
    fun resetMengembalikanPosisiDanUkuran() {
        val deck = EditDeck(free = true, x = 120f, y = -40f, scale = 1.4f, height = 180)
        assertEquals(EditDeck(free = true), deck.reset())
    }

    @Test
    fun tinggiMaksimumMengikutiRuangLayar() {
        // HP tegak 800 dp, dek bawaan 314 dp, boleh memakai 55% layar (440 dp) -> 140%.
        assertEquals(140, EditDeck.fitHeight(800, 314, 0.55f))
        // HP mendatar 400 dp, dek bawaan 164 dp, boleh memakai 65% layar (260 dp) -> 158%.
        assertEquals(158, EditDeck.fitHeight(400, 164, 0.65f))
        // Layar sangat kecil: tinggi tidak pernah diturunkan di bawah 100%.
        assertEquals(EditDeck.MIN_HEIGHT, EditDeck.fitHeight(500, 314, 0.55f))
        // Layar sangat tinggi: tetap dibatasi MAX_HEIGHT.
        assertEquals(EditDeck.MAX_HEIGHT, EditDeck.fitHeight(4000, 314, 0.55f))
        // Masukan tidak masuk akal tidak membuat hitungannya meledak.
        assertEquals(EditDeck.MIN_HEIGHT, EditDeck.fitHeight(0, 314, 0.55f))
        assertEquals(EditDeck.MIN_HEIGHT, EditDeck.fitHeight(800, 0, 0.55f))
        assertEquals(EditDeck.MIN_HEIGHT, EditDeck.fitHeight(800, 314, 0f))
    }

    @Test
    fun pengaturanFixMenyalakanDanMematikanModeBebas() {
        val nyala = EditDeck().adjustable(true)
        assertTrue(nyala.free)
        // Menyalakan dua kali tidak mengubah apa pun.
        assertSame(nyala, nyala.adjustable(true))
        // Mematikan mengunci dek kembali di tempat dan ukuran semula.
        val mati = nyala.moved(40f, -20f, 400f, 300f).scaled(1.5f).taller(180).adjustable(false)
        assertFalse(mati.free)
        close(0f, mati.x, "x setelah dikunci")
        close(0f, mati.y, "y setelah dikunci")
        close(1f, mati.scale, "skala setelah dikunci")
        assertEquals(100, mati.height)
        // Mematikan saat sudah mati tidak mengubah apa pun.
        val terkunci = EditDeck()
        assertSame(terkunci, terkunci.adjustable(false))
    }
}
