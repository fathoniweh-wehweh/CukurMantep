package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlaySettings
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.SplitLayout

/** Perkiraan warna (terang, kontras, saturasi) untuk pratinjau dan potongan layar bagi. */
fun lookColors(look: EditParts.Look): ColorMatrix? {
    if (look.brightness == 0 && look.contrast == 0 && look.saturation == 0) return null
    val c = look.contrast / 100f
    val f = (1 + c) / (1.0001f - c)
    val shift = 128f * (1 - f) + 255f * look.brightness / 100f
    val matrix = ColorMatrix().apply { setSaturation(1 + look.saturation / 100f) }
    matrix.postConcat(
        ColorMatrix(floatArrayOf(f, 0f, 0f, 0f, shift, 0f, f, 0f, 0f, shift, 0f, 0f, f, 0f, shift, 0f, 0f, 0f, 1f, 0f)),
    )
    return matrix
}

/** Pratinjau potongan ke-2 dan seterusnya. Potongan pertama memakai pemutar utama. */
class SplitPreview(context: Context) : FrameLayout(context) {
    private class Item(val uri: Uri, val box: FrameLayout, val view: TextureView) {
        var player: MediaPlayer? = null
        var surface: Surface? = null
        var ratio = 16f / 9
        var speed = 0
        fun release() {
            player?.release()
            surface?.release()
            player = null
            surface = null
        }
    }

    private val items = ArrayList<Item>()

    private fun create(uri: Uri): Item {
        val item = Item(uri, FrameLayout(context), TextureView(context))
        item.box.setBackgroundColor(0xFF000000.toInt())
        item.view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                item.release()
                val surface = Surface(t)
                item.surface = surface
                item.player = runCatching {
                    MediaPlayer().apply {
                        setDataSource(context, uri)
                        setSurface(surface)
                        setVolume(0f, 0f)
                        prepare()
                        if (videoHeight > 0) item.ratio = videoWidth.toFloat() / videoHeight
                    }
                }.getOrNull()
            }
            override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
            override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                item.release()
                return true
            }
        }
        item.box.addView(item.view, LayoutParams(1, 1))
        addView(item.box, LayoutParams(1, 1))
        return item
    }

    /** [host] bagian yang sedang tampil (null = tidak dibagi), [elapsed] waktu sejak awal bagian itu. */
    fun sync(host: EditParts.Part?, sources: List<Uri>, playing: Boolean, elapsed: Long, rate: Float, volume: Float) {
        val cells = host?.cells.orEmpty().filter { it.source in sources.indices }
        if (cells.size != items.size || cells.indices.any { items[it].uri != sources[cells[it].source] }) {
            release()
            cells.forEach { items.add(create(sources[it.source])) }
        }
        if (host == null || width == 0) return
        val boxes = SplitLayout.boxes(cells.size + 1, host.layout)
        cells.forEachIndexed { i, cell ->
            val item = items[i]
            val area = boxes[i + 1]
            val left = (area.x * width).toInt()
            val top = (area.y * height).toInt()
            val w = ((area.x + area.w) * width).toInt() - left
            val h = ((area.y + area.h) * height).toInt() - top
            if (w <= 0 || h <= 0) return@forEachIndexed
            val lp = item.box.layoutParams as LayoutParams
            if (lp.width != w || lp.height != h) item.box.layoutParams = LayoutParams(w, h)
            item.box.translationX = left.toFloat()
            item.box.translationY = top.toFloat()
            val look = cell.look
            val turned = look.rotation % 180 != 0
            val ratio = if (turned) 1f / item.ratio else item.ratio
            val seen = SplitLayout.visible(ratio, w.toFloat() / h, look.scaleX, look.moveX, look.moveY)
            val vw = (w / seen.w).toInt()
            val vh = (h / seen.h).toInt()
            val tw = if (turned) vh else vw
            val th = if (turned) vw else vh
            val own = item.view.layoutParams
            if (own.width != tw || own.height != th) item.view.layoutParams = LayoutParams(tw, th)
            // Tampilan diputar pada pusatnya, jadi yang diatur adalah letak pusat itu.
            item.view.translationX = -seen.x * vw + (vw - tw) / 2f
            item.view.translationY = -seen.y * vh + (vh - th) / 2f
            item.view.rotation = look.rotation.toFloat()
            item.view.scaleX = if (look.flip) -1f else 1f
            item.view.setLayerPaint(lookColors(look)?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
            val p = item.player ?: return@forEachIndexed
            val level = (volume * look.volume / 100f).coerceIn(0f, 1f)
            p.setVolume(level, level)
            val wanted = cell.startMs + elapsed * look.speed / 100
            val at = wanted.coerceIn(cell.startMs, maxOf(cell.startMs, cell.endMs - 1))
            val speed = rate * look.speed / 100f
            if (playing && wanted < cell.endMs) {
                if (!p.isPlaying) {
                    p.seekTo(at, MediaPlayer.SEEK_CLOSEST)
                    runCatching { p.playbackParams = p.playbackParams.setSpeed(speed) }
                    p.start()
                } else if (kotlin.math.abs(p.currentPosition - at) > 700) p.seekTo(at, MediaPlayer.SEEK_CLOSEST)
            } else {
                if (p.isPlaying) p.pause()
                if (kotlin.math.abs(p.currentPosition - at) > 150) p.seekTo(at, MediaPlayer.SEEK_CLOSEST)
            }
        }
    }

    fun release() {
        items.forEach {
            it.release()
            removeView(it.box)
        }
        items.clear()
    }
}

