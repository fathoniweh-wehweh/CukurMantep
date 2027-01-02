package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Aturan tetap dan isi prompt gambar Webtoon. */
object Webtoon {
    const val NEGATIF = "teks atau huruf di gambar, watermark, jari berlebih, wajah cacat"

    fun prompt(answers: (String) -> String, scene: String): String {
        val out = StringBuilder("Buat gambar panel Webtoon format tegak. Jaga tokoh dan tempat tetap sama.\n")
        fun add(title: String, value: String) {
            if (value.isNotBlank()) out.append("\n$title:\n${value.trim()}\n")
        }
        add("Gaya gambar", answers("gaya"))
        add("Tema", answers("tema"))
        val list = runCatching { JSONArray(answers("aset")) }.getOrDefault(JSONArray())
        for (i in 0 until list.length()) {
            val item = list.getJSONObject(i)
            val place = listOf(item.optString("grup"), item.optString("nama")).filter { it.isNotEmpty() }
            add("${item.optString("jenis")} ${place.joinToString(" / ")}", item.optString("detail").ifBlank { "-" })
        }
        add("Adegan dari naskah", scene)
        out.append("\nDialog hanya petunjuk suasana: jangan ditulis di gambar, balon percakapan dikosongkan.\n")
        add("Hindari (negative prompt)", answers("negatif").ifBlank { NEGATIF })
        return out.toString()
    }
}

/** Persiapan Webtoon: bilah sisi seperti direktori aset, isinya di kanan. */
class WebtoonActivity : Activity() {
    private val key by lazy { intent.getStringExtra(PageActivity.EXTRA_NAME).orEmpty() }
    private val prefs by lazy { getSharedPreferences("webtoon", MODE_PRIVATE) }
    private lateinit var content: LinearLayout
    private var items = JSONArray()
    private var folder = "Gaya"
    private val fields = mutableMapOf<String, EditText>()
    private var photo = ""
    private var photoButton: Button? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Persiapan Webtoon"
        items = runCatching { JSONArray(prefs.getString("$key.aset", "[]")) }.getOrDefault(JSONArray())
        // Isian versi lama dipindahkan supaya tidak hilang.
        if (!prefs.contains("$key.aset")) {
            for ((old, kind) in listOf("tokoh" to "Tokoh", "latar" to "Tempat")) {
                val text = prefs.getString("$key.$old", "").orEmpty()
                if (text.isNotBlank()) items.put(JSONObject().put("jenis", kind).put("nama", "Catatan lama").put("detail", text))
            }
        }
        val pad = Ui.dp(this, 12)
        content = column().apply { setPadding(pad, pad, pad, pad) }
        val side = column(
            button("🗂 Gaya dan tema") { show("Gaya") },
            button("🗂 Tokoh") { show("Tokoh") },
            button("🗂 Tempat") { show("Tempat") },
            button("Simpan dan kembali") { finish() },
        )
        setContentView(LinearLayout(this).apply {
            setBackgroundColor(Color.parseColor("#FFFBF3"))
            fitsSystemWindows = true
            addView(side, LinearLayout.LayoutParams(Ui.dp(context, 150), -1))
            addView(ScrollView(context).apply { addView(content) }, LinearLayout.LayoutParams(0, -1, 1f))
        })
        show("Gaya")
    }

    private fun show(name: String) {
        store()
        folder = name
        fields.clear()
        content.removeAllViews()
        if (folder == "Gaya") {
            field("gaya", "Gaya gambar", "Contoh: kartun realistis", "")
            field("tema", "Tema", "Contoh: romantis, remaja", "")
            field("negatif", "Negative prompt", "Yang tidak boleh muncul", Webtoon.NEGATIF)
            return
        }
        content.addView(button("+ Tambah ${folder.lowercase()}") { edit(-1) })
        var group = ""
        (0 until items.length()).filter { items.getJSONObject(it).optString("jenis") == folder }
            .sortedBy { items.getJSONObject(it).optString("grup") }
            .forEach { i ->
                val item = items.getJSONObject(i)
                if (item.optString("grup") != group) {
                    group = item.optString("grup")
                    content.addView(label("🗂 $group"))
                }
                val mark = if (item.optString("foto").isEmpty()) "" else "  (ada foto)"
                content.addView(button("${item.optString("nama")}$mark") { edit(i) })
            }
    }

    private fun field(id: String, name: String, example: String, default: String) {
        content.addView(label(name))
        val input = EditText(this).apply {
            hint = example
            setText(prefs.getString("$key.$id", default))
        }
        fields[id] = input
        content.addView(input)
    }

    private fun edit(index: Int) {
        val item = if (index < 0) JSONObject() else items.getJSONObject(index)
        val place = folder == "Tempat"
        fun input(value: String, example: String) = EditText(this).apply {
            setText(value)
            hint = example
        }
        val group = input(item.optString("grup"), "Bagian dari, misal: Di dalam rumah")
        val name = input(item.optString("nama"), if (place) "Nama tempat, misal: Kamar tidur" else "Nama tokoh")
        val detail = input(
            item.optString("detail"),
            if (place) "Bentuk ruangan, benda, ciri khas" else "Umur, wajah, rambut, tubuh, pakaian, ciri khas",
        )
        photo = item.optString("foto")
        val preview = ImageView(this).apply {
            adjustViewBounds = true
            maxHeight = Ui.dp(context, 120)
            if (photo.isNotEmpty()) setImageURI(Uri.fromFile(File(photo)))
        }
        val pick = button(if (photo.isEmpty()) "Foto acuan (tidak wajib)" else "Ganti foto acuan") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            startActivityForResult(intent, 1)
        }
        photoButton = pick
        val box = if (place) column(group, name, detail, preview, pick) else column(name, detail, preview, pick)
        val dialog = AlertDialog.Builder(this)
            .setTitle(folder)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Simpan") { _, _ ->
                item.put("jenis", folder).put("grup", group.text.toString().trim())
                    .put("nama", name.text.toString().trim().ifEmpty { "Tanpa nama" })
                    .put("detail", detail.text.toString()).put("foto", photo)
                if (index < 0) items.put(item)
                show(folder)
            }
            .setNegativeButton("Batal", null)
        if (index >= 0) {
            dialog.setNeutralButton("Hapus") { _, _ ->
                items.remove(index)
                show(folder)
            }
        }
        dialog.show()
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        runCatching {
            val dir = File(filesDir, "acuan").apply { mkdirs() }
            val target = File(dir, "a${System.currentTimeMillis()}")
            contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
            photo = target.path
            photoButton?.text = "Foto sudah dipilih"
        }
    }

    private fun store() {
        val save = prefs.edit()
        fields.forEach { (id, input) -> save.putString("$key.$id", input.text.toString()) }
        if (items.length() > 0 || prefs.contains("$key.aset")) save.putString("$key.aset", items.toString())
        save.apply()
    }

    override fun onPause() {
        store()
        super.onPause()
    }

    private fun column(vararg views: android.view.View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 16f
        setTextColor(Color.parseColor("#4A2A1C"))
    }

    private fun button(name: String, action: () -> Unit) = Button(this).apply {
        text = name
        isAllCaps = false
        setTextColor(Color.parseColor("#4A2A1C"))
        setOnClickListener { action() }
    }
}
