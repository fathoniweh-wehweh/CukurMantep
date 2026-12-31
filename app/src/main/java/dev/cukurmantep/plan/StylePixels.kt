package dev.cukurmantep.plan

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * Nuansa video untuk gambar di memori (klip trek tambahan), rumusnya sama dengan shader di StyleFx.
 * Warna ARGB, baris paling atas lebih dulu. Kotlin murni.
 */
object StylePixels {
    private fun luma(r: Float, g: Float, b: Float) = 0.299f * r + 0.587f * g + 0.114f * b

    fun apply(source: IntArray, width: Int, height: Int, style: Int, time: Float): IntArray {
        if (style == 0) return source
        val step = maxOf(1, minOf(width, height) / 720)
        val edges = style == 5 || style == 6
        val light = if (!edges) FloatArray(0) else FloatArray(source.size) {
            val p = source[it]
            luma((p shr 16 and 255) / 255f, (p shr 8 and 255) / 255f, (p and 255) / 255f)
        }
        val out = IntArray(source.size)
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            val p = source[i]
            var r = (p shr 16 and 255) / 255f
            var g = (p shr 8 and 255) / 255f
            var b = (p and 255) / 255f
            if (style == 8) {
                r = (source[y * width + minOf(width - 1, x + 3 * step)] shr 16 and 255) / 255f
                b = (source[y * width + maxOf(0, x - 3 * step)] and 255) / 255f
            }
            val l = luma(r, g, b)
            val edge = if (!edges) 0f else
                abs(light[y * width + maxOf(0, x - step)] - light[y * width + minOf(width - 1, x + step)]) +
                    abs(light[maxOf(0, y - step) * width + x] - light[minOf(height - 1, y + step) * width + x])
            // Koordinat 0..1 dengan y ke atas, sama dengan shader.
            val u = (x + 0.5f) / width
            val v = 1f - (y + 0.5f) / height
            when (style) {
                1 -> {
                    val d = (u - 0.5f) * (u - 0.5f) + (v - 0.5f) * (v - 0.5f)
                    val wave = sin((u + time) * 12.9898f + (v + time) * 78.233f) * 43758.547f
                    val grain = (wave - floor(wave) - 0.5f) * 0.12f
                    val shade = 1f - 0.9f * d
                    r = (l * 1.12f + 0.04f) * shade + grain
                    g = (l * 0.95f + 0.04f) * shade + grain
                    b = (l * 0.72f + 0.04f) * shade + grain
                }
                2 -> { r = (l - 0.5f) * 1.35f + 0.5f; g = r; b = r }
                3 -> {
                    r = (l + (r - l) * 0.9f) * 1.12f + 0.02f
                    g = l + (g - l) * 0.9f + 0.02f
                    b = (l + (b - l) * 0.9f) * 0.82f + 0.02f
                }
                4 -> {
                    r = ((r - 0.5f) * 1.08f + 0.5f) * 0.86f
                    g = (g - 0.5f) * 1.08f + 0.5f
                    b = ((b - 0.5f) * 1.08f + 0.5f) * 1.16f
                }
                5 -> {
                    r = floor(r * 5f + 0.5f) / 5f
                    g = floor(g * 5f + 0.5f) / 5f
                    b = floor(b * 5f + 0.5f) / 5f
                    val m = luma(r, g, b)
                    val keep = if (edge >= 0.2f) 0.15f else 1f
                    r = (m + (r - m) * 1.35f) * keep
                    g = (m + (g - m) * 1.35f) * keep
                    b = (m + (b - m) * 1.35f) * keep
                }
                6 -> {
                    val ink = 1f - (edge * 3.5f).coerceIn(0f, 1f)
                    r = ink * 0.98f
                    g = ink * 0.97f
                    b = ink * 0.93f
                }
                7 -> { r = 1f - r; g = 1f - g; b = 1f - b }
                8 -> {
                    val line = 0.9f + 0.1f * sin(v * 900f)
                    r = (l + (r - l) * 0.75f) * line + 0.03f
                    g = (l + (g - l) * 0.75f) * line + 0.03f
                    b = (l + (b - l) * 0.75f) * line + 0.03f
                }
            }
            fun byte(c: Float) = (c.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            out[i] = (p and (255 shl 24)) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
        }
        return out
    }
}
