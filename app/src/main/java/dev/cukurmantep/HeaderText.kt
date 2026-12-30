package dev.cukurmantep

import android.content.Context
import dev.cukurmantep.plan.Placement
import dev.cukurmantep.plan.Span

/** Teks wajib yang diisi pengguna, mis. "Nonton Full di YouTube ...". Kosong = tidak ditempel. */
object HeaderText {
    private const val PREFS = "cukurmantep"
    private const val KEY = "persistent_text"
    private const val KEY_TIME = "persistent_text_time"
    private const val KEY_ANIM = "persistent_text_anim"
    private const val KEY_POS = "persistent_text_pos"
    private const val KEY_ZOOM = "persistent_text_zoom"
    private const val KEY_IDS = "persistent_text_ids"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Teks pertama (0) memakai kunci lama supaya proyek lama tetap terbaca. */
    private fun key(base: String, id: Int) = if (id == 0) base else "${base}_$id"

    /** Nomor semua teks; 0 selalu ada (boleh kosong). */
    fun ids(context: Context): List<Int> =
        listOf(0) + prefs(context).getString(KEY_IDS, "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }

    fun add(context: Context): Int {
        val old = ids(context)
        val id = old.max() + 1
        prefs(context).edit().putString(KEY_IDS, (old.drop(1) + id).joinToString(",")).apply()
        return id
    }

    fun remove(context: Context, id: Int) {
        if (id == 0) return save(context, "")
        prefs(context).edit()
            .putString(KEY_IDS, (ids(context).drop(1) - id).joinToString(","))
            .remove(key("persistent_text_look", id)).remove(key("persistent_text_row", id)).remove(key("persistent_text_preset", id)).remove(key(KEY, id)).remove(key(KEY_TIME, id)).remove(key(KEY_ANIM, id)).remove(key(KEY_POS, id))
            .remove(key(KEY_ZOOM, id))
            .apply()
    }

    /** Gaya headline teks ini; 0 = teks biasa. */
    fun preset(context: Context, id: Int): Int = prefs(context).getInt(key("persistent_text_preset", id), 0)

    fun setPreset(context: Context, id: Int, preset: Int) {
        prefs(context).edit().putInt(key("persistent_text_preset", id), preset).apply()
    }

    /** Pilihan font, warna, gaya, dan ukuran teks ini ([SubtitleStyle.code]); kosong = gaya bersama. */
    fun look(context: Context, id: Int): String = prefs(context).getString(key("persistent_text_look", id), "").orEmpty()

    fun setLook(context: Context, id: Int, look: String) {
        prefs(context).edit().putString(key("persistent_text_look", id), look).apply()
    }

    /** Trek tempat teks ini. */
    fun row(context: Context, id: Int): Int = prefs(context).getInt(key("persistent_text_row", id), Layers.TEXT)

    fun setRow(context: Context, id: Int, row: Int) {
        prefs(context).edit().putInt(key("persistent_text_row", id), row).apply()
    }

    fun load(context: Context, id: Int = 0): String = prefs(context).getString(key(KEY, id), "").orEmpty()

    /** Waktu tampil di garis waktu editor. Teks lama tanpa catatan waktu tampil sepanjang video. */
    fun span(context: Context, id: Int = 0): Span {
        val f = prefs(context).getString(key(KEY_TIME, id), "").orEmpty().split(',')
        return Span(f[0].toLongOrNull() ?: 0L, f.getOrNull(1)?.toLongOrNull() ?: Span.OPEN)
    }

    fun setSpan(context: Context, span: Span, id: Int = 0) {
        prefs(context).edit().putString(key(KEY_TIME, id), "${span.start},${span.end}").apply()
    }

    fun anim(context: Context, id: Int = 0): Int = prefs(context).getInt(key(KEY_ANIM, id), TextAnim.NONE)

    fun setAnim(context: Context, kind: Int, id: Int = 0) {
        prefs(context).edit().putInt(key(KEY_ANIM, id), kind).apply()
    }

    /** Gaya teks bersama, dengan posisi sendiri bila teks itu punya. */
    fun style(context: Context, id: Int = 0): SubtitleStyle {
        val base = SubtitleStyle.load(context, SubtitleStyle.HEADER).with(look(context, id))
        val f = prefs(context).getString(key(KEY_POS, id), "").orEmpty().split(',')
        val x = f[0].toFloatOrNull() ?: return base
        val y = f.getOrNull(1)?.toFloatOrNull() ?: return base
        return base.copy(position = Placement.FREE, x = x, y = y)
    }

    fun setPosition(context: Context, id: Int, x: Float, y: Float) {
        prefs(context).edit().putString(key(KEY_POS, id), "$x,$y").apply()
    }

    /** Perbesaran hasil cubitan dua jari, di atas ukuran pada gaya teks. */
    fun zoom(context: Context, id: Int = 0): Float = prefs(context).getFloat(key(KEY_ZOOM, id), 1f)

    fun setZoom(context: Context, id: Int, zoom: Float) {
        prefs(context).edit().putFloat(key(KEY_ZOOM, id), zoom).apply()
    }

    fun save(context: Context, text: String, id: Int = 0) {
        prefs(context).edit().putString(key(KEY, id), text).apply()
    }
}
