package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint

/** Animasi masuk untuk teks: diketik seperti komputer, atau berputar 3D. */
object TextAnim {
    const val NONE = 0
    const val TYPE = 1
    const val FLIP = 2
    const val WIPE = 3
    const val SLIDE = 4
    val NAMES = listOf("Tanpa animasi", "Mesin tik", "Putar 3D", "Sapuan (wipe)", "Geser dari kiri")

    private const val PER_CHAR = 90L
    private const val FLIP_MS = 700L

    /** Lama animasi (ms); paling lama 80% dari waktu tampil teks. */
    fun duration(kind: Int, lines: List<String>, shown: Long): Long {
        val wanted = when (kind) {
            TYPE -> lines.sumOf { it.length } * PER_CHAR
            FLIP, WIPE, SLIDE -> FLIP_MS
            else -> 0L
        }
        return if (shown > 0) minOf(wanted, shown * 8 / 10) else wanted
    }

    /** Langkah animasi pada [ms]; gambar hanya perlu dibuat ulang bila langkahnya berubah. */
    fun step(kind: Int, lines: List<String>, ms: Long, shown: Long): Int {
        val length = duration(kind, lines, shown)
        if (length <= 0 || ms >= length) return -1
        val total = if (kind == TYPE) lines.sumOf { it.length } else 20
        return (ms.coerceAtLeast(0) * total / length).toInt()
    }

    /** Gambar pada langkah [step], seukuran [full] supaya posisinya tidak bergeser. */
    fun frame(context: Context, kind: Int, lines: List<String>, step: Int, full: Bitmap, width: Int, height: Int, preset: Int = 0, look: String = "", zoom: Float = 1f): Bitmap {
        if (step < 0) return full
        val result = Bitmap.createBitmap(full.width, full.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        if (kind == TYPE) {
            var left = step + 1
            val typed = lines.mapNotNull { line ->
                val part = line.take(left.coerceAtLeast(0))
                left -= line.length
                part.takeIf { it.isNotEmpty() }
            }
            if (typed.isNotEmpty()) {
                val part = HeaderOverlay.render(context, typed, width, height, preset, look, zoom)
                // Headline rata kiri; teks biasa rata tengah.
                canvas.drawBitmap(part, if (preset > 0) 0f else (full.width - part.width) / 2f, 0f, null)
                part.recycle()
            }
        } else if (kind == WIPE || kind == SLIDE) {
            val p = step / 20f
            val eased = 1f - (1f - p) * (1f - p)
            if (kind == WIPE) {
                // Garis tegak tampil dulu, lalu sorotan tersapu dari kiri.
                canvas.clipRect(0f, 0f, full.width * (0.04f + 0.96f * eased), full.height.toFloat())
                canvas.drawBitmap(full, 0f, 0f, null)
            } else {
                canvas.drawBitmap(full, -full.width * (1f - eased), 0f, null)
            }
        } else {
            val part = step / 20f
            val camera = Camera()
            camera.rotateY(-90f * (1f - part) * (1f - part))
            val matrix = Matrix()
            camera.getMatrix(matrix)
            matrix.preTranslate(-full.width / 2f, -full.height / 2f)
            val zoom = 0.6f + 0.4f * part
            matrix.postScale(zoom, zoom)
            matrix.postTranslate(full.width / 2f, full.height / 2f)
            canvas.drawBitmap(full, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        return result
    }
}
