package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.Ruler
import kotlin.math.abs

/**
 * Garis waktu berisi blok potongan. Dipakai dua kali: seluruh video (ketuk untuk memilih)
 * dan tampilan dekat satu klip ([draggable], tepi blok bisa digeser).
 */
class TimelineView(context: Context, private val draggable: Boolean) : View(context) {
    var from = 0L
    var to = 1L
    var cuts: List<Cut> = emptyList()
    var selected = -1
    var playhead = 0L
    /** Rentang yang sudah dirender jadi klip, ditandai kuning. */
    var used: List<LongRange> = emptyList()

    var onSeek: (Long) -> Unit = {}
    var onEdge: (start: Boolean, ms: Long) -> Unit = { _, _ -> }
    var onRelease: () -> Unit = {}

    private var edge = 0 // 0 = tidak ada, 1 = awal, 2 = akhir
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    private fun x(ms: Long) = (ms - from).toFloat() / (to - from).coerceAtLeast(1) * width

    override fun onDraw(canvas: Canvas) {
        // Bagian bawah dipakai mistar waktu.
        val h = height - RULER * density
        paint.color = Color.parseColor("#DCE3E1")
        canvas.drawRect(0f, h * 0.2f, width.toFloat(), h * 0.8f, paint)
        paint.textSize = 12 * density
        paint.textAlign = Paint.Align.CENTER
        cuts.forEachIndexed { i, c ->
            val left = x(c.startMs)
            val right = x(c.endMs)
            paint.color = Color.parseColor(when {
                i == selected -> "#F48FB1"
                i % 2 == 0 -> "#80A8A0"
                else -> "#5F8F86"
            })
            canvas.drawRect(left, h * 0.2f, maxOf(right, left + 2 * density), h * 0.8f, paint)
        }
        paint.color = Color.parseColor("#FBC02D")
        for (r in used) canvas.drawRect(x(r.first), h * 0.2f, x(r.last), h * 0.8f, paint)
        cuts.forEachIndexed { i, c ->
            val left = x(c.startMs)
            val right = x(c.endMs)
            val yellow = used.any { minOf(it.last, c.endMs) - maxOf(it.first, c.startMs) > (c.endMs - c.startMs) / 2 }
            // Garis bawah pink tua supaya klip terpilih tetap terlihat walau sudah kuning.
            if (i == selected) {
                paint.color = Color.parseColor("#C2185B")
                canvas.drawRect(left, h * 0.66f, right, h * 0.8f, paint)
            }
            // Sekat antar potongan.
            paint.color = Color.WHITE
            canvas.drawRect(left, h * 0.2f, left + density, h * 0.8f, paint)
            val label = if (draggable) "Clip ${i + 1}" else "${i + 1}"
            if (right - left > paint.measureText(label)) {
                paint.color = if (yellow || i == selected) Color.BLACK else Color.WHITE
                canvas.drawText(label, (left + right) / 2, h / 2 + 4 * density, paint)
            }
            if (draggable && i == selected) {
                paint.color = Color.parseColor("#C2185B")
                canvas.drawRect(left - 4 * density, 0f, left + 4 * density, h, paint)
                canvas.drawRect(right - 4 * density, 0f, right + 4 * density, h, paint)
            }
        }
        paint.color = Color.RED
        val p = x(playhead)
        canvas.drawRect(p - density, 0f, p + density, h, paint)
        drawRuler(canvas, h)
    }

    private fun drawRuler(canvas: Canvas, top: Float) {
        val span = (to - from).coerceAtLeast(1)
        val step = Ruler.step(span, width.toFloat(), 64 * density)
        paint.color = Color.parseColor("#5A6663")
        paint.textSize = 10 * density
        // Garis kecil lima kali lebih rapat daripada angkanya.
        val small = step / 5
        var ms = (from + small - 1) / small * small
        while (ms <= to) {
            val at = x(ms).coerceIn(0f, width - density)
            val major = ms % step == 0L
            canvas.drawRect(at, top, at + density, top + (if (major) 5 else 3) * density, paint)
            if (major) {
                val label = CutList.time(ms)
                val half = paint.measureText(label) / 2
                // Angka di ujung digeser ke dalam supaya tidak terpotong.
                canvas.drawText(label, at.coerceIn(half, maxOf(half, width - half)), height - 2 * density, paint)
            }
            ms += small
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val ms = (from + (e.x / width.coerceAtLeast(1) * (to - from)).toLong()).coerceIn(from, to)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                edge = 0
                val c = cuts.getOrNull(selected)
                if (draggable && c != null) {
                    val a = abs(e.x - x(c.startMs))
                    val b = abs(e.x - x(c.endMs))
                    if (minOf(a, b) < 24 * density) edge = if (a <= b) 1 else 2
                }
                if (edge == 0) onSeek(ms)
            }
            MotionEvent.ACTION_MOVE -> if (edge != 0) onEdge(edge == 1, ms) else onSeek(ms)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                edge = 0
                onRelease()
            }
        }
        return true
    }

    private companion object {
        /** Tinggi mistar dalam dp. */
        const val RULER = 18
    }
}
