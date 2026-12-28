package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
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

    /** Panel pengaturan teks yang sudah dibuat; dipakai untuk menyegarkan contoh dan tombol posisi. */
    class Form(val view: LinearLayout, val refresh: () -> Unit, val showPlace: () -> Unit)

    /**
     * Satu tampilan untuk semua teks: tombol posisi, pilihan dua kolom, lalu contoh.
     * [style] dan [preset] dibaca ulang tiap kali, jadi pemanggil cukup menyimpan pilihannya.
     * [preset] null = tanpa pilihan model; [place] null = tanpa tombol posisi.
     * [ink] warna tulisan pilihan, mengikuti terang-gelapnya layar.
     */
    fun form(
        ink: Int,
        style: () -> SubtitleStyle,
        keep: (SubtitleStyle) -> Unit,
        sample: () -> Bitmap,
        preset: (() -> Int)? = null,
        pickPreset: (Int) -> Unit = {},
        place: (() -> Int)? = null,
        pickPlace: (Int) -> Unit = {},
        animation: (() -> Unit)? = null,
    ): Form {
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun line(vararg views: View) = LinearLayout(activity).apply {
            for (v in views) addView(v, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val picture = ImageView(activity).apply {
            adjustViewBounds = true
            maxHeight = Ui.dp(activity, 120)
            setBackgroundColor(0xFF3A4B5C.toInt())
        }
        fun refresh() = picture.setImageBitmap(sample())

        val places = ArrayList<Button>()
        fun showPlace() {
            val now = place?.invoke() ?: return
            places.forEachIndexed { i, b ->
                mark(b, i == now)
                b.textSize = 12f
            }
        }
        if (place != null) {
            SubtitleStyle.POSITIONS.forEachIndexed { i, name ->
                places.add(button(name) {
                    if (!enabled()) return@button
                    pickPlace(i)
                    showPlace()
                })
            }
            showPlace()
            root.addView(line(*places.toTypedArray()))
        }

        fun choose(items: List<String>, selected: Int, pick: (Int) -> Unit) = Spinner(activity).apply {
            adapter = object : ArrayAdapter<String>(activity, android.R.layout.simple_spinner_dropdown_item, items) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    (super.getView(position, convertView, parent) as TextView).apply {
                        setTextColor(ink)
                        textSize = 13f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(Ui.dp(activity, 6), 0, 0, 0)
                    }
            }
            backgroundTintList = ColorStateList.valueOf(ink)
            setSelection(selected)
            minimumHeight = Ui.dp(activity, 40)
            var last = selected
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    // Pilihan yang sama tidak disimpan, supaya tidak tercatat sebagai perubahan.
                    if (position == last || !enabled()) return
                    last = position
                    pick(position)
                    refresh()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }

        val now = style()
        val colour = choose(SubtitleStyle.COLORS.map { "Warna: ${it.first}" }, now.color) { keep(style().copy(color = it)) }
        val effect = choose(SubtitleStyle.EFFECTS.map { "Gaya: $it" }, now.effect) { keep(style().copy(effect = it)) }
        // Headline punya warna dan efek bawaan, jadi dua pilihan itu disembunyikan.
        fun showColours(model: Int) {
            colour.visibility = if (model == 0) View.VISIBLE else View.GONE
            effect.visibility = colour.visibility
        }
        if (preset != null) {
            root.addView(line(choose(Headline.NAMES.map { "Model: $it" }, preset()) {
                pickPreset(it)
                showColours(it)
            }))
        }
        root.addView(line(choose(SubtitleStyle.FONTS.map { "Font: ${it.label}" }, now.font) { keep(style().copy(font = it)) }, colour))
        root.addView(line(effect, choose(SubtitleStyle.SIZES.map { "Ukuran: ${it.first}" }, now.size) { keep(style().copy(size = it)) }))
        showColours(preset?.invoke() ?: 0)
        root.addView(picture, LinearLayout.LayoutParams(-1, -2))
        refresh()
        if (animation != null) root.addView(button("Animasi") { if (enabled()) animation() })
        return Form(root, { refresh() }, { showPlace() })
    }

    /** Contoh teks atas, teks wajib, atau kutipan, digambar sama seperti hasil render. */
    fun headerSample(words: String, preset: Int, look: String): Bitmap = HeaderOverlay.render(
        activity, listOf(words.ifBlank { "Contoh teks" }.lineSequence().first().take(18)), 720, 1280, preset, look,
    )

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
