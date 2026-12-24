package dev.cukurmantep.plan

/** Jarak angka pada mistar garis waktu. Kotlin murni. */
object Ruler {
    private val STEPS = listOf(1L, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200).map { it * 1000 }

    /** Jarak terkecil yang membuat dua angka berjauhan minimal [minGap] piksel. */
    fun step(spanMs: Long, width: Float, minGap: Float): Long =
        STEPS.firstOrNull { width * it / spanMs.coerceAtLeast(1) >= minGap } ?: STEPS.last()
}
