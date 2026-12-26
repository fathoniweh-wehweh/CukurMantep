package dev.cukurmantep

import android.content.Context
import android.content.SharedPreferences
import android.provider.MediaStore
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.PrefsCodec
import dev.cukurmantep.plan.ProjectFolder
import java.io.File

/**
 * Banyak proyek tanpa mengubah layar lain: semua layar tetap bekerja di satu "meja kerja"
 * (prefs "cukurmantep", file rencana, folder ornamen). Saat ganti proyek, isi meja disimpan
 * ke filesDir/proyek/<id> lalu isi proyek tujuan dipasang.
 *
 * Catatan klip (klip_jadi.json) ada dalam satu file, dengan id proyek di setiap catatan.
 */
object ProjectLibrary {
    private const val DIR = "proyek"
    private const val STATE = "cukurmantep_home"
    private const val KEY_ACTIVE = "active"
    private const val KEY_LOADING = "loading"
    private const val PREFS_FILE = "prefs.json"
    private const val ORNAMENTS = "ornamen"
    private val PLAN_FILES = listOf(PlannerInputStore.INPUT_FILE, PlannerInputStore.PLAN_FILE)

    /** Pengaturan selera yang ikut dibawa ke proyek baru. */
    private val CARRIED = listOf("sub_", "head_", "cut_manual_mode", "ai_length", "ai_seconds", "deck_")

    class Item(
        val id: String, val name: String, val video: String?, val cuts: Int, val active: Boolean, val editor: Boolean,
    )

    private fun state(context: Context) = context.getSharedPreferences(STATE, Context.MODE_PRIVATE)
    private fun root(context: Context) = File(context.filesDir, DIR)
    private fun dir(context: Context, id: String) = File(root(context), id)

    fun activeId(context: Context): String = state(context).getString(KEY_ACTIVE, null).orEmpty()

    /** Panggil sebelum membaca daftar. */
    fun prepare(context: Context) {
        // Aplikasi mati di tengah pergantian proyek: ulangi sampai tuntas.
        state(context).getString(KEY_LOADING, null)?.let { load(context, it) }
        // Isian dari versi lama (sebelum ada daftar) menjadi proyek pertama.
        val old = ProjectFiles.prefs(context)
        val used = listOf(ProjectFiles.KEY_PROJECT, ProjectFiles.KEY_VIDEO, ProjectFiles.KEY_LINK,
            ProjectFiles.KEY_REQUIREMENT).any { !old.getString(it, "").isNullOrEmpty() }
        val empty = !state(context).contains(KEY_ACTIVE) && !state(context).contains(KEY_LOADING)
        if (empty && used) {
            val id = newId()
            state(context).edit().putString(KEY_ACTIVE, id).commit()
            save(context, id)
        }
    }

    /** Terbaru di atas. */
    fun list(context: Context): List<Item> {
        val active = state(context).getString(KEY_ACTIVE, null)
        val ids = root(context).list().orEmpty().sortedDescending()
        return ids.mapNotNull { id ->
            val values: Map<String, Any?> = if (id == active) {
                ProjectFiles.prefs(context).all
            } else {
                read(context, id) ?: return@mapNotNull null
            }
            Item(
                id,
                (values[ProjectFiles.KEY_PROJECT] as? String).orEmpty(),
                values[ProjectFiles.KEY_VIDEO] as? String,
                (values[RenderPlan.KEY_RANGES] as? String).orEmpty().lines().count { it.isNotBlank() },
                id == active,
                values[ProjectType.KEY_EDITOR] as? Boolean ?: false,
            )
        }
    }

    /** Dua proyek dengan nama folder sama akan saling menimpa file. */
    fun nameTaken(context: Context, name: String): Boolean {
        val wanted = ProjectFolder.name(name)
        return list(context).any { ProjectFolder.name(it.name).equals(wanted, ignoreCase = true) }
    }

    fun create(context: Context, name: String, editor: Boolean): Boolean {
        if (!saveActive(context)) return false
        val id = newId()
        val target = dir(context, id).apply { mkdirs() }
        val values: MutableMap<String, Any?> = ProjectFiles.prefs(context).all
            .filterKeys { key -> CARRIED.any { key.startsWith(it) } }.toMutableMap()
        values[ProjectFiles.KEY_PROJECT] = name
        values[ProjectType.KEY_EDITOR] = editor
        if (!PlannerInputStore.writeAtomic(File(target, PREFS_FILE), PrefsCodec.encode(values))) return false
        if (!load(context, id)) return false
        ProjectFiles.makeFolders(context)
        return true
    }

