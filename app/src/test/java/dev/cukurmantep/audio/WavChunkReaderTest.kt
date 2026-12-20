package dev.cukurmantep.audio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WavChunkReaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** WAV dengan sample ke-i bernilai i (mod 30000) - 15000, supaya tiap posisi unik. */
    private fun rampWav(samples: Int): File {
        val f = tmp.newFile("ramp.wav")
        val data = ShortArray(samples) { ((it % 30_000) - 15_000).toShort() }
        WavWriter(f).use { it.write(data, samples) }
        return f
    }

    @Test
    fun membacaPerPotonganSampaiHabis() {
        val reader = WavChunkReader(rampWav(2_500), chunkSamples = 1_000)
        val buf = FloatArray(1_000)

        assertEquals(2_500L, reader.totalSamples)
        assertEquals(1_000, reader.read(buf))
        assertEquals(1_000, reader.read(buf))
        assertEquals(500, reader.read(buf))
        assertEquals(0, reader.read(buf))
        reader.close()
    }

    @Test
    fun nilaiSampleDikonversiKeFloat() {
        val reader = WavChunkReader(rampWav(2_000), chunkSamples = 1_000)
        val buf = FloatArray(1_000)

        reader.read(buf)
        assertEquals(-15_000 / 32768f, buf[0], 0f)
        assertEquals((999 - 15_000) / 32768f, buf[999], 0f)
        reader.read(buf)
        assertEquals((1_000 - 15_000) / 32768f, buf[0], 0f)
        reader.close()
    }

    @Test
    fun posisiMilidetikMengikutiSampleYangSudahDibaca() {
        val reader = WavChunkReader(rampWav(48_000), chunkSamples = 16_000)
        val buf = FloatArray(16_000)

        assertEquals(0L, reader.positionMs)
        reader.read(buf)
        assertEquals(1_000L, reader.positionMs)
        reader.read(buf)
        assertEquals(2_000L, reader.positionMs)
        assertTrue(reader.read(buf) > 0)
        assertEquals(3_000L, reader.positionMs)
        reader.close()
    }

    @Test
    fun nilaiNegatifDanPositifMaksimum() {
        val f = tmp.newFile("edge.wav")
        WavWriter(f).use { it.write(shortArrayOf(Short.MIN_VALUE, Short.MAX_VALUE, 0), 3) }
        val reader = WavChunkReader(f, chunkSamples = 3)
        val buf = FloatArray(3)

        reader.read(buf)
        assertEquals(-1f, buf[0], 0f)
        assertEquals(32767 / 32768f, buf[1], 0f)
        assertEquals(0f, buf[2], 0f)
        reader.close()
    }
}
