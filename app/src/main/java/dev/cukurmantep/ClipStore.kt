package dev.cukurmantep

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.RenderedClip
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Catatan klip yang sudah dirender. Tidak ikut terhapus oleh "Proyek baru",
 * supaya area video yang sudah dipakai tetap ditandai.
 */
object ClipStore {
    private const val FILE = "klip_jadi.json"
    private val serializer = ListSerializer(RenderedClip.serializer())

    private fun all(context: Context): List<RenderedClip> = runCatching {
        Json.decodeFromString(serializer, File(context.filesDir, FILE).readText())
    }.getOrDefault(emptyList())

    private fun store(context: Context, clips: List<RenderedClip>) =
        PlannerInputStore.writeAtomic(File(context.filesDir, FILE), Json.encodeToString(serializer, clips))

    /** Nama dan ukuran file, supaya video yang sama tetap dikenali walau dipilih ulang. */
    fun videoKey(context: Context, uri: Uri): String = runCatching {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        context.contentResolver.query(uri, columns, null, null, null)?.use {
            if (it.moveToFirst()) "${it.getString(0)}|${it.getLong(1)}" else null
        }
    }.getOrNull() ?: uri.toString()

    /** Semua klip video yang sedang dipilih, termasuk yang filenya sudah dihapus. */
    fun forVideo(context: Context): List<RenderedClip> {
        val video = ProjectFiles.prefs(context).getString(ProjectFiles.KEY_VIDEO, null) ?: return emptyList()
        val key = videoKey(context, Uri.parse(video))
        return all(context).filter { it.video == key }.sortedBy { it.startMs }
    }

    /** Hanya klip yang filenya masih ada, jadi bisa ditranskrip dan dirender final. */
    fun available(context: Context): List<RenderedClip> = forVideo(context).filter { exists(context, it) }

    fun cuts(context: Context): List<Cut> = available(context).map { Cut(it.startMs, it.endMs, it.title) }

    private fun exists(context: Context, clip: RenderedClip) = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(clip.file), "r")!!.close()
    }.isSuccess

    /** Tambah [clip]; klip lama di [replaced] dibuang beserta filenya. */
    fun add(context: Context, clip: RenderedClip, replaced: Set<String>): Boolean {
        val kept = all(context).filterNot { it.file in replaced }
        if (!store(context, kept + clip)) return false
        for (file in replaced) runCatching { context.contentResolver.delete(Uri.parse(file), null, null) }
        return true
    }

    fun setApproved(context: Context, file: String, approved: Boolean) {
        store(context, all(context).map { if (it.file == file) it.copy(approved = approved) else it })
    }

    fun markDone(context: Context, file: String, done: String) {
        store(context, all(context).map { if (it.file == file) it.copy(done = done) else it })
    }
}
