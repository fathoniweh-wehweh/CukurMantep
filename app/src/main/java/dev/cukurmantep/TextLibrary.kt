package dev.cukurmantep

import android.content.Context

/** Teks yang sudah dibuat dan disimpan; ditarik ke garis waktu kapan saja. */
object TextLibrary {
    private const val KEY = "text_library"
    private const val ITEM = '\u001E'
    private const val FIELD = '\u001D'

    data class Item(val text: String, val fx: Fx.Pair2 = Fx.Pair2(), val anim: Int = TextAnim.NONE)

    fun list(c: Context): List<Item> =
        ProjectFiles.prefs(c).getString(KEY, "").orEmpty().split(ITEM).mapNotNull {
            val f = it.split(FIELD)
            if (f.size != 4) null
            else Item(f[0], Fx.Pair2(f[1].toIntOrNull() ?: 0, f[2].toIntOrNull() ?: 0), f[3].toIntOrNull() ?: 0)
        }

    fun store(c: Context, items: List<Item>) {
        ProjectFiles.prefs(c).edit().putString(
            KEY,
            items.joinToString(ITEM.toString()) { "${it.text}$FIELD${it.fx.enter}$FIELD${it.fx.exit}$FIELD${it.anim}" },
        ).apply()
    }
}
