package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import dev.cukurmantep.plan.AudioCut
import dev.cukurmantep.plan.AudioPiece
import dev.cukurmantep.plan.ClipRoom
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.Span
import dev.cukurmantep.plan.StylePixels
import dev.cukurmantep.plan.TrackMove

/**
 * Video di trek tambahan. Tiap klip punya waktu tampil sendiri ([piece]); beberapa klip bisa
 * berbagi satu trek ([row]). x, y = sudut kiri atas (0..1); size = persen lebar bingkai.
 */
object VideoLayers {
    const val FADE_MS = 500L

    data class Layer(
        val id: Int, val uri: Uri, val x: Float, val y: Float, val size: Int,
        val row: Int = id, val piece: AudioPiece = AudioPiece(Span()),
        /** Volume klip ini saja, persen dari volume treknya. */
        val volume: Int = 100,
        val rotation: Int = 0, val flip: Boolean = false,
        val brightness: Int = 0, val contrast: Int = 0, val saturation: Int = 0,
        /** Persen; waktu di [piece] sudah memakai kecepatan ini. */
        val speed: Int = 100,
        /** Transisi pudar di awal klip. */
        val fade: Boolean = false,
        /** Pengaturan asal Video 1, lihat [dev.cukurmantep.plan.TrackMove]; kosong = bukan dari sana. */
        val kept: String = "",
        /** Sudut (derajat), potong tepi (persen), dan nuansa; artinya sama dengan Video 1. */
        val angle: Int = 0,
        val cropLeft: Int = 0, val cropTop: Int = 0, val cropRight: Int = 0, val cropBottom: Int = 0,
        val style: Int = 0,
    ) {
        val look get() = EditParts.Look(
            brightness = brightness, contrast = contrast, saturation = saturation, angle = angle,
            cropLeft = cropLeft, cropTop = cropTop, cropRight = cropRight, cropBottom = cropBottom, style = style,
        )

        /** Rentang klip di garis waktu; berhenti saat filenya habis. */
        fun shown(total: Long, length: Long) = AudioCut.shown(piece, total, length, false)
    }

    fun list(c: Context): List<Layer> = ProjectFiles.prefs(c).getString("lyr_video", "")!!.lines().mapNotNull {
        val f = it.split("\t")
        when (f.size) {
            // Simpanan lama: satu video dari awal sampai habis.
            5 -> Layer(f[0].toInt(), Uri.parse(f[4]), f[1].toFloat(), f[2].toFloat(), f[3].toInt())
            15, 16, 17, 18, 19 -> Layer(
                f[0].toInt(), Uri.parse(f[4]), f[1].toFloat(), f[2].toFloat(), f[3].toInt(), f[5].toInt(),
                AudioPiece(Span(f[6].toLong(), f[7].toLong()), f[8].toLong()),
                f[9].toInt(), f[10].toInt(), f[11] == "1", f[12].toInt(), f[13].toInt(), f[14].toInt(), f.getOrNull(15)?.toInt() ?: 100, f.getOrNull(16) == "1", f.getOrNull(17).orEmpty(),
            ).withShape(f.getOrNull(18))
            else -> null
        }
    }

    /** Simpanan sebelum ada kolom ini: ambil dari pengaturan asal Video 1. */
    private fun Layer.withShape(saved: String?): Layer {
        val n = saved?.split(",")?.mapNotNull { it.toIntOrNull() }
        if (n != null && n.size == 6) {
            return copy(angle = n[0], cropLeft = n[1], cropTop = n[2], cropRight = n[3], cropBottom = n[4], style = n[5])
        }
        val old = EditParts.parse(kept.substringAfter('!', "")).singleOrNull()?.look ?: return this
        return copy(
            angle = old.angle, cropLeft = old.cropLeft, cropTop = old.cropTop,
            cropRight = old.cropRight, cropBottom = old.cropBottom, style = old.style,
        )
    }

