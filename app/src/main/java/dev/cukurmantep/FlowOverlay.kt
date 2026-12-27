package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import dev.cukurmantep.plan.ClipFlow

/**
 * Tempelan alur klip pada satu potongan video: tampil dari [from] sampai [to] (ms sejak potongan mulai).
 * [image] terisi untuk gambar awal; selain itu [words] ditulis sebagai hook atau penutup.
 */
class FlowOverlay(
    private val context: Context,
    private val from: Long,
    private val to: Long,
    private val kind: Int,
    private val words: String = "",
    private val image: String? = null,
) : BitmapOverlay() {
    private val empty by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
    private var picture: Bitmap? = null
    private var position = OverlaySettings.Builder().build()
    private var firstUs = -1L

    override fun configure(videoSize: Size) {
        val w = videoSize.width
        val h = videoSize.height
        if (kind == ClipFlow.THUMB) {
            picture = image?.let { ClipFlowStore.cover(context, it, w, h) }
            position = overlayAt(0, 0, w, h)
        } else {
            val drawn = ClipFlowStore.text(context, words, w, h)
            picture = drawn
            position = overlayAt((w - drawn.width) / 2, ClipFlowStore.textTop(kind, h, drawn.height), w, h)
        }
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        if (firstUs < 0) firstUs = presentationTimeUs
        val ms = (presentationTimeUs - firstUs) / 1000
        return if (ms >= from && ms < to) picture ?: empty else empty
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position
}
