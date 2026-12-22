package dev.cukurmantep

/** Status pemotongan video, dibagi antara [ExportService] (penulis) dan layar (pembaca). */
object ExportState {
    @Volatile var running: Boolean = false
    @Volatile var cancelRequested: Boolean = false
    @Volatile var text: String = ""

    fun begin() {
        running = true
        cancelRequested = false
        text = "Menyiapkan..."
    }
}
