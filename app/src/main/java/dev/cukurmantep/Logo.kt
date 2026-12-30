package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.Paint
import android.graphics.Movie
import android.graphics.Canvas
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import dev.cukurmantep.plan.AssetLayout
import android.graphics.RectF
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.Span
import dev.cukurmantep.plan.SplitLayout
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
    /** Pemisah nomor salinan: satu file boleh tampil berkali-kali, kuncinya "uri", "uri\u001F2", dst. */
    private const val COPY = '\u001F'
    fun source(key: String) = key.substringBefore(COPY)
    /** Letak "petak layar bagi": x, y, boxW, boxH adalah bagian dari layar. */
    const val CELL = 7
    private const val MAX_SIDE = 1280

    data class Entry(
        val uri: String, val corner: Int, val size: Int, val x: Float = 0.5f, val y: Float = 0.5f,
        /** Waktu tampil di garis waktu editor. */
        val span: Span = Span(),
        val boxW: Float = 1f,
        val boxH: Float = 1f,
        val look: EditParts.Look = EditParts.Look(),
        /** Trek tambahan; -1 = trek bawaan sesuai jenis file. */
        val row: Int = -1,
        /** Perbesaran hasil cubitan dua jari. */
        val zoom: Float = 1f,
    )
    class Placed(
        val uri: String, val bitmap: Bitmap, var corner: Int, val size: Int, var x: Float, var y: Float,
        /** Terisi bila gambarnya GIF. */
        val movie: Movie? = null,
        val span: Span = Span(),
        /** Trek editor tempat gambar ini: Layers.IMAGE atau Layers.ANIM. */
        val track: Int = Layers.IMAGE,
        val boxW: Float = 1f,
        val boxH: Float = 1f,
        val look: EditParts.Look = EditParts.Look(),
        var zoom: Float = 1f,
    ) {
        private var frame: Bitmap? = null

        /** Gambar pada waktu [ms]; GIF diulang terus. */
        fun at(ms: Long): Bitmap {
            val m = movie ?: return bitmap
            val out = frame ?: Bitmap.createBitmap(m.width(), m.height(), Bitmap.Config.ARGB_8888).also { frame = it }
            out.eraseColor(0)
            m.setTime((ms % m.duration().coerceAtLeast(1)).toInt())
            m.draw(Canvas(out), 0f, 0f)
            return out
        }
    }

    private fun file(context: Context, uri: String) =
        File(File(context.filesDir, DIR).apply { mkdirs() }, source(uri).hashCode().toString(16))

    fun list(context: Context): List<Entry> {
        migrate(context)
        return ProjectFiles.prefs(context).getString(KEY, "").orEmpty().lines().mapNotNull {
            val p = it.split('\t')
            if (p.size < 3) null else Entry(
                p[2], p[0].toIntOrNull() ?: 0, p[1].toIntOrNull() ?: 1,
                p.getOrNull(3)?.toFloatOrNull() ?: 0.5f, p.getOrNull(4)?.toFloatOrNull() ?: 0.5f,
                Span(p.getOrNull(5)?.toLongOrNull() ?: 0L, p.getOrNull(6)?.toLongOrNull() ?: Span.OPEN),
                p.getOrNull(7)?.toFloatOrNull() ?: 1f, p.getOrNull(8)?.toFloatOrNull() ?: 1f,
                readLook(p.getOrNull(9)), p.getOrNull(10)?.toIntOrNull() ?: -1,
                p.getOrNull(11)?.toFloatOrNull() ?: 1f,
            )
        }
    }

    private fun store(context: Context, entries: List<Entry>) {
        ProjectFiles.prefs(context).edit()
            .putString(KEY, entries.joinToString("\n") { "${it.corner}\t${it.size}\t${it.uri}\t${it.x}\t${it.y}\t${it.span.start}\t${it.span.end}\t${it.boxW}\t${it.boxH}\t${writeLook(it.look)}\t${it.row}\t${it.zoom}" }).apply()
    }

    private fun migrate(context: Context) {
        val old = File(context.filesDir, "logo_proyek")
        if (!old.isFile || !old.renameTo(file(context, LEGACY))) return
        val p = ProjectFiles.prefs(context)
        val entry = "${p.getInt("logo_corner", 0)}\t${p.getInt("logo_size", 1)}\t$LEGACY"
        p.edit().putString(KEY, entry).apply()
    }

    /** Kunci klip baru; null bila file bukan gambar yang bisa dibaca. */
    fun add(context: Context, uri: Uri): String? = runCatching {
        val name = uri.toString()
        val target = file(context, name)
        if (decode(target) == null) {
            (context.contentResolver.openInputStream(uri) ?: error("tidak bisa dibaca")).use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
            if (decode(target) == null) {
                target.delete()
                return@runCatching null
            }
        }
        val used = list(context).map { it.uri }.toSet()
        val key = if (name !in used) name else generateSequence(2) { it + 1 }.map { "$name$COPY$it" }.first { it !in used }
        store(context, list(context) + Entry(key, 0, 1))
        key
    }.getOrNull()

    fun update(context: Context, uri: String, corner: Int, size: Int) {
        store(context, list(context).map { if (it.uri == uri) it.copy(corner = corner, size = size, zoom = if (size == it.size) it.zoom else 1f) else it })
    }

    /** Disimpan setelah gambar digeser dengan jari. */
    fun move(context: Context, uri: String, x: Float, y: Float) {
        store(context, list(context).map { if (it.uri == uri) it.copy(corner = AssetLayout.FREE, x = x, y = y) else it })
    }

    /** Disimpan setelah gambar dicubit; memilih ukuran lagi mengembalikannya ke 1. */
    fun setZoom(context: Context, uri: String, zoom: Float) {
        store(context, list(context).map { if (it.uri == uri) it.copy(zoom = zoom) else it })
    }

    fun setSpan(context: Context, uri: String, span: Span) {
        store(context, list(context).map { if (it.uri == uri) it.copy(span = span) else it })
    }

    /** Belah klip di posisi [at] menjadi dua klip dengan setelan yang sama; false bila di luar klip. */
    fun split(context: Context, uri: String, at: Long, total: Long): Boolean {
        val all = list(context)
        val e = all.firstOrNull { it.uri == uri } ?: return false
        val from = e.span.startIn(total)
        if (at - from < Span.MIN_MS || e.span.endIn(total) - at < Span.MIN_MS) return false
        val used = all.map { it.uri }.toSet()
        val name = source(uri)
        val key = generateSequence(2) { it + 1 }.map { "$name$COPY$it" }.first { it !in used }
        store(context, all.flatMap {
            if (it.uri != uri) listOf(it)
            else listOf(it.copy(span = Span(from, at)), it.copy(uri = key, span = Span(at, it.span.end)))
        })
        return true
    }

    fun setRow(context: Context, key: String, row: Int) {
        store(context, list(context).map { if (it.uri == key) it.copy(row = row) else it })
    }

    fun track(context: Context, uri: String): Int =
        list(context).firstOrNull { it.uri == uri }?.row?.takeIf { it >= 0 } ?: fileTrack(context, uri)

    /** GIF masuk trek animasi, sisanya trek gambar. */
    fun fileTrack(context: Context, uri: String): Int = runCatching {
        val head = ByteArray(3)
        file(context, uri).inputStream().use { it.read(head) }
        if (String(head) == "GIF") Layers.ANIM else Layers.IMAGE
    }.getOrDefault(Layers.IMAGE)

    /** File salinannya sengaja dibiarkan supaya Urungkan bisa memunculkannya lagi. */
    fun remove(context: Context, uri: String) {
        store(context, list(context).filter { it.uri != uri })
    }

    fun clear(context: Context) = store(context, emptyList())

    /** Buang file yang tidak dipakai lagi. Dipanggil saat editor dibuka, sebelum ada riwayat. */
    fun purge(context: Context) {
        val keep = list(context).map { file(context, it.uri).name }.toSet()
        File(context.filesDir, DIR).listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }

    fun load(context: Context, wanted: (Entry) -> Boolean = { true }): List<Placed> {
        // Salinan dari file yang sama berbagi satu bitmap supaya hemat RAM.
        val bitmaps = HashMap<String, Bitmap?>()
        return list(context).filter(wanted).mapNotNull { e ->
            val f = file(context, e.uri)
            bitmaps.getOrPut(source(e.uri)) { decode(f) }
                ?.let { Placed(e.uri, it, e.corner, e.size, e.x, e.y, movie(f), e.span, track(context, e.uri), e.boxW, e.boxH, e.look, e.zoom) }
        }
    }

    fun box(item: Placed, width: Int, height: Int): AssetLayout.Box {
        if (item.corner != CELL) {
            return AssetLayout.logo(width, height, item.bitmap.width, item.bitmap.height, item.corner, item.size, item.x, item.y, item.zoom)
        }
        val left = (item.x * width).toInt()
        val top = (item.y * height).toInt()
        val w = ((item.x + item.boxW) * width).toInt() - left
        val h = ((item.y + item.boxH) * height).toInt() - top
        return AssetLayout.Box(left, top, w.coerceAtLeast(1), h.coerceAtLeast(1))
    }

    private fun writeLook(l: EditParts.Look) = listOf(
        l.scaleX, l.scaleY, l.angle, l.moveX, l.moveY, l.cropLeft, l.cropTop, l.cropRight, l.cropBottom,
        l.rotation, if (l.flip) 1 else 0,
    ).joinToString(",")

    private fun readLook(raw: String?): EditParts.Look {
        val n = raw.orEmpty().split(',').mapNotNull { it.toIntOrNull() }
        if (n.size != 11) return EditParts.Look()
        return EditParts.Look(
            scaleX = n[0], scaleY = n[1], angle = n[2], moveX = n[3], moveY = n[4],
            cropLeft = n[5], cropTop = n[6], cropRight = n[7], cropBottom = n[8], rotation = n[9], flip = n[10] == 1,
        )
    }

    fun setLook(context: Context, key: String, look: EditParts.Look) {
        store(context, list(context).map { if (it.uri == key) it.copy(look = look) else it })
    }

    /** Layar bagi untuk klip gambar: urut sesuai [keys], tampil bersamaan selama klip pilihan pertama. */
    fun arrange(context: Context, keys: List<String>, layout: Int) {
        val entries = list(context)
        val span = entries.firstOrNull { it.uri == keys.firstOrNull() }?.span ?: return
        val boxes = SplitLayout.boxes(keys.size, layout)
        store(context, entries.map { e ->
            val box = boxes.getOrNull(keys.indexOf(e.uri)) ?: return@map e
            e.copy(corner = CELL, x = box.x, y = box.y, boxW = box.w, boxH = box.h, span = span, look = EditParts.Look())
        })
    }

    /** GIF sampai 8 MB yang dianimasikan; yang lebih besar tampil diam supaya RAM aman. */
    private fun movie(file: File): Movie? = runCatching {
        if (file.length() > 8L * 1024 * 1024) return@runCatching null
        val data = file.readBytes()
        if (String(data, 0, 3) != "GIF") return@runCatching null
        Movie.decodeByteArray(data, 0, data.size)?.takeIf { it.duration() > 0 && it.width() > 0 }
    }.getOrNull()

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
class OrnamentOverlay(
    private val item: Ornaments.Placed,
    /** Terisi di ekspor editor; null = tampil terus (alur kliping). */
    private val window: TimeWindow? = null, private val fx: Fx.Pair2? = null, private val shown: Long = 0,
) : BitmapOverlay() {
    private val empty by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }

    private var bitmap: Bitmap = item.bitmap
    private var position = OverlaySettings.Builder().build()

    private lateinit var area: dev.cukurmantep.plan.AssetLayout.Box
    private lateinit var frame: Size

    override fun configure(videoSize: Size) {
        val box = Ornaments.box(item, videoSize.width, videoSize.height)
        area = box
        frame = videoSize
        bitmap = when {
            item.corner == Ornaments.CELL || item.movie != null ->
                Bitmap.createBitmap(box.width, box.height, Bitmap.Config.ARGB_8888)
            else -> Bitmap.createScaledBitmap(item.bitmap, box.width, box.height, true)
        }
        if (item.movie == null && item.corner == Ornaments.CELL) paintInto(item.bitmap)
        // Sudut kiri atas gambar ditaruh di titik (left, top) video.
        position = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(box.left * 2f / videoSize.width - 1f, 1f - box.top * 2f / videoSize.height)
            .setOverlayFrameAnchor(-1f, 1f)
            .build()
    }

    private fun paintInto(picture: Bitmap) {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (item.corner == Ornaments.CELL) {
            bitmap.eraseColor(0xFF000000.toInt())
            drawInCell(canvas, picture, RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()), item.look, paint)
        } else {
            bitmap.eraseColor(0)
            canvas.drawBitmap(picture, null, Rect(0, 0, bitmap.width, bitmap.height), paint)
        }
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        var ms = presentationTimeUs / 1000
        if (window != null) {
            ms = window.since(presentationTimeUs) ?: return empty
        }
        if (item.movie != null) paintInto(item.at(ms))
        return bitmap
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        if (fx == null || fx.none) return position
        val since = window?.since(presentationTimeUs) ?: return position
        return Fx.settings(area.left, area.top, area.width, area.height, frame.width, frame.height, Fx.state(fx, since, shown))
    }
}
