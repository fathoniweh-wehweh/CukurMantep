package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import dev.cukurmantep.plan.Placement
import kotlin.math.min

/**
 * Teks wajib dan teks konteks, tampil dari frame pertama sampai terakhir di bagian atas.
 * Gayanya tetap (putih di kotak hitam) supaya selalu terbaca. Keduanya digambar dalam
 * satu bitmap sehingga tidak bisa saling menutupi. Satu objek untuk satu klip.
 */
class HeaderOverlay(
    private val context: Context,
    private val lines: List<String>,
    private val window: TimeWindow? = null,
    private val anim: Int = TextAnim.NONE,
    private val shown: Long = 0,
    private val textId: Int = 0,
    private val fx: Fx.Pair2? = null,
    private val preset: Int = 0,
) : BitmapOverlay() {
    private var size: Size? = null
    private var lastStep = -1
    private var moving: Bitmap? = null
    private val empty by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }

    private var bitmap: Bitmap? = null

    private val style = HeaderText.style(context, textId)
    private val look = HeaderText.look(context, textId)
    private val zoom = HeaderText.zoom(context, textId)
    private var position = OverlaySettings.Builder().build()

    override fun configure(videoSize: Size) {
        val drawn = render(context, lines, videoSize.width, videoSize.height, preset, look, zoom)
        bitmap = drawn
        size = videoSize
        val (left, top) = place(style, drawn, videoSize.width, videoSize.height)
        position = overlayAt(left, top, videoSize.width, videoSize.height)
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val full = checkNotNull(bitmap)
        val since = if (window == null) return full else window.since(presentationTimeUs) ?: return empty
        val step = TextAnim.step(anim, lines, since, shown)
        if (step < 0) return full
        val box = checkNotNull(size)
        if (step != lastStep || moving == null) {
            moving = TextAnim.frame(context, anim, lines, step, full, box.width, box.height, preset, look, zoom)
            lastStep = step
        }
        return checkNotNull(moving)
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val full = bitmap ?: return position
        val box = size ?: return position
        if (fx == null || fx.none) return position
        val since = window?.since(presentationTimeUs) ?: return position
        val (left, top) = place(style, full, box.width, box.height)
        return Fx.settings(left, top, full.width, full.height, box.width, box.height, Fx.state(fx, since, shown))
    }

    companion object {
        /** Jarak teks dari tepi atas pada posisi "Atas". */
        private const val TOP = 0.09f

        fun place(style: SubtitleStyle, text: Bitmap, width: Int, height: Int) = Placement.text(
            style.position, style.x, style.y, text.width, text.height, width, height, topEdge = TOP,
        )

        /** [look] = pilihan gaya milik teks itu sendiri; kosong = gaya bersama. */
        fun render(
            context: Context, lines: List<String>, videoWidth: Int, videoHeight: Int, preset: Int = 0, look: String = "", zoom: Float = 1f,
        ): Bitmap {
            val style = SubtitleStyle.load(context, SubtitleStyle.HEADER).with(look)
            if (preset > 0) {
                // Headline punya warna sendiri; font dan ukuran tetap bisa dipilih.
                return if (look.isEmpty()) Headline.render(preset, lines, videoWidth, videoHeight, scale = zoom)
                else Headline.render(preset, lines, videoWidth, videoHeight, style.typeface(context), SubtitleStyle.SIZES[style.size].second * zoom)
            }
            val width = (videoWidth * 0.86f).toInt().coerceAtLeast(1)
            val textSize = min(videoWidth, videoHeight) * 0.045f * zoom
            val parts = lines.map { style.draw(context, it, width, textSize) }
            val result = Bitmap.createBitmap(parts.maxOf { it.width }, parts.sumOf { it.height }, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            var y = 0f
            for (part in parts) {
                canvas.drawBitmap(part, (result.width - part.width) / 2f, y, null)
                y += part.height
                part.recycle()
            }
            return result
        }
    }
}

/** Menaruh sudut kiri atas overlay di titik ([left], [top]) video. */
fun overlayAt(left: Int, top: Int, width: Int, height: Int): OverlaySettings = OverlaySettings.Builder()
    .setBackgroundFrameAnchor(left * 2f / width - 1f, 1f - top * 2f / height)
    .setOverlayFrameAnchor(-1f, 1f)
    .build()
