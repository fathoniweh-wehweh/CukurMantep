package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.ImageView
import dev.cukurmantep.plan.Framing
import dev.cukurmantep.plan.AssetLayout
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.Placement

/** Pilihan bingkai yang tersimpan untuk proyek. */
object FrameSettings {
    private const val KEY_MODE = "frame_mode"
    private const val KEY_POSITION = "frame_position"

    fun mode(context: Context) = ProjectFiles.prefs(context).getInt(KEY_MODE, Framing.ORIGINAL)

    /** 0..100, hanya dipakai pada mode potong. */
    fun position(context: Context) = ProjectFiles.prefs(context).getInt(KEY_POSITION, 50)

    fun save(context: Context, mode: Int, position: Int) {
        ProjectFiles.prefs(context).edit().putInt(KEY_MODE, mode).putInt(KEY_POSITION, position).apply()
    }

    fun clear(context: Context) {
        ProjectFiles.prefs(context).edit().remove(KEY_MODE).remove(KEY_POSITION).apply()
    }
}

/** Video dalam bingkai hasil, dengan gambar dan teks tempelan. Dipakai layar tata letak dan potong. */
class VideoPreview(context: Context) : FrameLayout(context) {
    val texture = TextureView(context)
    private val layer = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
    private val stage = FrameLayout(context)
    private var placed = Ornaments.load(context)
    private var title = ""
    private var sample = ""
    private var frameW = 0
    private var frameH = 0
    private var canvasBitmap: Bitmap? = null

    /** Benda yang bisa digeser, dengan cara memindahkan dan menyimpannya. */
    private class Spot(val box: Rect, val move: (Float, Float) -> Unit, val save: () -> Unit)

    private val spots = ArrayList<Spot>()
    private var dragged: Spot? = null
    private var grabX = 0f
    private var grabY = 0f
    private var moved = false
    private var subtitle = SubtitleStyle.load(context)
    private var header = SubtitleStyle.load(context, SubtitleStyle.HEADER)

    /** false: tidak menampilkan contoh teks (dipakai editor). */
    var sampleHeader = true

    /** Diisi layar tata letak: benda bisa digeser dengan jari, lalu fungsi ini dipanggil. */
    var onMoved: (() -> Unit)? = null

    /** Lebar/tinggi video asli; 0 sebelum diketahui. */
    var videoRatio = 0f
        set(value) {
            field = value
            fit()
        }

