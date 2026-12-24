package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Context

/**
 * 1 Proyek dan 2 Tata letak berisi aturan baku pemilik kampanye. Setelah disetujui, langkahnya
 * ditandai terkunci dan hanya bisa dibuka lagi lewat peringatan. Disimpan per proyek.
 */
object StepLock {
    private const val KEY_PROJECT = "lock_project"
    private const val KEY_LAYOUT = "lock_layout"

    private fun key(step: Int) = when (step) {
        Nav.PROJECT -> KEY_PROJECT
        Nav.LAYOUT -> KEY_LAYOUT
        else -> null
    }

    fun locked(context: Context, step: Int): Boolean =
        // Editor video biasa tidak punya aturan baku.
        !ProjectType.editor(context) && key(step)?.let { ProjectFiles.prefs(context).getBoolean(it, false) } ?: false

    fun set(context: Context, step: Int, locked: Boolean) {
        key(step)?.let { ProjectFiles.prefs(context).edit().putBoolean(it, locked).apply() }
    }

    /** Jalankan [open] langsung bila tidak terkunci; bila terkunci, hanya setelah menjawab "Ya". */
    fun confirm(activity: Activity, step: Int, open: () -> Unit) {
        if (!locked(activity, step)) return open()
        val name = if (step == Nav.PROJECT) "1 Proyek" else "2 Tata letak"
        AlertDialog.Builder(activity)
            .setTitle("$name sudah dikunci")
            .setMessage(
                "Ini aturan baku kampanye yang sudah kamu setujui. Mengubahnya bisa membuat klip " +
                    "melanggar syarat pemilik kampanye.\n\nAda yang lupa atau perlu dibetulkan?",
            )
            .setPositiveButton("Ya") { _, _ -> open() }
            .setNegativeButton("Tidak", null)
            .show()
    }
}
