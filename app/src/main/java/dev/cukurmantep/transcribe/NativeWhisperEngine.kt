package dev.cukurmantep.transcribe

import java.io.File

/**
 * [WhisperEngine] nyata berbasis whisper.cpp. Konstruktor memuat model dan melempar
 * [IllegalStateException] jika gagal. Instance ini tidak boleh dipakai dari dua thread
 * sekaligus, kecuali [cancel].
 */
class NativeWhisperEngine(
    modelFile: File,
    private val threads: Int = defaultThreads(),
) : WhisperEngine {

    private val handle: Long

    @Volatile private var closed = false

    init {
        check(modelFile.isFile) { "File model tidak ditemukan: ${modelFile.name}" }
        WhisperNative.ensureLoaded()
        handle = WhisperNative.nativeInit(modelFile.absolutePath)
        check(handle != 0L) { "Gagal memuat model Whisper (file rusak atau memori kurang)" }
    }

    override fun transcribe(samples: FloatArray, count: Int, language: String): WhisperEngine.Result {
        check(!closed) { "Engine sudah ditutup" }
        val n = WhisperNative.nativeTranscribe(handle, samples, count, language, threads)
        return when {
            n == -2 -> WhisperEngine.Result.Cancelled
            n < 0 -> WhisperEngine.Result.Failure("Whisper gagal memproses audio")
            else -> WhisperEngine.Result.Success(
                List(n) { i ->
                    Segment(
                        startMs = WhisperNative.nativeSegmentStartMs(handle, i),
                        endMs = WhisperNative.nativeSegmentEndMs(handle, i),
                        // Karakter UTF-8 yang terpotong diganti U+FFFD, tidak crash.
                        text = String(WhisperNative.nativeSegmentText(handle, i), Charsets.UTF_8),
                    )
                },
            )
        }
    }

    override fun cancel() {
        if (!closed) WhisperNative.nativeCancel(handle)
    }

    override fun close() {
        if (closed) return
        closed = true
        WhisperNative.nativeFree(handle)
    }

    companion object {
        fun defaultThreads(): Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    }
}
