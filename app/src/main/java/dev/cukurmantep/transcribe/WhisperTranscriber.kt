package dev.cukurmantep.transcribe

import dev.cukurmantep.audio.WavChunkReader
import dev.cukurmantep.audio.WavInfo
import dev.cukurmantep.audio.PcmConverter
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * [Transcriber] berbasis Whisper. Audio dibaca per potongan (default 120 detik) supaya
 * memori tetap kecil di perangkat 4 GB; offset tiap potongan ditambahkan ke timestamp.
 * Kata yang tepat jatuh di batas potongan bisa terpotong; ini disengaja demi memori.
 *
 * [engineFactory] dipanggil sekali per [transcribe]; engine selalu ditutup di akhir.
 */
class WhisperTranscriber(
    private val modelId: String,
    private val engineFactory: () -> WhisperEngine,
    private val language: String = "id",
    private val chunkSeconds: Int = DEFAULT_CHUNK_SECONDS,
    /** Rentang (ms) yang ditranskrip; kosong = seluruh audio. Harus urut dan tidak bertumpuk. */
    private val ranges: List<LongRange> = emptyList(),
) : Transcriber {

    override fun transcribe(
        wav: File,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ): Transcriber.Result {
        if (!wav.isFile) return Transcriber.Result.Failure("File audio tidak ditemukan")
        val totalMs = WavInfo.durationMs(wav)
        if (totalMs <= 0) return Transcriber.Result.Failure("Audio kosong")
        if (isCancelled()) return Transcriber.Result.Cancelled

        val engine = try {
            engineFactory()
        } catch (e: UnsatisfiedLinkError) {
            return Transcriber.Result.Failure("Pustaka native Whisper tidak termuat: ${e.message}")
        } catch (e: Exception) {
            return Transcriber.Result.Failure(e.message ?: e.javaClass.simpleName)
        }

        try {
            val chunkSamples = chunkSeconds * PcmConverter.TARGET_RATE
            WavChunkReader(wav, chunkSamples).use { reader ->
                val buffer = FloatArray(chunkSamples)
                val segments = ArrayList<Segment>()
                onProgress(0)

                val windows = ranges.ifEmpty { listOf(0L..totalMs) }
                val selectedMs = windows.sumOf { it.last - it.first }.coerceAtLeast(1L)
                var doneMs = 0L

                for (window in windows) {
                    reader.seekTo(window.first)
                    while (true) {
                        if (isCancelled()) return Transcriber.Result.Cancelled
                        val offsetMs = reader.positionMs
                        val left = (window.last - offsetMs) * PcmConverter.TARGET_RATE / 1000
                        if (left <= 0) break
                        val n = reader.read(buffer, minOf(left, chunkSamples.toLong()).toInt())
                        if (n == 0) break

                        val result = withCancelWatcher(engine, isCancelled) {
                            engine.transcribe(buffer, n, language)
                        }
                        when (result) {
                            is WhisperEngine.Result.Success ->
                                SpeechOnset.fixFirst(result.segments, buffer, n).mapTo(segments) {
                                    it.copy(startMs = it.startMs + offsetMs, endMs = it.endMs + offsetMs)
                                }
                            is WhisperEngine.Result.Failure -> return Transcriber.Result.Failure(result.reason)
                            WhisperEngine.Result.Cancelled -> return Transcriber.Result.Cancelled
                        }
                        doneMs += reader.positionMs - offsetMs
                        onProgress((doneMs * 100 / selectedMs).toInt().coerceIn(0, 99))
                    }
                }

                onProgress(100)
                return Transcriber.Result.Success(Transcript(language, modelId, segments))
            }
        } catch (e: Exception) {
            return Transcriber.Result.Failure(e.message ?: e.javaClass.simpleName)
        } finally {
            engine.close()
        }
    }

    /**
     * Whisper memblokir thread pemanggil, jadi pembatalan dipantau thread kecil terpisah
     * yang memanggil [WhisperEngine.cancel]. Thread ini selalu dihentikan sebelum blok selesai,
     * jadi tidak pernah menyentuh engine setelah ditutup.
     */
    private fun <T> withCancelWatcher(engine: WhisperEngine, isCancelled: () -> Boolean, block: () -> T): T {
        val done = AtomicBoolean(false)
        val watcher = Thread({
            while (!done.get()) {
                if (isCancelled()) {
                    engine.cancel()
                    break
                }
                try {
                    Thread.sleep(WATCH_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "whisper-cancel-watcher")
        watcher.isDaemon = true
        watcher.start()
        try {
            return block()
        } finally {
            done.set(true)
            watcher.interrupt()
            watcher.join()
        }
    }

    companion object {
        const val DEFAULT_CHUNK_SECONDS = 120
        private const val WATCH_INTERVAL_MS = 150L
    }
}