    init {
        layer.setOnTouchListener { _, event -> touch(event) }
        setBackgroundColor(Color.DKGRAY)
        stage.setBackgroundColor(Color.BLACK)
        stage.addView(texture, LayoutParams(-1, -1, Gravity.CENTER))
        stage.addView(layer, LayoutParams(-1, -1))
        addView(stage, LayoutParams(-1, -1, Gravity.CENTER))
        addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) post { fit() }
        }
    }

    private fun touch(event: MotionEvent): Boolean {
        if (onMoved == null || frameW <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Yang digambar terakhir ada di paling atas.
                val spot = spots.lastOrNull { it.box.contains(event.x.toInt(), event.y.toInt()) } ?: return false
                dragged = spot
                moved = false
                grabX = event.x - spot.box.exactCenterX()
                grabY = event.y - spot.box.exactCenterY()
            }
            MotionEvent.ACTION_MOVE -> {
                val spot = dragged ?: return false
                moved = true
                spot.move(
                    ((event.x - grabX) / frameW).coerceIn(0f, 1f),
                    ((event.y - grabY) / frameH).coerceIn(0f, 1f),
                )
                render()
                // Kotaknya baru, tetapi benda yang dipegang tetap sama.
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val spot = dragged ?: return false
                dragged = null
                if (moved) {
                    spot.save()
                    onMoved?.invoke()
                }
            }
        }
        return true
    }

    /** Baca ulang gambar dan bingkai setelah pengaturan berubah. */
    fun reload() {
        placed = Ornaments.load(context)
        subtitle = SubtitleStyle.load(context)
        header = SubtitleStyle.load(context, SubtitleStyle.HEADER)
        fit()
    }

    /** [title] teks konteks klip; [sample] contoh subtitle (kosong = tidak ditampilkan). */
    fun show(title: String, sample: String = "") {
        this.title = title
        this.sample = sample
        render()
    }

    private fun fit() {
        if (videoRatio <= 0 || width == 0 || height == 0) return
        val mode = FrameSettings.mode(context)
        val frameRatio = if (mode == Framing.ORIGINAL) videoRatio else Framing.TARGET
        val w = minOf(width, (height * frameRatio).toInt()).coerceAtLeast(1)
        val h = (w / frameRatio).toInt().coerceAtLeast(1)
        stage.layoutParams = LayoutParams(w, h, Gravity.CENTER)

        // Mode potong: video menutup bingkai; mode lain: video utuh di dalam bingkai.
        val wider = videoRatio > frameRatio
        val byHeight = if (mode == Framing.CROP) wider else !wider
        val vw = if (byHeight) (h * videoRatio).toInt() else w
        val vh = if (byHeight) h else (w / videoRatio).toInt()
        texture.layoutParams = LayoutParams(vw, vh, Gravity.CENTER)
        val position = FrameSettings.position(context) / 100f
        texture.translationX = if (mode == Framing.CROP && vw > w) (0.5f - position) * (vw - w) else 0f
        layer.layoutParams = LayoutParams(w, h)
        frameW = w
        frameH = h
        render()
    }

    private fun render() {
        val w = frameW
        val h = frameH
        if (w <= 0 || h <= 0) return
        // Satu bitmap dipakai ulang supaya menggeser tetap ringan.
        val result = canvasBitmap?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { canvasBitmap = it }
        result.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(result)
        spots.clear()
        for (item in placed) {
            val box = Ornaments.box(item, w, h)
            val target = Rect(box.left, box.top, box.left + box.width, box.top + box.height)
            canvas.drawBitmap(item.bitmap, null, target, Paint(Paint.FILTER_BITMAP_FLAG))
            // Bingkai penuh tidak digeser.
            if (AssetLayout.CORNERS[item.corner] == "Bingkai penuh") continue
            spots.add(Spot(target, { x, y ->
                item.corner = AssetLayout.FREE
                item.x = x
                item.y = y
            }, { Ornaments.move(context, item.uri, item.x, item.y) }))
        }
        val real = HeaderLayout.lines(HeaderText.load(context), title)
        // Di layar tata letak ada contoh, supaya posisinya bisa diatur sebelum teks diisi.
        val lines = if (real.isEmpty() && onMoved != null && sampleHeader) listOf("Contoh teks wajib") else real
        if (sample.isNotEmpty()) {
            val position = HeaderLayout.subtitlePosition(
                subtitle.position, real.isNotEmpty() && header.position == Placement.TOP,
            )
            val text = subtitle.draw(context, sample, (w * 0.86f).toInt().coerceAtLeast(1), minOf(w, h) * 0.055f)
            val (left, top) = Placement.text(
                position, subtitle.x, subtitle.y, text.width, text.height, w, h, topEdge = 0.125f,
            )
            canvas.drawBitmap(text, left.toFloat(), top.toFloat(), null)
            spots.add(Spot(Rect(left, top, left + text.width, top + text.height), { x, y ->
                subtitle = subtitle.copy(position = Placement.FREE, x = x, y = y)
            }, { subtitle.save(context) }))
        }
        if (lines.isNotEmpty()) {
            val text = HeaderOverlay.render(context, lines, w, h)
            val (left, top) = HeaderOverlay.place(header, text, w, h)
            canvas.drawBitmap(text, left.toFloat(), top.toFloat(), null)
            spots.add(Spot(Rect(left, top, left + text.width, top + text.height), { x, y ->
                header = header.copy(position = Placement.FREE, x = x, y = y)
                // Gambar teks membaca gaya tersimpan; posisi disimpan saat jari diangkat.
            }, { header.save(context, SubtitleStyle.HEADER) }))
        }
        layer.setImageBitmap(result)
    }
}
