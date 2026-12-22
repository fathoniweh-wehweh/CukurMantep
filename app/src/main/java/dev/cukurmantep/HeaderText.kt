package dev.cukurmantep

import android.content.Context

/** Teks wajib yang diisi pengguna, mis. "Nonton Full di YouTube ...". Kosong = tidak ditempel. */
object HeaderText {
    private const val PREFS = "cukurmantep"
    private const val KEY = "persistent_text"

    fun load(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()

    fun save(context: Context, text: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, text).apply()
    }
}
