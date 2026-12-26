package dev.cukurmantep.plan

/**
 * Letak dek trek + garis waktu di editor: posisi (dp), skala, dan tinggi (persen dari bawaan).
 * [free] false = seperti biasa, posisi dan ukuran terkunci. true = bebas diatur seperti HUD,
 * supaya editor nyaman: dek bisa digeser dan diperbesar atau diperkecil.
 *
 * Semua nilai sudah dijinakkan di sini, jadi layar tinggal memakainya.
 */
data class EditDeck(
    val free: Boolean = false,
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    val height: Int = 100,
) {
    /** Geser dek sejauh [dx], [dy] dp; sebagian dek dijaga tetap di layar. */
    fun moved(dx: Float, dy: Float, boxWidth: Float, boxHeight: Float): EditDeck = copy(
        x = (x + dx).coerceIn(-limit(boxWidth), limit(boxWidth)),
        y = (y + dy).coerceIn(-limit(boxHeight), limit(boxHeight)),
    )

    /** Cubit untuk memperbesar atau memperkecil dek. */
    fun scaled(factor: Float): EditDeck = copy(
        scale = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE),
    )

    /** Tinggi trek dan garis waktu dalam persen; ruangnya cukup untuk banyak trek. */
    fun taller(percent: Int): EditDeck = copy(height = percent.coerceIn(MIN_HEIGHT, MAX_HEIGHT))

    /** Kembali ke posisi dan ukuran awal; mode bebas tidak diubah. */
    fun reset(): EditDeck = copy(x = 0f, y = 0f, scale = 1f, height = 100)

    /**
     * Pengaturan "Fix Trek dan timeline". Menyalakannya membebaskan dek; mematikannya
     * mengunci dek kembali di tempat dan ukuran semula.
     */
    fun adjustable(on: Boolean): EditDeck = when {
        on == free -> this
        on -> copy(free = true)
        else -> reset().copy(free = false)
    }

    companion object {
        /** Batas skala: cukup kecil untuk memuat banyak trek, cukup besar untuk trek gemuk. */
        const val MIN_SCALE = 0.6f
        const val MAX_SCALE = 1.8f
        const val MIN_HEIGHT = 100
        const val MAX_HEIGHT = 220

        /** Bagian dek yang boleh keluar layar; lebih dari ini pegangan dek bisa hilang. */
        const val KEEP = 0.35f

        fun limit(size: Float): Float = (size * KEEP).coerceAtLeast(0f)

        /**
         * Besar tinggi trek (persen dari [base]) yang masih muat di layar setinggi [screenDp],
         * supaya dek tidak menelan pratinjau dan tombol lainnya. Tidak pernah di bawah 100.
         */
        fun fitHeight(screenDp: Int, base: Int, share: Float): Int {
            if (screenDp <= 0 || base <= 0 || share <= 0f) return MIN_HEIGHT
            val cap = (screenDp * share * 100f / base).toInt()
            return cap.coerceIn(MIN_HEIGHT, MAX_HEIGHT)
        }
    }
}
