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
    private val label get() = 124 * density

    override fun onDraw(canvas: Canvas) {
        val total = EditParts.total(parts).coerceAtLeast(1)
        val top = 18 * density
        val lane = (height - top) / Layers.NAMES.size
        val start = label
        val span = width - start
        val gap = density
        paint.textSize = 11 * density
        canvas.drawColor(Color.parseColor("#1E2624"))
        paint.color = Color.WHITE
        canvas.drawText("${CutList.time(playhead)} / ${CutList.time(total)}", start, 13 * density, paint)
        fun middle(row: Int) = top + row * lane + lane / 2 + 4 * density
        Layers.NAMES.forEachIndexed { i, name ->
            val y = top + i * lane
            paint.color = Color.parseColor("#2C3633")
            canvas.drawRect(start, y + gap, width.toFloat(), y + lane, paint)
            paint.color = Color.WHITE
            canvas.drawText(name, 4 * density, middle(i), paint)
            if (i == Layers.VIDEO2) return@forEachIndexed
            if (i >= Layers.VIDEO) canvas.drawText("♪${Layers.volume(context, i)}", 58 * density, middle(i), paint)
            paint.color = Color.parseColor(if (Layers.on(context, i)) "#43A047" else "#E53935")
            canvas.drawCircle(108 * density, y + lane / 2, minOf(8 * density, lane / 3), paint)
        }
        fun bar(row: Int, from: Float, to: Float, color: String, text: String) {
            val y = top + row * lane
            paint.color = if (Layers.on(context, row)) Color.parseColor(color) else Color.parseColor("#616161")
            canvas.drawRect(from, y + gap, to, y + lane, paint)
            paint.color = Color.BLACK
            if (to - from > paint.measureText(text) + 8 * density) canvas.drawText(text, from + 4 * density, middle(row), paint)
        }
        val end = width.toFloat()
        if (hasAsset) bar(Layers.IMAGE, start, end, "#90CAF9", "Gambar")
        if (hasText) bar(Layers.TEXT, start, end, "#FFD54F", "Teks")
        var at = 0L
        parts.forEachIndexed { i, p ->
            val left = start + at.toFloat() / total * span
            at += p.length
            val right = start + at.toFloat() / total * span
            bar(Layers.VIDEO, left + density, right - density, if (i == selected) "#F48FB1" else "#80A8A0", "${i + 1}")
        }
        if (Layers.file(context, Layers.SOUND) != null) bar(Layers.SOUND, start, start + span / 4, "#CE93D8", "Sound")
        if (Layers.file(context, Layers.MUSIC) != null) bar(Layers.MUSIC, start, end, "#FFAB91", "Musik (diulang)")
        paint.color = Color.parseColor("#9AA5A2")
        canvas.drawText("Belum aktif", start + 6 * density, middle(Layers.VIDEO2), paint)
        paint.color = Color.RED
        val x = start + playhead.toFloat() / total * span
        canvas.drawRect(x - density, top - 2 * density, x + density, height.toFloat(), paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.x < label) {
            val top = 18 * density
            val row = ((event.y - top) / ((height - top) / Layers.NAMES.size)).toInt()
            if (event.y > top && row in Layers.NAMES.indices && row != Layers.VIDEO2 && !ExportState.running) {
                if (event.x > 94 * density) Layers.toggle(context, row)
                else if (event.x > 54 * density && row >= Layers.VIDEO) Layers.nextVolume(context, row)
                invalidate()
            }
        } else if (event.x >= label &&
            (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE)
        ) {
            val total = EditParts.total(parts)
            val fraction = (event.x - label) / (width - label).coerceAtLeast(1f)
            onSeek((fraction * total).toLong().coerceIn(0L, total))
        }
        return true
    }
}
