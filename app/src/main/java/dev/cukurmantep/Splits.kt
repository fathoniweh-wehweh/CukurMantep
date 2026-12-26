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
        item.box.addView(item.view, LayoutParams(1, 1, android.view.Gravity.CENTER))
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
            placeInCell(item.view, w, h, item.ratio, look)
            // Nuansa mengikuti klipnya, sama dengan hasil render.
            StyleFx.preview(item.view, host.look.style)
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

    fun ratio(index: Int) = items.getOrNull(index)?.ratio ?: (16f / 9)

    fun release() {
        items.forEach {
            it.release()
            removeView(it.box)
        }
        items.clear()
    }
}

/** Letak video utama (rasio [content], utuh di tengah) di dalam bingkai berasio [frame]. */
private fun fitted(content: Float, frame: Float): Pair<Float, Float> =
    (if (content > frame) 1f else content / frame) to (if (content > frame) frame / content else 1f)

/** Ekspor potongan pertama, langkah 1: hitamkan bilah dan tepi yang dipotong. */
class SplitHostMask(private val look: EditParts.Look, private val content: Float) : BitmapOverlay() {
    private lateinit var bitmap: Bitmap

    override fun configure(videoSize: Size) {
        val w = videoSize.width
        val h = videoSize.height
        bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.BLACK)
        val (cw, ch) = fitted(content, w.toFloat() / h)
        val left = (1 - cw) / 2 * w
        val top = (1 - ch) / 2 * h
        val clear = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
        canvas.drawRect(
            left + cw * w * look.cropLeft / 100f, top + ch * h * look.cropTop / 100f,
            left + cw * w * (100 - look.cropRight) / 100f, top + ch * h * (100 - look.cropBottom) / 100f, clear,
        )
    }

    override fun getBitmap(presentationTimeUs: Long) = bitmap
}

/**
 * Ekspor potongan pertama, langkah 2: skala, putar, dan geser ke kotaknya. Yang meluber tertutup
 * potongan lain, karena kotak-kotaknya memenuhi bingkai.
 */
fun splitHost(host: EditParts.Part, content: Float): MatrixTransformation = object : MatrixTransformation {
    private val matrix = Matrix()

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val box = SplitLayout.boxes(host.cells.size + 1, host.layout)[0]
        val w = inputWidth.toFloat()
        val h = inputHeight.toFloat()
        val (cw, ch) = fitted(content, w / h)
        val cellW = box.w * w
        val cellH = box.h * h
        val fill = maxOf(cellW / (cw * w), cellH / (ch * h))
        val look = host.look
        // Koordinat Media3 (-1..1, y ke atas) ke piksel, diolah, lalu kembali.
        matrix.setScale(w / 2, -h / 2)
        matrix.postScale(fill * look.scaleX / 100f, fill * look.scaleY / 100f)
        matrix.postRotate(look.angle.toFloat())
        matrix.postTranslate(box.x * w + cellW * (0.5f + look.moveX / 100f), box.y * h + cellH * (0.5f + look.moveY / 100f))
        matrix.postTranslate(-w / 2, -h / 2)
        matrix.postScale(2 / w, -2 / h)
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
        bitmap.eraseColor(0xFF000000.toInt())
        drawInCell(Canvas(bitmap), frame, RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()), cell.look, paint)
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position

    override fun release() {
        super.release()
        reader.release()
    }
}
