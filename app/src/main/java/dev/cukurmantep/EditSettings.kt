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

    /** Semua video yang dipakai trek mana pun. Nomornya tidak pernah bergeser. */
    fun sources(context: Context): List<Uri> {
        val prefs = ProjectFiles.prefs(context)
        val saved = prefs.getString("edit_sources", "").orEmpty().lines().filter { it.isNotBlank() }
        val all = saved.ifEmpty { listOfNotNull(prefs.getString(ProjectFiles.KEY_VIDEO, null)) }
        return all.map { Uri.parse(it) }
    }

    /** Daftarkan video; hasilnya nomor video itu di [sources]. */
    fun addSource(context: Context, uri: Uri): Int {
        val all = sources(context)
        val found = all.indexOf(uri)
        // Selalu ditulis, supaya nomor 0 tidak ikut berubah saat video proyek diganti.
        val next = if (found >= 0) all else all + uri
        ProjectFiles.prefs(context).edit().putString("edit_sources", next.joinToString("\n")).apply()
        return if (found >= 0) found else all.size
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

    /** Mode jempol dek trek + garis waktu; bawaannya mati. */
    fun deck(context: Context): EditDeck {
        val prefs = ProjectFiles.prefs(context)
        return EditDeck(
            prefs.getBoolean("deck_free", false),
            prefs.getInt("deck_w", EditDeck.MEDIUM),
            prefs.getInt("deck_h", EditDeck.MEDIUM),
        )
    }

    fun saveDeck(context: Context, deck: EditDeck) {
        ProjectFiles.prefs(context).edit()
            .putBoolean("deck_free", deck.free)
            .putInt("deck_w", deck.width)
            .putInt("deck_h", deck.height)
            .apply()
    }
}
