package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.cukurmantep.plan.ClipFlow
import kotlin.math.abs

/**
 * Trek alur klip. Waktunya waktu hasil render untuk contoh klip sepanjang [length].
 * Ketuk blok untuk memilih; tarik ujung bertanda untuk mengubah lamanya.
 */
class FlowTimelineView(context: Context) : View(context) {
    var flow = ClipFlow.NONE
        set(value) {
            field = value
            invalidate()
        }
    var hasImage = false
        set(value) {
            field = value
            invalidate()
        }
    var length = 30_000L
    /** true = hanya melihat, tidak bisa diubah. */
    var locked = false
    /** true = diperbesar ke 5 detik pertama supaya bagian pendek mudah diatur. */
    var zoomed = false
        set(value) {
            field = value
            invalidate()
        }
    var selected = ClipFlow.VIDEO
        set(value) {
            field = value
            invalidate()
        }
    var onSelect: (kind: Int) -> Unit = {}
    var onChange: (ClipFlow) -> Unit = {}

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val label = 76 * density
    private val ruler = 18 * density
    private val row = 22 * density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private class Lane(val name: String, val kind: Int, val color: String)

    private val lanes = listOf(
        Lane("Gambar", ClipFlow.THUMB, "#2B5C8A"),
        Lane("Hook", ClipFlow.HOOK, "#C2185B"),
        Lane("Teks wajib", -1, "#7A5E1C"),
        Lane("Subtitle", -1, "#8A7A20"),
        Lane("Video", ClipFlow.VIDEO, "#0F6E66"),
        Lane("Penutup", ClipFlow.CLOSING, "#6A3D7A"),
    )

    private var held = -1
    private var downX = 0f
    private var start = ClipFlow.NONE
    private var dragged = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (ruler + row * lanes.size).toInt())
    }

    private fun total() = flow.total(length, hasImage)
    private fun window() = if (zoomed) minOf(5000L, total()) else total()
    private fun xOf(ms: Long) = label + ms.toFloat() / window().coerceAtLeast(1) * (width - label - 12 * density)

    private fun time(ms: Long) = String.format(java.util.Locale("id"), "%.2f dtk", ms / 1000f)

    /** Kiri dan kanan blok di layar; blok sangat pendek dilebarkan supaya terlihat. */
    private fun edges(block: ClipFlow.Block): Pair<Float, Float> {
        val left = xOf(block.start)
        return left to maxOf(left + 10 * density, xOf(block.end))
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.parseColor("#16202A"))
        paint.textSize = 10 * density
        paint.color = Color.parseColor("#8A9AAB")
        val step = if (zoomed) 1000L else maxOf(1000L, total() / 6 / 1000 * 1000)
        var ms = 0L
        while (ms <= window()) {
            val x = xOf(ms)
            canvas.drawRect(x, ruler - 5 * density, x + density, ruler, paint)
            canvas.drawText("${ms / 1000}d", x + 2 * density, ruler - 6 * density, paint)
            ms += step
        }
        val blocks = flow.blocks(length, hasImage)
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        lanes.forEachIndexed { i, lane ->
            val top = ruler + i * row
            paint.color = Color.parseColor("#2A3947")
            canvas.drawRect(0f, top + row - density, width.toFloat(), top + row, paint)
            paint.color = Color.parseColor("#DCE7F2")
            paint.textSize = 11 * density
            canvas.drawText(lane.name, 6 * density, top + row / 2 + 4 * density, paint)
            // Teks wajib dan subtitle mengikuti video (dan cuplikan), tanpa gambar awal.
            val block = if (lane.kind < 0) ClipFlow.Block(-1, flow.insertMs(hasImage), total())
            else blocks.firstOrNull { it.kind == lane.kind } ?: return@forEachIndexed
            if (block.start > window()) return@forEachIndexed
            val (left, right) = edges(block)
            paint.color = Color.parseColor(lane.color)
            canvas.drawRect(left, top + 3 * density, right, top + row - 4 * density, paint)
            if (lane.kind >= 0 && lane.kind == selected) {
                paint.color = Color.WHITE
                canvas.drawRect(left, top + 3 * density, right, top + 5 * density, paint)
                canvas.drawRect(left, top + row - 6 * density, right, top + row - 4 * density, paint)
            }
            paint.color = Color.WHITE
            paint.textSize = 10 * density
            if (lane.kind >= 0) {
                val name = if (lane.kind == ClipFlow.VIDEO) "isi klip" else time(block.end - block.start)
                val room = right - left
                val x = if (room > paint.measureText(name) + 8 * density) left + 4 * density else right + 4 * density
                canvas.drawText(name, x, top + row / 2 + 3 * density, paint)
            }
            // Gagang tarik.
            if (!locked && lane.kind >= 0 && lane.kind != ClipFlow.VIDEO) {
                val x = if (lane.kind == ClipFlow.CLOSING) left else right
                canvas.drawRect(x - 3 * density, top + 2 * density, x + 3 * density, top + row - 3 * density, paint)
            }
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                val lane = lanes.getOrNull(((event.y - ruler) / row).toInt())
                held = lane?.kind ?: -1
                downX = event.x
                start = flow
                dragged = false
                if (held >= 0 && flow.blocks(length, hasImage).any { it.kind == held }) {
                    selected = held
                    onSelect(held)
                } else held = -1
            }
            MotionEvent.ACTION_MOVE -> {
                if (locked || held < 0 || held == ClipFlow.VIDEO) return true
                val dx = event.x - downX
                if (!dragged && abs(dx) <= slop) return true
                dragged = true
                val delta = (dx / (width - label - 12 * density) * window()).toLong()
                fun part(value: Long) = ((value + 50) / 100 * 100).coerceIn(ClipFlow.MIN_PART, ClipFlow.MAX_PART)
                flow = when (held) {
                    ClipFlow.THUMB -> start.copy(
                        thumbMs = ((start.thumbMs + delta + 25) / 50 * 50).coerceIn(ClipFlow.MIN_THUMB, ClipFlow.MAX_THUMB),
                    )
                    ClipFlow.HOOK -> start.copy(hookMs = part(start.hookMs + delta))
                    else -> start.copy(closingMs = part(start.closingMs - delta))
                }
            }
            MotionEvent.ACTION_UP -> if (dragged) onChange(flow)
            MotionEvent.ACTION_CANCEL -> flow = start
        }
        return true
    }
}
