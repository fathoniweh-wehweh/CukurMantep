package dev.cukurmantep

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import dev.cukurmantep.plan.ProjectFolder
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors

/**
 * Semua bahan satu proyek dikumpulkan di folder yang sama dengan hasil klip:
 * file syarat, logo, bahan lain, serta teks dan link dalam bentuk .txt.
 */
object ProjectFiles {
    const val PREFS = "cukurmantep"
    const val KEY_PROJECT = "project_name"
    const val KEY_REQUIREMENT = "campaign_requirement"
    const val KEY_REQUIREMENT_FILES = "campaign_files"
    const val KEY_LINK = "video_link"
    const val KEY_ASSETS = "project_assets"

    private val LINK = Regex("https?://\\S+")
    // Satu antrean, supaya dua penyalinan tidak membuat file kembar.
    private val queue = Executors.newSingleThreadExecutor()

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun folder(context: Context): String =
        ProjectFolder.path(prefs(context).getString(KEY_PROJECT, "").orEmpty())

    fun uris(context: Context, key: String): List<Uri> =
        prefs(context).getString(key, "").orEmpty().lines().filter { it.isNotEmpty() }.map { Uri.parse(it) }

    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    /** Samakan isi folder proyek dengan isian terbaru. [onFailed] dipanggil dari thread latar. */
    fun sync(context: Context, onFailed: (Int) -> Unit = {}) {
        val app = context.applicationContext
        val p = prefs(app)
        val folder = folder(app)
        val requirement = p.getString(KEY_REQUIREMENT, "").orEmpty().trim()
        val link = p.getString(KEY_LINK, "").orEmpty().trim()
        val mandatory = HeaderText.load(app).trim()
        val links = (listOf(link) + LINK.findAll(requirement).map { it.value }.toList())
            .filter { it.isNotEmpty() }.distinct().joinToString("\n")
        val files = (uris(app, KEY_REQUIREMENT_FILES) + uris(app, KEY_ASSETS)).distinct()
        queue.execute {
            var failed = 0
            for ((name, text) in listOf("syarat.txt" to requirement, "link.txt" to links, "teks_wajib.txt" to mandatory)) {
                val ok = runCatching {
                    if (text.isEmpty()) {
                        find(app, folder, name)?.let { app.contentResolver.delete(it.first, null, null) }
                    } else {
                        write(app, folder, name, "text/plain") { ByteArrayInputStream(text.toByteArray()) }
                    }
                }.isSuccess
                if (!ok) failed++
            }
            for (uri in files) {
                val ok = runCatching {
                    val name = displayName(app, uri) ?: error("tidak bisa dibuka")
                    val size = app.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
                    // Bahan besar yang sudah tersalin tidak disalin ulang.
                    if (size >= 0 && find(app, folder, name)?.second == size) return@runCatching
                    write(app, folder, name, app.contentResolver.getType(uri)) {
                        app.contentResolver.openInputStream(uri) ?: error("tidak bisa dibaca")
                    }
                }.isSuccess
                if (!ok) failed++
            }
            if (failed > 0) onFailed(failed)
        }
    }

    private val collection: Uri
        get() = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** File buatan aplikasi ini di folder proyek: alamat dan ukurannya. */
    private fun find(context: Context, folder: String, name: String): Pair<Uri, Long>? =
        context.contentResolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE),
            "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
            arrayOf("$folder/", name),
            null,
        )?.use {
            if (it.moveToFirst()) ContentUris.withAppendedId(collection, it.getLong(0)) to it.getLong(1) else null
        }

    private fun write(context: Context, folder: String, name: String, mime: String?, input: () -> java.io.InputStream) {
        val resolver = context.contentResolver
        input().use { source ->
            val target = find(context, folder, name)?.first ?: resolver.insert(
                collection,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    mime?.let { put(MediaStore.MediaColumns.MIME_TYPE, it) }
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                },
            ) ?: error("tidak bisa membuat berkas")
            (resolver.openOutputStream(target, "wt") ?: error("tidak bisa menulis")).use { source.copyTo(it) }
        }
    }
}
