package dev.cukurmantep.plan

/** Kanvas hasil editor: rasio, cara mengisi, resolusi, dan kualitas. Kotlin murni. */
object EditCanvas {
    val RATIO_NAMES = listOf("Asli", "9:16", "16:9", "1:1", "Manual")
    private val RATIOS = listOf(0f, 9f / 16f, 16f / 9f, 1f)

    /** Nomor pilihan rasio yang lebar dan tingginya diisi sendiri. */
    const val MANUAL = 4

    /** 0 = ikut video asli. */
    val RESOLUTIONS = listOf(0, 480, 720, 1080)
    val QUALITY_NAMES = listOf("Otomatis", "Rendah", "Sedang", "Tinggi")
    private val BITS_PER_PIXEL = listOf(0.0, 0.07, 0.1, 0.15)

    data class Choice(
        val ratio: Int = 0,
        /** true: video memenuhi kanvas (tepi terpotong); false: video utuh. */
        val crop: Boolean = false,
        /** 0..100, bagian mana yang dipertahankan saat terpotong. */
        val position: Int = 50,
        val resolution: Int = 0,
        val quality: Int = 0,
        val manualWidth: Int = 4,
        val manualHeight: Int = 5,
    )

    /** Lebar/tinggi kanvas untuk video asli berasio [source]. */
    fun frameRatio(choice: Choice, source: Float): Float {
        // Dibatasi 2:5 sampai 5:2 supaya encoder HP sanggup.
        if (choice.ratio == MANUAL) {
            return (choice.manualWidth.toFloat() / choice.manualHeight.coerceAtLeast(1)).coerceIn(0.4f, 2.5f)
        }
        return RATIOS.getOrElse(choice.ratio) { 0f }.takeIf { it > 0 } ?: source
    }

    private fun even(value: Float) = (value.toInt() + 1) / 2 * 2

    /**
     * Ukuran hasil (lebar, tinggi). null = biarkan ukuran asli, hanya bila rasio dan resolusi
     * sama-sama "Asli" dan tidak ada bagian yang diputar.
     */
    fun size(choice: Choice, sourceWidth: Int, sourceHeight: Int, rotated: Boolean): Pair<Int, Int>? {
        if (sourceWidth <= 0 || sourceHeight <= 0) return null
        if (choice.ratio == 0 && choice.resolution == 0 && !rotated) return null
        val ratio = frameRatio(choice, sourceWidth.toFloat() / sourceHeight)
        val short = when {
            choice.resolution > 0 -> choice.resolution
            choice.ratio > 0 -> 720
            else -> minOf(sourceWidth, sourceHeight)
        }
        return if (ratio >= 1) even(short * ratio) to even(short.toFloat())
        else even(short.toFloat()) to even(short / ratio)
    }

    /** Area yang diambil saat video ([source]) dipotong menjadi kanvas [target]. */
    fun cropArea(source: Float, target: Float, position: Float): Framing.Area {
        if (source > target) {
            val span = 2f * target / source
            val left = -1f + (2f - span) * position.coerceIn(0f, 1f)
            return Framing.Area(left, left + span, -1f, 1f)
        }
        val half = source / target
        return Framing.Area(-1f, 1f, -half, half)
    }

    /** Bit per detik untuk video; 0 = biarkan encoder memilih. */
    fun bitrate(quality: Int, width: Int, height: Int): Int =
        (width.toLong() * height * 30 * BITS_PER_PIXEL.getOrElse(quality) { 0.0 }).toInt()

    /** Perkiraan ukuran berkas dalam MB (video + audio 128 kbps). */
    fun megabytes(bitrate: Int, durationMs: Long): Double = (bitrate + 128_000) / 8.0 * durationMs / 1000 / 1_000_000
}
