package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import dev.cukurmantep.plan.ClipFlow
import dev.cukurmantep.plan.FlowPlan
import java.io.File

/** Alur klip milik proyek aktif, gambar awalnya, dan pilihan khusus tiap klip. */
object ClipFlowStore {
    private const val KEY = "flow_clip"
    private const val KEY_IMAGES = "flow_images"
    private const val KEY_PICKS = "flow_pick"
    private const val KEY_TEASERS = "flow_teaser"
    private const val DIR = "alur"
    private const val KEY_MARKS = "klip_marks"
    private const val KEY_TARGET = "klip_target"
    private const val KEY_UNIT = "klip_unit"
    private const val MAX_SIDE = 1920

    /** Penanda alur klip: hanya panduan di Tata letak, sama seperti Alur video di editor. */
    fun marks(c: Context): List<FlowPlan.Mark> =
        FlowPlan.decode(ProjectFiles.prefs(c).getString(KEY_MARKS, "").orEmpty())

    fun saveMarks(c: Context, marks: List<FlowPlan.Mark>) {
        ProjectFiles.prefs(c).edit().putString(KEY_MARKS, FlowPlan.encode(marks.sortedBy { it.start })).apply()
    }

    fun target(c: Context) = ProjectFiles.prefs(c).getLong(KEY_TARGET, 0L)

    fun saveTarget(c: Context, ms: Long) {
        ProjectFiles.prefs(c).edit().putLong(KEY_TARGET, ms).apply()
    }

    /** 0 = detik, 1 = menit, 2 = jam. */
    fun unit(c: Context) = ProjectFiles.prefs(c).getInt(KEY_UNIT, 0)

    fun saveUnit(c: Context, unit: Int) {
        ProjectFiles.prefs(c).edit().putInt(KEY_UNIT, unit).apply()
    }

    /** Kunci simpanan alur yang boleh diurungkan. */
    fun undoable(key: String) = key == KEY || key == KEY_IMAGES || key == KEY_MARKS || key == KEY_TARGET

    fun saved(c: Context) = ProjectFiles.prefs(c).contains(KEY)

    /** Alur yang dipakai saat render; proyek yang belum mengaturnya tidak berubah. */
    fun load(c: Context): ClipFlow =
        ProjectFiles.prefs(c).getString(KEY, null)?.let { ClipFlow.decode(it) } ?: ClipFlow.NONE

    fun save(c: Context, flow: ClipFlow) {
        ProjectFiles.prefs(c).edit().putString(KEY, flow.encode()).apply()
    }

    private fun file(c: Context, name: String) = File(File(c.filesDir, DIR).apply { mkdirs() }, name)

    fun images(c: Context): List<String> = ProjectFiles.prefs(c).getString(KEY_IMAGES, "").orEmpty()
        .lines().filter { it.isNotEmpty() && file(c, it).isFile }

    /** Disalin ke penyimpanan aplikasi supaya tidak hilang bila file aslinya dipindah. */
    fun addImage(c: Context, uri: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val picture = c.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val name = "gambar_${System.currentTimeMillis()}.jpg"
        file(c, name).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        ProjectFiles.prefs(c).edit().putString(KEY_IMAGES, (images(c) + name).joinToString("\n")).apply()
        name
    }.getOrNull()

    /** Filenya dibiarkan: proyek lain mungkin masih menunjuknya. */
    fun removeImage(c: Context, name: String) {
        ProjectFiles.prefs(c).edit().putString(KEY_IMAGES, (images(c) - name).joinToString("\n")).apply()
    }

    fun bitmap(c: Context, name: String): Bitmap? = BitmapFactory.decodeFile(file(c, name).path)

    /** Gambar awal memenuhi bingkai [width] x [height]; kelebihannya dipotong di tengah. */
    fun cover(c: Context, name: String, width: Int, height: Int): Bitmap? {
        val picture = bitmap(c, name) ?: return null
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val scale = maxOf(width.toFloat() / picture.width, height.toFloat() / picture.height)
        val w = (picture.width * scale).toInt()
        val h = (picture.height * scale).toInt()
        val left = (width - w) / 2
        val top = (height - h) / 2
        Canvas(out).drawBitmap(picture, null, Rect(left, top, left + w, top + h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** JPEG seukuran bingkai, untuk dipakai sebagai potongan video tersendiri. */
    fun coverFile(c: Context, name: String, width: Int, height: Int): File? {
        val picture = cover(c, name, width, height) ?: return null
        val target = File(c.cacheDir, "gambar_awal.jpg")
        target.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return target
    }

    private fun map(c: Context, key: String): Map<Long, String> =
        ProjectFiles.prefs(c).getString(key, "").orEmpty().lines().mapNotNull {
            val at = it.indexOf('\t')
            val start = if (at < 0) null else it.substring(0, at).toLongOrNull()
            if (start == null) null else start to it.substring(at + 1)
        }.toMap()

    private fun put(c: Context, key: String, start: Long, value: String) {
        val next = map(c, key) + (start to value)
        ProjectFiles.prefs(c).edit().putString(key, next.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()
    }

    /** Gambar awal klip yang mulai di [start]; bawaannya gambar pertama. null = tanpa gambar. */
    fun imageFor(c: Context, start: Long): String? {
        val all = images(c)
        val picked = map(c, KEY_PICKS)[start]
        if (picked == "") return null
        return picked?.takeIf { it in all } ?: all.firstOrNull()
    }

    fun pickImage(c: Context, start: Long, name: String) = put(c, KEY_PICKS, start, name)

    /** Awal cuplikan di dalam klip; null = belum dipilih. */
    fun teaser(c: Context, start: Long): Long? = map(c, KEY_TEASERS)[start]?.toLongOrNull()

    fun pickTeaser(c: Context, start: Long, offset: Long) = put(c, KEY_TEASERS, start, offset.toString())

    /** Tulisan hook atau penutup, besar, memakai font dan gaya teks wajib. */
    fun text(c: Context, words: String, width: Int, height: Int): Bitmap =
        SubtitleStyle.load(c, SubtitleStyle.HEADER).copy(size = SubtitleStyle.SIZES.lastIndex)
            .draw(c, words, (width * 0.86f).toInt().coerceAtLeast(1), minOf(width, height) * 0.052f)

    /** Titik atas tulisan: hook di atas tengah, penutup di bawah tengah. */
    fun textTop(kind: Int, height: Int, textHeight: Int) =
        ((if (kind == ClipFlow.HOOK) 0.34f else 0.64f) * height - textHeight / 2f).toInt()
            .coerceIn(0, maxOf(0, height - textHeight))
}
