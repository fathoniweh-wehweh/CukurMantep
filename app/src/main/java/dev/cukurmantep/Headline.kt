package dev.cukurmantep

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface

/** Gaya lower third / headline: sorotan per baris, garis tegak, dan tanda kutip. */
object Headline {
    val NAMES = listOf("Teks biasa", "Headline kutipan", "Sorot kuning", "Breaking merah", "Garis aksen")

    private class Look(val box: Int, val ink: Int, val bar: Int, val quote: Boolean, val anim: Int)

    private val LOOKS = listOf(
        Look(0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFFFFFFF.toInt(), true, TextAnim.WIPE),
        Look(0xFFFFD60A.toInt(), 0xFF111111.toInt(), 0xFFFFD60A.toInt(), false, TextAnim.SLIDE),
        Look(0xFFD7141E.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), false, TextAnim.WIPE),
        Look(0, 0xFFFFFFFF.toInt(), 0xFF10CBB8.toInt(), false, TextAnim.SLIDE),
    )

    /** Animasi masuk bawaan gaya ini. */
    fun anim(preset: Int) = LOOKS.getOrNull(preset - 1)?.anim ?: TextAnim.NONE

    fun render(
        preset: Int, lines: List<String>, videoWidth: Int, videoHeight: Int, font: Typeface? = null, scale: Float = 1f,
    ): Bitmap {
        val look = LOOKS[(preset - 1).coerceIn(0, LOOKS.lastIndex)]
        val size = minOf(videoWidth, videoHeight) * 0.05f * scale
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = font ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        // Dibungkus per kata supaya tiap baris punya kotak sorotnya sendiri.
        val room = videoWidth * 0.8f
        val rows = lines.flatMap { line ->
            val out = ArrayList<String>()
            var now = ""
            for (word in line.split(' ')) {
                val next = if (now.isEmpty()) word else "$now $word"
                if (now.isNotEmpty() && paint.measureText(next) > room) {
                    out.add(now)
                    now = word
                } else now = next
            }
            out.add(now)
            out
        }
        val pad = size * 0.3f
        val bar = size * 0.18f
        val gap = size * 0.16f
        val height = size * 1.42f
        val top = if (look.quote) size * 1.1f else 0f
        val left = bar + gap
        val wide = left + rows.maxOf { paint.measureText(it) } + pad * 2
        val bitmap = Bitmap.createBitmap(
            wide.toInt().coerceAtLeast(1), (top + rows.size * height).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        if (look.quote) {
            fill.color = look.box
            fill.textSize = size * 2.6f
            fill.typeface = paint.typeface
            canvas.drawText("\u201c", left, size * 1.9f, fill)
        }
        fill.color = look.bar
        canvas.drawRect(0f, top, bar, top + rows.size * height, fill)
        if (look.box == 0) paint.setShadowLayer(size * 0.14f, 0f, size * 0.06f, 0xFF000000.toInt())
        rows.forEachIndexed { i, row ->
            val y = top + i * height
            if (look.box != 0) {
                fill.color = look.box
                canvas.drawRect(left, y + size * 0.04f, left + paint.measureText(row) + pad * 2, y + height - size * 0.04f, fill)
            }
            paint.color = look.ink
            canvas.drawText(row, left + pad, y + height / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        }
        return bitmap
    }
}
