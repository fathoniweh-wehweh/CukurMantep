package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.DragEvent
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.Ruler
import kotlin.math.abs

/**
 * Garis waktu editor, bergaya sama dengan garis waktu kliping: mistar waktu di atas, trek di tengah,
 * dan tampilan dekat klip terpilih di bawah dengan tepi yang bisa digeser. Ketuk atau geser untuk
 * pindah posisi; tahan lalu seret untuk menukar urutan klip atau membuangnya ke tong sampah; aset
 * dari pustaka bisa dijatuhkan ke sini. Trek hanya tampil bila sudah ada isinya.
 */
class EditTimelineView(context: Context) : View(context) {
    var parts: List<EditParts.Part> = emptyList()
    var selected = 0
    var playhead = 0L
    var hasText = false
    var hasAsset = false
    /** Nama file tiap bagian video, untuk ditulis di klipnya. */
    var names: List<String> = emptyList()
    /** Lama video sumber tiap bagian, batas saat tepi klip ditarik keluar. */
    var sourceEnds: List<Long> = emptyList()

    var onSeek: (Long) -> Unit = {}
    var canUndo = false
    var canRedo = false
    var onUndo: () -> Unit = {}
    var onRedo: () -> Unit = {}
    /** Trek yang perlu digulir sampai terlihat pada gambar berikutnya. */
    private var wanted: Int? = Layers.VIDEO
    fun reveal(id: Int) {
        wanted = id
        invalidate()
    }
    var onVolume: (Int) -> Unit = {}
    /** Bagian [from] dipindah ke posisi sisip [slot]. */
    var onReorder: (from: Int, slot: Int) -> Unit = { _, _ -> }
    /** Buang trek [row]; untuk trek video, bagian nomor [part]. */
    var onDelete: (row: Int, part: Int) -> Unit = { _, _ -> }
    /** Aset pustaka dijatuhkan; [slot] posisi sisip bila berupa video. */
    var onDropAsset: (MediaLibrary.Item, Int) -> Unit = { _, _ -> }

    var onDropLayer: (MediaLibrary.Item) -> Unit = {}
    /** Tepi klip selesai digeser; waktu dalam video sumber. */
    var onTrim: (part: Int, startMs: Long, endMs: Long) -> Unit = { _, _, _ -> }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val label get() = 128 * density
    private val header get() = 20 * density
    /** Bagian bawah: tong sampah di kiri, tampilan dekat di kanan. */
    private val bin get() = 56 * density
    /** Lebar satu tombol di kiri bawah: tong sampah, undo, redo. */
    private val slot get() = 40 * density
    private fun picture(res: Int) = context.getDrawable(res)!!.mutate()
    private val trash = picture(R.drawable.ed_delete)
    private val undo = picture(R.drawable.ed_undo)
    private val redo = picture(R.drawable.ed_redo)
    private val loud = picture(R.drawable.ed_volume)
    private val muted = picture(R.drawable.ed_mute)
    private val trackOn = picture(R.drawable.ed_track_on)
    private val trackOff = picture(R.drawable.ed_track_off)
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

    private var onStrip = false
    /** 0 = tidak ada, 1 = tepi awal, 2 = tepi akhir. */
    private var edge = 0
    private var trimIndex = -1
    private var trimStart = 0L
    private var trimEnd = 0L
    private var viewFrom = 0L
    private var viewTo = 1L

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
        if (parts.isNotEmpty()) list += Row(Layers.VIDEO, "Video 1")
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

    private fun laneHeight() = maxOf((height - header - bin) / 2, 34 * density)

