package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/** Gaya subtitle. Hanya memakai font bawaan Android, jadi APK tidak membesar. */
data class SubtitleStyle(val font: Int = 0, val color: Int = 0, val effect: Int = 0) {

    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("sub_font", font).putInt("sub_color", color).putInt("sub_effect", effect).apply()
    }

    /** Dipakai untuk video dan contoh di layar, supaya hasilnya sama. */
    fun draw(text: String, width: Int, textSize: Float): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSize
            typeface = Typeface.create(FONTS[this@SubtitleStyle.font].second, FONTS[this@SubtitleStyle.font].third)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val pad = (textSize * 0.4f).toInt() + 1
        val result = Bitmap.createBitmap(width + pad * 2, layout.height + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.translate(pad.toFloat(), pad.toFloat())

        if (effect == EFFECT_BOX) {
            val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 0, 0, 0) }
            val side = textSize * 0.25f
            for (i in 0 until layout.lineCount) {
                canvas.drawRect(
                    layout.getLineLeft(i) - side, layout.getLineTop(i).toFloat(),
                    layout.getLineRight(i) + side, layout.getLineBottom(i).toFloat(), box,
                )
            }
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = textSize * 0.18f
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = Color.BLACK
            if (effect == EFFECT_SHADOW) {
                paint.setShadowLayer(textSize * 0.12f, textSize * 0.08f, textSize * 0.1f, Color.BLACK)
            }
            layout.draw(canvas)
            paint.clearShadowLayer()
        }
        paint.style = Paint.Style.FILL
        paint.color = COLORS[this.color].second
        layout.draw(canvas)
        return result
    }

    companion object {
        private const val PREFS = "cukurmantep"
        private const val EFFECT_SHADOW = 0
        private const val EFFECT_BOX = 2

        /** Nama di layar, keluarga font sistem, gaya. */
        val FONTS = listOf(
            Triple("Tebal", "sans-serif", Typeface.BOLD),
            Triple("Ekstra tebal", "sans-serif-black", Typeface.NORMAL),
            Triple("Ramping", "sans-serif-condensed", Typeface.BOLD),
            Triple("Santai", "casual", Typeface.BOLD),
            Triple("Serif", "serif", Typeface.BOLD),
        )
        val COLORS = listOf(
            "Putih" to Color.WHITE,
            "Kuning" to Color.rgb(255, 221, 0),
            "Hijau" to Color.rgb(57, 255, 20),
            "Biru muda" to Color.rgb(0, 229, 255),
            "Merah" to Color.rgb(255, 59, 48),
        )
        val EFFECTS = listOf("Garis tepi + bayangan", "Garis tepi", "Kotak hitam")

        fun load(context: Context): SubtitleStyle {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return SubtitleStyle(
                p.getInt("sub_font", 0).coerceIn(FONTS.indices),
                p.getInt("sub_color", 0).coerceIn(COLORS.indices),
                p.getInt("sub_effect", 0).coerceIn(EFFECTS.indices),
            )
        }
    }
}
