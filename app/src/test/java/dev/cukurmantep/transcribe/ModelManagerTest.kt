package dev.cukurmantep.transcribe

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelManagerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val content = ByteArray(200_000) { (it * 31 + 7).toByte() }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val spec = ModelSpec(
        id = "uji",
        fileName = "model-uji.bin",
        url = "https://contoh.test/model-uji.bin",
        sha256 = sha256(content),
        approxSizeBytes = content.size.toLong(),
    )

    /** Server tiruan. [supportsRange] = false meniru server yang selalu membalas 200 dari awal. */
    private class FakeSource(
        private val content: ByteArray,
        private val supportsRange: Boolean = true,
        private val forcedStatus: Int? = null,
    ) : HttpSource {
        val requests = mutableListOf<Long>()

        override fun open(url: String, rangeStart: Long): HttpSource.Response {
            requests += rangeStart
            forcedStatus?.let { return HttpSource.Response(it, -1, null) }
            if (rangeStart >= content.size) return HttpSource.Response(416, -1, null)
            val start = if (supportsRange) rangeStart.toInt() else 0
            val status = if (supportsRange && rangeStart > 0) 206 else 200
            return HttpSource.Response(
                status,
                content.size.toLong(),
                ByteArrayInputStream(content, start, content.size - start),
            )
        }
    }

    private fun manager(source: HttpSource): ModelManager = ModelManager(tmp.newFolder(), source)

    private fun partOf(m: ModelManager, s: ModelSpec = spec) =
        File(m.fileFor(s).parentFile, s.fileName + ".part")

    @Test
    fun unduhanSelesaiDiverifikasiDanDipasang() {
        val m = manager(FakeSource(content))
        var lastDone = -1L
        var lastTotal = -1L

        val r = m.ensure(spec, onProgress = { d, t -> lastDone = d; lastTotal = t })

        assertTrue(r is ModelManager.Result.Ready)
        assertTrue(content.contentEquals(m.fileFor(spec).readBytes()))
        assertFalse(partOf(m).exists())
        assertEquals(content.size.toLong(), lastDone)
        assertEquals(content.size.toLong(), lastTotal)
        assertTrue(m.isInstalled(spec))
    }

    @Test
    fun checksumSalahDitolakDanFileDihapus() {
        val m = manager(FakeSource(content))
        val bad = spec.copy(sha256 = "0".repeat(64))

        val r = m.ensure(bad)

        assertTrue(r is ModelManager.Result.Failure)
        assertTrue((r as ModelManager.Result.Failure).reason.contains("Checksum"))
        assertFalse(m.fileFor(bad).exists())
        assertFalse(partOf(m, bad).exists())
    }

    @Test
    fun sudahTerpasangTidakMengunduhLagi() {
        val source = FakeSource(content)
        val m = manager(source)
        m.ensure(spec)

        val r = m.ensure(spec)

        assertTrue(r is ModelManager.Result.Ready)
        assertEquals(1, source.requests.size)
    }

    @Test
    fun unduhanTerputusDilanjutkanDariOffset() {
        val source = FakeSource(content)
        val m = manager(source)
        val half = content.size / 2
        partOf(m).writeBytes(content.copyOfRange(0, half))

        val r = m.ensure(spec)

        assertTrue(r is ModelManager.Result.Ready)
        assertEquals(listOf(half.toLong()), source.requests)
        assertTrue(content.contentEquals(m.fileFor(spec).readBytes()))
    }

    @Test
    fun serverTanpaResumeMengulangDariAwal() {
        val source = FakeSource(content, supportsRange = false)
        val m = manager(source)
        partOf(m).writeBytes(ByteArray(50_000) { 9 })

        val r = m.ensure(spec)

        assertTrue(r is ModelManager.Result.Ready)
        assertTrue(content.contentEquals(m.fileFor(spec).readBytes()))
    }

    @Test
    fun partSudahLengkapDiverifikasiTanpaMenulisUlang() {
        val source = FakeSource(content)
        val m = manager(source)
        partOf(m).writeBytes(content)

        val r = m.ensure(spec)

        assertTrue(r is ModelManager.Result.Ready)
        assertTrue(content.contentEquals(m.fileFor(spec).readBytes()))
    }

    @Test
    fun dibatalkanMenyisakanPartUntukDilanjutkan() {
        val m = manager(FakeSource(content))
        var checks = 0

        val r = m.ensure(spec, isCancelled = { ++checks > 1 })

        assertEquals(ModelManager.Result.Cancelled, r)
        assertFalse(m.fileFor(spec).exists())
        assertTrue(partOf(m).exists())
        assertTrue(partOf(m).length() in 1 until content.size.toLong())
    }

    @Test
    fun urlNonHttpsDitolak() {
        val m = manager(FakeSource(content))
        val r = m.ensure(spec.copy(url = "http://contoh.test/model.bin"))
        assertTrue(r is ModelManager.Result.Failure)
    }

    @Test
    fun errorHttpDilaporkan() {
        val m = manager(FakeSource(content, forcedStatus = 404))
        val r = m.ensure(spec)
        assertTrue(r is ModelManager.Result.Failure)
        assertTrue((r as ModelManager.Result.Failure).reason.contains("404"))
    }

    @Test
    fun unduhanTerpotongDilaporkanDanPartDisimpan() {
        val truncated = object : HttpSource {
            override fun open(url: String, rangeStart: Long) = HttpSource.Response(
                200,
                content.size.toLong(),
                ByteArrayInputStream(content, 0, 1_000),
            )
        }
        val m = manager(truncated)

        val r = m.ensure(spec)

        assertTrue(r is ModelManager.Result.Failure)
        assertEquals(1_000L, partOf(m).length())
    }

    @Test
    fun errorJaringanDilaporkan() {
        val broken = object : HttpSource {
            override fun open(url: String, rangeStart: Long): HttpSource.Response =
                throw IOException("tidak ada koneksi")
        }
        val r = manager(broken).ensure(spec)
        assertEquals(ModelManager.Result.Failure("tidak ada koneksi"), r)
    }

    @Test
    fun katalogModelPunyaChecksumSha256YangWajar() {
        for (m in WhisperModels.ALL) {
            assertEquals(64, m.sha256.length)
            assertTrue(m.sha256.all { it in '0'..'9' || it in 'a'..'f' })
            assertTrue(m.url.startsWith("https://"))
        }
        assertEquals(WhisperModels.ALL.size, WhisperModels.ALL.map { it.id }.toSet().size)
        assertEquals(WhisperModels.ALL.size, WhisperModels.ALL.map { it.fileName }.toSet().size)
        assertEquals(WhisperModels.BASE_Q5_1, WhisperModels.DEFAULT)
        assertEquals(WhisperModels.SMALL_Q5_1, WhisperModels.byId("small-q5_1"))
        assertEquals(WhisperModels.TINY_Q5_1, WhisperModels.byId("tiny-q5_1"))
    }
}
