package dev.cukurmantep.transcribe

import java.io.File

/** Tiruan [Transcriber] untuk unit test: mengembalikan transkrip yang sudah disiapkan. */
class FakeTranscriber(private val transcript: Transcript) : Transcriber {
    override fun transcribe(
        wav: File,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ): Transcriber.Result {
        if (isCancelled()) return Transcriber.Result.Cancelled
        onProgress(100)
        return Transcriber.Result.Success(transcript)
    }
}