/**
 * Ekspor potongan pertama: video utama (rasio [content] di dalam bingkai) diperbesar dan digeser supaya
 * mengisi kotaknya. Yang meluber tertutup potongan lain, karena kotak-kotaknya memenuhi bingkai.
 */
fun splitHost(host: EditParts.Part, content: Float): MatrixTransformation = object : MatrixTransformation {
    private val matrix = Matrix()

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val box = SplitLayout.boxes(host.cells.size + 1, host.layout)[0]
        val frame = inputWidth.toFloat() / inputHeight
        // Letak video utama di dalam bingkai (utuh, di tengah).
        val cw = if (content > frame) 1f else content / frame
        val ch = if (content > frame) frame / content else 1f
        val cell = frame * box.w / box.h
        val seen = SplitLayout.visible(content, cell, host.look.scaleX, host.look.moveX, host.look.moveY)
        val from = RectF(
            (1f - cw) / 2 + seen.x * cw, (1f - ch) / 2 + seen.y * ch,
            (1f - cw) / 2 + (seen.x + seen.w) * cw, (1f - ch) / 2 + (seen.y + seen.h) * ch,
        )
        // Koordinat Media3: -1..1, sumbu y ke atas.
        fun ndc(left: Float, top: Float, right: Float, bottom: Float) =
            RectF(left * 2 - 1, 1 - bottom * 2, right * 2 - 1, 1 - top * 2)
        matrix.setRectToRect(
            ndc(from.left, from.top, from.right, from.bottom),
            ndc(box.x, box.y, box.x + box.w, box.y + box.h),
            Matrix.ScaleToFit.FILL,
        )
        return Size(inputWidth, inputHeight)
    }

    override fun getMatrix(presentationTimeUs: Long) = matrix
}

/** Ekspor potongan ke-2 atau ke-3, ditempel di kotaknya. [speed] = kecepatan potongan pertama. */
class SplitOverlay(
    context: Context,
    uri: Uri,
    private val cell: EditParts.Part,
    private val box: SplitLayout.Box,
    private val speed: Int,
) : BitmapOverlay() {
    private val reader = MediaMetadataRetriever().apply { setDataSource(context, uri) }
    private var bitmap: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var first = -1L
    private var step = -1L
    private var position = OverlaySettings.Builder().build()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        lookColors(cell.look)?.let { colorFilter = ColorMatrixColorFilter(it) }
    }

    override fun configure(videoSize: Size) {
        val left = (box.x * videoSize.width).toInt()
        val top = (box.y * videoSize.height).toInt()
        val w = ((box.x + box.w) * videoSize.width).toInt() - left
        val h = ((box.y + box.h) * videoSize.height).toInt() - top
        bitmap = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF000000.toInt())
        position = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(left * 2f / videoSize.width - 1f, 1f - top * 2f / videoSize.height)
            .setOverlayFrameAnchor(-1f, 1f)
            .build()
        step = -1L
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        if (first < 0) first = presentationTimeUs
        val elapsed = (presentationTimeUs - first) / 1000 * 100 / speed
        val at = (cell.startMs + elapsed * cell.look.speed / 100).coerceAtMost(cell.endMs - 1)
        // 15 bingkai per detik supaya ekspor tidak terlalu lama.
        if (at / 66 != step) {
            step = at / 66
            reader.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { draw(it) }
        }
        return bitmap
    }

    private fun draw(frame: Bitmap) {
        val look = cell.look
        val turn = Matrix().apply {
            postScale(if (look.flip) -1f else 1f, 1f)
            postRotate(look.rotation.toFloat())
        }
        val source = if (look.rotation == 0 && !look.flip) frame
        else Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, turn, true)
        val seen = SplitLayout.visible(
            source.width.toFloat() / source.height, bitmap.width.toFloat() / bitmap.height,
            look.scaleX, look.moveX, look.moveY,
        )
        val from = android.graphics.Rect(
            (seen.x * source.width).toInt(), (seen.y * source.height).toInt(),
            ((seen.x + seen.w) * source.width).toInt(), ((seen.y + seen.h) * source.height).toInt(),
        )
        Canvas(bitmap).drawBitmap(source, from, android.graphics.Rect(0, 0, bitmap.width, bitmap.height), paint)
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position

    override fun release() {
        super.release()
        reader.release()
    }
}