    fun open(context: Context, id: String): Boolean {
        if (state(context).getString(KEY_ACTIVE, null) == id) return true
        return saveActive(context) && load(context, id)
    }

    /** [withFiles]: hapus juga file buatan aplikasi di Download/CukurMantep/<nama>. */
    fun delete(context: Context, item: Item, withFiles: Boolean) {
        // Sebelum file dihapus: catatan lama dikenali dari folder filenya.
        val folder = if (folderShared(context, item)) null else ProjectFolder.path(item.name)
        ClipStore.removeProject(context, item.id, folder)
        if (withFiles) deleteFiles(context, item.name)
        if (item.active) {
            clearDesk(context)
            state(context).edit().remove(KEY_ACTIVE).commit()
        }
        dir(context, item.id).deleteRecursively()
    }

    /** true bila folder file proyek ini dipakai juga oleh proyek lain. */
    fun folderShared(context: Context, item: Item): Boolean = list(context).any {
        it.id != item.id && ProjectFolder.name(it.name).equals(ProjectFolder.name(item.name), ignoreCase = true)
    }

    private fun deleteFiles(context: Context, name: String) {
        val folder = ProjectFolder.path(name)
        val subs = listOf(ProjectFolder.SOURCE, ProjectFolder.ASSETS, ProjectFolder.RULES,
            ProjectFolder.READY, ProjectFolder.FINAL, ProjectFolder.EDIT_RESULT, "aset/musik", "aset/sound") + ProjectFolder.MEDIA
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        // Cocok persis per subfolder, supaya folder proyek lain tidak tersentuh.
        for (path in listOf("$folder/") + subs.map { "$folder/$it/" }) {
            runCatching {
                context.contentResolver.delete(collection, "${MediaStore.MediaColumns.RELATIVE_PATH}=?", arrayOf(path))
            }
        }
    }

    private fun newId() = System.currentTimeMillis().toString()

    private fun read(context: Context, id: String): Map<String, Any>? =
        runCatching { PrefsCodec.decode(File(dir(context, id), PREFS_FILE).readText()) }.getOrNull()

    private fun saveActive(context: Context): Boolean {
        val id = state(context).getString(KEY_ACTIVE, null) ?: return true
        return save(context, id)
    }

    private fun save(context: Context, id: String): Boolean = runCatching {
        val target = dir(context, id).apply { mkdirs() }
        for (name in PLAN_FILES) {
            val source = File(context.filesDir, name)
            val copy = File(target, name)
            if (source.isFile) source.copyTo(copy, overwrite = true) else copy.delete()
        }
        val ornaments = File(target, ORNAMENTS)
        ornaments.deleteRecursively()
        val desk = File(context.filesDir, ORNAMENTS)
        if (desk.isDirectory) desk.copyRecursively(ornaments)
        PlannerInputStore.writeAtomic(File(target, PREFS_FILE), PrefsCodec.encode(ProjectFiles.prefs(context).all))
    }.getOrDefault(false)

    private fun load(context: Context, id: String): Boolean {
        val values = read(context, id)
        if (values == null) {
            state(context).edit().remove(KEY_LOADING).commit()
            return false
        }
        // Meja sudah tersimpan; tandai dulu supaya isi setengah jadi tidak pernah disimpan balik.
        state(context).edit().remove(KEY_ACTIVE).putString(KEY_LOADING, id).commit()
        return runCatching {
            clearDesk(context)
            val source = dir(context, id)
            for (name in PLAN_FILES) {
                val file = File(source, name)
                if (file.isFile) file.copyTo(File(context.filesDir, name), overwrite = true)
            }
            val ornaments = File(source, ORNAMENTS)
            if (ornaments.isDirectory) ornaments.copyRecursively(File(context.filesDir, ORNAMENTS), overwrite = true)
            val editor = ProjectFiles.prefs(context).edit()
            for ((key, value) in values) put(editor, key, value)
            check(editor.commit())
            state(context).edit().putString(KEY_ACTIVE, id).remove(KEY_LOADING).commit()
        }.getOrDefault(false)
    }

    private fun clearDesk(context: Context) {
        ProjectFiles.prefs(context).edit().clear().commit()
        for (name in PLAN_FILES) File(context.filesDir, name).delete()
        File(context.filesDir, ORNAMENTS).deleteRecursively()
        TranscribeState.ready = false
        TranscribeState.text = ""
        ExportState.text = ""
    }

    private fun put(editor: SharedPreferences.Editor, key: String, value: Any) {
        when (value) {
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Set<*> -> editor.putStringSet(key, value.map { it.toString() }.toSet())
        }
    }
}
