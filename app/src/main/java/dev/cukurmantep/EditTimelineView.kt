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
    private val label get() = 128 * density
    var onRemove: (Int) -> Unit = {}

    private class Row(val id: Int, val name: String, val removable: Boolean)

    private fun rows(): List<Row> {
        val list = ArrayList<Row>()
        if (hasAsset) list += Row(Layers.IMAGE, "Gambar", true)
        if (hasText) list += Row(Layers.TEXT, "Teks", false)
        list += Row(Layers.VIDEO, "Video 1", false)
        Layers.audio(context).forEach { list += Row(it.id, Layers.name(context, it), true) }
        return list
    }

    private fun laneHeight(count: Int) = (height - 18 * density) / maxOf(count, 4)

    override fun onDraw(canvas: Canvas) {
        val total = EditParts.total(parts).coerceAtLeast(1)
        val rows = rows()
        val top = 18 * density
        val lane = laneHeight(rows.size)
        val start = label
        val span = width - start
        val end = width.toFloat()
        paint.textSize = 11 * density
        canvas.drawColor(Color.parseColor("#1E2624"))
        paint.color = Color.WHITE
        canvas.drawText("${CutList.time(playhead)} / ${CutList.time(total)}", start, 13 * density, paint)
        rows.forEachIndexed { i, row ->
            val y = top + i * lane
            val middle = y + lane / 2 + 4 * density
            val on = Layers.on(context, row.id)
            paint.color = Color.parseColor("#2C3633")
            canvas.drawRect(start, y + density, end, y + lane, paint)
            paint.color = Color.WHITE
            if (row.removable) canvas.drawText("−", 5 * density, middle, paint)
            canvas.drawText(row.name, 18 * density, middle, paint)
            if (row.id >= Layers.VIDEO) canvas.drawText("♪${Layers.volume(context, row.id)}", 70 * density, middle, paint)
            paint.color = Color.parseColor(if (on) "#43A047" else "#E53935")
            canvas.drawCircle(114 * density, y + lane / 2, minOf(8 * density, lane / 3), paint)
            fun bar(from: Float, to: Float, color: String, text: String) {
                paint.color = Color.parseColor(if (on) color else "#616161")
                canvas.drawRect(from, y + density, to, y + lane, paint)
                paint.color = Color.BLACK
                if (to - from > paint.measureText(text) + 8 * density) canvas.drawText(text, from + 4 * density, middle, paint)
            }
            when (row.id) {
                Layers.IMAGE -> bar(start, end, "#90CAF9", "Gambar")
                Layers.TEXT -> bar(start, end, "#FFD54F", "Teks")
                Layers.VIDEO -> {
                    var at = 0L
                    parts.forEachIndexed { n, p ->
                        val left = start + at.toFloat() / total * span
                        at += p.length
                        val right = start + at.toFloat() / total * span
                        bar(left + density, right - density, if (n == selected) "#F48FB1" else "#80A8A0", "${n + 1}")
                    }
                }
                else -> if (row.name.startsWith("Musik")) bar(start, end, "#FFAB91", "Diulang")
                    else bar(start, start + span / 4, "#CE93D8", "Sekali")
            }
        }
        paint.color = Color.RED
        val x = start + playhead.toFloat() / total * span
        canvas.drawRect(x - density, top - 2 * density, x + density, height.toFloat(), paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.x < label) {
            val rows = rows()
            val top = 18 * density
            val row = if (event.y > top) rows.getOrNull(((event.y - top) / laneHeight(rows.size)).toInt()) else null
            if (row != null && !ExportState.running) {
                if (event.x > 100 * density) Layers.toggle(context, row.id)
                else if (event.x > 66 * density && row.id >= Layers.VIDEO) Layers.nextVolume(context, row.id)
                else if (event.x < 30 * density && row.removable) onRemove(row.id)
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
