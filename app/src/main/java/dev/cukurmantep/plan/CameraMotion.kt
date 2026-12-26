package dev.cukurmantep.plan

import kotlin.math.sin

/** Animasi kamera per bagian video: perbesaran dan geseran pada suatu waktu. */
object CameraMotion {
    val NAMES = listOf("Diam", "Zoom in", "Zoom out", "Geser ke kanan", "Geser ke kiri", "Zoom hentak", "Goyang")

    /** [scale] 1 = asli; [x], [y] geseran sebagai pecahan lebar dan tinggi bingkai. */
    data class Pose(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

    /** [ms] = lama sejak bagian mulai, [length] = lama bagian (ms). */
    fun at(kind: Int, ms: Long, length: Long): Pose {
        if (kind == 0 || length <= 0) return Pose()
        val t = (ms.toFloat() / length).coerceIn(0f, 1f)
        return when (kind) {
            1 -> Pose(1f + 0.25f * t)
            2 -> Pose(1.25f - 0.25f * t)
            // Diperbesar sedikit supaya tepinya tidak kelihatan saat digeser.
            3 -> Pose(1.2f, -0.08f + 0.16f * t)
            4 -> Pose(1.2f, 0.08f - 0.16f * t)
            5 -> Pose(1f + 0.25f * (ms / 250f).coerceIn(0f, 1f))
            6 -> Pose(1.08f, 0.015f * sin(ms / 70f), 0.012f * sin(ms / 53f))
            else -> Pose()
        }
    }
}
