package dev.cukurmantep.transcribe

import java.io.File

/**
 * Kontrak transkripsi. Implementasi nyata (whisper.cpp lewat JNI) menyusul;
 * kode lain hanya bergantung pada interface ini supaya bisa diuji dengan tiruan.
 *
 * Masukan: WAV PCM 16-bit mono 16 kHz (keluaran `AudioExtractor`).
 * Keluaran: [Transcript] mentah. Pemanggil menjalankan [TranscriptNormalizer] lalu
 * [TranscriptValidator]. Dipanggil dari thread latar belakang (fungsi ini memblokir).
 */
interface Transcriber {

    sealed interface Result {
        data class Success(val transcript: Transcript) : Result
        data class Failure(val reason: String) : Result
        object Cancelled : Result
    }

    fun transcribe(
        wav: File,
        onProgress: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Result
}
