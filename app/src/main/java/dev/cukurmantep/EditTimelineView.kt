package dev.cukurmantep

import android.net.Uri
import android.view.ScaleGestureDetector
import android.graphics.Path
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.AudioPiece
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.TrackLength
import dev.cukurmantep.plan.FlowPlan
import dev.cukurmantep.plan.FlowZoom
import dev.cukurmantep.plan.MarkTime
import dev.cukurmantep.plan.Ruler
import dev.cukurmantep.plan.Span
import kotlin.math.abs

/**
 * Garis waktu editor, bergaya sama dengan garis waktu kliping: mistar waktu di atas, trek di tengah,
 * dan tampilan dekat klip terpilih di bawah dengan tepi yang bisa digeser. Ketuk atau geser untuk
 * pindah posisi; tahan lalu seret untuk menukar urutan klip atau membuangnya ke tong sampah; aset
 * dari pustaka bisa dijatuhkan ke sini. Trek hanya tampil bila sudah ada isinya.
 */
class EditTimelineView(context: Context) : View(context) {
    /** Isi satu baris trek video; bentuknya sama untuk semua trek. */
    private class Lane(val id: Int) {
        var parts: List<EditParts.Part> = emptyList()
        /** Nama file tiap bagian, untuk ditulis di klipnya. */
        var names: List<String> = emptyList()
        /** Lama video sumber tiap bagian, batas saat tepi klip ditarik keluar. */
        var sourceEnds: List<Long> = emptyList()
    }
    private var lanes = listOf(Lane(Layers.VIDEO))
    /** Trek video yang sedang disunting: pilihan dan gerakan jari berlaku di sini. */
    var activeVideo = Layers.VIDEO
        private set
    /** Baris trek video lain disentuh. */
    var onActivate: (Int) -> Unit = {}
    private val current get() = lanes.first { it.id == activeVideo }
    private val parts get() = current.parts
    private val names get() = current.names
    private val sourceEnds get() = current.sourceEnds

    fun isVideo(row: Int) = lanes.any { it.id == row }

    /** Isi trek video [id]; trek yang belum ada ditambahkan di bawahnya. */
    fun setVideo(id: Int, parts: List<EditParts.Part>, names: List<String>, sourceEnds: List<Long>) {
        val lane = lanes.firstOrNull { it.id == id } ?: Lane(id).also { lanes = lanes + it }
        lane.parts = parts
        lane.names = names
        lane.sourceEnds = sourceEnds
    }

    /** Buang baris trek video [id]; [Layers.VIDEO] tidak pernah dibuang. */
    fun removeVideo(id: Int) {
        if (id == Layers.VIDEO) return
        lanes = lanes.filter { it.id != id }
        if (activeVideo == id) activeVideo = Layers.VIDEO
    }

    fun orderVideos(ids: List<Int>) {
        lanes = lanes.sortedBy { ids.indexOf(it.id) }
    }

    fun activate(row: Int) {
        if (row == activeVideo || !isVideo(row)) return
        activeVideo = row
        onActivate(row)
    }

    /** Batas saat tepi bagian [index] di trek aktif ditarik keluar; 0 = tidak diketahui. */
    fun sourceLimit(index: Int) = sourceEnds.getOrElse(index) { 0L }
    var selected = 0
    /** Rentang waktu yang akan dirender (render per klip); null = tidak ditandai. */
    var renderRange: LongRange? = null
    var playhead = 0L
    /** Panjang video, bisa melewati ujung Video 1. */
    var length = 0L
    private fun videoLength() = maxOf(length, lanes.maxOf { EditParts.total(it.parts) })
    /** Lebar penuh tampilan: ada ruang kosong di kanan untuk menyeret klip melewati ujung. */
    private fun scale() = videoLength().let { it + it / 4 }
    /** Trek yang potongannya diberi nomor besar (fitur Per bagian). */
    var numberRow: Int? = null
    /** Mode tumpukan: klip yang dipilih (ungu), berurutan; null = mode mati. */
    var stackKeys: Set<String>? = null
        set(value) { field = value; invalidate() }
    var onStackPick: (key: String) -> Unit = {}
    private var swallow = false
    /** Dua klip satu trek ditukar (hanya di Per bagian). */
    var onSwap: (first: String, second: String) -> Unit = { _, _ -> }
    var onRename: (row: Int, title: String) -> Unit = { _, _ -> }
    /** Trek yang punya bagian untuk disusun. */
    fun tracks(): List<Pair<Int, String>> = rows()
        .filter { isVideo(it.id) || clips.any { c -> c.row == it.id } }
        .map { it.id to it.title }
    /** Penanda alur; tidak null = mode review: hanya penanda yang bisa digeser. */
    var flow: List<FlowPlan.Mark>? = null
        set(value) {
            // Penanda ditambah, dihapus, atau review dimatikan: nomor zoom tidak berlaku lagi.
            if (value?.size != field?.size) zoomedMark = -1
            field = value
            if (value == null) restoreZoom()
        }
    /** Penanda yang sedang diperbesar lewat tombolnya; -1 = tidak ada. */
    private var zoomedMark = -1
    /** Tampilan sebelum memakai tombol zoom. */
    private var zoomBefore: FlowZoom.View? = null
    /** Tombol zoom yang sedang ditekan. */
    private var zoomPress = -1
    var onFlow: (index: Int, mark: FlowPlan.Mark) -> Unit = { _, _ -> }
    private var mark = -1
    private var markMode = 0
    private var markDraft: FlowPlan.Mark? = null
    private var reviewX = 0f
    private var reviewY = 0f
    private var reviewMoved = false
    /** Trek teks ditampilkan walau belum ada teksnya (fitur Teks sedang dibuka). */
    var hasText = false
    /** Gambar, animasi, dan teks beserta waktu tampilnya. */
    class Clip(
        val key: String, val row: Int, val name: String, val span: Span,
        /** Audio: rentang hasil geser atau tarik, dibatasi lama filenya. null = aturan [Span] biasa. */
        val adjust: ((mode: Int, delta: Long) -> Span)? = null,
        val color: String? = null,
    )
    var clips: List<Clip> = emptyList()
    var onSpan: (key: String, span: Span) -> Unit = { _, _ -> }
    var onDeleteClip: (key: String) -> Unit = {}
    /** Klip yang punya [Clip.adjust] selesai digeser ([mode] 0) atau ditarik tepinya. */
    var onAdjust: (key: String, mode: Int, delta: Long) -> Unit = { _, _, _ -> }
    private var heldDelta = 0L
    /** Urutan trek tempelan baru saja ditukar. */
    var onTracksMoved: () -> Unit = {}
    private var clipKey: String? = null
    /** Klip yang sedang dipilih, atau null. */
    val selectedClip: String? get() = clipKey?.takeIf { key -> clips.any { it.key == key } }
    fun selectClip(key: String?) {
        clipKey = key
        invalidate()
    }
    /** Trek yang isinya klip bisa dipilih: tempelan dan suara. */
    private fun hasClips(id: Int) = Layers.isOverlay(id) || clips.any { it.row == id }
    private var held: Clip? = null
    /** 0 = geser, 1 = tepi awal, 2 = tepi akhir. */
    private var holdMode = 0
    private var clipDrag = false
    private var newSpan: Span? = null