    private fun rowAt(y: Float): Row? {
        if (y < header || y >= height - bin) return null
        val rows = rows()
        return rows.getOrNull(((y - header + scroll) / laneHeight()).toInt())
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

    private fun color(hex: String) = Color.parseColor(hex)

    private fun icon(canvas: Canvas, picture: Drawable, x: Float, y: Float, size: Float, tint: Int?) {
        if (tint != null) picture.setTint(tint)
        picture.setBounds((x - size / 2).toInt(), (y - size / 2).toInt(), (x + size / 2).toInt(), (y + size / 2).toInt())
        picture.draw(canvas)
    }

    /** Garis dan angka waktu untuk rentang [from]..[to] yang dibentang dari [left] sampai [right]. */
    private fun ruler(canvas: Canvas, from: Long, to: Long, left: Float, right: Float, top: Float, bottom: Float) {
        val span = (to - from).coerceAtLeast(1)
        val step = Ruler.step(span, right - left, 64 * density)
        val small = step / 5
        paint.color = color("#8A9AAB")
        paint.textSize = 10 * density
        var ms = (from + small - 1) / small * small
        while (ms <= to) {
            val at = left + (ms - from).toFloat() / span * (right - left)
            val major = ms % step == 0L
            canvas.drawRect(at, top, at + density, top + (if (major) 5 else 3) * density, paint)
            if (major) {
                val text = CutList.time(ms)
                val half = paint.measureText(text) / 2
                canvas.drawText(text, at.coerceIn(left + half, maxOf(left + half, right - half)), bottom, paint)
            }
            ms += small
        }
    }

    override fun onDraw(canvas: Canvas) {
        val total = EditParts.total(parts)
        val rows = rows()
        val lane = laneHeight()
        wanted?.let { id ->
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0 && height > 0) {
                scroll = (i - 1) * lane
                chosen = id
                wanted = null
            }
        }
        val end = width.toFloat()
        canvas.drawColor(color("#16202A"))
        paint.textSize = 11 * density
        paint.color = color("#DCE7F2")
        canvas.drawText("${CutList.time(playhead)} / ${CutList.time(total)}", 6 * density, 13 * density, paint)
        if (total > 0) ruler(canvas, 0, total, label, end, 0f, header - 3 * density)
        scroll = scroll.coerceIn(0f, maxOf(0f, rows.size * lane - (height - header - bin)))
        canvas.save()
        canvas.clipRect(0f, header, end, height - bin)
        if (parts.isEmpty()) {
            paint.textSize = 12 * density
            paint.color = color("#8A9AAB")
            val y = header + rows.size * lane + 18 * density - scroll
            canvas.drawText("Seret video dari Aset ke sini.", label, y, paint)
        }
        rows.forEachIndexed { i, row ->
            val y = header + i * lane - scroll
            val middle = y + lane / 2 + 4 * density
            val on = Layers.on(context, row.id)
            paint.textSize = 11 * density
            paint.color = color(if (row.id == chosen) "#0F4F4A" else "#1C2733")
            canvas.drawRect(0f, y, label, y + lane, paint)
            paint.color = color("#2A3947")
            canvas.drawRect(0f, y + lane - density, end, y + lane, paint)
            paint.color = color("#DCE7F2")
            canvas.drawText(fit(row.name, 56 * density), 6 * density, middle, paint)
            if (row.id >= Layers.VIDEO) {
                val volume = Layers.volume(context, row.id)
                paint.color = color("#16202A")
                canvas.drawRoundRect(64 * density, y + 3 * density, 102 * density, y + lane - 4 * density, 6 * density, 6 * density, paint)
                icon(canvas, if (volume == 0) muted else loud, 72 * density, y + lane / 2, 13 * density, color("#10CBB8"))
                paint.color = color("#DCE7F2")
                paint.textSize = 10 * density
                canvas.drawText("$volume", 81 * density, middle, paint)
                paint.textSize = 11 * density
            }
            icon(canvas, if (on) trackOn else trackOff, 115 * density, y + lane / 2, minOf(28 * density, lane), null)
            fun bar(from: Float, to: Float, fill: String, text: String, ink: Int = color("#DCE7F2")) {
                paint.color = color(if (on) fill else "#2A3947")
                canvas.drawRect(from, y + 4 * density, to, y + lane - 5 * density, paint)
                paint.color = if (on) ink else color("#8A9AAB")
                canvas.drawText(fit(text, to - from - 8 * density), from + 4 * density, middle, paint)
            }
            when (row.id) {
                Layers.IMAGE -> bar(label, end, "#2B5C8A", "Gambar")
                Layers.TEXT -> bar(label, end, "#7A5E1C", "Teks")
                Layers.VIDEO -> parts.forEachIndexed { n, p ->
                    val left = xOf(EditParts.offset(parts, n))
                    val right = xOf(EditParts.offset(parts, n) + p.length)
                    val moving = dragging && !movingRow && pressedRow == Layers.VIDEO && n == pressedPart
                    val fill = if (moving) "#FBC02D" else if (n == selected) "#10CBB8" else if (n % 2 == 0) "#1F6F68" else "#2A5560"
                    val ink = if (moving || n == selected) color("#0B1218") else Color.WHITE
                    bar(left, maxOf(left + 2 * density, right - density), fill, "${n + 1} ${names.getOrElse(n) { "" }}", ink)
                }
                else -> if (row.name.startsWith("Video")) bar(label, end, "#0F5F58", "Layer")
                    else if (Layers.audio(context).any { it.id == row.id && it.music }) bar(label, end, "#80452F", "Diulang")
                    else bar(label, label + (end - label) / 4, "#563B7A", "Sekali")
            }
        }
        // Sekat di atas trek suara.
        val firstAudio = rows.indexOfFirst { r -> Layers.audio(context).any { it.id == r.id } }
        if (firstAudio >= 0) {
            paint.color = color("#3A4B5C")
            val y = header + firstAudio * lane - scroll
            canvas.drawRect(0f, y - density, end, y + density, paint)
        }
        canvas.restore()
        if (total > 0) {
            // Garis tempat klip akan disisipkan.
            val insert = dropX ?: touchX.takeIf { dragging && pressedRow == Layers.VIDEO && !movingRow && touchY < height - bin }
            if (insert != null) {
                val slot = EditParts.slotAt(parts, timeAt(insert))
                val x = xOf(EditParts.offset(parts, slot))
                paint.color = color("#FBC02D")
                canvas.drawRect(x - 2 * density, header, x + 2 * density, height - bin, paint)
            }
            paint.color = Color.RED
            val x = xOf(playhead)
            canvas.drawRect(x - density, 0f, x + density, height - bin, paint)
        }
        drawStrip(canvas)
        // Trek yang diseret mengikuti jari.
        if (dragging) {
            paint.color = color("#CCFBC02D")
            canvas.drawRoundRect(
                touchX - 30 * density, touchY - 30 * density, touchX + 30 * density, touchY - 8 * density,
                6 * density, 6 * density, paint,
            )
        }
    }

