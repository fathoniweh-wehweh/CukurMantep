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
    private var refresh: () -> Unit = {}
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
                    refresh()
                    changed()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
        })
        box.addView(label("Lama dan waktunya: geser atau tarik baloknya di garis waktu."))
        box.addView(label("Posisinya bisa juga digeser langsung di pratinjau."))
        val form = ui.form(
            ink = 0xFF222222.toInt(),
            style = { SubtitleStyle.load(activity, SubtitleStyle.HEADER).with(HeaderText.look(activity, id)) },
            keep = {
                HeaderText.setLook(activity, id, it.code())
                changed()
            },
            sample = {
                ui.headerSample(HeaderText.load(activity, id), HeaderText.preset(activity, id), HeaderText.look(activity, id))
            },
            preset = { HeaderText.preset(activity, id) },
            pickPreset = {
                HeaderText.setPreset(activity, id, it)
                ui.save(id, Fx.all(activity)[Fx.textKey(id)] ?: Fx.Pair2(), Headline.anim(it))
                changed()
            },
            place = { placeOf(id) },
            pickPlace = { place ->
                // Bebas = tetap di posisi sekarang dan digeser di pratinjau.
                HEIGHTS.getOrNull(place)?.let { HeaderText.setPosition(activity, id, 0.5f, it) }
                changed()
            },
            animation = {
                ui.textFx(Fx.all(activity)[Fx.textKey(id)] ?: Fx.Pair2(), HeaderText.anim(activity, id)) { fx, anim ->
                    ui.save(id, fx, anim)
                    changed()
                }
            },
        )
        refresh = form.refresh
        box.addView(form.view)
        box.addView(button("Hapus kutipan ini") {
            HeaderText.remove(activity, id)
            done()
        })
    }

    /** Tombol posisi yang cocok dengan letak kutipan sekarang; selain tiga tempat baku = Bebas. */
    private fun placeOf(id: Int): Int {
        val y = HeaderText.style(activity, id).y
        return HEIGHTS.indexOfFirst { kotlin.math.abs(it - y) < 0.01f }.takeIf { it >= 0 } ?: HEIGHTS.size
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
        HeaderText.setPosition(activity, id, 0.5f, HEIGHTS[0])
        chosen = id
        done()
    }

    private companion object {
        const val MAX = 3
        const val DEFAULT_MS = 3000L
        /** Tinggi untuk tombol Bawah, Tengah, Atas. */
        val HEIGHTS = listOf(0.68f, 0.5f, 0.2f)
    }
}
