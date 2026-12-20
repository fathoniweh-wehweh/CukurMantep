package dev.cukurmantep.transcribe

import dev.cukurmantep.audio.WavInfo
import dev.cukurmantep.audio.WavWriter
import dev.cukurmantep.plan.ValidationResult
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriberPipelineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun wavOfSeconds(seconds: Int): File {
        val f = tmp.newFile("a.wav")
        WavWriter(f).use { it.write(ShortArray(16_000 * seconds), 16_000 * seconds) }
        return f
    }

    @Test
    fun durasiWavDihitungDariUkuranFile() {
        assertEquals(3_000L, WavInfo.durationMs(wavOfSeconds(3)))
    }

    @Test
    fun keluaranTranscriberDinormalisasiLaluDivalidasi() {
        val wav = wavOfSeconds(10)
        val raw = Transcript("id", "base-q5_1", listOf(Segment(0, 4_000, " a "), Segment(3_900, 11_000, "b")))
        val t: Transcriber = FakeTranscriber(raw)

        val r = t.transcribe(wav)

        assertTrue(r is Transcriber.Result.Success)
        val duration = WavInfo.durationMs(wav)
        val clean = TranscriptNormalizer.normalize((r as Transcriber.Result.Success).transcript, duration)
        assertEquals(ValidationResult.Ok, TranscriptValidator.validate(clean, duration))
        assertEquals(listOf(Segment(0, 4_000, "a"), Segment(4_000, 10_000, "b")), clean.segments)
    }

    @Test
    fun pembatalanDiteruskan() {
        val t = FakeTranscriber(Transcript("id", "m", emptyList()))
        assertEquals(Transcriber.Result.Cancelled, t.transcribe(wavOfSeconds(1), isCancelled = { true }))
    }
}
