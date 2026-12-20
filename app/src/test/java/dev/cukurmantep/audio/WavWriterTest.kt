package dev.cukurmantep.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavWriterTest {

    @Test
    fun headerBenar() {
        val h = WavWriter.header(dataBytes = 1000, sampleRate = 16_000)
        assertEquals(44, h.size)
        assertEquals("RIFF", String(h, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(h, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(h, 36, 4, Charsets.US_ASCII))
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1036, b.getInt(4))
        assertEquals(16_000, b.getInt(24))
        assertEquals(1000, b.getInt(40))
    }

    @Test
    fun fileDitulisDenganHeaderDiperbaiki() {
        val file = File.createTempFile("wav", ".wav")
        try {
            WavWriter(file).use { w ->
                w.write(shortArrayOf(1, 256, -1), 3)
            }
            val bytes = file.readBytes()
            assertEquals(44 + 6, bytes.size)
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(6, b.getInt(40))
            assertEquals(1, b.getShort(44).toInt())
            assertEquals(256, b.getShort(46).toInt())
            assertEquals(-1, b.getShort(48).toInt())
        } finally {
            file.delete()
        }
    }
}
