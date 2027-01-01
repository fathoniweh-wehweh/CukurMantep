package dev.cukurmantep

import android.content.Context
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.Tracks

/**
 * Satu-satunya catatan klip video semua trek. Semua trek disimpan dengan
 * bentuk yang sama dan dibedakan hanya oleh nomornya.
 */
object TrackStore {
    const val KEY = "edit_tracks"

    fun raw(c: Context): String = ProjectFiles.prefs(c).getString(KEY, "").orEmpty()

    fun read(c: Context): List<Tracks.Track> = Tracks.parse(raw(c))

    fun write(c: Context, tracks: List<Tracks.Track>) =
        ProjectFiles.prefs(c).edit().putString(KEY, Tracks.format(tracks)).apply()

    /** Isi trek [id]; null = belum pernah disimpan. */
    fun parts(c: Context, id: Int): List<EditParts.Part>? = read(c).firstOrNull { it.id == id }?.parts

    fun setParts(c: Context, id: Int, parts: List<EditParts.Part>) = write(c, Tracks.put(read(c), id, parts))

    fun clear(c: Context, id: Int) = write(c, read(c).filter { it.id != id })
}
