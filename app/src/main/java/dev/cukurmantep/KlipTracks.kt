package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/** Trek tampilan untuk Tata letak: isi cetakan dan video contoh. Hanya bisa diketuk untuk pindah waktu. */
class KlipTracks(context: Context, private val onSeek: (Float) -> Unit) : View(context) {
    var fraction = 0f
    var hasText = false
    var hasImage = false
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val names = listOf("Teks", "Gambar", "Video contoh", "Audio")
    private val colors = listOf("#FFD6A5", "#BDE0FE", "#F9B9DD", "#CDEAC0")

    override fun onDraw(canvas: Canvas) {
        val left = 84 * d
        val lane = height / 4f
        paint.textSize = 11 * d
        canvas.drawColor(Color.parseColor("#1F2C3C"))
        names.forEachIndexed { i, name ->
            val top = i * lane
            paint.color = Color.parseColor("#344457")
            canvas.drawRect(left, top + d, width.toFloat(), top + lane - d, paint)
            val filled = when (i) {
                0 -> hasText
                1 -> hasImage
                else -> true
            }
            if (filled) {
                paint.color = Color.parseColor(colors[i])
                canvas.drawRoundRect(left, top + 2 * d, width.toFloat(), top + lane - 2 * d, 6 * d, 6 * d, paint)
            }
            paint.color = Color.parseColor("#EAF1F8")
            canvas.drawText(name, 6 * d, top + lane / 2 + 4 * d, paint)
        }
        paint.color = Color.parseColor("#F04BAF")
        val x = left + (width - left) * fraction
        canvas.drawRect(x - d, 0f, x + d, height.toFloat(), paint)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val left = 84 * d
        if (event.x >= left) onSeek(((event.x - left) / (width - left)).coerceIn(0f, 1f))
        return true
    }
}
