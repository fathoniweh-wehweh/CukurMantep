package dev.cukurmantep

import android.content.Context
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.Span
import dev.cukurmantep.plan.TemplateSpan

/**
 * Teks wajib kliping: boleh lebih dari satu, masing-masing punya waktu tampil. Patokannya panjang
 * tiap klip, jadi "paruh akhir" tetap benar untuk klip pendek maupun panjang.
 */
object TextTiming {
    private const val MAX_TEXTS = 3
    /** Waktu diatur dengan menggeser balok teks di garis waktu. null = tampil terus. */
    fun window(c: Context, id: Int, length: Long): TimeWindow? {
        if (length <= 0) return null
        // Klip yang terlalu pendek: rentang kosong, teksnya tidak tampil.
        val range = TemplateSpan.resolve(HeaderText.span(c, id), length) ?: return TimeWindow(Span(length, length), 0, 100, length)
        if (range.first <= 0 && range.last >= length) return null
        return TimeWindow(Span(range.first, range.last), 0, 100, length)
    }

    /** Isian teks tambahan. [changed] menggambar ulang pratinjau. */
    fun fill(
        c: Context, box: LinearLayout, button: (String, () -> Unit) -> Button, changed: () -> Unit,
    ) {
        box.removeAllViews()
        for (id in HeaderText.ids(c).drop(1)) {
            box.addView(EditText(c).apply {
                hint = "Teks wajib tambahan"
                filters = arrayOf(InputFilter.LengthFilter(HeaderLayout.MAX_PERSISTENT_CHARS))
                setText(HeaderText.load(c, id))
                addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) {
                        HeaderText.save(c, s.toString(), id)
                        changed()
                    }
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                })
            })
            box.addView(button("Hapus teks ini") {
                HeaderText.remove(c, id)
                fill(c, box, button, changed)
                changed()
            })
        }
        if (HeaderText.ids(c).size < MAX_TEXTS) {
            box.addView(button("+ Tambah teks wajib") {
                val id = HeaderText.add(c)
                HeaderText.save(c, "", id)
                HeaderText.setSpan(c, Span(), id)
                // Ditaruh terpisah dari teks utama; bisa digeser di pratinjau.
                HeaderText.setPosition(c, id, 0.5f, 0.75f)
                fill(c, box, button, changed)
            })
        }
    }
}
