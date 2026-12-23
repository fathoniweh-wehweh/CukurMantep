package dev.cukurmantep.plan

/** Letak gambar (logo, ornamen) di dalam gambar video, dipakai sama persis oleh pratinjau dan hasil potong. Kotlin murni. */
object AssetLayout {
    val CORNERS = listOf("Kanan atas", "Kiri atas", "Kanan bawah", "Kiri bawah", "Tengah", "Bingkai penuh", "Bebas")
    private const val CENTER = 4
    private const val FULL = 5
    const val FREE = 6
    val SIZES = listOf("Kecil" to 0.14f, "Sedang" to 0.22f, "Besar" to 0.32f)
    private const val MARGIN = 0.04f
    /** Logo yang tinggi tidak boleh memenuhi layar. */
    private const val MAX_HEIGHT = 0.3f

    data class Box(val left: Int, val top: Int, val width: Int, val height: Int)

    fun logo(
        videoWidth: Int, videoHeight: Int, logoWidth: Int, logoHeight: Int, corner: Int, size: Int,
        x: Float = 0.5f, y: Float = 0.5f,
    ): Box {
        val fraction = SIZES[size.coerceIn(0, SIZES.lastIndex)].second
        // Bingkai penuh mengisi video sebesar mungkin tanpa mengubah perbandingan gambar.
        val full = corner == FULL
        val scale = minOf(
            videoWidth * (if (full) 1f else fraction) / logoWidth.coerceAtLeast(1),
            videoHeight * (if (full) 1f else MAX_HEIGHT) / logoHeight.coerceAtLeast(1),
        )
        val w = (logoWidth * scale).toInt().coerceAtLeast(1)
        val h = (logoHeight * scale).toInt().coerceAtLeast(1)
        if (corner == FREE) {
            val (l, t) = Placement.free(x, y, w, h, videoWidth, videoHeight)
            return Box(l, t, w, h)
        }
        val margin = (minOf(videoWidth, videoHeight) * MARGIN).toInt()
        val left = if (corner == 1 || corner == 3) margin else videoWidth - w - margin
        val top = if (corner >= 2) videoHeight - h - margin else margin
        if (corner == CENTER || full) return Box((videoWidth - w) / 2, (videoHeight - h) / 2, w, h)
        return Box(left, top, w, h)
    }
}
