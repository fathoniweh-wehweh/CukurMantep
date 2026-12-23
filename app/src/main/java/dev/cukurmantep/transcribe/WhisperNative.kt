package dev.cukurmantep.transcribe

/** Deklarasi JNI. Implementasinya di `app/src/main/cpp/jni_whisper.cpp`. Pakai lewat [NativeWhisperEngine]. */
internal object WhisperNative {

    @Volatile private var loaded = false

    fun ensureLoaded(libDir: String) {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                System.loadLibrary("cukurwhisper")
                nativeLoadBackends(libDir)
                loaded = true
            }
        }
    }

    @JvmStatic private external fun nativeLoadBackends(dir: String)
    @JvmStatic external fun nativeSystemInfo(): String

    /** 0 jika gagal memuat model. */
    @JvmStatic external fun nativeInit(modelPath: String): Long
    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeCancel(handle: Long)

    /**
     * Jumlah segmen (>= 0), -1 jika gagal, -2 jika dibatalkan.
     * [initialPrompt] kosong = tanpa prompt (hanya ASCII). [beamSize] <= 1 = greedy.
     */
    @JvmStatic external fun nativeTranscribe(
        handle: Long,
        samples: FloatArray,
        count: Int,
        language: String,
        threads: Int,
        initialPrompt: String,
        beamSize: Int,
    ): Int

    @JvmStatic external fun nativeSegmentStartMs(handle: Long, index: Int): Long
    @JvmStatic external fun nativeSegmentEndMs(handle: Long, index: Int): Long
    /** True bila awal segmen pertama digeser ke waktu kata pertama. */
    @JvmStatic external fun nativeFirstWordTimed(handle: Long): Boolean
    @JvmStatic external fun nativeSegmentText(handle: Long, index: Int): ByteArray
}
