package dev.cukurmantep

/** Status pemotongan video, dibagi antara [ExportService] (penulis) dan layar (pembaca). */
object ExportState {
    @Volatile var running: Boolean = false
    @Volatile var cancelRequested: Boolean = false
    @Volatile var text: String = ""

    /** Kemajuan seluruh klip 0..100, -1 bila belum bisa dihitung. */
    @Volatile var percent: Int = -1

    fun begin() {
        percent = -1
        running = true
        cancelRequested = false
        text = "Menyiapkan..."
    }
}
