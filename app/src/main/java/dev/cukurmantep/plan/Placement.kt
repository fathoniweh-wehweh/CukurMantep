package dev.cukurmantep.plan

/** Letak teks di bingkai, dipakai sama persis oleh pratinjau dan render. Kotlin murni. */
object Placement {
    const val BOTTOM = 0
    const val MIDDLE = 1
    const val TOP = 2
    const val FREE = 3

    /** Sudut kiri atas dari titik tengah [x],[y] (0..1); tidak boleh keluar bingkai. */
    fun free(x: Float, y: Float, width: Int, height: Int, frameW: Int, frameH: Int): Pair<Int, Int> =
        (x * frameW - width / 2f).toInt().coerceIn(0, maxOf(0, frameW - width)) to
            (y * frameH - height / 2f).toInt().coerceIn(0, maxOf(0, frameH - height))

    /** [topEdge] dan [bottomEdge]: batas atas/bawah pilihan siap pakai, bagian dari tinggi bingkai. */
    fun text(
        position: Int, x: Float, y: Float, width: Int, height: Int, frameW: Int, frameH: Int,
        topEdge: Float, bottomEdge: Float = 0.85f,
    ): Pair<Int, Int> = when (position) {
        FREE -> free(x, y, width, height, frameW, frameH)
        TOP -> (frameW - width) / 2 to (frameH * topEdge).toInt()
        MIDDLE -> (frameW - width) / 2 to (frameH - height) / 2
        else -> (frameW - width) / 2 to (frameH * bottomEdge).toInt() - height
    }
}
