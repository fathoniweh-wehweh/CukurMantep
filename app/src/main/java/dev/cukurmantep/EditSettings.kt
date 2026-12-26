package dev.cukurmantep

import android.content.Context
import android.net.Uri
import dev.cukurmantep.plan.EditCanvas
import dev.cukurmantep.plan.EditDeck
import dev.cukurmantep.plan.Framing

/** Kanvas dan ekspor editor, disimpan per proyek. */
object EditSettings {
    fun load(context: Context): EditCanvas.Choice {
        val prefs = ProjectFiles.prefs(context)
        // Proyek lama: ikuti pilihan bingkai yang sudah ada.
        val old = FrameSettings.mode(context)
        return EditCanvas.Choice(
            ratio = prefs.getInt("edit_ratio", if (old == Framing.ORIGINAL) 0 else 1),
            crop = prefs.getBoolean("edit_crop", old == Framing.CROP),
            position = prefs.getInt("edit_position", FrameSettings.position(context)),
            resolution = prefs.getInt("edit_resolution", 0),
            quality = prefs.getInt("edit_quality", 0),
            manualWidth = prefs.getInt("edit_manual_w", 4),
            manualHeight = prefs.getInt("edit_manual_h", 5),
        )
    }

    /** Semua video di garis waktu: video utama dulu, lalu tambahan. Nomornya tidak pernah bergeser. */
    fun sources(context: Context): List<Uri> {
        val prefs = ProjectFiles.prefs(context)
        val main = prefs.getString(ProjectFiles.KEY_VIDEO, null) ?: return emptyList()
        val more = prefs.getString("edit_sources", "").orEmpty().lines().filter { it.isNotBlank() }
        return (listOf(main) + more).map { Uri.parse(it) }
    }

    /** Daftarkan video tambahan; hasilnya nomor video itu di [sources]. */
    fun addSource(context: Context, uri: Uri): Int {
        val all = sources(context)
        val found = all.indexOf(uri)
        if (found >= 0) return found
        val more = (all.drop(1) + uri).joinToString("\n")
        ProjectFiles.prefs(context).edit().putString("edit_sources", more).apply()
        return all.size
    }

    fun clearSources(context: Context) {
        ProjectFiles.prefs(context).edit().remove("edit_sources").apply()
    }

    fun save(context: Context, choice: EditCanvas.Choice) {
        ProjectFiles.prefs(context).edit()
            .putInt("edit_ratio", choice.ratio)
            .putBoolean("edit_crop", choice.crop)
            .putInt("edit_position", choice.position)
            .putInt("edit_resolution", choice.resolution)
            .putInt("edit_quality", choice.quality)
            .putInt("edit_manual_w", choice.manualWidth)
            .putInt("edit_manual_h", choice.manualHeight)
            .apply()
    }

    /** Letak dek trek + garis waktu; bawaannya terkunci (posisi tetap seperti biasa). */
    fun deck(context: Context): EditDeck {
        val prefs = ProjectFiles.prefs(context)
        return EditDeck(
            free = prefs.getBoolean("deck_free", false),
            x = prefs.getFloat("deck_x", 0f),
            y = prefs.getFloat("deck_y", 0f),
            scale = prefs.getFloat("deck_scale", 1f).coerceIn(EditDeck.MIN_SCALE, EditDeck.MAX_SCALE),
            height = prefs.getInt("deck_height", 100).coerceIn(EditDeck.MIN_HEIGHT, EditDeck.MAX_HEIGHT),
        )
    }

    fun saveDeck(context: Context, deck: EditDeck) {
        ProjectFiles.prefs(context).edit()
            .putBoolean("deck_free", deck.free)
            .putFloat("deck_x", deck.x)
            .putFloat("deck_y", deck.y)
            .putFloat("deck_scale", deck.scale)
            .putInt("deck_height", deck.height)
            .apply()
    }
}
