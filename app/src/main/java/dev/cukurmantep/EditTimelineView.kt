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

    override fun onDraw(canvas: Canvas) {
        val total = EditParts.total(parts).coerceAtLeast(1)
        val top = 16 * density
        var at = 0L
        paint.textSize = 11 * density
        parts.forEachIndexed { i, p ->
            val left = at.toFloat() / total * width
            at += p.length
            val right = at.toFloat() / total * width
            paint.color = Color.parseColor(if (i == selected) "#F48FB1" else "#80A8A0")
            canvas.drawRect(left + density, top, right - density, height.toFloat(), paint)
            paint.color = Color.BLACK
            val label = "${i + 1}"
            if (right - left > paint.measureText(label) + 4 * density) {
                canvas.drawText(label, left + 4 * density, height - 6 * density, paint)
            }
        }
        paint.color = Color.parseColor("#5A6663")
        canvas.drawText("${CutList.time(playhead)} / ${CutList.time(total)}", 0f, 11 * density, paint)
        paint.color = Color.RED
        val x = playhead.toFloat() / total * width
        canvas.drawRect(x - density, top - 2 * density, x + density, height.toFloat(), paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
            val total = EditParts.total(parts)
            onSeek((event.x / width.coerceAtLeast(1) * total).toLong().coerceIn(0L, total))
        }
        return true
    }
}
