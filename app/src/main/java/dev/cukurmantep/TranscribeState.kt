package dev.cukurmantep

/**
 * Status proses transkripsi yang dibagi antara [TranscribeService] (penulis) dan
 * [TranscribeActivity] dan [MainActivity] (pembaca). Satu proses saja, jadi cukup satu objek sederhana.
 */
object TranscribeState {
    @Volatile var running: Boolean = false
    @Volatile var ready: Boolean = false
    @Volatile var cancelRequested: Boolean = false
    @Volatile var text: String = ""

    /** 0..100 untuk langkah yang sedang berjalan, -1 bila belum bisa dihitung. */
    @Volatile var percent: Int = -1

    /** Waktu mulai (SystemClock.elapsedRealtime), untuk tampilan lama proses. */
    @Volatile var startedAt: Long = 0L

    fun begin() {
        startedAt = android.os.SystemClock.elapsedRealtime()
        percent = -1
        running = true
        ready = false
        cancelRequested = false
        text = "Menyiapkan..."
    }
}
