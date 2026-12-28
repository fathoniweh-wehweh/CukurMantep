package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Modul pengaturan teks: gaya headline, font/warna/efek/ukuran, dan animasi. Dipakai editor video dan
 * Bingkai; layar lain (mis. editor foto) cukup memberi cara membuat tombol dan menaruh tampilan.
 */
class TextStyleUi(
    private val activity: Activity,
    private val button: (String, () -> Unit) -> Button,
    /** Tandai tombol yang sedang terpilih. */
    private val mark: (Button, Boolean) -> Unit,
    private val add: (View) -> Unit,
    private val enabled: () -> Boolean = { true },
) {
    private fun label(value: String) = TextView(activity).apply {
        text = value
        textSize = 13f
    }

    fun presets(current: Int, pick: (Int) -> Unit) {
        Headline.NAMES.withIndex().chunked(2).forEach { pair ->
            val line = LinearLayout(activity)
            for ((i, name) in pair) {
                val b = button(name) { if (enabled()) pick(i) }
                mark(b, i == current)
                b.textSize = 11f
                line.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
            }
            add(line)
        }
    }

    /** Font, warna, gaya, dan ukuran, sama dengan pengaturan subtitle klip; disertai contoh. */
    fun look(current: String, preset: Int, words: () -> String, pick: (String) -> Unit) {
        val style = SubtitleStyle.load(activity, SubtitleStyle.HEADER).with(current)
        fun choose(title: String, names: List<String>, selected: Int, change: (Int) -> SubtitleStyle) {
            add(button("$title: ${names[selected]}") {
                if (!enabled()) return@button
                AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setSingleChoiceItems(names.toTypedArray(), selected) { dialog, i ->
                        dialog.dismiss()
                        pick(change(i).code())
                    }
                    .show()
            })
        }
        choose("Font", SubtitleStyle.FONTS.map { it.label }, style.font) { style.copy(font = it) }
        // Headline punya warna dan efek bawaan.
        if (preset == 0) {
            choose("Warna", SubtitleStyle.COLORS.map { it.first }, style.color) { style.copy(color = it) }
            choose("Efek", SubtitleStyle.EFFECTS, style.effect) { style.copy(effect = it) }
        }
        choose("Ukuran", SubtitleStyle.SIZES.map { it.first }, style.size) { style.copy(size = it) }
        val sample = words().ifBlank { "Contoh teks" }.lineSequence().first().take(18)
        add(ImageView(activity).apply {
            adjustViewBounds = true
            setBackgroundColor(0xFF3A4B5C.toInt())
            setImageBitmap(HeaderOverlay.render(activity, listOf(sample), 720, 1280, preset, current))
        })
    }

    /** Pilih animasi masuk dan keluar. */
    fun fx(current: Fx.Pair2, enterNames: List<String>, apply: (Fx.Pair2) -> Unit) {
        if (!enabled()) return
        var chosen = current
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            box.removeAllViews()
            for ((title, names) in listOf("Masuk" to enterNames, "Keluar" to Fx.NAMES)) {
                val enter = title == "Masuk"
                box.addView(label(title))
                names.forEachIndexed { i, name ->
                    val b = button(name) {
                        chosen = if (enter) chosen.copy(enter = i) else chosen.copy(exit = i)
                        fill()
                    }
                    mark(b, i == if (enter) chosen.enter else chosen.exit)
                    box.addView(b)
                }
            }
        }
        fill()
        AlertDialog.Builder(activity)
            .setTitle("Animasi")
            .setView(ScrollView(activity).apply { addView(box) })
            .setPositiveButton("Pakai") { _, _ -> apply(chosen) }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Teks punya dua animasi masuk tambahan: Mesin tik dan Putar 3D (nomor sesudah daftar Fx). */
    fun textFx(fx: Fx.Pair2, anim: Int, apply: (Fx.Pair2, Int) -> Unit) {
        val extra = Fx.NAMES.size - 1
        val now = if (anim != TextAnim.NONE) fx.copy(enter = anim + extra) else fx
        fx(now, Fx.NAMES + TextAnim.NAMES.drop(1)) { next ->
            if (next.enter > extra) apply(next.copy(enter = 0), next.enter - extra) else apply(next, TextAnim.NONE)
        }
    }

    fun save(id: Int, fx: Fx.Pair2, anim: Int) {
        Fx.set(activity, Fx.textKey(id), fx)
        HeaderText.setAnim(activity, anim, id)
    }
}
