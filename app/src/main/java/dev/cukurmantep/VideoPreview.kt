package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.ImageView
import dev.cukurmantep.plan.Framing
import dev.cukurmantep.plan.HeaderLayout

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

    /** Lebar/tinggi video asli; 0 sebelum diketahui. */
    var videoRatio = 0f
        set(value) {
            field = value
            fit()
        }

    init {
        setBackgroundColor(Color.DKGRAY)
        stage.setBackgroundColor(Color.BLACK)
        stage.addView(texture, LayoutParams(-1, -1, Gravity.CENTER))
        stage.addView(layer, LayoutParams(-1, -1))
        addView(stage, LayoutParams(-1, -1, Gravity.CENTER))
        addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) post { fit() }
        }
    }

    /** Baca ulang gambar dan bingkai setelah pengaturan berubah. */
    fun reload() {
        placed = Ornaments.load(context)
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
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        for (item in placed) {
            val box = Ornaments.box(item, w, h)
            val target = Rect(box.left, box.top, box.left + box.width, box.top + box.height)
            canvas.drawBitmap(item.bitmap, null, target, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val lines = HeaderLayout.lines(HeaderText.load(context), title)
        if (sample.isNotEmpty()) {
            val style = SubtitleStyle.load(context)
            val position = HeaderLayout.subtitlePosition(style.position, lines.isNotEmpty())
            val text = style.draw(context, sample, (w * 0.86f).toInt().coerceAtLeast(1), minOf(w, h) * 0.055f)
            // Letaknya mengikuti anchor di SubtitleOverlay.
            val top = when (position) {
                1 -> (h - text.height) / 2f
                2 -> h * 0.125f
                else -> h * 0.85f - text.height
            }
            canvas.drawBitmap(text, (w - text.width) / 2f, top, null)
        }
        if (lines.isNotEmpty()) {
            val text = HeaderOverlay.render(context, lines, w, h)
            canvas.drawBitmap(text, (w - text.width) / 2f, h * HeaderOverlay.TOP, null)
        }
        layer.setImageBitmap(result)
    }
}
