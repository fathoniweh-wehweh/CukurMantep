package dev.cukurmantep

import android.content.Context
import dev.cukurmantep.plan.Span

/** Teks wajib yang diisi pengguna, mis. "Nonton Full di YouTube ...". Kosong = tidak ditempel. */
object HeaderText {
    private const val PREFS = "cukurmantep"
    private const val KEY = "persistent_text"
    private const val KEY_TIME = "persistent_text_time"

    fun load(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()

    /** Waktu tampil di garis waktu editor. Teks lama tanpa catatan waktu tampil sepanjang video. */
    fun span(context: Context): Span {
        val f = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TIME, "").orEmpty().split(',')
        return Span(f[0].toLongOrNull() ?: 0L, f.getOrNull(1)?.toLongOrNull() ?: Span.OPEN)
    }

    fun setSpan(context: Context, span: Span) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TIME, "${span.start},${span.end}").apply()
    }

    fun anim(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("persistent_text_anim", TextAnim.NONE)

    fun setAnim(context: Context, kind: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("persistent_text_anim", kind).apply()
    }

    fun save(context: Context, text: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, text).apply()
    }
}