    var onSeek: (Long) -> Unit = {}
    /** Kepala garis merah diketuk (tanpa digeser): potong di situ. */
    var onCutHead: () -> Unit = {}
    /** Mode potong: penanda jadi merah bergunting, dan ketukan di kepalanya memotong. */
    var cutArmed = false
    /** Angka waktu di kotak penanda diketuk: waktu diketik sendiri. */
    var onTimeHead: () -> Unit = {}
    private var onHead = false
    /** Jari mengenai gunting (true) atau angka waktunya (false) di kotak penanda. */
    private var onScissors = false
    /** Tepi kiri, batas gunting, dan tepi kanan kotak penanda saat mode potong. */
    private var headLeft = 0f
    private var headSplit = 0f
    private var headRight = 0f
    var canUndo = false
    var canRedo = false
    var onUndo: () -> Unit = {}
    /** Kotak transisi di awal bagian [index] diketuk. */
    var onTransition: (index: Int) -> Unit = {}

    private var zoom = 1f
    private var pan = 0f
    private var pinched = false
    private var lastFocus = 0f
    private var followed = -1L
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            lastFocus = d.focusX
            // Cubitan mengambil alih dari tombol zoom.
            zoomedMark = -1
            zoomBefore = null
            zoomPress = -1
            return true
        }

        override fun onScale(d: ScaleGestureDetector): Boolean {
            val at = (maxOf(d.focusX, label) - label + pan) / zoom
            // Sampai kira-kira 5 detik selebar layar, supaya klip 1 detik mudah diatur.
            val next = (zoom * d.scaleFactor).coerceIn(1f, maxOf(12f, videoLength() / 5000f, zoom))
            zoom = next
            pan = at * next - (maxOf(d.focusX, label) - label) + lastFocus - d.focusX
            lastFocus = d.focusX
            limitPan()
            invalidate()
            return true
        }
    })
    private val span get() = (width - label).coerceAtLeast(1f)
    private fun limitPan() {
        pan = pan.coerceIn(0f, span * (zoom - 1f))
    }
    /** Bagian yang batas awalnya ada di titik sentuh, atau -1. */
    private fun jointAt(x: Float, y: Float): Int {
        if (x < label || rowAt(y)?.id != activeVideo) return -1
        return (1 until parts.size).firstOrNull { abs(x - xOf(EditParts.offset(parts, it))) < 18 * density } ?: -1
    }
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
    /** Bagian [part] digeser sejauh [delta] ms tanpa mengubah urutan. */
    var onShift: (part: Int, delta: Long) -> Unit = { _, _ -> }
    /** Buang trek [row]; untuk trek video, bagian nomor [part]. */
    var onDelete: (row: Int, part: Int) -> Unit = { _, _ -> }
    /** Aset pustaka dijatuhkan; [slot] posisi sisip bila berupa video. */
    var onDropAsset: (MediaLibrary.Item, Int, Long, Int?) -> Unit = { _, _, _, _ -> }

    /** Tepi klip selesai digeser; waktu dalam video sumber. */
    var onTrim: (part: Int, startMs: Long, endMs: Long) -> Unit = { _, _, _ -> }
    /** Mode split: ketuk klip untuk memilih, seret klip ke klip lain untuk menumpuk. */
    var picking = false
    /** Klip terpilih di mode split, urut sesuai urutan memilih. */
    var picks: List<Int> = emptyList()
    var onPick: (part: Int) -> Unit = {}
    /** Klip gambar/animasi terpilih di mode split. */
    var clipPicks: List<String> = emptyList()
    var onPickClip: (row: Int, key: String) -> Unit = { _, _ -> }
    var onStack: (from: Int, to: Int) -> Unit = { _, _ -> }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val label get() = 128 * density
    // Mode potong: bagian atas meninggi supaya kotak gunting mudah ditekan.
    private val header get() = (if (cutArmed) 30 else 20) * density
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

    private class Row(val id: Int, val name: String) {
        /** Nama yang ditampilkan; [name] tetap bawaan karena menentukan jenis trek. */
        var title = name
    }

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
    private var dropY = 0f
    private var dropItem: MediaLibrary.Item? = null

    private var onStrip = false
    /** 0 = tidak ada, 1 = tepi awal, 2 = tepi akhir. */
    private var edge = 0
    private var trimIndex = -1
    private var trimStart = 0L
    private var trimEnd = 0L
    private var viewFrom = 0L
    private var viewTo = 1L

    private val longPress = Runnable {
        // Menahan tepi klip tetap mengubah lama, bukan menyeret klipnya.
        if (pressedRow == null || ExportState.running || (held != null && holdMode != 0)) return@Runnable
        dragging = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    /** Dari atas: gambar/teks/animasi (urutan pilihan), lalu video, lalu suara. */
    private fun rows(): List<Row> {
        val list = ArrayList<Row>()
        for (id in Layers.overlayOrder(context)) {
            val extra = id in Layers.extras(context)
            if (!extra && clips.none { it.row == id } && !(id == Layers.TEXT && hasText)) continue
            val kind = Layers.kind(id)
            val name = if (kind == Layers.TEXT) "Teks" else if (kind == Layers.ANIM) "Animasi" else "Gambar"
            val number = Layers.extras(context).filter { Layers.kind(it) == kind }.indexOf(id) + 2
            list += Row(id, if (extra) "$name $number" else name)
        }
        val order = Layers.order(context)
        fun rank(id: Int) = order.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it }
        // Trek yang lebih baru tampil di depan, jadi barisnya di atas. Trek kosong tetap terlihat
        // selama trek videonya lebih dari satu, supaya bisa diisi.
        lanes.withIndex().reversed().forEach { (i, lane) ->
            if (lane.parts.isNotEmpty() || lanes.size > 1) list += Row(lane.id, "Video ${i + 1}")
        }
        Layers.rows(context).sortedBy { rank(it) }.forEach { list += Row(it, Layers.name(context, it)) }
        list.forEach { row -> Layers.custom(context, row.id)?.let { row.title = it } }
        return list
    }

    private class Box(val clip: Clip, val span: Span, val left: Float, val right: Float, val top: Float, val bottom: Float)

    /** Letak klip di satu trek tempelan; [top] dan [bottom] dihitung dari atas trek. */
    private fun boxes(row: Int): List<Box> {
        val total = videoLength()
        if (total <= 0) return emptyList()
        val own = clips.filter { it.row == row }
        val spans = own.map { c -> newSpan?.takeIf { held?.key == c.key } ?: c.span }
        val lanes = Span.lanes(spans, total)
        val step = (rowHeight(row) - 7 * density) / ((lanes.maxOrNull() ?: 0) + 1)
        return own.mapIndexed { i, c ->
            val seen = TrackLength.shown(spans[i], total)
            val left = xOf(seen.start)
            val top = 3 * density + lanes[i] * step
            Box(c, spans[i], left, maxOf(left + 4 * density, xOf(seen.end)), top, top + step - density)
        }
    }

    /** Klip di titik sentuh beserta bagian yang dipegang. [y] dihitung dari atas trek. */
    private fun clipAt(row: Int, x: Float, y: Float): Pair<Clip, Int>? {
        val all = boxes(row)
        fun part(b: Box, outer: Float): Int? {
            val wide = b.right - b.left >= 48 * density
            val inner = if (wide) 16 * density else 0f
            return when {
                !wide && x >= b.left - 3 * density && x <= b.right + 3 * density -> 0
                x >= b.left - outer && x <= b.left + inner -> 1
                x >= b.right - inner && x <= b.right + outer -> 2
                x > b.left && x < b.right -> 0
                else -> null
            }
        }
        // Klip terpilih didahulukan; pegangan tepinya ada di luar klip supaya klip pendek tetap bisa ditarik.
        all.firstOrNull { it.clip.key == clipKey }?.let { b -> part(b, 24 * density)?.let { return b.clip to it } }
        for (b in all.reversed()) {
            if (y < b.top || y > b.bottom + density) continue
            val wide = b.right - b.left >= 48 * density
            if (wide) part(b, 8 * density)?.let { return b.clip to it }
            else if (x >= b.left - 10 * density && x <= b.right + 10 * density) return b.clip to 0
        }
        return null
    }

    private var scroll = 0f
    private var lastY = 0f
    private var scrolling = false
    private var movingRow = false

    // Tiga trek terlihat sekaligus, supaya gambar, teks, dan animasi bisa ditukar tanpa menggulir.
    private fun laneHeight() = maxOf((height - header - bin) / 3, 28 * density)

    /** Trek tempelan meninggi bila klipnya bertumpuk, supaya tiap klip tetap bisa disentuh. */
    private fun rowHeight(id: Int): Float {
        val total = videoLength()
        if (!hasClips(id) || total <= 0) return laneHeight()
        val lanes = Span.lanes(clips.filter { it.row == id }.map { it.span }, total)
        return maxOf(laneHeight(), ((lanes.maxOrNull() ?: 0) + 1) * 22 * density + 7 * density)
    }

    /** Jarak dari atas daftar trek sampai trek ke-[index]. */
    private fun rowTop(rows: List<Row>, index: Int) = rows.take(index).fold(0f) { sum, r -> sum + rowHeight(r.id) }

    private fun rowAt(y: Float): Row? {
        if (y < header || y >= height - bin) return null
        val rows = rows()
        val at = y - header + scroll
        return rows.withIndex().firstOrNull { (i, r) -> at >= rowTop(rows, i) && at < rowTop(rows, i) + rowHeight(r.id) }?.value
    }

    private fun timeAt(x: Float): Long {
        val total = videoLength()
        val fraction = (x - label + pan) / (span * zoom)
        return (fraction * scale()).toLong().coerceIn(0L, total)
    }

    /** Jarak geser jari dari titik sentuh, dalam waktu garis waktu. */
    private fun dragDelta(x: Float) = ((x - downX) / (span * zoom) * scale()).toLong()

    /** Susunan trek video aktif bila klip yang sedang diseret dilepas sekarang. */
    private fun shifted(): List<EditParts.Part> {
        val free = dragging && !movingRow && !picking && numberRow != activeVideo && pressedRow == activeVideo
        if (!free || pressedPart !in parts.indices) return parts
        val start = EditParts.offset(parts, EditParts.block(parts, pressedPart).first)
        return EditParts.moveTo(parts, pressedPart, start + dragDelta(touchX))
    }

    private fun xOf(ms: Long) = label - pan + ms.toFloat() / scale().coerceAtLeast(1) * span * zoom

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
        val total = videoLength()
        val rows = rows()
        val lane = laneHeight()
        wanted?.let { id ->
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0 && height > 0) {
                scroll = rowTop(rows, i) - 2 * lane
                chosen = id
                wanted = null
            }
        }
        val end = width.toFloat()
        canvas.drawColor(color("#16202A"))
        paint.textSize = 11 * density
        paint.color = color("#DCE7F2")
        val editing = newSpan?.takeIf { total > 0 }
        val clock = if (editing == null) "${CutList.time(playhead)} / ${CutList.time(total)}"
            else "${CutList.time(editing.startIn(total))} \u00b7 ${seconds(editing.endIn(total) - editing.startIn(total))}"
        canvas.drawText(clock, 6 * density, 13 * density, paint)
        // Saat diputar dalam keadaan diperbesar, tampilan ikut garis putar.
        if (playhead != followed) {
            followed = playhead
            val x = xOf(playhead)
            if (x < label || x > end - 8 * density) pan += x - (label + span / 4)
        }
        limitPan()
        if (total > 0) ruler(canvas, timeAt(label), timeAt(end), label, end, 0f, header - 3 * density)
        scroll = scroll.coerceIn(0f, maxOf(0f, rowTop(rows, rows.size) - (height - header - bin)))
        canvas.save()
        canvas.clipRect(0f, header, end, height - bin)
        if (lanes.all { it.parts.isEmpty() }) {
            paint.textSize = 12 * density
            paint.color = color("#8A9AAB")
            val y = header + rowTop(rows, rows.size) + 18 * density - scroll
            canvas.drawText("Seret video dari Aset ke sini.", label, y, paint)
        }
        rows.forEachIndexed { i, row ->
            val lane = rowHeight(row.id)
            val y = header + rowTop(rows, i) - scroll
            val middle = y + lane / 2 + 4 * density
            val on = Layers.on(context, row.id)
            paint.textSize = 11 * density
            paint.color = color(if (row.id == chosen) "#0F4F4A" else "#1C2733")
            canvas.drawRect(0f, y, label, y + lane, paint)
            paint.color = color("#2A3947")
            canvas.drawRect(0f, y + lane - density, end, y + lane, paint)
            paint.color = color("#DCE7F2")
            canvas.drawText(fit(row.title, 56 * density), 6 * density, middle, paint)
            if (row.id >= Layers.VIDEO && !Layers.isOverlay(row.id) && row.name != "Video baru") {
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
                canvas.save()
                canvas.clipRect(label, header, end, height - bin)
                paint.color = color(if (on) fill else "#2A3947")
                canvas.drawRect(from, y + 4 * density, to, y + lane - 5 * density, paint)
                paint.color = if (on) ink else color("#8A9AAB")
                canvas.drawText(fit(text, to - maxOf(from, label) - 8 * density), maxOf(from, label) + 4 * density, middle, paint)
                canvas.restore()
            }
            val video = lanes.firstOrNull { it.id == row.id }
            if (video == null) drawClips(canvas, row.id, y, on) else {
                val active = video.id == activeVideo
                (if (active) shifted() else video.parts).let { drawn -> drawn.forEachIndexed { n, p ->
                    // Posisi mengikuti seretan; skala tetap memakai susunan sebelum dilepas.
                    val left = xOf(EditParts.offset(drawn, n))
                    val right = xOf(EditParts.offset(drawn, n) + p.length)
                    val moving = active && dragging && !movingRow && pressedRow == video.id && n == pressedPart
                    val order = if (picking && active) picks.indexOf(n) else -1
                    val fill = if (moving) "#FBC02D" else if (order >= 0) PICK_COLORS[order % PICK_COLORS.size]
                        else if (active && n == selected && !picking) "#10CBB8" else if (n % 2 == 0) "#1F6F68" else "#2A5560"
                    val ink = if (moving || order >= 0 || (active && n == selected && !picking)) color("#0B1218") else Color.WHITE
                    val title = if (order >= 0) "\u25cf ${order + 1}" else if (p.cells.isNotEmpty()) "${n + 1} \u25a6 ${p.cells.size + 1} layar"
                        else "${n + 1} ${video.names.getOrElse(n) { "" }}"
                    bar(left + 2 * density, maxOf(left + 3 * density, right - 2 * density), fill, title, ink)
                    // Garis kuning menandai klip yang digabung.
                    if (p.group != 0) {
                        val block = EditParts.block(video.parts, n)
                        paint.color = color("#FBC02D")
                        canvas.drawRect(
                            if (n == block.first) left + 2 * density else left - 2 * density, y + density,
                            if (n == block.last) right - 2 * density else right + 2 * density, y + 4 * density, paint,
                        )
                    }
                } }
            }
        }
        // Kotak transisi transparan di tiap potongan.
        for (lane in lanes) for (n in 1 until lane.parts.size) {
            val at = rows.indexOfFirst { it.id == lane.id }
            val x = xOf(EditParts.offset(lane.parts, n))
            if (at < 0 || x < label) continue
            val y = header + rowTop(rows, at) - scroll + rowHeight(lane.id) / 2
            val r = 12 * density
            paint.color = color(if (lane.parts[n].transition != 0) "#D910CBB8" else "#99FFFFFF")
            canvas.drawRoundRect(x - r, y - r, x + r, y + r, 6 * density, 6 * density, paint)
            paint.color = color("#0B1218")
            val s = 7 * density
            val bow = Path()
            bow.moveTo(x - s, y - s); bow.lineTo(x, y); bow.lineTo(x - s, y + s); bow.close()
            bow.moveTo(x + s, y - s); bow.lineTo(x, y); bow.lineTo(x + s, y + s); bow.close()
            canvas.drawPath(bow, paint)
        }
        // Sekat di atas kelompok video dan kelompok suara.
        val firstVideo = rows.indexOfFirst { !Layers.isOverlay(it.id) }
        val sounds = Layers.rows(context)
        val firstAudio = rows.indexOfFirst { it.id in sounds }
        for (first in listOf(firstVideo, firstAudio)) {
            if (first < 0) continue
            paint.color = color("#3A4B5C")
            val y = header + rowTop(rows, first) - scroll
            canvas.drawRect(0f, y - density, end, y + density, paint)
        }
        // Trek yang sedang ditahan.
        if (dragging && movingRow) rows.indexOfFirst { it.id == pressedRow }.takeIf { it >= 0 }?.let { i ->
            val y = header + rowTop(rows, i) - scroll
            paint.color = color("#3310CBB8")
            canvas.drawRect(0f, y, end, y + rowHeight(rows[i].id), paint)
        }
        // Trek tujuan saat trek sedang ditukar.
        if (dragging && movingRow) rowAt(touchY)?.takeIf { Layers.isOverlay(it.id) }?.let { target ->
            val y = header + rowTop(rows, rows.indexOfFirst { it.id == target.id }) - scroll
            val lane = rowHeight(target.id)
            paint.color = color("#44FBC02D")
            canvas.drawRect(0f, y, end, y + lane, paint)
        }
        canvas.restore()
        drawNumbers(canvas, rows, total, end)
        flow?.let { drawFlow(canvas, it, end) }
        renderRange?.let { range ->
            val left = maxOf(label, xOf(range.first))
            val right = minOf(end, xOf(range.last))
            if (total > 0 && right > left) {
                // Blok cokelat menembus semua trek: semua yang ada di dalamnya ikut dirender.
                paint.color = color("#668B5A2B")
                canvas.drawRect(left, 0f, right, height - bin, paint)
                paint.color = color("#FF8B5A2B")
                canvas.drawRect(left, 0f, left + 2 * density, height - bin, paint)
                canvas.drawRect(right - 2 * density, 0f, right, height - bin, paint)
                canvas.drawRect(left, 0f, right, 5 * density, paint)
            }
        }
        if (total > 0) {
            // Aset ditarik: garis pendek hanya di trek tujuan.
            assetLine(canvas, rows)
            // Klip bernomor diseret: garis tempat klip akan disisipkan.
            val insert = touchX.takeIf {
                dragging && pressedRow == activeVideo && !movingRow && touchY < height - bin && (picking || numberRow == activeVideo)
            }
            if (insert != null) {
                val x = xOf(EditParts.offset(parts, EditParts.slotAt(parts, timeAt(insert))))
                paint.color = color("#FBC02D")
                canvas.drawRect(x - 2 * density, header, x + 2 * density, height - bin, paint)
            }
            val x = xOf(playhead)
            if (x >= label - density) drawPlayhead(canvas, x)
        }
        drawStrip(canvas)
        if (dragging && !picking && (held == null || holdMode == 0)) drawTrashBox(canvas)
        // Trek yang diseret mengikuti jari.
        if (dragging) {
            paint.color = color("#CCFBC02D")
            canvas.drawRoundRect(
                touchX - 30 * density, touchY - 30 * density, touchX + 30 * density, touchY - 8 * density,
                6 * density, 6 * density, paint,
            )
        }
    }

    private fun markerColor() = if (cutArmed) Color.RED else color("#00C853")

    /** Garis penanda dengan kotak waktu; saat mode potong berbentuk [gunting | waktu]. */
    private fun drawPlayhead(canvas: Canvas, x: Float) {
        paint.color = markerColor()
        canvas.drawRect(x - density, 0f, x + density, height - bin, paint)
        val cutting = cutArmed && !picking && flow == null
        val time = if (cutArmed) MarkTime.format(playhead) else CutList.time(playhead)
        paint.textSize = (if (cutting) 12 else 10) * density
        val icon = if (cutting) 30 * density else 0f
        val wide = paint.measureText(time) + icon + 12 * density
        val left = (x - wide / 2).coerceIn(0f, maxOf(0f, width - wide))
        val bottom = header - density
        canvas.drawRoundRect(left, density, left + wide, bottom, 4 * density, 4 * density, paint)
        headLeft = left
        headSplit = left + icon
        headRight = left + wide
        val baseline = (density + bottom) / 2 + paint.textSize * 0.35f
        if (cutting) {
            val scissors = context.getDrawable(R.drawable.ed_scissors)!!.mutate()
            scissors.setTint(Color.WHITE)
            scissors.setBounds(
                (left + 6 * density).toInt(), (6 * density).toInt(),
                (left + 24 * density).toInt(), (24 * density).toInt(),
            )
            scissors.draw(canvas)
            paint.color = Color.WHITE
            canvas.drawRect(headSplit, 5 * density, headSplit + density, bottom - 4 * density, paint)
        }
        paint.color = if (cutArmed) Color.WHITE else color("#0B1218")
        canvas.drawText(time, left + icon + 6 * density, baseline, paint)
    }

    private fun seconds(ms: Long) = String.format(java.util.Locale.US, "%.1f dtk", ms / 1000f)

    private fun drawClips(canvas: Canvas, row: Int, y: Float, on: Boolean) {
        canvas.save()
        canvas.clipRect(label, header, width.toFloat(), height - bin)
        val total = videoLength()
        val fill = if (Layers.kind(row) == Layers.TEXT) "#7A5E1C" else if (Layers.kind(row) == Layers.ANIM) "#6A3D7A" else "#2B5C8A"
        // Yang terpilih digambar terakhir supaya pegangannya tidak tertutup.
        val numbers = clips.filter { it.row == row }.sortedBy { it.span.startIn(total) }.map { it.key }
        for (b in boxes(row).sortedBy { it.clip.key == clipKey }) {
            val order = if (picking) clipPicks.indexOf(b.clip.key) else -1
            val top = y + b.top
            val bottom = y + b.bottom
            paint.color = color(if (order >= 0) PICK_COLORS[order % PICK_COLORS.size] else if (on) b.clip.color ?: fill else "#2A3947")
            canvas.drawRect(b.left, top, b.right, bottom, paint)
            paint.textSize = minOf(11 * density, b.bottom - b.top)
            paint.color = color(if (order >= 0) "#0B1218" else if (on) "#DCE7F2" else "#8A9AAB")
            val number = if (!picking || Layers.kind(row) == Layers.TEXT) "" else if (order >= 0) "\u25cf ${order + 1}  " else "${numbers.indexOf(b.clip.key) + 1}. "
            val text = "$number${b.clip.name} \u00b7 ${seconds(b.span.endIn(total) - b.span.startIn(total))}"
            val start = maxOf(b.left, label) + 4 * density
            canvas.drawText(fit(text, b.right - start - 4 * density), start, (top + bottom) / 2 + paint.textSize * 0.36f, paint)
            if (b.clip.key == clipKey) {
                paint.color = Color.WHITE
                canvas.drawRect(b.left, top, b.right, top + density, paint)
                canvas.drawRect(b.left, bottom - density, b.right, bottom, paint)
                canvas.drawRoundRect(b.left - 6 * density, top, b.left, bottom, 3 * density, 3 * density, paint)
                canvas.drawRoundRect(b.right, top, b.right + 6 * density, bottom, 3 * density, 3 * density, paint)
            }
        }
        paint.textSize = 11 * density
        canvas.restore()
    }

    private val stripLeft get() = label + 8 * density
    private val stripRight get() = width - 8 * density

    /** Kotak tong sampah yang muncul selama klip atau trek diseret. */
    private val trashBox get() = 76 * density
    private fun overTrash(x: Float, y: Float) = x < trashBox && y >= height - trashBox

    private fun drawTrashBox(canvas: Canvas) {
        val over = overTrash(touchX, touchY)
        paint.color = color(if (over) "#E53935" else "#7A2E2E")
        canvas.drawRoundRect(0f, height - trashBox, trashBox, height.toFloat(), 10 * density, 10 * density, paint)
        icon(canvas, trash, trashBox / 2, height - trashBox / 2, (if (over) 44 else 36) * density, Color.WHITE)
    }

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
            paint.color = markerColor()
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

    private fun drawNumbers(canvas: Canvas, rows: List<Row>, total: Long, end: Float) {
        val row = numberRow ?: return
        val i = rows.indexOfFirst { it.id == row }
        if (i < 0 || total <= 0) return
        val y = header + rowTop(rows, i) - scroll + rowHeight(row) / 2
        // (tengah klip, sedang dipilih)
        val video = lanes.firstOrNull { it.id == row }
        val spots = if (video != null) {
            video.parts.indices.map { n ->
                xOf(EditParts.offset(video.parts, n) + video.parts[n].length / 2) to (row == activeVideo && n == selected)
            }
        } else {
            clips.filter { it.row == row }.sortedBy { it.span.startIn(total) }
                .map { xOf((it.span.startIn(total) + it.span.endIn(total)) / 2) to (it.key == clipKey) }
        }
        // Bagian video tidak punya kunci klip; dipakai nomor urutnya.
        val keys = if (video != null) video.parts.indices.map { "part:$it" }
        else clips.filter { it.row == row }.sortedBy { it.span.startIn(total) }.map { it.key }
        canvas.save()
        canvas.clipRect(label, header, end, height - bin)
        spots.forEachIndexed { n, (x, on) ->
            paint.color = color(if (on) "#FFFBC02D" else "#E60B1218")
            if (stackKeys?.contains(keys.getOrNull(n)) == true) paint.color = color("#FF8E24AA")
            canvas.drawCircle(x, y, 11 * density, paint)
            paint.color = color(if (on) "#FF0B1218" else "#FFFFFFFF")
            paint.textSize = 11 * density
            val text = "${n + 1}"
            canvas.drawText(text, x - paint.measureText(text) / 2, y + 4 * density, paint)
        }
        canvas.restore()
    }

    private fun drawFlow(canvas: Canvas, marks: List<FlowPlan.Mark>, end: Float) {
        canvas.save()
        canvas.clipRect(label, 0f, end, height - bin)
        marks.forEachIndexed { i, saved ->
            val m = if (i == mark) markDraft ?: saved else saved
            val left = xOf(m.start)
            val right = xOf(m.end)
            val tone = PICK_COLORS[i % PICK_COLORS.size]
            paint.color = color(tone)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            canvas.drawRect(left + density, header, right - density, height - bin - density, paint)
            paint.style = Paint.Style.FILL
            // Kepala penanda: tempat memegang untuk menggeser atau menarik tepinya.
            canvas.drawRect(left + density, header, right - density, header + 22 * density, paint)
            paint.color = color("#FF0B1218")
            paint.textSize = 11 * density
            val title = markTitle(m)
            val button = zoomCenter(m)
            val from = maxOf(left, label) + 5 * density
            val room = if (button == null) right - from - 3 * density
                else button - FlowZoomButton.HALF * density - from - 3 * density
            canvas.drawText(fit(title, room), from, header + 15 * density, paint)
            if (button != null) {
                FlowZoomButton.draw(canvas, paint, button, header + 11 * density, i == zoomedMark, density)
            }
        }
        canvas.restore()
    }

    private fun markTitle(m: FlowPlan.Mark) = "${m.name} ${(m.end - m.start) / 1000} dtk"

    /** Letak tombol zoom penanda; null bila penandanya di luar layar atau di luar video. */
    private fun zoomCenter(m: FlowPlan.Mark): Float? {
        val from = maxOf(xOf(m.start), label)
        val to = minOf(xOf(m.end), width.toFloat())
        if (m.start >= videoLength() || to <= from) return null
        paint.textSize = 11 * density
        return FlowZoomButton.center(from, to, paint.measureText(markTitle(m)), density)
    }

    private fun zoomButtonAt(x: Float, y: Float): Int {
        val marks = flow ?: return -1
        if (y < header || y > header + 30 * density || x < label) return -1
        return marks.indexOfLast { m -> zoomCenter(m)?.let { abs(x - it) <= 17 * density } == true }
    }

    /** Perbesar ke satu bagian alur; diketuk lagi, kembali ke tampilan semula. */
    private fun toggleZoom(index: Int) {
        val m = flow?.getOrNull(index) ?: return
        if (index == zoomedMark) return restoreZoom()
        if (zoomBefore == null) zoomBefore = FlowZoom.View(zoom, pan)
        val view = FlowZoom.fit(m.start, m.end, scale(), span)
        zoom = view.zoom
        pan = view.pan
        zoomedMark = index
        // Garis putar ikut pindah ke awal bagian supaya langsung bisa dikerjakan.
        onSeek(m.start.coerceIn(0L, videoLength()))
        invalidate()
    }

    private fun restoreZoom() {
        val view = zoomBefore ?: return
        zoom = view.zoom
        pan = view.pan
        zoomBefore = null
        zoomedMark = -1
        limitPan()
        invalidate()
    }

    /** Sentuhan saat mode review: geser penanda, ketuk atau gulir garis waktu; klip tidak bisa diubah. */
    private fun review(event: MotionEvent): Boolean {
        val marks = flow ?: return false
        val span = timeAt(label + 100 * density) - timeAt(label)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                reviewX = event.x
                reviewY = event.y
                reviewMoved = false
                markDraft = null
                zoomPress = zoomButtonAt(event.x, event.y)
                mark = if (event.y in header..(header + 30 * density) && event.x >= label) {
                    marks.indexOfLast { event.x >= xOf(it.start) - 8 * density && event.x <= xOf(it.end) + 8 * density }
                } else -1
                marks.getOrNull(mark)?.let {
                    val edge = minOf(20 * density, (xOf(it.end) - xOf(it.start)) / 3)
                    markMode = if (event.x < xOf(it.start) + edge) 1 else if (event.x > xOf(it.end) - edge) 2 else 0
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - reviewX
                if (abs(dx) > 6 * density || abs(event.y - reviewY) > 6 * density) reviewMoved = true
                // Jari bergeser: bukan ketukan tombol zoom, jadi geser garis waktu.
                if (reviewMoved) zoomPress = -1
                val held = marks.getOrNull(mark)
                if (held != null) {
                    markDraft = FlowPlan.drag(held, markMode, (dx / (100 * density) * span).toLong())
                } else if (reviewMoved) {
                    if (abs(dx) > abs(event.y - reviewY) && event.x >= label) onSeek(timeAt(event.x))
                    else {
                        scroll -= event.y - reviewY
                        reviewY = event.y
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                val changed = markDraft
                if (zoomPress >= 0) toggleZoom(zoomPress)
                else if (changed != null) onFlow(mark, changed)
                else if (!reviewMoved && event.x >= label) {
                    // Per bagian tetap bisa memilih potongan suara saat review.
                    val row = rowAt(event.y)
                    if (row != null && row.id == numberRow && !isVideo(row.id)) {
                        val all = rows()
                        val top = header + rowTop(all, all.indexOfFirst { it.id == row.id }) - scroll
                        clipKey = clipAt(row.id, event.x, event.y - top)?.first?.key
                    }
                    onSeek(timeAt(event.x))
                }
                mark = -1
                markDraft = null
                zoomPress = -1
            }
            MotionEvent.ACTION_CANCEL -> {
                zoomPress = -1
                mark = -1
                markDraft = null
            }
        }
        invalidate()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            swallow = false
            val row = rowAt(event.y)
            if (stackKeys != null && event.x >= label && row != null && row.id == numberRow) {
                val all = rows()
                val top = header + rowTop(all, all.indexOfFirst { it.id == row.id }) - scroll
                if (isVideo(row.id)) {
                    activate(row.id)
                    val at = timeAt(event.x)
                    val n = EditParts.indexAt(parts, at)
                    val from = if (n in parts.indices) EditParts.offset(parts, n) else 0L
                    if (n in parts.indices && at >= from && at < from + parts[n].length) {
                        swallow = true
                        onStackPick("part:$n")
                    }
                } else clipAt(row.id, event.x, event.y - top)?.let {
                    swallow = true
                    onStackPick(it.first.key)
                }
            }
        }
        if (swallow) return true
        touchX = event.x
        touchY = event.y
        if (event.actionMasked == MotionEvent.ACTION_DOWN) pinched = false
        if (!onStrip || event.actionMasked == MotionEvent.ACTION_DOWN) pinch.onTouchEvent(event)
        // Dua jari: perbesar dan geser, bukan pindah posisi.
        if (event.pointerCount > 1 && !onStrip) {
            pinched = true
            removeCallbacks(longPress)
            release()
        }
        if (pinched) return true
        // Mode review: baris bawah hanya melayani urungkan dan ulangi.
        val reviewing = if (event.actionMasked == MotionEvent.ACTION_DOWN) event.y < height - bin else !onStrip
        if (flow != null && reviewing) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) onStrip = false
            return review(event)
        }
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
                    (event.x / slot).toInt() == button && !ExportState.running && !picking
                ) {
                    when (button) {
                        0 -> if (flow == null) {
                            val clip = clips.firstOrNull { it.key == clipKey }
                            if (clip != null) onDeleteClip(clip.key)
                            else onDelete(if (rows().any { it.id == chosen }) chosen else activeVideo, selected)
                        }
                        1 -> if (canUndo) onUndo()
                        2 -> if (canRedo) onRedo()
                    }
                }
            } else if (!picking && flow == null) touchStrip(event)
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                pressedRow = null
                scrubbing = false
                onHead = false
                dragging = false
                scrolling = false
                movingRow = false
                lastY = event.y
                val row = rowAt(event.y)
                if (row != null) {
                    chosen = row.id
                    activate(row.id)
                }
                val overlay = row != null && Layers.isOverlay(row.id)
                held = null
                newSpan = null
                clipDrag = false
                if (event.x < label && row != null) {
                    // Tahan nama trek: seret ke tong sampah untuk buang, atau ke trek lain untuk tukar posisi.
                    pressedRow = row?.id
                    movingRow = true
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                } else if (row != null && hasClips(row.id)) {
                    val all = rows()
                    val top = header + rowTop(all, all.indexOfFirst { it.id == row.id }) - scroll
                    val hit = if (picking) null else clipAt(row.id, event.x, event.y - top)
                    clipKey = hit?.first?.key
                    if (hit != null) {
                        held = hit.first
                        holdMode = hit.second
                        pressedRow = row.id
                        postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    } else {
                        // Ketuk bagian kosong trek tetap memindahkan posisi putar.
                        pressedRow = row.id
                    }
                } else if (row != null) {
                    clipKey = null
                    pressedRow = row.id
                    pressedPart = if (isVideo(row.id)) EditParts.indexAt(parts, timeAt(event.x)) else -1
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                } else if (event.y < header) {
                    scrubbing = true
                    // Mode potong, jari di kotak penanda: ketukan gunting memotong, ketukan waktu
                    // membuka isian, dan geseran memindahkan.
                    onHead = cutArmed && !picking && flow == null && videoLength() > 0 &&
                        event.x >= headLeft - 6 * density && event.x <= headRight + 6 * density
                    onScissors = event.x < headSplit
                    if (!onHead) onSeek(timeAt(event.x))
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                // Mode split: klip langsung bisa diseret, tanpa ditahan dan tanpa menggeser posisi putar.
                if (picking && !movingRow && pressedRow == activeVideo) {
                    if (!dragging && (abs(event.x - downX) > slop * 2 || abs(event.y - downY) > slop * 2)) {
                        removeCallbacks(longPress)
                        dragging = true
                    }
                    invalidate()
                    return true
                }
                // Geser klip atau tarik tepinya.
                val clip = held
                if (clip != null && !scrolling && !scrubbing) {
                    val dx = event.x - downX
                    if (!clipDrag && !dragging && !ExportState.running && abs(dx) > slop && abs(dx) >= abs(event.y - downY)) {
                        removeCallbacks(longPress)
                        clipDrag = true
                    }
                    if (clipDrag || dragging) {
                        val total = videoLength()
                        val delta = (dx / (span * zoom) * scale()).toLong()
                        heldDelta = delta
                        newSpan = clip.adjust?.invoke(holdMode, delta) ?: TrackLength.edit(
                            AudioPiece(clip.span), holdMode, delta, total, EditParts.total(parts), 0, true,
                        ).span
                        invalidate()
                        return true
                    }
                }
                // Saat menukar trek, gulir sendiri bila jari sampai di tepi.
                if (dragging && movingRow) {
                    if (event.y < header + 12 * density) scroll -= 6 * density
                    else if (event.y > height - bin - 12 * density) scroll += 6 * density
                }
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
                if (abs(event.x - downX) > slop) onHead = false
                if (scrubbing && !onHead) onSeek(timeAt(event.x))
                if (dragging) invalidate()
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val row = pressedRow
                val clip = held
                if (onHead) { if (onScissors) onCutHead() else onTimeHead() }
                if (clip != null && !scrolling && !scrubbing) {
                    val next = newSpan
                    // Per bagian: dijatuhkan di atas klip lain pada trek yang sama = bertukar.
                    val total = videoLength()
                    val other = if ((clipDrag || dragging) && holdMode == 0 && clip.row == numberRow && rowAt(event.y)?.id == clip.row) {
                        val at = timeAt(event.x)
                        clips.lastOrNull {
                            it.row == clip.row && it.key != clip.key && at >= it.span.startIn(total) && at < it.span.endIn(total)
                        }
                    } else null
                    if (dragging && holdMode == 0 && overTrash(event.x, event.y)) onDeleteClip(clip.key)
                    else if (other != null) onSwap(clip.key, other.key)
                    else if (clipDrag || dragging) {
                        if (next != null && !ExportState.running) {
                            if (clip.adjust != null) onAdjust(clip.key, holdMode, heldDelta)
                            else if (next != clip.span) onSpan(clip.key, next)
                        }
                    } else {
                        // Ketuk: pilih, dan pindah posisi ke dalam klip supaya terlihat di pratinjau.
                        val from = clip.span.startIn(total)
                        onSeek(timeAt(event.x).coerceIn(from, maxOf(from, clip.span.endIn(total) - 1)))
                    }
                } else if (picking && !movingRow && row == activeVideo) {
                    if (!dragging) onPick(pressedPart)
                    else if (event.x >= label && event.y >= header && event.y < height - bin) {
                        val target = EditParts.indexAt(parts, timeAt(event.x))
                        if (target != pressedPart) onStack(pressedPart, target) else onPick(pressedPart)
                    }
                } else if (movingRow) {
                    val target = rowAt(event.y)
                    if (dragging && row != null) {
                        if (overTrash(event.x, event.y)) onDelete(row, -1)
                        else if (target != null) {
                            Layers.moveOverlay(context, row, target.id)
                            onTracksMoved()
                        }
                    } else if (!scrolling && !ExportState.running) {
                        // Ketuk biasa: saklar atau volume trek.
                        rowAt(downY)?.let {
                            if (downX > 102 * density) Layers.toggle(context, it.id)
                            else if (downX > 62 * density && it.id >= Layers.VIDEO && !Layers.isOverlay(it.id)) onVolume(it.id)
                            else if (downX <= 62 * density) onRename(it.id, it.title)
                        }
                    }
                } else if (dragging && row != null) {
                    if (overTrash(event.x, event.y)) onDelete(row, pressedPart)
                    else if (row == activeVideo && event.y < height - bin) {
                        if (numberRow == activeVideo) onReorder(pressedPart, EditParts.slotAt(parts, timeAt(event.x)))
                        else if (abs(event.x - downX) > slop) onShift(pressedPart, dragDelta(event.x))
                    }
                } else if (picking && !scrubbing && !scrolling && downX >= label &&
                    rowAt(downY)?.let { Layers.isOverlay(it.id) && Layers.kind(it.id) != Layers.TEXT } == true
                ) {
                    val all = rows()
                    val at = rowAt(downY)!!
                    val top = header + rowTop(all, all.indexOfFirst { it.id == at.id }) - scroll
                    clipAt(at.id, downX, downY - top)?.let { onPickClip(at.id, it.first.key) }
                } else if (!scrubbing && !scrolling && !picking && jointAt(downX, downY) > 0) {
                    onTransition(jointAt(downX, downY))
                } else if (!scrubbing && !scrolling && row != null) {
                    onSeek(timeAt(event.x))
                } else if (!scrubbing && !scrolling && downX < label && !ExportState.running) {
                    rowAt(downY)?.let {
                        if (downX > 102 * density) Layers.toggle(context, it.id)
                        else if (downX > 62 * density && it.id >= Layers.VIDEO && !Layers.isOverlay(it.id)) onVolume(it.id)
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
        held = null
        newSpan = null
        clipDrag = false
        invalidate()
    }

    /** Posisi jari (koordinat layar) di dalam tampilan ini; null bila di luar. */
    private fun local(rawX: Float, rawY: Float): Pair<Float, Float>? {
        val at = IntArray(2)
        getLocationOnScreen(at)
        val x = rawX - at[0]
        val y = rawY - at[1]
        return if (x >= 0 && x < width && y >= 0 && y < height) x to y else null
    }

    /**
     * Trek yang akan menerima aset bila dilepas di [row]; aturannya sama dengan saat dilepas.
     * null = treknya belum ada di layar (dibuat saat aset dilepas).
     */
    private fun target(item: MediaLibrary.Item, row: Int?): Int? = when {
        item.kind == MediaLibrary.VIDEO -> row?.takeIf { isVideo(it) } ?: activeVideo
        // Teks tersimpan ditarik tanpa file.
        item.uri == Uri.EMPTY -> row?.takeIf { Layers.kind(it) == Layers.TEXT } ?: Layers.TEXT
        item.kind == MediaLibrary.IMAGE || item.kind == MediaLibrary.ANIM -> {
            val kind = if (item.kind == MediaLibrary.ANIM) Layers.ANIM else Layers.IMAGE
            row?.takeIf { it >= 1000 && Layers.kind(it) == kind } ?: kind
        }
        else -> row?.takeIf { it in Layers.rows(context) }
    }

    private fun assetLine(canvas: Canvas, rows: List<Row>) {
        val item = dropItem ?: return
        val x = dropX ?: return
        val hover = rowAt(dropY)?.id
        val id = target(item, hover)
        val found = rows.indexOfFirst { it.id == id }
        // Trek belum ada: garis di bawah daftar trek.
        val top = header + rowTop(rows, if (found >= 0) found else rows.size) - scroll
        val tall = if (found >= 0) rowHeight(rows[found].id) else 28 * density
        var at = xOf(timeAt(x))
        if (item.kind == MediaLibrary.VIDEO) {
            // Di trek berisi, video disisipkan di antara klip.
            val own = lanes.firstOrNull { it.id == id }?.parts.orEmpty()
            if (own.isNotEmpty()) at = xOf(EditParts.offset(own, EditParts.slotAt(own, timeAt(x))))
        }
        paint.color = color("#FBC02D")
        canvas.save()
        canvas.clipRect(0f, header, width.toFloat(), height - bin)
        canvas.drawRect(at - 2 * density, top + 2 * density, at + 2 * density, top + tall - 2 * density, paint)
        canvas.restore()
    }

    /** Aset sedang ditarik dengan jari: tampilkan garis tempat sisip. */
    fun dragOver(item: MediaLibrary.Item, rawX: Float, rawY: Float) {
        val at = local(rawX, rawY)
        dropX = at?.first
        dropY = at?.second ?: 0f
        dropItem = item
        invalidate()
    }

    fun dragCancel() {
        dropX = null
        invalidate()
    }

    /** Jari diangkat; dilepas di luar timeline berarti batal. */
    fun dropAt(item: MediaLibrary.Item, rawX: Float, rawY: Float) {
        dragCancel()
        val (x, y) = local(rawX, rawY) ?: return
        if (ExportState.running) return
        val row = rowAt(y)?.id
        // Posisi sisip dihitung di trek video tempat aset dijatuhkan.
        if (row != null) activate(row)
        onDropAsset(item, EditParts.slotAt(parts, timeAt(x)), timeAt(x), row)
    }

    /** Waktu dan trek di bawah jari; null bila di luar timeline. */
    fun spot(rawX: Float, rawY: Float): Pair<Long, Int?>? {
        val (x, y) = local(rawX, rawY) ?: return null
        return timeAt(x) to rowAt(y)?.id
    }
}

private val PICK_COLORS = listOf("#FF8A65", "#B39DDB", "#64B5F6", "#F06292", "#DCE775", "#FFD54F")
