package dev.cukurmantep

import android.content.Context
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.Tracks

/**
 * Satu-satunya catatan klip video semua trek. Video 1 adalah trek [Layers.VIDEO]; trek lain
 * disimpan dengan bentuk yang sama.
 */
object TrackStore {
    const val KEY = "edit_tracks"

    fun raw(c: Context): String = ProjectFiles.prefs(c).getString(KEY, "").orEmpty()

    fun read(c: Context): List<Tracks.Track> = Tracks.parse(raw(c))

    fun write(c: Context, tracks: List<Tracks.Track>) =
        ProjectFiles.prefs(c).edit().putString(KEY, Tracks.format(tracks)).apply()

    /** Isi Video 1; null = belum pernah disimpan. */
    fun main(c: Context): List<EditParts.Part>? = read(c).firstOrNull { it.id == Layers.VIDEO }?.parts

    fun setMain(c: Context, parts: List<EditParts.Part>) = write(c, Tracks.put(read(c), Layers.VIDEO, parts))

    fun clearMain(c: Context) = write(c, read(c).filter { it.id != Layers.VIDEO })
}