    private fun store(c: Context, all: List<Layer>) = ProjectFiles.prefs(c).edit()
        .putString("lyr_video", all.joinToString("\n") {
            listOf(
                it.id, it.x, it.y, it.size, it.uri, it.row, it.piece.span.start, it.piece.span.end, it.piece.offset,
                it.volume, it.rotation, if (it.flip) 1 else 0, it.brightness, it.contrast, it.saturation, it.speed, if (it.fade) 1 else 0, it.kept,
                "${it.angle},${it.cropLeft},${it.cropTop},${it.cropRight},${it.cropBottom},${it.style}",
            ).joinToString("\t")
        })
        .apply()

    /**
     * Klip baru mulai di [at]. [row] null = trek baru, ditaruh paling atas (paling depan).
     * Mengembalikan nomor klipnya.
     */
    fun add(c: Context, uri: Uri, wanted: Long, total: Long, row: Int? = null): Int {
        val p = ProjectFiles.prefs(c)
        val id = p.getInt("lyr_next", 10)
        // Tempat kosong terdekat di trek itu; trek yang penuh berarti trek baru.
        val busy = list(c).filter { it.row == row }.map { range(c, it, total) }
        val room = ClipRoom.slot(wanted, Span.MIN_MS, busy, total)
        val track = row?.takeIf { busy.isEmpty() || room != null } ?: id
        val at = if (track == row && room != null) room else wanted
        val wall = if (track == row) busy.filter { it.start > at }.minOfOrNull { it.start } else null
        val order = Layers.order(c)
        val edit = p.edit().putInt("lyr_next", id + 1)
        if (track !in order) edit.putString("lyr_order", (listOf(track) + order).joinToString(","))
        edit.apply()
        // Klip lain di trek yang sama menentukan letak awalnya di layar.
        val near = list(c).lastOrNull { it.row == track }
        val length = duration(c, uri)
        var end = if (length > 0) at + length else Span.OPEN
        if (wall != null) end = if (end < 0) wall else minOf(end, wall)
        store(c, list(c) + Layer(
            id, uri, near?.x ?: 0.05f, near?.y ?: 0.05f, near?.size ?: 40, track, AudioPiece(Span(at, end)),
        ))
        return id
    }

    fun update(c: Context, layer: Layer) = store(c, list(c).map { if (it.id == layer.id) layer else it })

    /** Lama klip sesudah dipercepat atau diperlambat. */
    fun length(c: Context, layer: Layer): Long = duration(c, layer.uri) * 100 / layer.speed

    /** Isi klip tetap sama, lamanya yang berubah; tidak menimpa klip sesudahnya. */
    fun setSpeed(c: Context, layer: Layer, speed: Int, total: Long) {
        val old = layer.piece
        val now = range(c, layer, total)
        val wall = neighbours(c, layer, total).map { it.second }
            .filter { !it.overlaps(now) && it.start >= now.end }.minOfOrNull { it.start }
        var end = if (old.span.end < 0) old.span.end
        else old.span.start + (old.span.end - old.span.start) * layer.speed / speed
        if (wall != null) end = if (end < 0) wall else minOf(end, wall)
        val piece = old.copy(span = Span(old.span.start, end), offset = old.offset * layer.speed / speed)
        update(c, layer.copy(speed = speed, piece = piece))
    }

    /** Pindah ke trek video tambahan lain; false bila trek tujuan tidak punya tempat sepanjang klip ini. */
    fun moveRow(c: Context, id: Int, row: Int, delta: Long, total: Long): Boolean {
        val layer = list(c).firstOrNull { it.id == id } ?: return false
        val now = range(c, layer, total)
        val length = now.end - now.start
        val busy = list(c).filter { it.row == row && it.id != id }.map { range(c, it, total) }
        val limit = total + dev.cukurmantep.plan.TrackLength.HEADROOM
        val at = ClipRoom.slot(now.start + delta, length, busy, limit) ?: return false
        update(c, layer.copy(row = row, piece = layer.piece.copy(span = Span(at, at + length))))
        return true
    }

