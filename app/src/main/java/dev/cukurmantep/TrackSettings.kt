package dev.cukurmantep

import android.content.Context
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** "Jumlah trek": dipakai bersama oleh editor video dan proyek kliping. */
object TrackSettings {
    private const val MAX = 4
    /** Tiap trek video memakai satu pemutar, jadi batasnya lebih kecil untuk RAM 4 GB. */
    const val MAX_VIDEO = 3
    private val kinds = listOf(
        "Teks" to Layers.TEXT, "Gambar" to Layers.IMAGE, "Animasi" to Layers.ANIM,
        "Audio" to Layers.SOUND,
    )

    private fun extras(c: Context, kind: Int) = Layers.extras(c).filter { Layers.kind(it) == kind }

    private fun count(c: Context, kind: Int) = when (kind) {
        Layers.SOUND -> maxOf(1, Layers.rows(c).size)
        else -> 1 + extras(c, kind).size
    }

    /** Hanya trek tambahan yang masih kosong yang boleh dibuang, supaya isi tidak hilang. */
    private fun empty(c: Context, id: Int) = when (Layers.kind(id)) {
        Layers.VIDEO -> TrackStore.parts(c, id).isNullOrEmpty()
        Layers.SOUND -> Layers.audio(c).none { it.row == id }
        else -> Ornaments.list(c).none { Ornaments.track(c, it.uri) == id } &&
            HeaderText.ids(c).none { HeaderText.row(c, it) == id }
    }

    private fun change(c: Context, kind: Int, step: Int) {
        if (step > 0) {
            val now = count(c, kind)
            val max = if (kind == Layers.VIDEO) MAX_VIDEO else MAX
            if (now >= max) return toast(c, "Maksimal $max trek, supaya HP tetap lancar.")
            // Audio tanpa isi belum punya trek, jadi dibuat sampai jumlahnya bertambah.
            while (count(c, kind) <= now) Layers.addTrack(c, kind)
        } else {
            val spare = extras(c, kind).lastOrNull { empty(c, it) }
                ?: return toast(c, "Minimal 1. Trek yang berisi harus dikosongkan dulu.")
            Layers.removeTrack(c, spare)
            if (kind == Layers.VIDEO) TrackStore.clear(c, spare)
        }
    }

    /** [video] = tampilkan juga jumlah trek video; hanya editor yang memakainya. */
    fun panel(c: Context, video: Boolean = false, onChange: () -> Unit): LinearLayout {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        fun build() {
            box.removeAllViews()
            box.addView(TextView(c).apply { text = "Jumlah trek" })
            for ((name, kind) in if (video) listOf("Video" to Layers.VIDEO) + kinds else kinds) {
                val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
                fun stepper(sign: String, step: Int) = Button(c).apply {
                    text = sign
                    setOnClickListener {
                        change(c, kind, step)
                        build()
                        onChange()
                    }
                }
                row.addView(TextView(c).apply { text = "$name = ${count(c, kind)}" }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(stepper("−", -1))
                row.addView(stepper("+", 1))
                box.addView(row)
            }
        }
        build()
        return box
    }

    private fun toast(c: Context, message: String) = Toast.makeText(c, message, Toast.LENGTH_LONG).show()
}
