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
        bitmap = render(context, lines, videoSize.width, videoSize.height)
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap = checkNotNull(bitmap)

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position

    companion object {
        /** Jarak teks dari tepi atas, sebagai bagian tinggi video (cocok dengan anchor 0.82). */
        const val TOP = 0.09f

        fun render(context: Context, lines: List<String>, videoWidth: Int, videoHeight: Int): Bitmap {
            val width = (videoWidth * 0.86f).toInt().coerceAtLeast(1)
            val textSize = min(videoWidth, videoHeight) * 0.045f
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
            return result
        }
    }
}