    /** Klip pindahan dari Video 1 ke trek [row]; null bila tidak ada tempat, selain itu nomor klipnya. */
    fun insert(c: Context, uri: Uri, clip: TrackMove.Clip, row: Int, wanted: Long, total: Long): Int? {
        val busy = list(c).filter { it.row == row }.map { range(c, it, total) }
        val at = ClipRoom.slot(wanted, clip.length, busy, total + dev.cukurmantep.plan.TrackLength.HEADROOM) ?: return null
        val p = ProjectFiles.prefs(c)
        val id = p.getInt("lyr_next", 10)
        val order = Layers.order(c)
        val edit = p.edit().putInt("lyr_next", id + 1)
        if (row !in order) edit.putString("lyr_order", (listOf(row) + order).joinToString(","))
        edit.apply()
        store(c, list(c) + Layer(
            id, uri, clip.x, clip.y, clip.size, row, AudioPiece(Span(at, at + clip.length), clip.offset),
            clip.volume, clip.rotation, clip.flip, clip.brightness, clip.contrast, clip.saturation, clip.speed,
            kept = clip.kept, angle = clip.angle, cropLeft = clip.cropLeft, cropTop = clip.cropTop,
            cropRight = clip.cropRight, cropBottom = clip.cropBottom, style = clip.style,
        ))
        return id
    }

    /** Buang satu klip. */
    fun remove(c: Context, id: Int) = store(c, list(c).filter { it.id != id })

    /** Buang satu trek beserta semua klipnya. */
    fun removeRow(c: Context, row: Int) = store(c, list(c).filter { it.row != row })

    /** Belah klip di posisi [at]; false bila posisinya di luar klip atau terlalu dekat tepi. */
    fun split(c: Context, id: Int, at: Long, total: Long): Boolean {
        val all = list(c)
        val layer = all.firstOrNull { it.id == id } ?: return false
        val (first, second) = AudioCut.split(layer.piece, at, total, length(c, layer), false) ?: return false
        val next = ProjectFiles.prefs(c).getInt("lyr_next", 10)
        ProjectFiles.prefs(c).edit().putInt("lyr_next", next + 1).apply()
        store(c, all.flatMap {
            if (it.id != id) listOf(it) else listOf(it.copy(piece = first), it.copy(id = next, piece = second, fade = false))
        })
        return true
    }

    /** Urutan tumpukan di satu trek: yang terakhir di daftar tampil paling depan. */
    fun raise(c: Context, id: Int, front: Boolean) {
        val all = list(c)
        val layer = all.firstOrNull { it.id == id } ?: return
        val rest = all.filter { it.id != id }
        store(c, if (front) rest + layer else listOf(layer) + rest)
    }

    private fun range(c: Context, layer: Layer, total: Long) =
        layer.shown(total, length(c, layer)).let { ClipRoom.Range(it.startIn(total), it.endIn(total)) }

    /** Klip lain di trek yang sama. */
    fun neighbours(c: Context, layer: Layer, total: Long): List<Pair<Layer, ClipRoom.Range>> =
        list(c).filter { it.row == layer.row && it.id != layer.id }.map { it to range(c, it, total) }

    /**
     * Geser atau tarik tepi klip tanpa menumpuk klip lain di treknya. Klip yang sudah bertumpuk
     * (diatur lewat Per bagian) tidak dihalangi pasangannya.
     */
    fun fit(c: Context, layer: Layer, mode: Int, delta: Long, total: Long): AudioPiece {
        val length = length(c, layer)
        val now = range(c, layer, total)
        val busy = neighbours(c, layer, total).map { it.second }.filter { !it.overlaps(now) }
        // Geser dan tepi akhir boleh melewati ujung video; panjang video ikut.
        val limit = if (mode == 1) total else total + dev.cukurmantep.plan.TrackLength.HEADROOM
        val allowed = when (mode) {
            1 -> maxOf(delta, ClipRoom.floor(now, busy) - now.start)
            2 -> minOf(delta, ClipRoom.ceiling(now, busy, limit) - now.end)
            else -> (ClipRoom.slot(now.start + delta, now.end - now.start, busy, limit) ?: now.start) - now.start
        }
        val next = AudioCut.edit(layer.piece, mode, allowed, limit, length, false)
        // Klip yang tadinya terpotong ujung video tidak boleh memanjang menimpa klip sesudahnya.
        val shown = AudioCut.shown(next, limit, length, false)
        val wall = busy.filter { it.start >= shown.start }.minOfOrNull { it.start }
        return if (wall != null && shown.end > wall) next.copy(span = Span(shown.start, wall)) else next
    }