    private val stripLeft get() = label + 8 * density
    private val stripRight get() = width - 8 * density

    private fun stripX(ms: Long) = stripLeft + (ms - viewFrom).toFloat() / (viewTo - viewFrom).coerceAtLeast(1) * (stripRight - stripLeft)

    private fun stripTime(x: Float): Long {
        val fraction = (x - stripLeft) / (stripRight - stripLeft).coerceAtLeast(1f)
        return (viewFrom + (fraction * (viewTo - viewFrom)).toLong()).coerceIn(viewFrom, viewTo)
    }

    private fun sourceEnd(index: Int) = maxOf(sourceEnds.getOrElse(index) { 0L }, parts[index].endMs)

    /** Rentang tampilan dekat: klip terpilih ditambah sedikit ruang di kiri dan kanannya. */
    private fun frame() {
        val p = parts.getOrNull(selected) ?: return
        val pad = maxOf((p.endMs - p.startMs) / 4, 2000L)
        viewFrom = maxOf(0L, p.startMs - pad)
        viewTo = minOf(sourceEnd(selected), p.endMs + pad)
    }

    private fun drawStrip(canvas: Canvas) {
        val top = height - bin
        val end = width.toFloat()
        paint.color = color("#3A4B5C")
        canvas.drawRect(0f, top, end, top + density, paint)
        if (dragging && !movingRow) {
            paint.color = color(if (touchY >= top) "#E53935" else "#EF9A9A")
            canvas.drawRect(0f, top + density, end, height.toFloat(), paint)
            icon(canvas, trash, 24 * density, top + bin / 2, 26 * density, Color.WHITE)
            paint.color = Color.WHITE
            paint.textSize = 13 * density
            canvas.drawText("Lepas di sini untuk hapus", label, top + bin / 2 + 5 * density, paint)
            return
        }
        val middle = top + bin / 2
        icon(canvas, trash, slot / 2, middle, 22 * density, color("#FF6B8A"))
        icon(canvas, undo, slot * 1.5f, middle, 22 * density, color(if (canUndo) "#DCE7F2" else "#4A5866"))
        icon(canvas, redo, slot * 2.5f, middle, 22 * density, color(if (canRedo) "#DCE7F2" else "#4A5866"))
        val p = parts.getOrNull(selected) ?: return
        if (edge == 0) frame()
        val from = if (edge == 0) p.startMs else trimStart
        val to = if (edge == 0) p.endMs else trimEnd
        val bar = top + 6 * density
        val base = top + 38 * density
        paint.color = color("#2A3947")
        canvas.drawRect(stripLeft, bar + 4 * density, stripRight, base - 4 * density, paint)
        val left = stripX(from)
        val right = stripX(to)
        paint.color = color("#0F6E66")
        canvas.drawRect(left, bar + 4 * density, right, base - 4 * density, paint)
        paint.color = color("#10CBB8")
        canvas.drawRect(left - 4 * density, bar, left + 4 * density, base, paint)
        canvas.drawRect(right - 4 * density, bar, right + 4 * density, base, paint)
        paint.color = Color.WHITE
        paint.textSize = 10 * density
        canvas.drawText(fit("Klip ${selected + 1} \u00b7 ${CutList.time(to - from)}", stripRight - stripLeft - 16 * density), stripLeft + 8 * density, top + 26 * density, paint)
        val at = EditParts.offset(parts, selected)
        if (edge == 0 && playhead in at..at + p.length) {
            paint.color = Color.RED
            val x = stripX(p.startMs + p.toSource(playhead - at))
            canvas.drawRect(x - density, bar, x + density, base, paint)
        }
        ruler(canvas, viewFrom, viewTo, stripLeft, stripRight, base + 2 * density, height - 3 * density)
    }

