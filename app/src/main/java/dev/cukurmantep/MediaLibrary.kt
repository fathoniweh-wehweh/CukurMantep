package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns

/** Pustaka aset editor per proyek: video, gambar, dan suara yang sudah diimpor. */
object MediaLibrary {
    const val VIDEO = "v"
    const val IMAGE = "i"
    /** Musik (diulang). */
    const val AUDIO = "a"
    /** Animasi GIF; di trek ikut lapisan gambar. */
    const val ANIM = "g"
    fun imageKind(context: Context, uri: Uri) =
        if (runCatching { context.contentResolver.getType(uri) }.getOrNull() == "image/gif") ANIM else IMAGE
    private const val KEY = "edit_library"
    private const val SIDE = 240

    data class Item(val kind: String, val uri: Uri)

    private fun stored(context: Context): List<Item> =
        ProjectFiles.prefs(context).getString(KEY, "").orEmpty().lines().mapNotNull {
            val f = it.split('\t')
            // "s" = sound dari versi sebelumnya.
            if (f.size == 2) Item(if (f[0] == "s") AUDIO else f[0], Uri.parse(f[1])) else null
        }

    private fun store(context: Context, items: List<Item>) {
        ProjectFiles.prefs(context).edit()
            .putString(KEY, items.joinToString("\n") { "${it.kind}\t${it.uri}" })
            .apply()
    }

    /** Yang dipakai di trek selalu ikut tampil, juga bila diimpor sebelum ada pustaka. */
    fun used(context: Context): Set<Item> = buildSet {
        EditSettings.sources(context).forEach { add(Item(VIDEO, it)) }
        Ornaments.list(context).filter { it.uri != Ornaments.LEGACY }.map { Uri.parse(Ornaments.source(it.uri)) }.forEach { add(Item(imageKind(context, it), it)) }
        VideoLayers.list(context).forEach { add(Item(VIDEO, it.uri)) }
        Layers.audio(context).forEach { add(Item(AUDIO, it.uri)) }
    }

    fun list(context: Context): List<Item> {
        val used = used(context)
        // Suara lama yang ternyata dipakai sebagai sound tidak ditampilkan dua kali.
        val kept = stored(context).filterNot { s -> used.any { it.uri == s.uri && it.kind != s.kind } }
        return (kept + used).distinct()
    }

    fun add(context: Context, item: Item) = store(context, (stored(context) + item).distinct())

    fun remove(context: Context, item: Item) = store(context, stored(context) - item)

    fun name(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "Tanpa nama"

    /** Gambar kecil untuk video dan gambar; null untuk suara atau bila tidak terbaca. Jangan di thread utama. */
    fun thumbnail(context: Context, item: Item): Bitmap? = runCatching {
        when (item.kind) {
            VIDEO -> {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, item.uri)
                    retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SIDE, SIDE)
                } finally {
                    retriever.release()
                }
            }
            IMAGE, ANIM -> {
                fun open() = context.contentResolver.openInputStream(item.uri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > SIDE) sample *= 2
                open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            }
            else -> null
        }
    }.getOrNull()
}