    fun rows(c: Context): List<Int> = list(c).map { it.row }.distinct()
    fun name(c: Context, row: Int) = "Video " + (rows(c).indexOf(row) + 2)

    private val lengths = HashMap<Uri, Long>()

    /** Lama file video; 0 bila tidak terbaca. */
    fun duration(c: Context, uri: Uri): Long = lengths[uri] ?: run {
        val reader = MediaMetadataRetriever()
        val ms = try {
            reader.setDataSource(c, uri)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            reader.release()
        }
        if (ms > 0) lengths[uri] = ms
        ms
    }

    /** Pengaturan "Multi trek video", bawaannya mati (proyek yang sudah berlapis tetap aktif). Bila mati, trek tambahan disimpan tetapi tidak dipakai. */
    fun multi(c: Context) = ProjectFiles.prefs(c).getBoolean("lyr_multi", list(c).isNotEmpty())
    fun setMulti(c: Context, on: Boolean) = ProjectFiles.prefs(c).edit().putBoolean("lyr_multi", on).apply()

    /** Yang aktif, dari paling belakang ke paling depan. */
    fun stack(c: Context): List<Layer> {
        if (!multi(c)) return emptyList()
        val order = Layers.order(c)
        return list(c).filter { Layers.on(c, it.row) }.sortedByDescending { order.indexOf(it.row) }
    }
}

class LayerPreview(context: Context) : FrameLayout(context) {
    private class Item(val view: TextureView) {
        var player: MediaPlayer? = null
        var surface: Surface? = null
        var ratio = 16f / 9
        var colors: EditParts.Look? = null
        /** Kotak yang terlihat di layar (sesudah diputar). */
        val box = android.graphics.RectF()
        fun release() {
            player?.release()
            surface?.release()
            player = null
            surface = null
        }
    }

    private val items = HashMap<Int, Item>()
    private var order = emptyList<Int>()
    private var held: VideoLayers.Layer? = null
    private var grabX = 0f
    private var grabY = 0f
    private var pinchFrom = 0f
    private var sizeFrom = 0
    private var moved = false

    /** Klip yang sedang diatur: diberi garis tepi dan didahulukan saat disentuh. null = tidak ada. */
    var focus: Int? = null
    /** true (Reposisi): jari di mana saja pada bingkai menggeser klip [focus]. */
    var grabAll = false
    /** Video tambahan disentuh di pratinjau. */
    var onPick: (id: Int) -> Unit = {}
    /** Selesai digeser atau dicubit. */
    var onDropped: () -> Unit = {}

