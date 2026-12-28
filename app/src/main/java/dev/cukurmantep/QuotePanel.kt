package dev.cukurmantep

import android.app.Activity
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.TemplateSpan

/** Panel Kutipan wajib di Bingkai: teks bergaya sendiri yang tampil pada sebagian klip saja. */
class QuotePanel(
    private val activity: Activity,
    private val box: LinearLayout,
    private val button: (String, () -> Unit) -> Button,
    /** Panjang klip contoh di garis waktu. */
    private val length: () -> Long,
    private val changed: () -> Unit,
) {
    private var chosen = -1
    private val ui = TextStyleUi(activity, button, { b, on ->
        Ui.style(b, main = on)
        b.textSize = 13f
    }, { box.addView(it) })

    private fun label(value: String) = TextView(activity).apply { text = value }

    fun fill() {
        box.removeAllViews()
        val ids = HeaderText.ids(activity).drop(1)
        if (chosen !in ids) chosen = ids.firstOrNull() ?: -1
        if (ids.size > 1) for (id in ids) {
            val name = HeaderText.load(activity, id).ifBlank { "(kosong)" }.take(24)
            val pick = button(name) {
                chosen = id
                fill()
            }
            Ui.style(pick, main = id == chosen)
            box.addView(pick)
        }
        if (ids.size < MAX) box.addView(button("+ Tambah kutipan wajib") { add() })
        val id = chosen
        if (id < 0) {
            box.addView(label("Kutipan tampil pada sebagian klip, dengan gaya sendiri."))
            return
        }
        box.addView(EditText(activity).apply {
            hint = "Isi kutipan wajib"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            filters = arrayOf(InputFilter.LengthFilter(HeaderLayout.MAX_PERSISTENT_CHARS))
            setText(HeaderText.load(activity, id))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    HeaderText.save(activity, s?.toString().orEmpty(), id)
                    changed()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
        })
        box.addView(label("Lama dan waktunya: geser atau tarik baloknya di garis waktu."))
        box.addView(label("Posisinya: geser langsung di pratinjau."))
        val preset = HeaderText.preset(activity, id)
        box.addView(label("Gaya kutipan:"))
        ui.presets(preset) {
            HeaderText.setPreset(activity, id, it)
            ui.save(id, Fx.all(activity)[Fx.textKey(id)] ?: Fx.Pair2(), Headline.anim(it))
            done()
        }
        ui.look(HeaderText.look(activity, id), preset, { HeaderText.load(activity, id) }) {
            HeaderText.setLook(activity, id, it)
            done()
        }
        box.addView(button("Animasi") {
            ui.textFx(Fx.all(activity)[Fx.textKey(id)] ?: Fx.Pair2(), HeaderText.anim(activity, id)) { fx, anim ->
                ui.save(id, fx, anim)
                done()
            }
        })
        box.addView(button("Hapus kutipan ini") {
            HeaderText.remove(activity, id)
            done()
        })
    }

    private fun done() {
        fill()
        changed()
    }

    private fun add() {
        val id = HeaderText.add(activity)
        HeaderText.save(activity, "", id)
        // Bawaan: gaya headline kutipan, 3 detik di awal klip, di bawah tengah.
        HeaderText.setPreset(activity, id, 1)
        ui.save(id, Fx.Pair2(), Headline.anim(1))
        HeaderText.setSpan(activity, TemplateSpan.of(0, DEFAULT_MS, length()), id)
        HeaderText.setPosition(activity, id, 0.5f, 0.68f)
        chosen = id
        done()
    }

    private companion object {
        const val MAX = 3
        const val DEFAULT_MS = 3000L
    }
}
