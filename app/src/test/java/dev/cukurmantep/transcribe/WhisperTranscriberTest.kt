package dev.cukurmantep.transcribe

import dev.cukurmantep.audio.WavWriter
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WhisperTranscriberTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun wav(samples: Int): File {
        val f = tmp.newFile("a.wav")
        val data = ShortArray(samples) { ((it % 30_000) - 15_000).toShort() }
        WavWriter(f).use { it.write(data, samples) }
        return f
    }

    /** Engine tiruan: tiap potongan menghasilkan satu segmen (100..900 ms) relatif ke potongan. */
    private class FakeEngine(
        private val result: () -> WhisperEngine.Result = {
            WhisperEngine.Result.Success(listOf(Segment(100, 900, " halo ")))
        },
    ) : WhisperEngine {
        val counts = mutableListOf<Int>()
        val firstSamples = mutableListOf<Float>()
        var languages = mutableListOf<String>()
        var closeCount = 0
        @Volatile var cancelCount = 0

        override fun transcribe(samples: FloatArray, count: Int, language: String): WhisperEngine.Result {
            counts += count
            firstSamples += samples[0]
            languages += language
            return result()
        }

        override fun cancel() { cancelCount++ }
        override fun close() { closeCount++ }
    }

    private fun transcriber(engine: WhisperEngine, chunkSeconds: Int = 1) =
        WhisperTranscriber("base-q5_1", { engine }, language = "id", chunkSeconds = chunkSeconds)

    /**
     * Untuk tes offset: segmennya terlalu pendek untuk digeser [SpeechOnset] (hanya 500 ms),
     * jadi waktu yang diperiksa murni hasil penambahan offset potongan.
     */
    private fun shortSegmentEngine() =
        FakeEngine(result = { WhisperEngine.Result.Success(listOf(Segment(100, 600, " halo "))) })

    @Test
    fun hanyaRentangYangDiprosesDenganWaktuAsli() {
        val engine = shortSegmentEngine()
        val t = WhisperTranscriber(
            "base-q5_1", { engine }, language = "id", chunkSeconds = 1,
            ranges = listOf(1_000L..2_500L),
        )
        val r = t.transcribe(wav(48_000)) as Transcriber.Result.Success

        assertEquals(listOf(16_000, 8_000), engine.counts)
        assertEquals(listOf(1_100L, 2_100L), r.transcript.segments.map { it.startMs })
    }

    @Test
    fun offsetTiapPotonganDitambahkanKeTimestamp() {
        val engine = shortSegmentEngine()
        val r = transcriber(engine).transcribe(wav(40_000)) // 2,5 dtk -> potongan 1 dtk, 1 dtk, 0,5 dtk

        assertTrue(r is Transcriber.Result.Success)
        val t = (r as Transcriber.Result.Success).transcript
        assertEquals(listOf(16_000, 16_000, 8_000), engine.counts)
        assertEquals(
            listOf(Segment(100, 600, " halo "), Segment(1_100, 1_600, " halo "), Segment(2_100, 2_600, " halo ")),
            t.segments,
        )
        assertEquals("id", t.language)
        assertEquals("base-q5_1", t.model)
        assertEquals(listOf("id", "id", "id"), engine.languages)
        assertEquals(1, engine.closeCount)
    }

    @Test
    fun tiapPotonganMulaiDariSampleYangBenar() {
        val engine = FakeEngine()
        transcriber(engine).transcribe(wav(32_000))

        // sample ke-0 bernilai -15000, sample ke-16000 bernilai 1000 (lihat helper wav)
        assertEquals(listOf(-15_000 / 32768f, 1_000 / 32768f), engine.firstSamples)
    }

    @Test
    fun progressNaikDanBerakhirDi100() {
        val progress = mutableListOf<Int>()
        transcriber(FakeEngine()).transcribe(wav(40_000), onProgress = { progress += it })

        assertEquals(0, progress.first())
        assertEquals(100, progress.last())
        assertEquals(progress.sorted(), progress)
    }

    @Test
    fun hasilMentahBisaDinormalisasiLaluDivalidasi() {
        val wavFile = wav(40_000)
        val r = transcriber(FakeEngine()).transcribe(wavFile) as Transcriber.Result.Success
        val clean = TranscriptNormalizer.normalize(r.transcript, 2_500)

        assertEquals(
            dev.cukurmantep.plan.ValidationResult.Ok,
            TranscriptValidator.validate(clean, 2_500),
        )
        assertEquals("halo", clean.segments.first().text)
    }

    @Test
    fun dibatalkanSebelumMulaiTidakMembuatEngine() {
        var created = false
        val t = WhisperTranscriber("m", { created = true; FakeEngine() }, chunkSeconds = 1)

        val r = t.transcribe(wav(16_000), isCancelled = { true })

        assertEquals(Transcriber.Result.Cancelled, r)
        assertFalse(created)
    }

    @Test
    fun dibatalkanAntarPotonganBerhentiDanMenutupEngine() {
        val engine = FakeEngine()
        var calls = 0
        val r = transcriber(engine).transcribe(wav(40_000), isCancelled = { engine.counts.size >= 1 && ++calls > 0 })

        assertEquals(Transcriber.Result.Cancelled, r)
        assertEquals(1, engine.counts.size)
        assertEquals(1, engine.closeCount)
    }

    @Test
    fun pembatalanSaatEngineBerjalanMemanggilCancelDiEngine() {
        val started = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val engine = object : WhisperEngine {
            var closed = 0
            override fun transcribe(samples: FloatArray, count: Int, language: String): WhisperEngine.Result {
                started.countDown()
                // Meniru Whisper yang memblokir sampai dibatalkan.
                return if (cancelled.await(5, TimeUnit.SECONDS)) WhisperEngine.Result.Cancelled
                else WhisperEngine.Result.Failure("timeout: cancel tidak dipanggil")
            }
            override fun cancel() { cancelled.countDown() }
            override fun close() { closed++ }
        }

        val r = transcriber(engine).transcribe(wav(16_000), isCancelled = { started.count == 0L })

        assertEquals(Transcriber.Result.Cancelled, r)
        assertEquals(1, engine.closed)
    }

    @Test
    fun kegagalanEngineDilaporkanDanEngineDitutup() {
        val engine = FakeEngine(result = { WhisperEngine.Result.Failure("rusak") })
        val r = transcriber(engine).transcribe(wav(16_000))

        assertEquals(Transcriber.Result.Failure("rusak"), r)
        assertEquals(1, engine.closeCount)
    }

    @Test
    fun gagalMemuatModelDilaporkan() {
        val t = WhisperTranscriber("m", { throw IllegalStateException("model rusak") }, chunkSeconds = 1)
        assertEquals(Transcriber.Result.Failure("model rusak"), t.transcribe(wav(16_000)))
    }

    @Test
    fun pustakaNativeTidakAdaDilaporkan() {
        val t = WhisperTranscriber("m", { throw UnsatisfiedLinkError("libcukurwhisper.so") }, chunkSeconds = 1)
        val r = t.transcribe(wav(16_000))
        assertTrue(r is Transcriber.Result.Failure)
        assertTrue((r as Transcriber.Result.Failure).reason.contains("libcukurwhisper.so"))
    }

    @Test
    fun fileTidakAdaDanAudioKosongDitolak() {
        val engine = FakeEngine()
        val missing = File(tmp.newFolder(), "tidak-ada.wav")
        assertTrue(transcriber(engine).transcribe(missing) is Transcriber.Result.Failure)
        assertTrue(transcriber(engine).transcribe(wav(0)) is Transcriber.Result.Failure)
        assertEquals(0, engine.counts.size)
    }
}
