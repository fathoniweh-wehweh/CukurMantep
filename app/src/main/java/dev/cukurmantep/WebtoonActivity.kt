package dev.cukurmantep

import android.app.Activity
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Membuat ikon dan kotaknya bernada coklat tua seperti foto lama. */
fun classic(view: View) {
    val tone = ColorMatrix().apply {
        setSaturation(0f)
        postConcat(ColorMatrix().apply { setScale(1.2f, 0.9f, 0.65f, 1f) })
    }
    view.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(tone) })
}

/** Pertanyaan persiapan Webtoon; jawabannya dipakai untuk membuat prompt gambar. */
object Webtoon {
    val QUESTIONS = listOf(
        "tema" to ("Tema dan genre" to "Contoh: misteri, sekolah, sejarah"),
        "tokoh" to ("Tokoh (satu baris satu tokoh)" to "Nama, umur, rambut, wajah, badan, pakaian, ciri khas"),
        "latar" to ("Latar tempat dan zaman" to "Contoh: desa di Jawa, tahun 1920"),
        "gaya" to ("Gaya gambar" to "Contoh: garis tegas, warna lembut"),
        "suasana" to ("Warna dan suasana" to "Contoh: coklat hangat, senja"),
        "tetap" to ("Yang harus selalu sama / dilarang" to "Contoh: bekas luka di pipi kiri"),
    )

    fun prompt(answers: (String) -> String, scene: String): String {
        val rules = QUESTIONS.mapNotNull { (id, question) ->
            answers(id).trim().takeIf { it.isNotEmpty() }?.let { "${question.first}:\n$it" }
        }.joinToString("\n\n")
        return "Buat gambar panel Webtoon format tegak. Jaga tokoh tetap sama di setiap panel.\n\n" +
            "$rules\n\nAdegan dari naskah:\n$scene"
    }
}

class WebtoonActivity : Activity() {
    private val fields = mutableMapOf<String, EditText>()
    private val key by lazy { intent.getStringExtra(PageActivity.EXTRA_NAME).orEmpty() }
    private val prefs by lazy { getSharedPreferences("webtoon", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Persiapan Webtoon"
        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        for ((id, question) in Webtoon.QUESTIONS) {
            box.addView(TextView(this).apply {
                text = question.first
                textSize = 16f
                setTextColor(Color.parseColor("#3E2723"))
            })
            val field = EditText(this).apply {
                hint = question.second
                setText(prefs.getString("$key.$id", ""))
            }
            fields[id] = field
            box.addView(field)
        }
        box.addView(Button(this).apply {
            text = "Simpan persiapan"
            setOnClickListener { finish() }
        })
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F5ECD7"))
            fitsSystemWindows = true
            addView(box)
        })
    }

    override fun onPause() {
        val edit = prefs.edit()
        fields.forEach { (id, field) -> edit.putString("$key.$id", field.text.toString()) }
        edit.apply()
        super.onPause()
    }
}
