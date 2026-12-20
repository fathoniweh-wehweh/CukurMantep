package dev.cukurmantep.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PcmConverterTest {

    private fun convert(inRate: Int, channels: Int, input: ShortArray, chunk: Int = input.size): ShortArray {
        require(chunk % channels == 0)
        val conv = PcmConverter(inRate, channels)
        val result = ArrayList<Short>()
        var pos = 0
        while (pos < input.size) {
            val len = minOf(chunk, input.size - pos)
            val part = input.copyOfRange(pos, pos + len)
            val out = ShortArray(conv.maxOutputSize(len / channels))
            val n = conv.feed(part, len, out)
            for (i in 0 until n) result.add(out[i])
            pos += len
        }
        val tail = ShortArray(1)
        if (conv.flush(tail) == 1) result.add(tail[0])
        return result.toShortArray()
    }

    @Test
    fun mono16kLewatTanpaBerubah() {
        val input = ShortArray(1000) { (it * 7 - 3000).toShort() }
        assertArrayEquals(input, convert(16_000, 1, input))
    }

    @Test
    fun stereoDirataKeMono() {
        val input = ShortArray(200) { if (it % 2 == 0) 1000 else 3000 }
        val out = convert(16_000, 2, input)
        assertEquals(100, out.size)
        assertTrue(out.all { it.toInt() == 2000 })
    }

    @Test
    fun turun48kKe16kJumlahDanNilaiBenar() {
        val input = ShortArray(4800) { 8000 }
        val out = convert(48_000, 1, input)
        assertTrue("jumlah ${out.size}", abs(out.size - 1600) <= 1)
        assertTrue(out.all { abs(it - 8000) <= 1 })
    }

    @Test
    fun turun44100Ke16kJumlahDanNilaiBenar() {
        val input = ShortArray(44_100) { 5000 }
        val out = convert(44_100, 1, input)
        assertTrue("jumlah ${out.size}", abs(out.size - 16_000) <= 2)
        assertTrue(out.all { abs(it - 5000) <= 1 })
    }

    @Test
    fun naik8kKe16kMenggandakanSample() {
        val out = convert(8_000, 1, shortArrayOf(100, 200, 300))
        assertArrayEquals(shortArrayOf(100, 100, 200, 200, 300, 300), out)
    }

    @Test
    fun hasilSamaWalauDipotongBerbedaChunk() {
        val input = ShortArray(44_100) { (sin(2 * PI * 440 * it / 44_100) * 12_000).toInt().toShort() }
        val a = convert(44_100, 1, input, chunk = input.size)
        val b = convert(44_100, 1, input, chunk = 1234)
        assertArrayEquals(a, b)
    }
}
