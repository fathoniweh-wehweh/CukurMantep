package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.cukurmantep.plan.ClipFlow
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.FlowPlan
import dev.cukurmantep.plan.Ruler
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
    /** Penanda alur; null = mode review mati. */
    var marks: List<FlowPlan.Mark>? = null
        set(value) {
            field = value
            if (selectedMark >= (value?.size ?: 0)) selectedMark = -1
            invalidate()
        }
    var selectedMark = -1
    /** Target lama klip, supaya garis waktunya muat; 0 = belum diisi. */
    var target = 0L
    var onMarks: (List<FlowPlan.Mark>) -> Unit = {}
    var onSelect: (kind: Int) -> Unit = {}
    /** Titik hijau di nama lajur diketuk. */
    var onToggle: (kind: Int) -> Unit = {}
    /** Pindah waktu lewat mistar atau tempat kosong di trek (waktu hasil render). */
    var onSeek: (Long) -> Unit = {}
    /** Posisi garis putar pada waktu hasil; -1 = di luar klip. */
    var playhead = -1L
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val trackOn = context.getDrawable(R.drawable.ed_track_on)!!.mutate()
    private val trackOff = context.getDrawable(R.drawable.ed_track_off)!!.mutate()
    private val pad get() = 8 * density
    private val span get() = width - label - pad - 12 * density
    private var seeking = false
    private fun timeAt(x: Float) = ((x - label - pad) / span.coerceAtLeast(1f) * window()).toLong().coerceIn(0L, window())
    private val dotX get() = label - 13 * density
    private fun hasDot(kind: Int) = deck && (kind == ClipFlow.THUMB || kind == ClipFlow.HOOK || kind == ClipFlow.CLOSING)
    var onChange: (ClipFlow) -> Unit = {}

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val label get() = (if (deck && width >= 500 * density) 128 else 76) * density
    private val ruler = 20 * density
    private var row = 22 * density
    private val head = 20 * density
    private val lanesTop get() = ruler + if (marks != null) head else 0f
    private var mark = -1
    private var markMode = 0
    private var draft: FlowPlan.Mark? = null
    /** Skala dibekukan selama menyeret penanda. */
    private var frozen = 0L
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private class Lane(val name: String, val kind: Int, val color: String)

    // Tiga lajur teratas adalah yang bisa diatur; sisanya digulir, seperti editor video.
    private val lanes = listOf(
        Lane("Gambar", ClipFlow.THUMB, "#2B5C8A"),
        Lane("Hook", ClipFlow.HOOK, "#C2185B"),
        Lane("Penutup", ClipFlow.CLOSING, "#6A3D7A"),
        Lane("Video", ClipFlow.VIDEO, "#0F6E66"),
        Lane("Teks wajib", TEXT, "#7A5E1C"),
        Lane("Subtitle", -1, "#8A7A20"),
    )

    /** true = tinggi lajur sama dengan editor video (tiga terlihat, sisanya digulir). */
    var deck = false
    /** Tulisan waktu di pojok kiri atas. */
    var clock = ""
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private var scroll = 0f
    private var downY = 0f
    private var scrollFrom = 0f
    private var scrolling = false

    private var held = -1
    private var downX = 0f
    private var start = ClipFlow.NONE
    private var dragged = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val natural = (ruler + 22 * density * lanes.size).toInt()
        val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else natural
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height)
    }

    private fun fitRows() {
        row = if (deck) maxOf((height - lanesTop) / 3, 28 * density) else (height - lanesTop) / lanes.size
        row = row.coerceAtLeast(1f)
        scroll = scroll.coerceIn(0f, maxOf(0f, row * lanes.size - (height - lanesTop)))
    }

    private fun total() = flow.total(length, hasImage)
    private fun window() = when {
        frozen > 0 -> frozen
        zoomed -> minOf(5000L, total())
        marks != null -> maxOf(total(), target, marks?.maxOfOrNull { it.end } ?: 0L)
        else -> total()
    }
    private fun xOf(ms: Long) = label + pad + ms.toFloat() / window().coerceAtLeast(1) * span

    private fun time(ms: Long) = String.format(java.util.Locale("id"), "%.2f dtk", ms / 1000f)

    /** Kiri dan kanan blok di layar; blok sangat pendek dilebarkan supaya terlihat. */
    private fun edges(block: ClipFlow.Block): Pair<Float, Float> {
        val left = xOf(block.start)
        return left to maxOf(left + 10 * density, xOf(block.end))
    }

    override fun onDraw(canvas: Canvas) {
        fitRows()
        canvas.drawColor(Color.parseColor("#16202A"))
        // Mistar waktu sama dengan editor video.
        val step = Ruler.step(window().coerceAtLeast(1), span, 64 * density)
        val small = (step / 5).coerceAtLeast(1)
        paint.textSize = 10 * density
        paint.color = Color.parseColor("#8A9AAB")
        var ms = 0L
        while (ms <= window()) {
            val x = xOf(ms)
            val major = ms % step == 0L
            canvas.drawRect(x, 0f, x + density, (if (major) 5 else 3) * density, paint)
            if (major) {
                val text = CutList.time(ms)
                val half = paint.measureText(text) / 2
                canvas.drawText(text, x.coerceIn(label + half, maxOf(label + half, width - half)), ruler - 3 * density, paint)
            }
            ms += small
        }
        paint.color = Color.parseColor("#DCE7F2")
        paint.textSize = 11 * density
        canvas.drawText(clock, 6 * density, 13 * density, paint)
        val blocks = flow.blocks(length, hasImage)
        canvas.save()
        canvas.clipRect(0f, lanesTop, width.toFloat(), height.toFloat())
        lanes.forEachIndexed { i, lane ->
            val top = lanesTop + i * row - scroll
            val middle = top + row / 2 + 4 * density
            val chosen = lane.kind != -1 && lane.kind == selected && selectedMark < 0
            paint.color = Color.parseColor(if (chosen) "#0F4F4A" else "#1C2733")
            canvas.drawRect(0f, top, label, top + row, paint)
            paint.color = Color.parseColor("#2A3947")
            canvas.drawRect(0f, top + row - density, width.toFloat(), top + row, paint)
            paint.color = Color.parseColor("#DCE7F2")
            paint.textSize = 11 * density
            canvas.drawText(lane.name, 6 * density, middle, paint)
            if (hasDot(lane.kind)) {
                val on = when (lane.kind) {
                    ClipFlow.THUMB -> hasImage
                    ClipFlow.HOOK -> flow.hook != ClipFlow.HOOK_OFF
                    else -> flow.closing
                }
                val dot = if (on) trackOn else trackOff
                val half = minOf(28 * density, row) / 2
                dot.setBounds((dotX - half).toInt(), (top + row / 2 - half).toInt(), (dotX + half).toInt(), (top + row / 2 + half).toInt())
                dot.draw(canvas)
            }
            // Teks wajib dan subtitle mengikuti video (dan cuplikan), tanpa gambar awal.
            val block = if (lane.kind < 0) ClipFlow.Block(lane.kind, flow.insertMs(hasImage), total())
            else blocks.firstOrNull { it.kind == lane.kind } ?: return@forEachIndexed
            if (block.start > window()) return@forEachIndexed
            val (left, right) = edges(block)
            paint.color = Color.parseColor(lane.color)
            canvas.drawRect(left, top + 4 * density, right, top + row - 5 * density, paint)
            if (chosen) {
                paint.color = Color.WHITE
                canvas.drawRect(left, top + 4 * density, right, top + 6 * density, paint)
                canvas.drawRect(left, top + row - 7 * density, right, top + row - 5 * density, paint)
            }
            paint.color = Color.WHITE
            paint.textSize = 11 * density
            if (lane.kind >= 0) {
                val name = if (lane.kind == ClipFlow.VIDEO) "isi klip" else time(block.end - block.start)
                val room = right - left
                val x = if (room > paint.measureText(name) + 8 * density) left + 4 * density else right + 4 * density
                canvas.drawText(name, x, middle, paint)
            }
            // Gagang tarik.
            if (!locked && lane.kind >= 0 && lane.kind != ClipFlow.VIDEO) {
                val x = if (lane.kind == ClipFlow.CLOSING) left else right
                canvas.drawRect(x - 3 * density, top + 3 * density, x + 3 * density, top + row - 4 * density, paint)
            }
        }
        canvas.restore()
        canvas.save()
        canvas.clipRect(label, 0f, width.toFloat(), height.toFloat())
        drawMarks(canvas)
        if (playhead >= 0 && playhead <= window()) {
            paint.color = Color.RED
            val x = xOf(playhead)
            canvas.drawRect(x - density, 0f, x + density, height.toFloat(), paint)
        }
        canvas.restore()
    }

    private fun drawMarks(canvas: Canvas) {
        val list = marks ?: return
        list.forEachIndexed { i, saved ->
            val m = if (i == mark) draft ?: saved else saved
            val left = xOf(m.start)
            val right = maxOf(left + 10 * density, xOf(m.end))
            paint.color = Color.parseColor(TONES[i % TONES.size])
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (if (i == selectedMark) 3 else 1) * density
            canvas.drawRect(left + density, ruler, right - density, height - density, paint)
            paint.style = Paint.Style.FILL
            // Kepala penanda: tempat memegang untuk menggeser atau menarik tepinya.
            canvas.drawRect(left + density, ruler, right - density, ruler + head, paint)
            paint.color = Color.parseColor("#0B1218")
            paint.textSize = 10 * density
            val title = "${m.name} ${(m.end - m.start) / 1000} dtk"
            val fits = paint.breakText(title, true, maxOf(0f, right - left - 8 * density), null)
            canvas.drawText(title, 0, fits, left + 4 * density, ruler + head - 6 * density, paint)
        }
    }

    /** Sentuhan pada kepala penanda. false = bukan di sana. */
    private fun touchMark(event: MotionEvent): Boolean {
        val list = marks ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.y >= ruler + head) return false
                val reach = 14 * density
                val i = list.indexOfLast { event.x >= xOf(it.start) - reach / 2 && event.x <= xOf(it.end) + reach / 2 }
                if (i < 0) return false
                mark = i
                selectedMark = i
                val left = xOf(list[i].start)
                val right = xOf(list[i].end)
                markMode = when {
                    right - left < reach * 3 -> 0
                    event.x < left + reach -> 1
                    event.x > right - reach -> 2
                    else -> 0
                }
                frozen = window()
                downX = event.x
                dragged = false
                draft = null
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (mark < 0) return false
                val dx = event.x - downX
                if (!dragged && abs(dx) <= slop) return true
                dragged = true
                val delta = (dx / span * frozen).toLong() / 100 * 100
                draft = FlowPlan.drag(list[mark], markMode, delta)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (mark < 0) return false
                val changed = draft.takeIf { event.actionMasked == MotionEvent.ACTION_UP }
                val at = mark
                mark = -1
                draft = null
                frozen = 0L
                if (changed != null) {
                    selectedMark = -1
                    onMarks(list.mapIndexed { i, m -> if (i == at) changed else m })
                } else invalidate()
            }
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        fitRows()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent.requestDisallowInterceptTouchEvent(true)
            downY = event.y
            scrollFrom = scroll
            scrolling = false
            seeking = false
        }
        if (!locked && touchMark(event)) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val lane = if (event.y < lanesTop) null else lanes.getOrNull(((event.y - lanesTop + scroll) / row).toInt())
                held = lane?.kind ?: -1
                downX = event.x
                start = flow
                dragged = false
                // Titik hijau: nyala-matikan lajur.
                if (lane != null && hasDot(lane.kind) && abs(event.x - dotX) < 16 * density) {
                    held = -1
                    onToggle(lane.kind)
                    return true
                }
                // Mistar atau tempat kosong: pindah waktu.
                val onBlock = lane != null && flow.blocks(length, hasImage)
                    .any { it.kind == lane.kind && it.kind != ClipFlow.VIDEO && event.x >= edges(it).first - 8 * density && event.x <= edges(it).second + 8 * density }
                if (!locked && event.x >= label && (event.y < ruler || !onBlock)) {
                    seeking = true
                    if (event.y < ruler) {
                        held = -1
                        onSeek(timeAt(event.x))
                        return true
                    }
                }
                if (held == TEXT || held >= 0 && flow.blocks(length, hasImage).any { it.kind == held }) {
                    selectedMark = -1
                    selected = held
                    onSelect(held)
                    if (held == TEXT) held = -1
                } else held = -1
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (seeking && downY < ruler) {
                    onSeek(timeAt(event.x))
                    return true
                }
                // Geser tegak = menggulir lajur, selama belum sedang menarik blok.
                if (deck && !dragged && (scrolling || abs(dy) > slop && abs(dy) > abs(dx))) {
                    scrolling = true
                    scroll = scrollFrom - dy
                    fitRows()
                    invalidate()
                    return true
                }
                if (locked || held < 0 || held == ClipFlow.VIDEO) return true
                if (!dragged && abs(dx) <= slop) return true
                dragged = true
                val delta = (dx / span * window()).toLong()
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
                else if (seeking && !scrolling && downY >= ruler) onSeek(timeAt(event.x))
            MotionEvent.ACTION_CANCEL -> flow = start
        }
        return true
    }

    companion object {
        /** Lajur teks wajib: bisa dipilih untuk dibuang. */
        const val TEXT = -2
        private val TONES = listOf("#FFD6A5", "#BDE0FE", "#F9B9DD", "#CDEAC0")
    }
}
