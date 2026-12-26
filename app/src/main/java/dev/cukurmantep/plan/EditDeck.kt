package dev.cukurmantep.plan

/**
 * Mode jempol untuk dek editor. Tombol jadi patokan: tinggi tiap trek sama dengan tinggi tombol
 * di sampingnya. [free] false = tampilan bawaan.
 */
data class EditDeck(val free: Boolean = false, val width: Int = MEDIUM, val height: Int = MEDIUM) {
    fun adjustable(on: Boolean): EditDeck = copy(free = on)

    companion object {
        const val SMALL = 56
        const val MEDIUM = 68
        const val BIG = 80
        const val MIN = 40
        const val MAX = 120

        /** Lebar tombol terbesar yang masih menyisakan ruang untuk garis waktu. */
        fun maxWidth(screenWidthDp: Int): Int = ((screenWidthDp - 352) / 4).coerceIn(MIN, MAX)

        /** Mistar (20) dan tempat sampah (56) pada garis waktu, dalam dp. */
        const val TOP = 20
        const val BOTTOM = 56

        /**
         * Tinggi satu tombol (dp): pilihan pengguna, dikecilkan bila layarnya tidak cukup.
         * [rows] = jumlah baris tombol yang bertumpuk di dalam dek.
         */
        fun fit(chosen: Int, screenDp: Int, rows: Int): Int {
            val room = (screenDp * 55 / 100 - TOP - BOTTOM) / rows
            return chosen.coerceAtMost(room).coerceAtLeast(MIN)
        }
    }
}
