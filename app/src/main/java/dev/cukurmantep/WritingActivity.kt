package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/** Naskah disimpan sebagai file teks di penyimpanan aplikasi. */
object Manuscripts {
    fun dir(c: Context) = File(c.filesDir, "naskah").apply { mkdirs() }

    fun list(c: Context): List<File> =
        dir(c).listFiles { f -> f.name.endsWith(".txt") }.orEmpty().sortedByDescending { it.lastModified() }

    fun prefs(c: Context) = c.getSharedPreferences("menulis", Context.MODE_PRIVATE)

    /** Judul yang diketik pengguna; naskah lama tanpa judul memakai baris pertamanya. */
    fun title(c: Context, f: File): String = prefs(c).getString("${f.name}.judul", null) ?: runCatching {
        f.useLines { lines -> lines.map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(60) }
    }.getOrNull() ?: "Tanpa judul"

    /** Ditulis ke file sementara dulu, supaya naskah lama utuh bila penulisan gagal. */
    fun write(f: File, text: String): Boolean = runCatching {
        val temp = File(f.path + ".tmp")
        temp.writeText(text)
        check(temp.renameTo(f))
    }.isSuccess
}

/** Daftar naskah: ketuk untuk membuka, tahan untuk menghapus. */
class WritingActivity : Activity() {

    override fun onResume() {
        super.onResume()
        title = "Menulis"
        window.statusBarColor = Color.parseColor("#4E342E")
        actionBar?.setBackgroundDrawable(ColorDrawable(Color.parseColor("#4E342E")))
        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val tiles = LinearLayout(this)
        listOf(
            card(R.drawable.wr_tambah, "Naskah baru") { askTitle() },
            card(R.drawable.wr_hapus, "Hapus naskah") { askDelete() },
            card(R.drawable.wr_buku, "Baca PDF / EPUB") { startActivity(Intent(this, ReaderActivity::class.java)) },
        ).forEach {
            tiles.addView(it, LinearLayout.LayoutParams(0, Ui.dp(this, 110), 1f).apply { setMargins(pad / 4, 0, pad / 4, 0) })
        }
        box.addView(tiles)
        box.addView(View(this).apply { setBackgroundColor(Color.parseColor("#8D6E63")) },
            LinearLayout.LayoutParams(-1, Ui.dp(this, 2)).apply { setMargins(0, pad, 0, pad) })
        val files = Manuscripts.list(this)
        if (files.isEmpty()) box.addView(TextView(this).apply { text = "Belum ada naskah." })
        for (file in files) {
            box.addView(TextView(this).apply {
                text = Manuscripts.title(this@WritingActivity, file)
                textSize = 18f
                setTextColor(Color.parseColor("#3E2723"))
                setPadding(pad, pad, pad, pad)
                setOnClickListener { open(file.name) }
            })
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F5ECD7"))
            fitsSystemWindows = true
            addView(box)
        })
    }

    private fun card(icon: Int, name: String, action: () -> Unit) = TextView(this).apply {
        text = name
        setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0)
        textSize = 17f
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor("#4A2A1C"))
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#FCEFD8"))
            cornerRadius = Ui.dp(context, 12).toFloat()
            setStroke(Ui.dp(context, 2), Color.parseColor("#4A2A1C"))
        }
        setOnClickListener { action() }
    }

    private fun askDelete() {
        val files = Manuscripts.list(this)
        if (files.isEmpty()) return
        val picked = BooleanArray(files.size)
        AlertDialog.Builder(this)
            .setTitle("Centang yang dihapus permanen")
            .setMultiChoiceItems(files.map { Manuscripts.title(this, it) }.toTypedArray(), picked) { _, i, on -> picked[i] = on }
            .setPositiveButton("Hapus") { _, _ ->
                files.filterIndexed { i, _ -> picked[i] }.forEach {
                    it.delete()
                    File(File(filesDir, "catatan"), it.name).delete()
                    Manuscripts.prefs(this).edit().remove("${it.name}.judul").apply()
                }
                recreate()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun askTitle() {
        val input = EditText(this).apply {
            hint = "Judul naskah"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Naskah baru")
            .setView(input)
            .setPositiveButton("Buat") { _, _ ->
                val name = "${System.currentTimeMillis()}.txt"
                val title = input.text.toString().trim().ifEmpty { "Tanpa judul" }
                if (Manuscripts.write(File(Manuscripts.dir(this), name), "")) {
                    Manuscripts.prefs(this).edit().putString("$name.judul", title).apply()
                    open(name)
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun open(name: String) =
        startActivity(Intent(this, PageActivity::class.java).putExtra(PageActivity.EXTRA_NAME, name))
}
