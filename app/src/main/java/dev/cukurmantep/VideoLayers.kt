package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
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

/** Trek video tambahan. x, y = sudut kiri atas (0..1); size = persen lebar bingkai. */
object VideoLayers {
    data class Layer(val id: Int, val uri: Uri, val x: Float, val y: Float, val size: Int)

    fun list(c: Context): List<Layer> = ProjectFiles.prefs(c).getString("lyr_video", "")!!.lines().mapNotNull {
        val f = it.split("\t")
        if (f.size == 5) Layer(f[0].toInt(), Uri.parse(f[4]), f[1].toFloat(), f[2].toFloat(), f[3].toInt()) else null
    }

    private fun store(c: Context, all: List<Layer>) = ProjectFiles.prefs(c).edit()
        .putString("lyr_video", all.joinToString("\n") { "${it.id}\t${it.x}\t${it.y}\t${it.size}\t${it.uri}" })
        .apply()

    /** Trek baru ditaruh paling atas (paling depan). */
    fun add(c: Context, uri: Uri) {
        val p = ProjectFiles.prefs(c)
        val id = p.getInt("lyr_next", 10)
        val order = listOf(id) + Layers.order(c)
        p.edit().putInt("lyr_next", id + 1).putString("lyr_order", order.joinToString(",")).apply()
        store(c, list(c) + Layer(id, uri, 0.05f, 0.05f, 40))
    }

    fun update(c: Context, layer: Layer) = store(c, list(c).map { if (it.id == layer.id) layer else it })
    fun remove(c: Context, id: Int) = store(c, list(c).filter { it.id != id })
    fun name(c: Context, id: Int) = "Video " + (list(c).indexOfFirst { it.id == id } + 2)

    /** Pengaturan "Multi trek video", bawaannya mati (proyek yang sudah berlapis tetap aktif). Bila mati, trek tambahan disimpan tetapi tidak dipakai. */
    fun multi(c: Context) = ProjectFiles.prefs(c).getBoolean("lyr_multi", list(c).isNotEmpty())
    fun setMulti(c: Context, on: Boolean) = ProjectFiles.prefs(c).edit().putBoolean("lyr_multi", on).apply()

    /** Yang aktif, dari paling belakang ke paling depan. */
    fun stack(c: Context): List<Layer> {
        if (!multi(c)) return emptyList()
        val order = Layers.order(c)
        return list(c).filter { Layers.on(c, it.id) }.sortedByDescending { order.indexOf(it.id) }
    }
}

class LayerPreview(context: Context) : FrameLayout(context) {
    private class Item(val view: TextureView) {
        var player: MediaPlayer? = null
        var surface: Surface? = null
        var ratio = 16f / 9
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
                        seekTo(1)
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

    fun sync(playing: Boolean, position: Long) {
        val stack = VideoLayers.stack(context)
        items.keys.filter { id -> stack.none { it.id == id } }.forEach {
            val gone = items.remove(it)!!
            gone.release()
            removeView(gone.view)
        }
        for (layer in stack) {
            val item = items.getOrPut(layer.id) { create(layer) }
            val w = (width * layer.size / 100).coerceAtLeast(1)
            val h = (w / item.ratio).toInt().coerceAtLeast(1)
            val box = item.view.layoutParams
            if (box.width != w || box.height != h) item.view.layoutParams = LayoutParams(w, h)
            item.view.translationX = layer.x * width
            item.view.translationY = layer.y * height
            val p = item.player ?: continue
            val visible = position < p.duration
            item.view.alpha = if (visible) 1f else 0f
            val v = Layers.volume(context, layer.id) / 100f
            p.setVolume(v, v)
            if (playing && visible) {
                if (!p.isPlaying) {
                    p.seekTo(position.toInt())
                    p.start()
                } else if (kotlin.math.abs(p.currentPosition - position) > 600) p.seekTo(position.toInt())
            } else {
                if (p.isPlaying) p.pause()
                if (visible && kotlin.math.abs(p.currentPosition - position) > 300) p.seekTo(position.toInt())
            }
        }
        val next = stack.map { it.id }
        if (next != order) {
            order = next
            next.forEach { items[it]?.view?.bringToFront() }
        }
    }

    /** Geser video tambahan dengan jari; true bila sentuhan mengenainya. */
    fun drag(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            held = VideoLayers.stack(context).lastOrNull {
                val v: View = items[it.id]?.view ?: return@lastOrNull false
                v.alpha > 0f && event.x >= v.translationX && event.x <= v.translationX + v.width &&
                    event.y >= v.translationY && event.y <= v.translationY + v.height
            }
            held?.let {
                grabX = event.x - it.x * width
                grabY = event.y - it.y * height
            }
        }
        val layer = held ?: return false
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !ExportState.running) {
            val x = ((event.x - grabX) / width).coerceIn(0f, 1f)
            val y = ((event.y - grabY) / height).coerceIn(0f, 1f)
            VideoLayers.update(context, layer.copy(x = x, y = y))
            items[layer.id]?.view?.let {
                it.translationX = x * width
                it.translationY = y * height
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) held = null
        return true
    }

    fun release() {
        items.values.forEach {
            it.release()
            removeView(it.view)
        }
        items.clear()
        order = emptyList()
    }
}

/** Ekspor: bingkai video tambahan ditempel di atas video. [offset] = awal bagian di garis waktu. */
class LayerOverlay(
    context: Context,
    private val layer: VideoLayers.Layer,
    private val offset: Long,
    private val speed: Int,
) : BitmapOverlay() {
    private val reader = MediaMetadataRetriever().apply { setDataSource(context, layer.uri) }
    private val length = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    private val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var width = 1
    private var first = -1L
    private var step = -1L
    private var bitmap = empty
    private var position = OverlaySettings.Builder().build()

    override fun configure(videoSize: Size) {
        width = (videoSize.width * layer.size / 100).coerceAtLeast(1)
        position = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(layer.x * 2f - 1f, 1f - layer.y * 2f)
            .setOverlayFrameAnchor(-1f, 1f)
            .build()
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        if (first < 0) first = presentationTimeUs
        val at = offset + (presentationTimeUs - first) / 1000 * 100 / speed
        if (at >= length) return empty
        // 15 bingkai per detik supaya ekspor tidak terlalu lama.
        val wanted = at / 66
        if (wanted != step) {
            step = wanted
            reader.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let {
                val h = (width * it.height / it.width).coerceAtLeast(1)
                bitmap = Bitmap.createScaledBitmap(it, width, h, true)
            }
        }
        return bitmap
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position

    override fun release() {
        super.release()
        reader.release()
    }
}
