package dev.cukurmantep

import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Panel fitur Potong sebagai modul: tampilannya saja. Layar yang memakainya mengisi [Host],
 * jadi jenis proyek lain bisa memasang panel yang sama.
 */
class CutPanel(
    private val context: Context,
    private val host: Host,
    private val label: (String) -> View,
    private val button: (String, () -> Unit) -> Button,
) {
    interface Host {
        fun cutAtPlayhead()
        fun cutEvery(seconds: Int)
        fun cutByList(text: String)
    }

    /** Isian dipertahankan selama panel digambar ulang. */
    private var seconds = "60"
    private var list = ""

    fun fill(box: LinearLayout) {
        box.addView(button("Potong di garis merah") { host.cutAtPlayhead() })

        box.addView(label("Auto cutting (rekaman tetap utuh, hanya dibelah)"))
        box.addView(label("Potong rata tiap (detik):"))
        val every = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setText(seconds)
        }
        box.addView(every)
        box.addView(button("Potong rata") {
            seconds = every.text.toString()
            host.cutEvery(seconds.toIntOrNull() ?: 0)
        })
        box.addView(label("Atau tempel daftar waktu, satu per baris:"))
        val times = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            hint = "00:00-01:00 | judul"
            setText(list)
        }
        box.addView(times)
        box.addView(button("Potong sesuai daftar") {
            list = times.text.toString()
            host.cutByList(list)
        })
    }
}
