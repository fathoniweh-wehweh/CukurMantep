package dev.cukurmantep.plan

/** Letak logo di dalam gambar video, dipakai sama persis oleh pratinjau dan hasil potong. Kotlin murni. */
object AssetLayout {
    val CORNERS = listOf("Kanan atas", "Kiri atas", "Kanan bawah", "Kiri bawah")
    val SIZES = listOf("Kecil" to 0.14f, "Sedang" to 0.22f, "Besar" to 0.32f)
    private const val MARGIN = 0.04f
    /** Logo yang tinggi tidak boleh memenuhi layar. */
    private const val MAX_HEIGHT = 0.3f

    data class Box(val left: Int, val top: Int, val width: Int, val height: Int)

    fun logo(videoWidth: Int, videoHeight: Int, logoWidth: Int, logoHeight: Int, corner: Int, size: Int): Box {
        val fraction = SIZES[size.coerceIn(0, SIZES.lastIndex)].second
        val scale = minOf(
            videoWidth * fraction / logoWidth.coerceAtLeast(1),
            videoHeight * MAX_HEIGHT / logoHeight.coerceAtLeast(1),
        )
        val w = (logoWidth * scale).toInt().coerceAtLeast(1)
        val h = (logoHeight * scale).toInt().coerceAtLeast(1)
        val margin = (minOf(videoWidth, videoHeight) * MARGIN).toInt()
        val left = if (corner == 1 || corner == 3) margin else videoWidth - w - margin
        val top = if (corner >= 2) videoHeight - h - margin else margin
        return Box(left, top, w, h)
    }
}
