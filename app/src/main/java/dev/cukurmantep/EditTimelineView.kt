package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.EditParts

/** Garis waktu editor: bagian-bagian hasil sambungan. Ketuk atau geser untuk pindah posisi. */
class EditTimelineView(context: Context) : View(context) {
    var parts: List<EditParts.Part> = emptyList()
    var selected = 0
    var playhead = 0L
    var onSeek: (Long) -> Unit = {}

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    var hasText = false
    var hasAsset = false
    private val label get() = 52 * density

    override fun onDraw(canvas: Canvas) {
        val total = EditParts.total(parts).coerceAtLeast(1)
        val top = 18 * density
        val lane = (height - top) / 4
        val start = label
        val span = width - start
        val gap = 2 * density
        paint.textSize = 11 * density
        canvas.drawColor(Color.parseColor("#1E2624"))
        paint.color = Color.WHITE
        canvas.drawText("${CutList.time(playhead)} / ${CutList.time(total)}", start, 13 * density, paint)
        listOf("Teks", "Aset", "Video", "Musik").forEachIndexed { i, name ->
            val y = top + i * lane
            paint.color = Color.parseColor("#2C3633")
            canvas.drawRect(start, y + gap, width.toFloat(), y + lane, paint)
            paint.color = Color.WHITE
            canvas.drawText(name, 6 * density, y + lane / 2 + 4 * density, paint)
        }
        fun bar(row: Int, from: Float, to: Float, color: String, text: String) {
            val y = top + row * lane
            paint.color = Color.parseColor(color)
            canvas.drawRect(from, y + gap, to, y + lane, paint)
            paint.color = Color.BLACK
            if (to - from > paint.measureText(text) + 8 * density) {
                canvas.drawText(text, from + 4 * density, y + lane / 2 + 4 * density, paint)
            }
        }
        if (hasText) bar(0, start, width.toFloat(), "#FFD54F", "Teks sepanjang video")
        if (hasAsset) bar(1, start, width.toFloat(), "#90CAF9", "Gambar/logo sepanjang video")
        var at = 0L
        parts.forEachIndexed { i, p ->
            val left = start + at.toFloat() / total * span
            at += p.length
            val right = start + at.toFloat() / total * span
            bar(2, left + density, right - density, if (i == selected) "#F48FB1" else "#80A8A0", "${i + 1}")
        }
        paint.color = Color.parseColor("#9AA5A2")
        canvas.drawText("Belum aktif", start + 6 * density, top + 3 * lane + lane / 2 + 4 * density, paint)
        paint.color = Color.RED
        val x = start + playhead.toFloat() / total * span
        canvas.drawRect(x - density, top - 2 * density, x + density, height.toFloat(), paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
            val total = EditParts.total(parts)
            val fraction = (event.x - label) / (width - label).coerceAtLeast(1f)
            onSeek((fraction * total).toLong().coerceIn(0L, total))
        }
        return true
    }
}
