package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import dev.cukurmantep.plan.Clip
import dev.cukurmantep.plan.Placement
import dev.cukurmantep.plan.SubtitleCues
import kotlin.math.min

/**
 * Menempelkan subtitle ke gambar (M6) sesuai [SubtitleStyle].
 * Bitmap hanya digambar ulang saat teksnya berganti. Satu objek untuk satu klip.
 */
class SubtitleOverlay(
    private val context: Context,
    private val clip: Clip,
    private val style: SubtitleStyle,
    /** Waktu di dalam klip saat potongan ini mulai (untuk cuplikan). */
    private val from: Long = 0,
) : BitmapOverlay() {

    private val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var bitmap = empty
    private var shown = ""
    private var width = 720
    private var frameW = 720
    private var frameH = 1280
    private var textSize = 40f
    private var firstUs = -1L

    override fun configure(videoSize: Size) {
        frameW = videoSize.width
        frameH = videoSize.height
        width = (videoSize.width * 0.86f).toInt().coerceAtLeast(1)
        textSize = min(videoSize.width, videoSize.height) * 0.055f
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        // Frame pertama dianggap awal klip, apa pun offset waktu dari pipeline.
        if (firstUs < 0) firstUs = presentationTimeUs
        val text = SubtitleCues.textAt(clip, from + (presentationTimeUs - firstUs) / 1000)
        if (text != shown) {
            shown = text
            bitmap = if (text.isEmpty()) empty else style.draw(context, text, width, textSize)
        }
        return bitmap
    }

    // Dihitung tiap frame karena ukuran teks berubah-ubah.
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val (left, top) = Placement.text(
            style.position, style.x, style.y, bitmap.width, bitmap.height, frameW, frameH, topEdge = 0.125f,
        )
        return overlayAt(left, top, frameW, frameH)
    }
}
