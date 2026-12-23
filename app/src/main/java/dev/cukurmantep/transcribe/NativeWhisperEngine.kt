package dev.cukurmantep.transcribe

import java.io.File

/**
 * [WhisperEngine] nyata berbasis whisper.cpp. Konstruktor memuat model dan melempar
 * [IllegalStateException] jika gagal. Instance ini tidak boleh dipakai dari dua thread
 * sekaligus, kecuali [cancel].
 *
 * [beamSize]: 1 = greedy (tercepat), 2..5 = beam search (lebih akurat, lebih lambat).
 * Prompt pembuka dipilih otomatis dari bahasa lewat [WhisperPrompts]; [glossary] (nama dan
 * istilah khas video) ikut dimasukkan ke prompt supaya ejaannya terbawa.
 */
class NativeWhisperEngine(
    modelFile: File,
    libDir: String,
    private val threads: Int = defaultThreads(),
    beamSize: Int = DEFAULT_BEAM_SIZE,
    private val glossary: List<String> = emptyList(),
) : WhisperEngine {

    private val beamSize: Int = beamSize.coerceIn(1, MAX_BEAM_SIZE)

    private val handle: Long

    @Volatile private var closed = false

    init {
        check(modelFile.isFile) { "File model tidak ditemukan: ${modelFile.name}" }
        WhisperNative.ensureLoaded(libDir)
        handle = WhisperNative.nativeInit(modelFile.absolutePath)
        check(handle != 0L) { "Gagal memuat model Whisper (file rusak atau memori kurang)" }
    }

    override fun transcribe(samples: FloatArray, count: Int, language: String): WhisperEngine.Result {
        check(!closed) { "Engine sudah ditutup" }
        val n = WhisperNative.nativeTranscribe(
            handle, samples, count, language, threads,
            WhisperPrompts.forLanguage(language, glossary), beamSize,
        )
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
                        wordTimed = i == 0 && WhisperNative.nativeFirstWordTimed(handle),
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
        const val DEFAULT_BEAM_SIZE = 5
        const val MAX_BEAM_SIZE = 5

        fun defaultThreads(): Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    }
}
