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

/**
 * Gambar yang ditempel ke video: logo dan ornamen. Disalin ke penyimpanan aplikasi
 * supaya tetap ada walau file asalnya dipindah.
 */
object Ornaments {
    private const val KEY = "ornaments"
    private const val DIR = "ornamen"
    /** Logo dari versi lama, yang hanya mengenal satu gambar. */
    const val LEGACY = "logo-lama"
    /** Dibatasi supaya muat di RAM 4 GB. */
    const val MAX = 4
    private const val MAX_SIDE = 1280

    data class Entry(val uri: String, val corner: Int, val size: Int, val x: Float = 0.5f, val y: Float = 0.5f)
    class Placed(val uri: String, val bitmap: Bitmap, var corner: Int, val size: Int, var x: Float, var y: Float)

    private fun file(context: Context, uri: String) =
        File(File(context.filesDir, DIR).apply { mkdirs() }, uri.hashCode().toString(16))

    fun list(context: Context): List<Entry> {
        migrate(context)
        return ProjectFiles.prefs(context).getString(KEY, "").orEmpty().lines().mapNotNull {
            val p = it.split('\t')
            if (p.size < 3) null else Entry(
                p[2], p[0].toIntOrNull() ?: 0, p[1].toIntOrNull() ?: 1,
                p.getOrNull(3)?.toFloatOrNull() ?: 0.5f, p.getOrNull(4)?.toFloatOrNull() ?: 0.5f,
            )
        }
    }

    private fun store(context: Context, entries: List<Entry>) {
        ProjectFiles.prefs(context).edit()
            .putString(KEY, entries.joinToString("\n") { "${it.corner}\t${it.size}\t${it.uri}\t${it.x}\t${it.y}" }).apply()
    }

    private fun migrate(context: Context) {
        val old = File(context.filesDir, "logo_proyek")
        if (!old.isFile || !old.renameTo(file(context, LEGACY))) return
        val p = ProjectFiles.prefs(context)
        val entry = "${p.getInt("logo_corner", 0)}\t${p.getInt("logo_size", 1)}\t$LEGACY"
        p.edit().putString(KEY, entry).apply()
    }

    /** false bila file bukan gambar yang bisa dibaca. */
    fun add(context: Context, uri: Uri): Boolean = runCatching {
        val target = file(context, uri.toString())
        (context.contentResolver.openInputStream(uri) ?: error("tidak bisa dibaca")).use { input ->
            target.outputStream().use { input.copyTo(it) }
        }
        if (decode(target) == null) {
            target.delete()
            return@runCatching false
        }
        store(context, list(context).filter { it.uri != uri.toString() } + Entry(uri.toString(), 0, 1))
        true
    }.getOrDefault(false)

    fun update(context: Context, uri: String, corner: Int, size: Int) {
        store(context, list(context).map { if (it.uri == uri) it.copy(corner = corner, size = size) else it })
    }

    /** Disimpan setelah gambar digeser dengan jari. */
    fun move(context: Context, uri: String, x: Float, y: Float) {
        store(context, list(context).map { if (it.uri == uri) it.copy(corner = AssetLayout.FREE, x = x, y = y) else it })
    }

    fun remove(context: Context, uri: String) {
        store(context, list(context).filter { it.uri != uri })
        file(context, uri).delete()
    }

    fun clear(context: Context) = list(context).forEach { remove(context, it.uri) }

    fun load(context: Context): List<Placed> = list(context).mapNotNull { e ->
        decode(file(context, e.uri))?.let { Placed(e.uri, it, e.corner, e.size, e.x, e.y) }
    }

    fun box(item: Placed, width: Int, height: Int): AssetLayout.Box =
        AssetLayout.logo(width, height, item.bitmap.width, item.bitmap.height, item.corner, item.size, item.x, item.y)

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

/** Menempelkan satu gambar ke video. Satu objek untuk satu klip. */
class OrnamentOverlay(private val item: Ornaments.Placed) : BitmapOverlay() {

    private var bitmap: Bitmap = item.bitmap
    private var position = OverlaySettings.Builder().build()

    override fun configure(videoSize: Size) {
        val box = Ornaments.box(item, videoSize.width, videoSize.height)
        bitmap = Bitmap.createScaledBitmap(item.bitmap, box.width, box.height, true)
        // Sudut kiri atas gambar ditaruh di titik (left, top) video.
        position = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(box.left * 2f / videoSize.width - 1f, 1f - box.top * 2f / videoSize.height)
            .setOverlayFrameAnchor(-1f, 1f)
            .build()
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = position
}
