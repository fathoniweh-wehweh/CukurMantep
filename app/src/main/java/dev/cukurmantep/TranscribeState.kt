package dev.cukurmantep

/**
 * Status proses transkripsi yang dibagi antara [TranscribeService] (penulis) dan
 * [MainActivity] (pembaca). Satu proses saja, jadi cukup satu objek sederhana.
 */
object TranscribeState {
    @Volatile var running: Boolean = false
    @Volatile var ready: Boolean = false
    @Volatile var cancelRequested: Boolean = false
    @Volatile var text: String = "Pilih video untuk mulai."

    fun begin() {
        running = true
        ready = false
        cancelRequested = false
        text = "Menyiapkan..."
    }
}
