package dev.cukurmantep

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import dev.cukurmantep.plan.Clip
import dev.cukurmantep.plan.SubtitleCues
import kotlin.math.min

/**
 * Menempelkan subtitle ke gambar (M6): teks putih bergaris tepi hitam di bagian bawah.
 * Bitmap hanya digambar ulang saat teksnya berganti. Satu objek untuk satu klip.
 */
class SubtitleOverlay(private val clip: Clip) : BitmapOverlay() {

    private val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var bitmap = empty
    private var shown = ""
    private var width = 720
    private var textSize = 40f
    private var firstUs = -1L

    // Bagian bawah teks berada sedikit di atas tepi bawah video.
    private val position = OverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, -0.7f)
        .setOverlayFrameAnchor(0f, -1f)
        .build()

    override fun configure(videoSize: Size) {
        width = (videoSize.width * 0.86f).toInt().coerceAtLeast(1)
        textSize = min(videoSize.width, videoSize.height) * 0.055f
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        // Frame pertama dianggap awal klip, apa pun offset waktu dari pipeline.
        if (firstUs < 0) firstUs = presentationTimeUs
        val text = SubtitleCues.textAt(clip, (presentationTimeUs - firstUs) / 1000)
        if (text != shown) {
            shown = text
            bitmap = if (text.isEmpty()) empty else draw(text)
        }
        return bitmap
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position

    private fun draw(text: String): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = this@SubtitleOverlay.textSize
            typeface = Typeface.DEFAULT_BOLD
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val pad = (textSize * 0.2f).toInt() + 1
        val result = Bitmap.createBitmap(width + pad * 2, layout.height + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.translate(pad.toFloat(), pad.toFloat())
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = textSize * 0.18f
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = Color.BLACK
        layout.draw(canvas)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        layout.draw(canvas)
        return result
    }
}
