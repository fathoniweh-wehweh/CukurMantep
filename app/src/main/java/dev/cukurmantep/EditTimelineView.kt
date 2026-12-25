package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.DragEvent
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.EditParts
import kotlin.math.abs

/**
 * Garis waktu editor. Ketuk atau geser untuk pindah posisi; tahan lalu seret untuk menukar urutan
 * klip atau membuangnya ke tong sampah; aset dari pustaka bisa dijatuhkan ke sini.
 */
class EditTimelineView(context: Context) : View(context) {
    var parts: List<EditParts.Part> = emptyList()
    var selected = 0
    var playhead = 0L
    var hasText = false
    var hasAsset = false
    /** Nama file tiap bagian video, untuk ditulis di klipnya. */
    var names: List<String> = emptyList()

    var onSeek: (Long) -> Unit = {}
    var onVolume: (Int) -> Unit = {}
    /** Bagian [from] dipindah ke posisi sisip [slot]. */
    var onReorder: (from: Int, slot: Int) -> Unit = { _, _ -> }
    /** Buang trek [row]; untuk trek video, bagian nomor [part]. */
    var onDelete: (row: Int, part: Int) -> Unit = { _, _ -> }
    /** Aset pustaka dijatuhkan; [slot] posisi sisip bila berupa video. */
    var onDropAsset: (MediaLibrary.Item, Int) -> Unit = { _, _ -> }

    var onDropLayer: (MediaLibrary.Item) -> Unit = {}
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val label get() = 128 * density
    private val header get() = 18 * density
    private val bin get() = 36 * density
    private val trash = context.getDrawable(R.drawable.ed_delete)!!.mutate()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private class Row(val id: Int, val name: String)

    private var chosen = Layers.VIDEO
    private var downX = 0f
    private var downY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var pressedRow: Int? = null
    private var pressedPart = -1
    private var scrubbing = false
    private var dragging = false
    /** Posisi aset pustaka yang sedang melayang di atas garis waktu. */
    private var dropX: Float? = null