    private val outline = object : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xFF10CBB8.toInt()
            strokeWidth = 3 * resources.displayMetrics.density
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val item = items[focus] ?: return
            if (item.view.alpha > 0f) canvas.drawRect(item.box, paint)
        }
    }

    init {
        addView(outline, LayoutParams(-1, -1))
    }

    /** Kotak klip yang sedang tampil, koordinat bingkai. */
    fun boxOf(id: Int) = items[id]?.takeIf { it.view.alpha > 0f }?.box

    /** Terapkan pengaturan klip sekarang juga, tanpa menunggu penyegaran berikutnya. */
    fun show(layer: VideoLayers.Layer) {
        items[layer.id]?.let { place(it, layer) }
        outline.invalidate()
    }

    /** Video tambahan di titik ini (koordinat bingkai); klip yang sedang diatur didahulukan. */
    fun hit(x: Float, y: Float): VideoLayers.Layer? {
        val shown = VideoLayers.stack(context).filter {
            val item = items[it.id]
            item != null && item.view.alpha > 0f && item.box.contains(x, y)
        }
        return shown.firstOrNull { it.id == focus } ?: shown.lastOrNull()
    }

    private fun create(layer: VideoLayers.Layer): Item {
        val item = Item(TextureView(context))
        item.view.isOpaque = false
        item.view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                item.release()
                val surface = Surface(t)
                item.surface = surface
                item.player = runCatching {
                    MediaPlayer().apply {
                        setDataSource(context, layer.uri)
                        setSurface(surface)
                        prepare()
                        if (videoHeight > 0) item.ratio = videoWidth.toFloat() / videoHeight
                        seekTo((layer.piece.offset * layer.speed / 100).toInt() + 1)
                    }
                }.getOrNull()
            }
            override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = Unit
            override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
            override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                item.release()
                return true
            }
        }
        addView(item.view, LayoutParams(1, 1))
        return item
    }

    /** Letakkan bingkai video: ukuran, posisi, putaran, balik, dan warna klipnya. */
    private fun place(item: Item, layer: VideoLayers.Layer) {
        val turned = layer.rotation % 180 != 0
        val wide = (width * layer.size / 100).coerceAtLeast(1)
        val tall = (if (turned) wide * item.ratio else wide / item.ratio).toInt().coerceAtLeast(1)
        item.box.set(layer.x * width, layer.y * height, layer.x * width + wide, layer.y * height + tall)
        // Klip yang diperbesar melebihi bingkai cukup diskala, supaya permukaannya tetap kecil.
        val zoom = maxOf(1f, wide / width.coerceAtLeast(1).toFloat())
        val w = ((if (turned) tall else wide) / zoom).toInt().coerceAtLeast(1)
        val h = ((if (turned) wide else tall) / zoom).toInt().coerceAtLeast(1)
        val params = item.view.layoutParams
        if (params.width != w || params.height != h) item.view.layoutParams = LayoutParams(w, h)
        item.view.rotation = (layer.rotation + layer.angle).toFloat()
        // Sisi layar dipetakan ke sisi tekstur sebelum diputar, sama dengan Video 1.
        val sides = intArrayOf(layer.cropLeft, layer.cropTop, layer.cropRight, layer.cropBottom)
        val own = IntArray(4) { sides[(it + layer.rotation / 90) % 4] }
        if (layer.flip) own[0] = own[2].also { own[2] = own[0] }
        item.view.clipBounds = if (sides.sum() == 0) null else android.graphics.Rect(
            w * own[0] / 100, h * own[1] / 100, w - w * own[2] / 100, h - h * own[3] / 100,
        )
        StyleFx.preview(item.view, layer.style)
        item.view.scaleX = if (layer.flip) -zoom else zoom
        item.view.scaleY = zoom
        item.view.translationX = item.box.centerX() - w / 2f
        item.view.translationY = item.box.centerY() - h / 2f
        if (item.colors != layer.look) {
            item.colors = layer.look
            item.view.setLayerPaint(StyleFx.fallback(layer.style, lookColors(layer.look))?.let { matrix ->
                Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
            })
        }
    }

    fun sync(playing: Boolean, position: Long, total: Long) {
        // Pemutar hanya dibuat untuk klip yang sedang atau sebentar lagi tampil.
        val near = VideoLayers.stack(context)
            .map { it to it.shown(total, VideoLayers.length(context, it)) }
            .filter { (_, s) -> position >= s.start - 2000 && position <= s.end }
        items.keys.filter { id -> near.none { it.first.id == id } }.forEach {
            val gone = items.remove(it)!!
            gone.release()
            removeView(gone.view)
        }
        for ((layer, span) in near) {
            val item = items.getOrPut(layer.id) { create(layer) }
            place(item, layer)
            val visible = position >= span.start && (position < span.end || span.end >= total)
            item.view.alpha = if (!visible) 0f
                else if (layer.fade && playing) ((position - span.start) / VideoLayers.FADE_MS.toFloat()).coerceIn(0.05f, 1f) else 1f
            val p = item.player ?: continue
            val v = Layers.volume(context, layer.row) * layer.volume / 10000f
            p.setVolume(v, v)
            val wanted = ((layer.piece.offset + (position - span.start).coerceAtLeast(0)) * layer.speed / 100).toInt()
            if (playing && visible) {
                if (!p.isPlaying) {
                    p.seekTo(wanted)
                    p.start()
                    runCatching { p.playbackParams = p.playbackParams.setSpeed(layer.speed / 100f) }
                } else if (kotlin.math.abs(p.currentPosition - wanted) > 600) p.seekTo(wanted)
            } else {
                if (p.isPlaying) p.pause()
                if (kotlin.math.abs(p.currentPosition - wanted) > 300) p.seekTo(wanted)
            }
        }
        val next = near.map { it.first.id }
        if (next != order) {
            order = next
            next.forEach { items[it]?.view?.bringToFront() }
            outline.bringToFront()
        }
        outline.invalidate()
    }

    /** Geser atau cubit video tambahan dengan jari; true bila sentuhannya dipakai. */
    fun drag(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val focused = VideoLayers.stack(context).firstOrNull { it.id == focus && (items[it.id]?.view?.alpha ?: 0f) > 0f }
            val touched = hit(event.x, event.y)
            held = touched ?: focused.takeIf { grabAll }
            moved = false
            pinchFrom = 0f
            held?.let {
                grabX = event.x - it.x * width
                grabY = event.y - it.y * height
                parent?.requestDisallowInterceptTouchEvent(true)
                if (it.id != focus) {
                    focus = it.id
                    onPick(it.id)
                }
            }
        }
        val layer = held ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2) {
                pinchFrom = spread(event).coerceAtLeast(1f)
                sizeFrom = layer.size
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Sisa satu jari tidak menggeser, supaya video tidak melompat.
                held = null
                onDropped()
            }
            MotionEvent.ACTION_MOVE -> if (!ExportState.running) {
                val next = if (pinchFrom > 0 && event.pointerCount >= 2) {
                    // Pusat klip tetap di tempat selama dicubit.
                    val size = (sizeFrom * spread(event) / pinchFrom).toInt().coerceIn(5, 400)
                    val grow = (size - layer.size) / 200f
                    val tall = items[layer.id]?.box?.height() ?: 0f
                    val rise = tall * (size - layer.size) / layer.size.coerceAtLeast(1) / 2 / height.coerceAtLeast(1)
                    layer.copy(size = size, x = layer.x - grow, y = layer.y - rise)
                } else {
                    // Batasnya pada tengah klip, sama dengan Video 1.
                    val halfW = layer.size / 200f
                    val halfH = (items[layer.id]?.box?.height() ?: 0f) / 2 / height.coerceAtLeast(1)
                    val x = ((event.x - grabX) / width).coerceIn(-0.5f - halfW, 1.5f - halfW)
                    val y = ((event.y - grabY) / height).coerceIn(-0.5f - halfH, 1.5f - halfH)
                    // Ketukan yang sedikit goyang tidak memindahkan.
                    val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
                    if (!moved && kotlin.math.hypot(x * width - layer.x * width, y * height - layer.y * height) < slop) return true
                    layer.copy(x = x, y = y)
                }
                moved = true
                held = next
                VideoLayers.update(context, next)
                items[next.id]?.let { place(it, next) }
                outline.invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                held = null
                if (moved) onDropped()
            }
        }
        return true
    }

    private fun spread(event: MotionEvent) =
        kotlin.math.hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0))

    fun release() {
        items.values.forEach {
            it.release()
            removeView(it.view)
        }
        items.clear()
        held = null
        order = emptyList()
    }
}