    /** Pindahkan posisi putar ke titik [source] milik klip terpilih, bila titik itu ada di dalamnya. */
    private fun peek(source: Long) {
        val p = parts.getOrNull(selected) ?: return
        val inside = source.coerceIn(p.startMs, maxOf(p.startMs, p.endMs - 1))
        onSeek(EditParts.offset(parts, selected) + p.toTimeline(inside - p.startMs))
    }

    private fun touchStrip(event: MotionEvent) {
        val p = parts.getOrNull(selected) ?: return
        if (downX < label) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                frame()
                val a = abs(event.x - stripX(p.startMs))
                val b = abs(event.x - stripX(p.endMs))
                if (minOf(a, b) < 24 * density && !ExportState.running) {
                    edge = if (a <= b) 1 else 2
                    trimIndex = selected
                    trimStart = p.startMs
                    trimEnd = p.endMs
                } else peek(stripTime(event.x))
            }
            MotionEvent.ACTION_MOVE -> if (edge == 0) peek(stripTime(event.x)) else {
                val ms = stripTime(event.x)
                if (edge == 1) trimStart = ms.coerceIn(0L, maxOf(0L, trimEnd - EditParts.MIN_MS))
                else trimEnd = ms.coerceIn(trimStart + EditParts.MIN_MS, maxOf(trimStart + EditParts.MIN_MS, sourceEnd(trimIndex)))
                peek(if (edge == 1) trimStart else trimEnd)
            }
            MotionEvent.ACTION_UP -> {
                val moved = edge != 0 && (trimStart != p.startMs || trimEnd != p.endMs)
                edge = 0
                if (moved) onTrim(trimIndex, trimStart, trimEnd)
            }
            MotionEvent.ACTION_CANCEL -> edge = 0
        }
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        touchX = event.x
        touchY = event.y
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            onStrip = event.y >= height - bin
            if (onStrip) {
                parent.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                pressedRow = null
                dragging = false
                scrubbing = false
                movingRow = false
                scrolling = false
                edge = 0
            }
        }
        if (onStrip) {
            if (downX < label) {
                // Tong sampah, undo, redo: jari harus diangkat di tombol yang sama.
                val button = (downX / slot).toInt()
                if (event.actionMasked == MotionEvent.ACTION_UP && event.y >= height - bin &&
                    (event.x / slot).toInt() == button && !ExportState.running
                ) {
                    when (button) {
                        0 -> onDelete(if (rows().any { it.id == chosen }) chosen else Layers.VIDEO, selected)
                        1 -> if (canUndo) onUndo()
                        2 -> if (canRedo) onRedo()
                    }
                }
            } else touchStrip(event)
            return true
        }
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
                    // Volume dan saklar trek diproses saat jari diangkat, supaya tidak kena waktu menggulir.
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
                val vertical = abs(event.y - downY) > slop && abs(event.y - downY) > abs(event.x - downX)
                if (!dragging && !scrubbing && !scrolling && vertical && downY >= header) {
                    removeCallbacks(longPress)
                    scrolling = true
                }
                if (scrolling) {
                    scroll += lastY - event.y
                    invalidate()
                }
                lastY = event.y
                if (!dragging && !scrubbing && !scrolling && downX >= label && downY < height - bin &&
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
                } else if (!scrubbing && !scrolling && row != null) {
                    onSeek(timeAt(event.x))
                } else if (!scrubbing && !scrolling && downX < label && !ExportState.running) {
                    rowAt(downY)?.let {
                        if (downX > 102 * density) Layers.toggle(context, it.id)
                        else if (downX > 62 * density && it.id >= Layers.VIDEO) onVolume(it.id)
                    }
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