    private val longPress = Runnable {
        if (pressedRow == null || ExportState.running) return@Runnable
        dragging = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    init {
        setOnDragListener { _, event -> drag(event) }
    }

    private fun rows(): List<Row> {
        val list = ArrayList<Row>()
        if (hasAsset) list += Row(Layers.IMAGE, "Gambar")
        if (hasText) list += Row(Layers.TEXT, "Teks")
        if (VideoLayers.multi(context)) {
            VideoLayers.list(context).forEach { list += Row(it.id, VideoLayers.name(context, it.id)) }
        }
        list += Row(Layers.VIDEO, "Video 1")
        Layers.audio(context).forEach { list += Row(it.id, Layers.name(context, it)) }
        // Urutan pilihan pengguna; trek suara selalu di bawah sekat.
        val order = Layers.order(context)
        val sound = Layers.audio(context).map { it.id }.toSet()
        return list.sortedWith(compareBy<Row>({ it.id in sound }, { order.indexOf(it.id).let { n -> if (n < 0) Int.MAX_VALUE else n } }))
    }

    private var scroll = 0f
    private var lastY = 0f
    private var scrolling = false
    private var movingRow = false

    private fun laneHeight(count: Int) = maxOf((height - header - bin) / maxOf(count, 3), 34 * density)

    private fun rowAt(y: Float): Row? {
        if (y < header || y >= height - bin) return null
        val rows = rows()
        return rows.getOrNull(((y - header + scroll) / laneHeight(rows.size)).toInt())
    }

    private fun timeAt(x: Float): Long {
        val total = EditParts.total(parts)
        val fraction = (x - label) / (width - label).coerceAtLeast(1f)
        return (fraction * total).toLong().coerceIn(0L, total)
    }

    private fun xOf(ms: Long) = label + ms.toFloat() / EditParts.total(parts).coerceAtLeast(1) * (width - label)

    private fun fit(text: String, room: Float): String {
        val count = paint.breakText(text, true, room.coerceAtLeast(0f), null)
        return if (count >= text.length) text else if (count > 2) text.take(count - 1) + "\u2026" else ""
    }

    override fun onDraw(canvas: Canvas) {
        val total = EditParts.total(parts).coerceAtLeast(1)
        val rows = rows()
        val lane = laneHeight(rows.size)
        val end = width.toFloat()
        paint.textSize = 11 * density
        canvas.drawColor(Color.parseColor("#16202A"))
        paint.color = Color.WHITE
        canvas.drawText("${CutList.time(playhead)} / ${CutList.time(total)}", label, 13 * density, paint)
        scroll = scroll.coerceIn(0f, maxOf(0f, rows.size * lane - (height - header - bin)))
        canvas.save()
        canvas.clipRect(0f, header, end, height - bin)
        rows.forEachIndexed { i, row ->
            val y = header + i * lane - scroll
            val middle = y + lane / 2 + 4 * density
            val on = Layers.on(context, row.id)
            paint.color = Color.parseColor(if (row.id == chosen) "#2B3A4A" else "#1C2733")
            canvas.drawRect(0f, y + density, end, y + lane, paint)
            paint.color = Color.WHITE
            canvas.drawText(fit(row.name, 56 * density), 6 * density, middle, paint)
            if (row.id >= Layers.VIDEO) {
                paint.color = Color.parseColor("#33475B")
                canvas.drawRoundRect(64 * density, y + 3 * density, 100 * density, y + lane - 2 * density, 6 * density, 6 * density, paint)
                paint.color = Color.WHITE
                canvas.drawText("\u266a${Layers.volume(context, row.id)}", 69 * density, middle, paint)
            }
            paint.color = Color.parseColor(if (on) "#43A047" else "#E53935")
            canvas.drawCircle(114 * density, y + lane / 2, minOf(8 * density, lane / 3), paint)
            fun bar(from: Float, to: Float, color: String, text: String) {
                paint.color = Color.parseColor(if (on) color else "#616161")
                canvas.drawRect(from, y + density, to, y + lane, paint)
                paint.color = Color.BLACK
                canvas.drawText(fit(text, to - from - 8 * density), from + 4 * density, middle, paint)
            }
            when (row.id) {
                Layers.IMAGE -> bar(label, end, "#90CAF9", "Gambar")
                Layers.TEXT -> bar(label, end, "#FFD54F", "Teks")
                Layers.VIDEO -> parts.forEachIndexed { n, p ->
                    val left = xOf(EditParts.offset(parts, n))
                    val right = xOf(EditParts.offset(parts, n) + p.length)
                    val color = if (dragging && pressedRow == Layers.VIDEO && n == pressedPart) "#FFB74D"
                        else if (n == selected) "#10CBB8" else "#4F8FD6"
                    bar(left + density, right - density, color, "${n + 1} ${names.getOrElse(n) { "" }}")
                }
                else -> if (row.name.startsWith("Video")) bar(label, end, "#80CBC4", "Layer")
                    else if (row.name.startsWith("Musik")) bar(label, end, "#FFAB91", "Diulang")
                    else bar(label, label + (end - label) / 4, "#CE93D8", "Sekali")
            }
        }
        // Sekat di atas trek suara.
        val firstAudio = rows.indexOfFirst { r -> Layers.audio(context).any { it.id == r.id } }
        if (firstAudio >= 0) {
            paint.color = Color.parseColor("#90A4AE")
            val y = header + firstAudio * lane - scroll
            canvas.drawRect(0f, y - density, end, y + density, paint)
        }
        canvas.restore()
        // Garis kuning: tempat klip akan disisipkan.
        val insert = dropX ?: touchX.takeIf { dragging && pressedRow == Layers.VIDEO && !movingRow && touchY < height - bin }
        if (insert != null) {
            val slot = EditParts.slotAt(parts, timeAt(insert))
            val x = xOf(EditParts.offset(parts, slot))
            paint.color = Color.YELLOW
            canvas.drawRect(x - 2 * density, header, x + 2 * density, height - bin, paint)
        }
        paint.color = Color.RED
        val x = xOf(playhead)
        canvas.drawRect(x - density, header - 2 * density, x + density, height - bin, paint)

        // Tong sampah di bawah semua trek.
        val over = dragging && !movingRow && touchY >= height - bin
        paint.color = Color.parseColor(if (over) "#E53935" else if (dragging) "#7A2E2E" else "#1C2733")
        canvas.drawRect(0f, height - bin + 2 * density, end, height.toFloat(), paint)
        val size = (24 * density).toInt()
        val left = ((width - size) / 2)
        val top = (height - bin + 7 * density).toInt()
        trash.setTint(Color.WHITE)
        trash.setBounds(left, top, left + size, top + size)
        trash.draw(canvas)
        // Trek yang diseret mengikuti jari.
        if (dragging) {
            paint.color = Color.parseColor("#CCFFB74D")
            canvas.drawRoundRect(
                touchX - 30 * density, touchY - 30 * density, touchX + 30 * density, touchY - 8 * density,
                6 * density, 6 * density, paint,
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        touchX = event.x
        touchY = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                pressedRow = null
                scrubbing = false
                dragging = false
                scrolling = false
                movingRow = false
                lastY = event.y
                if (event.y >= height - bin) return true
                val row = rowAt(event.y)
                if (row != null) chosen = row.id
                if (event.x < 62 * density) {
                    // Tahan nama trek lalu geser naik/turun untuk tukar posisi.
                    if (row != null) {
                        pressedRow = row.id
                        movingRow = true
                        postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                } else if (event.x < label) {
                    if (row != null && !ExportState.running) {
                        if (event.x > 102 * density) Layers.toggle(context, row.id)
                        else if (event.x > 62 * density && row.id >= Layers.VIDEO) onVolume(row.id)
                    }
                } else if (row != null) {
                    pressedRow = row.id
                    pressedPart = if (row.id == Layers.VIDEO) EditParts.indexAt(parts, timeAt(event.x)) else -1
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                } else if (event.y < header) {
                    scrubbing = true
                    onSeek(timeAt(event.x))
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !scrubbing && downX < label && abs(event.y - downY) > slop) {
                    removeCallbacks(longPress)
                    scrolling = true
                }
                if (scrolling) {
                    scroll += lastY - event.y
                    invalidate()
                }
                lastY = event.y
                if (!dragging && !scrubbing && downX >= label && downY < height - bin &&
                    (abs(event.x - downX) > slop || abs(event.y - downY) > slop)
                ) {
                    removeCallbacks(longPress)
                    scrubbing = true
                }
                if (scrubbing) onSeek(timeAt(event.x))
                if (dragging) invalidate()
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val row = pressedRow
                if (movingRow) {
                    val target = rowAt(event.y)
                    if (dragging && row != null && target != null) {
                        Layers.move(context, rows().map { it.id }, row, target.id)
                    }
                } else if (dragging && row != null) {
                    if (event.y >= height - bin) onDelete(row, pressedPart)
                    else if (row == Layers.VIDEO) onReorder(pressedPart, EditParts.slotAt(parts, timeAt(event.x)))
                } else if (!scrubbing && downY >= height - bin && event.y >= height - bin) {
                    // Ketuk tong sampah: buang yang sedang dipilih.
                    val target = if (rows().any { it.id == chosen }) chosen else Layers.VIDEO
                    if (!ExportState.running) onDelete(target, selected)
                } else if (!scrubbing && row != null) {
                    onSeek(timeAt(event.x))
                }
                release()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                release()
            }
        }
        return true
    }

    private fun release() {
        dragging = false
        pressedRow = null
        invalidate()
    }

    private fun drag(event: DragEvent): Boolean {
        val item = event.localState as? MediaLibrary.Item ?: return false
        when (event.action) {
            DragEvent.ACTION_DRAG_LOCATION -> {
                dropX = if (item.kind == MediaLibrary.VIDEO) event.x else null
                invalidate()
            }
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                dropX = null
                invalidate()
            }
            DragEvent.ACTION_DROP -> {
                dropX = null
                if (ExportState.running) Unit
                else if (item.kind == MediaLibrary.VIDEO && parts.isNotEmpty() && rowAt(event.y)?.id != Layers.VIDEO) onDropLayer(item)
                else onDropAsset(item, EditParts.slotAt(parts, timeAt(event.x)))
                invalidate()
            }
        }
        return true
    }
}