/** Ekspor: bingkai video tambahan ditempel di atas video. [offset] = awal bagian di garis waktu. */
class LayerOverlay(
    context: Context,
    private val layer: VideoLayers.Layer,
    private val offset: Long,
    private val speed: Int,
    total: Long,
) : BitmapOverlay() {
    private val reader = MediaMetadataRetriever().apply { setDataSource(context, layer.uri) }
    private val span = layer.shown(total, VideoLayers.length(context, layer))
    private val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        lookColors(layer.look)?.let { colorFilter = ColorMatrixColorFilter(it) }
    }
    private var width = 1
    private var frameWidth = 1
    private var frameHeight = 1
    private var first = -1L
    private var step = -1L
    private var bitmap = empty
    private var position = OverlaySettings.Builder().build()
    /** Sudut kiri atas bagian yang terlihat, dalam piksel bingkai. */
    private var left = 0
    private var top = 0
    private var time = 0f

    override fun configure(videoSize: Size) {
        frameWidth = videoSize.width
        frameHeight = videoSize.height
        width = (frameWidth * layer.size / 100).coerceAtLeast(1)
        position = settings(1f)
    }

    private fun settings(alpha: Float) = OverlaySettings.Builder()
        .setBackgroundFrameAnchor(left * 2f / frameWidth - 1f, 1f - top * 2f / frameHeight)
        .setOverlayFrameAnchor(-1f, 1f)
        .setAlphaScale(alpha)
        .build()

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        if (first < 0) first = presentationTimeUs
        val at = offset + (presentationTimeUs - first) / 1000 * 100 / speed
        if (at < span.start || at >= span.end) return empty
        val source = (layer.piece.offset + at - span.start) * layer.speed / 100
        // 15 bingkai per detik supaya ekspor tidak terlalu lama.
        val wanted = source / 66
        if (wanted != step) {
            step = wanted
            time = (source % 1000) / 1000f
            // Minta bingkai sudah seukuran tampil: video sumber yang besar tidak disalin utuh tiap kali.
            val turned = layer.rotation % 180 != 0
            val decode = minOf(width, frameWidth)
            reader.getScaledFrameAtTime(
                source * 1000, MediaMetadataRetriever.OPTION_CLOSEST,
                if (turned) decode * 4 else decode, if (turned) decode else decode * 4,
            )?.let { bitmap = shape(it) }
        }
        return bitmap
    }

    /**
     * Ukuran, balik, putaran, dan warna sama dengan pratinjau. Yang dibuat hanya bagian di dalam
     * bingkai, jadi klip yang diperbesar atau digeser ke luar tidak memakan memori lebih.
     */
    private fun shape(frame: Bitmap): Bitmap {
        var picture = frame
        if (paint.colorFilter != null || layer.style != 0) {
            picture = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(picture).drawBitmap(frame, 0f, 0f, paint)
        }
        if (layer.style != 0) {
            val w = picture.width
            val h = picture.height
            val pixels = IntArray(w * h)
            picture.getPixels(pixels, 0, w, 0, 0, w, h)
            picture.setPixels(StylePixels.apply(pixels, w, h, layer.style, time), 0, w, 0, 0, w, h)
        }
        val turned = layer.rotation % 180 != 0
        val scale = width.toFloat() / if (turned) picture.height else picture.width
        val wide = width.toFloat()
        val tall = scale * if (turned) picture.width else picture.height
        val midX = layer.x * frameWidth + wide / 2
        val midY = layer.y * frameHeight + tall / 2
        // Kotak klip sesudah dimiringkan.
        val turn = Math.toRadians(layer.angle.toDouble())
        val cos = kotlin.math.abs(kotlin.math.cos(turn)).toFloat()
        val sin = kotlin.math.abs(kotlin.math.sin(turn)).toFloat()
        val halfW = (wide * cos + tall * sin) / 2
        val halfH = (wide * sin + tall * cos) / 2
        left = (midX - halfW).toInt().coerceAtLeast(0)
        top = (midY - halfH).toInt().coerceAtLeast(0)
        val right = kotlin.math.ceil(midX + halfW).toInt().coerceAtMost(frameWidth)
        val bottom = kotlin.math.ceil(midY + halfH).toInt().coerceAtMost(frameHeight)
        if (right <= left || bottom <= top) {
            left = 0
            top = 0
            position = settings(1f)
            return empty
        }
        val done = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(done)
        canvas.translate(midX - left, midY - top)
        canvas.rotate(layer.angle.toFloat())
        // Potongan tepi mengikuti sisi yang terlihat di layar.
        canvas.clipRect(
            -wide / 2 + wide * layer.cropLeft / 100f, -tall / 2 + tall * layer.cropTop / 100f,
            wide / 2 - wide * layer.cropRight / 100f, tall / 2 - tall * layer.cropBottom / 100f,
        )
        // Dibalik dulu baru diputar (urutan kanvas terbalik), sama dengan pratinjau.
        canvas.rotate(layer.rotation.toFloat())
        canvas.scale(if (layer.flip) -1f else 1f, 1f)
        canvas.scale(scale, scale)
        canvas.drawBitmap(picture, -picture.width / 2f, -picture.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
        position = settings(1f)
        return done
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        if (!layer.fade) return position
        if (first < 0) first = presentationTimeUs
        val at = offset + (presentationTimeUs - first) / 1000 * 100 / speed
        return settings(((at - span.start) / VideoLayers.FADE_MS.toFloat()).coerceIn(0f, 1f))
    }

    override fun release() {
        super.release()
        reader.release()
    }
}
