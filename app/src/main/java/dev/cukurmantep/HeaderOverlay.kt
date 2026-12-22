package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import kotlin.math.min

/**
 * Teks wajib dan teks konteks, tampil dari frame pertama sampai terakhir di bagian atas.
 * Gayanya tetap (putih di kotak hitam) supaya selalu terbaca. Keduanya digambar dalam
 * satu bitmap sehingga tidak bisa saling menutupi. Satu objek untuk satu klip.
 */
class HeaderOverlay(
    private val context: Context,
    private val lines: List<String>,
) : BitmapOverlay() {

    private var bitmap: Bitmap? = null

    // Sedikit di bawah tepi atas supaya tidak tertutup tombol aplikasi video.
    private val position = OverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, 0.82f)
        .setOverlayFrameAnchor(0f, 1f)
        .build()

    override fun configure(videoSize: Size) {
        val width = (videoSize.width * 0.86f).toInt().coerceAtLeast(1)
        val textSize = min(videoSize.width, videoSize.height) * 0.045f
        val style = SubtitleStyle(effect = SubtitleStyle.EFFECT_BOX)
        val parts = lines.map { style.draw(context, it, width, textSize) }
        val result = Bitmap.createBitmap(parts.maxOf { it.width }, parts.sumOf { it.height }, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        var y = 0f
        for (part in parts) {
            canvas.drawBitmap(part, (result.width - part.width) / 2f, y, null)
            y += part.height
            part.recycle()
        }
        bitmap = result
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap = checkNotNull(bitmap)

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position
}
