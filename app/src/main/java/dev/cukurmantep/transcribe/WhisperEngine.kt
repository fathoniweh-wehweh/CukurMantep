package dev.cukurmantep.transcribe

import java.io.Closeable

/**
 * Mesin transkripsi untuk satu potongan audio. Dipisahkan dari [WhisperTranscriber]
 * supaya logika potongan/offset/pembatalan bisa diuji tanpa library native.
 */
interface WhisperEngine : Closeable {

    sealed interface Result {
        /** [segments] relatif terhadap awal potongan, dalam milidetik. */
        data class Success(val segments: List<Segment>) : Result
        data class Failure(val reason: String) : Result
        object Cancelled : Result
    }

    /** Memproses [count] sample pertama dari [samples] (float 16 kHz mono). Memblokir. */
    fun transcribe(samples: FloatArray, count: Int, language: String): Result

    /** Aman dipanggil dari thread lain saat [transcribe] berjalan. */
    fun cancel()
}
