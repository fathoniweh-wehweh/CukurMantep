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
import dev.cukurmantep.plan.FlowZoom
import dev.cukurmantep.plan.Ruler
import dev.cukurmantep.plan.Span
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
    /** Satu gambar tempelan; [from] dan [to] dihitung dari awal isi klip contoh. null = tidak muat. */
    class Asset(val key: String, val name: String, val range: LongRange?, val color: String = "#2E7D68")
    var assets: List<Asset> = emptyList()
        set(value) {
            field = value
            if (value.none { it.key == selectedAsset }) selectedAsset = null
            invalidate()
        }
    /** true = garis waktu ini menerima aset (Bingkai). */
    var takesAssets = false
    var selectedAsset: String? = null
    var onAsset: (key: String, from: Long, to: Long) -> Unit = { _, _, _ -> }
    /** Jari di atas tong sampah (di luar garis waktu)? Sekaligus menyalakan sorotannya. */
    var overTrash: (rawX: Float, rawY: Float) -> Boolean = { _, _ -> false }
    var onAssetTrash: (key: String) -> Unit = {}
    private var trashing = false
    private var heldAsset: Asset? = null
    private var assetMode = 0
    private var assetDraft: LongRange? = null
    private var hovering = false
    var selected = ClipFlow.VIDEO
        set(value) {
            field = value
            invalidate()
        }
    /** Penanda alur; null = mode review mati. */
    var marks: List<FlowPlan.Mark>? = null
        set(value) {
            val resized = value?.size != field?.size
            field = value
            if (resized) zoomedMark = -1
            if (value == null) restoreZoom()
            if (selectedMark >= (value?.size ?: 0)) selectedMark = -1
            invalidate()
        }
    var selectedMark = -1
    /** Penanda yang sedang diperbesar lewat tombolnya; -1 = tidak ada. */
    private var zoomedMark = -1
    /** Tampilan sebelum memakai tombol zoom. */
    private var zoomBefore: FlowZoom.View? = null
    private var zoomPress = -1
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
    private fun timeAt(x: Float) = ((x - label - pad + pan) / (span.coerceAtLeast(1f) * zoom) * window()).toLong().coerceIn(0L, window())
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

    private class Lane(val name: String, val kind: Int, val color: String, val asset: Asset? = null)

    // Tiga lajur teratas adalah yang bisa diatur; sisanya digulir, seperti editor video. Video tidak punya lajur.
    private val flowLanes = listOf(
        Lane("Gambar awal", ClipFlow.THUMB, "#2B5C8A"),
        Lane("Hook", ClipFlow.HOOK, "#C2185B"),
        Lane("Penutup", ClipFlow.CLOSING, "#6A3D7A"),
        Lane("Teks wajib", TEXT, "#7A5E1C"),
        Lane("Subtitle", -1, "#8A7A20"),
    )

    /** Lajur aset paling atas: satu per gambar, atau satu lajur kosong sebagai tempat jatuh. */
    private val lanes: List<Lane>
        get() {
            if (!takesAssets) return flowLanes
            val video = listOf(Lane("Video", VIDEO_REF, "#3D4F63"))
            val own = if (assets.isEmpty()) listOf(Lane("Aset", ASSET, "#2E7D68"))
            else assets.map { Lane(it.name, ASSET, it.color, it) }
            // Gambar awal, hook, dan penutup hanya tampil saat Alur clip dibuka.
            val rest = if (marks != null) flowLanes else flowLanes.filter { it.kind < 0 }
            return video + own + rest
        }

    /** Waktu hasil saat isi klip mulai (sesudah gambar sisipan dan cuplikan). */
    private fun contentStart() = flow.insertMs(hasImage) + flow.teaserMs(length)

    private fun inside(rawX: Float, rawY: Float): Boolean {
        val at = IntArray(2)
        getLocationOnScreen(at)
        return rawX >= at[0] && rawX < at[0] + width && rawY >= at[1] && rawY < at[1] + height
    }

    /** Aset sedang melayang di atas garis waktu. */
    fun dragOver(rawX: Float, rawY: Float) {
        val now = inside(rawX, rawY)
        if (now && !hovering) scroll = 0f
        hovering = now
        invalidate()
    }

    fun dragCancel() {
        hovering = false
        invalidate()
    }

    /** Waktu di dalam klip tempat aset dilepas; null bila dilepas di luar garis waktu. */
    fun dropAt(rawX: Float, rawY: Float): Long? {
        dragCancel()
        if (!inside(rawX, rawY)) return null
        val at = IntArray(2)
        getLocationOnScreen(at)
        val x = maxOf(rawX - at[0], label + pad)
        return (timeAt(x) - contentStart()).coerceIn(0L, maxOf(0L, length - Span.DEFAULT_MS))
    }

    private fun assetEdges(range: LongRange): Pair<Float, Float> {
        val left = xOf(contentStart() + range.first)
        return left to maxOf(left + 10 * density, xOf(contentStart() + range.last))
    }

    private fun drawAsset(canvas: Canvas, lane: Lane, top: Float, middle: Float) {
        val asset = lane.asset
        paint.textSize = 11 * density
        if (asset == null) {
            paint.color = Color.parseColor("#8A9AAB")
            canvas.drawText("Tarik gambar ke sini", label + pad, middle, paint)
            return
        }
        val range = (if (asset.key == heldAsset?.key) assetDraft else null) ?: asset.range
        if (range == null) {
            paint.color = Color.parseColor("#8A9AAB")
            canvas.drawText("Tidak muat di klip contoh", label + pad, middle, paint)
            return
        }
        val (left, right) = assetEdges(range)
        paint.color = Color.parseColor(if (trashing && asset.key == heldAsset?.key) "#C0392B" else lane.color)
        canvas.drawRect(left, top + 4 * density, right, top + row - 5 * density, paint)
        paint.color = Color.WHITE
        if (asset.key == selectedAsset) {
            canvas.drawRect(left, top + 4 * density, right, top + 6 * density, paint)
            canvas.drawRect(left, top + row - 7 * density, right, top + row - 5 * density, paint)
        }
        val words = time(range.last - range.first)
        if (right - left > paint.measureText(words) + 16 * density) canvas.drawText(words, left + 8 * density, middle, paint)
        if (!locked) {
            canvas.drawRect(left, top + 3 * density, left + 4 * density, top + row - 4 * density, paint)
            canvas.drawRect(right - 4 * density, top + 3 * density, right, top + row - 4 * density, paint)
        }
    }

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
        marks != null -> maxOf(total(), target, marks?.maxOfOrNull { it.end } ?: 0L)
        else -> total()
    }
    private fun xOf(ms: Long) = label + pad - pan + ms.toFloat() / window().coerceAtLeast(1) * span * zoom

    // Cubit dua jari untuk memperbesar, seperti editor video.
    private var zoom = 1f
    private var pan = 0f
    private var pinched = false
    private var lastFocus = 0f
    private val pinch = android.view.ScaleGestureDetector(context, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: android.view.ScaleGestureDetector): Boolean {
            lastFocus = d.focusX
            // Cubitan mengambil alih dari tombol zoom.
            zoomedMark = -1
            zoomBefore = null
            zoomPress = -1
            return true
        }

        override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
            val origin = label + pad
            val at = (lastFocus - origin + pan) / zoom
            zoom = (zoom * d.scaleFactor).coerceIn(1f, maxOf(12f, window() / 5000f, zoom))
            pan = (at * zoom - (d.focusX - origin)).coerceIn(0f, maxOf(0f, span * (zoom - 1f)))
            lastFocus = d.focusX
            invalidate()
            return true
        }
    })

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
        val step = Ruler.step(window().coerceAtLeast(1), span * zoom, 64 * density)
        val small = (step / 5).coerceAtLeast(1)
        paint.textSize = 10 * density
        paint.color = Color.parseColor("#8A9AAB")
        var ms = 0L
        while (ms <= window()) {
            val x = xOf(ms)
            val major = ms % step == 0L
            // Saat diperbesar, garis di luar layar tidak digambar.
            val seen = x >= label && x <= width
            if (seen) canvas.drawRect(x, 0f, x + density, (if (major) 5 else 3) * density, paint)
            if (major && seen) {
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
            canvas.drawText(lane.name, 0, paint.breakText(lane.name, true, label - 8 * density, null), 6 * density, middle, paint)
            if (lane.kind == ASSET) {
                if (hovering || lane.asset?.key == selectedAsset && lane.asset != null) {
                    paint.color = Color.argb(60, 90, 220, 180)
                    canvas.drawRect(label, top, width.toFloat(), top + row, paint)
                }
                canvas.save()
                canvas.clipRect(label, top, width.toFloat(), top + row)
                drawAsset(canvas, lane, top, middle)
                canvas.restore()
                return@forEachIndexed
            }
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
            val block = if (lane.kind == VIDEO_REF) ClipFlow.Block(lane.kind, contentStart(), contentStart() + length)
            else if (lane.kind < 0) ClipFlow.Block(lane.kind, flow.insertMs(hasImage), total())
            else blocks.firstOrNull { it.kind == lane.kind } ?: return@forEachIndexed
            if (block.start > window()) return@forEachIndexed
            val (left, right) = edges(block)
            canvas.save()
            canvas.clipRect(label, top, width.toFloat(), top + row)
            paint.color = Color.parseColor(lane.color)
            canvas.drawRect(left, top + 4 * density, right, top + row - 5 * density, paint)
            if (chosen) {
                paint.color = Color.WHITE
                canvas.drawRect(left, top + 4 * density, right, top + 6 * density, paint)
                canvas.drawRect(left, top + row - 7 * density, right, top + row - 5 * density, paint)
            }
            paint.color = Color.WHITE
            paint.textSize = 11 * density
            if (lane.kind == VIDEO_REF) {
                canvas.drawText("Klip contoh " + CutList.time(length), left + 8 * density, middle, paint)
            }
            if (lane.kind >= 0) {
                val name = time(block.end - block.start)
                val room = right - left
                val x = if (room > paint.measureText(name) + 8 * density) left + 4 * density else right + 4 * density
                canvas.drawText(name, x, middle, paint)
            }
            // Gagang tarik.
            if (!locked && lane.kind >= 0) {
                val x = if (lane.kind == ClipFlow.CLOSING) left else right
                canvas.drawRect(x - 3 * density, top + 3 * density, x + 3 * density, top + row - 4 * density, paint)
            }
            canvas.restore()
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
            val title = markTitle(m)
            val button = zoomCenter(m)
            val from = maxOf(left, label) + 4 * density
            val room = if (button == null) right - from - 4 * density
                else button - FlowZoomButton.HALF * density - from - 3 * density
            val fits = paint.breakText(title, true, maxOf(0f, room), null)
            canvas.drawText(title, 0, fits, from, ruler + head - 6 * density, paint)
            if (button != null) {
                FlowZoomButton.draw(canvas, paint, button, ruler + head / 2, i == zoomedMark, density)
            }
        }
    }

    private fun markTitle(m: FlowPlan.Mark) = "${m.name} ${(m.end - m.start) / 1000} dtk"

    /** Letak tombol zoom penanda; null bila penandanya di luar layar. */
    private fun zoomCenter(m: FlowPlan.Mark): Float? {
        val from = maxOf(xOf(m.start), label)
        val to = minOf(maxOf(xOf(m.end), xOf(m.start) + 10 * density), width.toFloat())
        if (to <= from) return null
        paint.textSize = 10 * density
        return FlowZoomButton.center(from, to, paint.measureText(markTitle(m)), density)
    }

    /** Perbesar ke satu bagian alur; diketuk lagi, kembali ke tampilan semula. */
    private fun toggleZoom(index: Int) {
        val m = marks?.getOrNull(index) ?: return
        if (index == zoomedMark) return restoreZoom()
        if (zoomBefore == null) zoomBefore = FlowZoom.View(zoom, pan)
        val view = FlowZoom.fit(m.start, m.end, window(), span)
        zoom = view.zoom
        pan = view.pan
        zoomedMark = index
        onSeek(m.start)
        invalidate()
    }

    private fun restoreZoom() {
        val view = zoomBefore ?: return
        zoom = view.zoom
        pan = view.pan
        zoomBefore = null
        zoomedMark = -1
        invalidate()
    }

    /**
     * Ketukan pada tombol zoom. Sentuhannya tetap diteruskan, supaya penanda sempit masih bisa digeser;
     * true hanya saat jari diangkat tanpa bergeser.
     */
    private fun touchZoom(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                zoomPress = -1
                val list = marks ?: return false
                if (event.y < ruler || event.y > ruler + head + 6 * density || event.x < label) return false
                zoomPress = list.indexOfLast { m -> zoomCenter(m)?.let { abs(event.x - it) <= 17 * density } == true }
                downX = event.x
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) zoomPress = -1
            MotionEvent.ACTION_UP -> if (zoomPress >= 0) {
                val at = zoomPress
                zoomPress = -1
                mark = -1
                draft = null
                frozen = 0L
                seeking = false
                toggleZoom(at)
                return true
            }
            MotionEvent.ACTION_CANCEL -> zoomPress = -1
        }
        return false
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
                val delta = (dx / (span * zoom) * frozen).toLong() / 100 * 100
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

    /** Geser blok aset atau tarik tepinya. false = sentuhan bukan di blok aset. */
    private fun touchAsset(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                heldAsset = null
                if (event.y < lanesTop) return false
                val asset = lanes.getOrNull(((event.y - lanesTop + scroll) / row).toInt())?.asset ?: return false
                val range = asset.range
                val reach = 14 * density
                val onBlock = range != null && assetEdges(range).let { event.x >= it.first - reach && event.x <= it.second + reach }
                if (event.x >= label && !onBlock) return false
                selectedAsset = asset.key
                selectedMark = -1
                selected = ClipFlow.VIDEO
                downX = event.x
                dragged = false
                assetDraft = null
                if (event.x >= label && range != null) {
                    val (left, right) = assetEdges(range)
                    heldAsset = asset
                    assetMode = when {
                        right - left < reach * 3 -> if (event.x > right) 2 else 0
                        event.x < left + reach -> 1
                        event.x > right - reach -> 2
                        else -> 0
                    }
                }
                invalidate()
                // Nama lajur: cukup dipilih; geser tegak tetap menggulir.
                return heldAsset != null
            }
            MotionEvent.ACTION_MOVE -> {
                val asset = heldAsset ?: return false
                val range = asset.range ?: return false
                val dx = event.x - downX
                if (!dragged && abs(dx) <= slop && abs(event.y - downY) <= slop) return true
                dragged = true
                trashing = overTrash(event.rawX, event.rawY)
                if (trashing) {
                    assetDraft = null
                    invalidate()
                    return true
                }
                val delta = (dx / (span.coerceAtLeast(1f) * zoom) * window()).toLong() / 100 * 100
                val size = range.last - range.first
                val min = minOf(500L, length)
                assetDraft = when (assetMode) {
                    1 -> (range.first + delta).coerceIn(0L, maxOf(0L, range.last - min))..range.last
                    2 -> range.first..(range.last + delta).coerceIn(minOf(length, range.first + min), length)
                    else -> (range.first + delta).coerceIn(0L, maxOf(0L, length - size)).let { it..it + size }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val asset = heldAsset ?: return false
                val draft = assetDraft.takeIf { event.actionMasked == MotionEvent.ACTION_UP }
                heldAsset = null
                assetDraft = null
                val drop = trashing && event.actionMasked == MotionEvent.ACTION_UP
                trashing = false
                overTrash(-1f, -1f)
                if (drop) onAssetTrash(asset.key)
                else if (draft != null) onAsset(asset.key, draft.first, draft.last)
                else invalidate()
                return true
            }
        }
        return heldAsset != null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        fitRows()
        pinch.onTouchEvent(event)
        if (event.pointerCount > 1) {
            // Cubitan membatalkan geseran yang sedang berjalan.
            pinched = true
            heldAsset = null
            assetDraft = null
            held = -1
            mark = -1
            draft = null
            frozen = 0L
            seeking = false
            parent.requestDisallowInterceptTouchEvent(true)
            return true
        }
        if (pinched) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) pinched = false
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent.requestDisallowInterceptTouchEvent(true)
            downY = event.y
            scrollFrom = scroll
            scrolling = false
            seeking = false
        }
        // Zoom hanya mengubah tampilan, jadi boleh juga saat terkunci.
        if (touchZoom(event)) return true
        if (!locked && touchMark(event)) return true
        if (!locked && touchAsset(event)) return true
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
                    .any { it.kind == lane.kind && event.x >= edges(it).first - 8 * density && event.x <= edges(it).second + 8 * density }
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
                    selectedAsset = null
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
                if (locked || held < 0) return true
                if (!dragged && abs(dx) <= slop) return true
                dragged = true
                val delta = (dx / (span * zoom) * window()).toLong()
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
        private const val ASSET = -3
        private const val VIDEO_REF = -4
        private val TONES = listOf("#FFD6A5", "#BDE0FE", "#F9B9DD", "#CDEAC0")
    }
}
