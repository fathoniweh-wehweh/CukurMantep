package dev.cukurmantep

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.RenderedClip
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Catatan klip yang sudah dirender. Disimpan dalam satu file, tetapi setiap proyek
 * hanya melihat klipnya sendiri, dan catatannya ikut terhapus bersama proyeknya.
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

    private fun fileFolder(context: Context, file: String): String? = runCatching {
        val columns = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH)
        context.contentResolver.query(Uri.parse(file), columns, null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    /** Buang catatan klip proyek yang dihapus. [folder] null bila folder dipakai proyek lain. */
    fun removeProject(context: Context, id: String, folder: String?) {
        store(context, all(context).filterNot { clip ->
            if (folder == null) clip.project == id
            else clip.belongsTo(id, folder) { fileFolder(context, it) }
        })
    }

    /** Semua klip proyek aktif untuk video yang sedang dipilih, termasuk yang filenya sudah dihapus. */
    fun forVideo(context: Context): List<RenderedClip> {
        val video = ProjectFiles.prefs(context).getString(ProjectFiles.KEY_VIDEO, null) ?: return emptyList()
        val key = videoKey(context, Uri.parse(video))
        val id = ProjectLibrary.activeId(context)
        val folder = ProjectFiles.folder(context)
        return all(context)
            .filter { clip -> clip.video == key && clip.belongsTo(id, folder) { fileFolder(context, it) } }
            .sortedBy { it.startMs }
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
