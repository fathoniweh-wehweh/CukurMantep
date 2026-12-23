package dev.cukurmantep.plan

/** Bingkai video hasil. Dipakai sama persis oleh pratinjau dan render. Kotlin murni. */
object Framing {
    const val ORIGINAL = 0
    const val CROP = 1
    const val FIT = 2
    val NAMES = listOf("Asli", "9:16 potong", "9:16 utuh")

    const val TARGET = 9f / 16f
    const val WIDTH = 720
    const val HEIGHT = 1280

    /** Area yang diambil dalam koordinat -1..1 (bawah = -1, atas = 1). */
    data class Area(val left: Float, val right: Float, val bottom: Float, val top: Float)

    /** [ratio] = lebar/tinggi video asli; [position] 0 = paling kiri, 1 = paling kanan. */
    fun cropArea(ratio: Float, position: Float): Area {
        if (ratio > TARGET) {
            val span = 2f * TARGET / ratio
            val left = -1f + (2f - span) * position.coerceIn(0f, 1f)
            return Area(left, left + span, -1f, 1f)
        }
        // Video lebih ramping dari 9:16: atas dan bawah dipotong sama banyak.
        val half = ratio / TARGET
        return Area(-1f, 1f, -half, half)
    }
}
