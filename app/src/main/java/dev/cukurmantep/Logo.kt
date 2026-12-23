package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import dev.cukurmantep.plan.AssetLayout
import java.io.File

/** Logo proyek. Disalin ke penyimpanan aplikasi supaya tetap ada walau file asalnya dipindah. */
object Logo {
    private const val FILE = "logo_proyek"
    const val KEY_CORNER = "logo_corner"
    const val KEY_SIZE = "logo_size"
    /** Cukup tajam untuk video 1080p, dan hemat memori. */
    private const val MAX_SIDE = 720

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** false bila file bukan gambar; logo lama tetap dipakai. */
    fun save(context: Context, uri: Uri): Boolean = runCatching {
        val temp = File(context.cacheDir, FILE)
        (context.contentResolver.openInputStream(uri) ?: error("tidak bisa dibaca")).use { input ->
            temp.outputStream().use { input.copyTo(it) }
        }
        val ok = decode(temp) != null
        if (ok) temp.copyTo(file(context), overwrite = true)
        temp.delete()
        ok
    }.getOrDefault(false)

    fun remove(context: Context) {
        file(context).delete()
    }

    fun load(context: Context): Bitmap? = decode(file(context))

    fun box(context: Context, logo: Bitmap, width: Int, height: Int): AssetLayout.Box {
        val p = ProjectFiles.prefs(context)
        return AssetLayout.logo(width, height, logo.width, logo.height, p.getInt(KEY_CORNER, 0), p.getInt(KEY_SIZE, 1))
    }

    private fun decode(file: File): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/** Menempelkan logo ke video. Satu objek untuk satu klip. */
class LogoOverlay(private val context: Context, private val source: Bitmap) : BitmapOverlay() {

    private var bitmap: Bitmap = source
    private var position = OverlaySettings.Builder().build()

    override fun configure(videoSize: Size) {
        val box = Logo.box(context, source, videoSize.width, videoSize.height)
        bitmap = Bitmap.createScaledBitmap(source, box.width, box.height, true)
        // Sudut kiri atas logo ditaruh di titik (left, top) video.
        position = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(box.left * 2f / videoSize.width - 1f, 1f - box.top * 2f / videoSize.height)
            .setOverlayFrameAnchor(-1f, 1f)
            .build()
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position
}
