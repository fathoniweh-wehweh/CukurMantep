package dev.cukurmantep.plan

/** Hitungan zoom ke satu bagian alur. Kotlin murni, dipakai editor video dan Alur clip. */
object FlowZoom {
    /** Sisa ruang di kiri dan kanan bagian, supaya kedua tepinya masih bisa ditarik. */
    private const val EDGE = 0.04f

    data class View(val zoom: Float, val pan: Float)

    /**
     * Tampilan yang membuat [start]..[end] memenuhi lebar [span] piksel.
     * [total] = lama yang terlihat saat tidak diperbesar.
     */
    fun fit(start: Long, end: Long, total: Long, span: Float): View {
        if (total <= 0 || span <= 0f) return View(1f, 0f)
        val from = start.coerceIn(0L, total)
        // Paling dekat: satu detik selebar layar.
        val length = (end.coerceIn(0L, total) - from).coerceAtLeast(minOf(1000L, total))
        val zoom = (total * (1f - 2 * EDGE) / length).coerceAtLeast(1f)
        val pan = from.toFloat() / total * span * zoom - span * EDGE
        return View(zoom, pan.coerceIn(0f, span * (zoom - 1f)))
    }
}
