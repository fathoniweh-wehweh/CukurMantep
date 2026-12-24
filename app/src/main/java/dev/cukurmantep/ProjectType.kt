package dev.cukurmantep

import android.content.Context

/** Jenis proyek yang sedang dibuka: kliping kampanye atau editor video biasa. */
object ProjectType {
    const val KEY_EDITOR = "project_editor"

    fun editor(context: Context): Boolean = ProjectFiles.prefs(context).getBoolean(KEY_EDITOR, false)
}
