package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/** Naskah disimpan sebagai file teks di penyimpanan aplikasi. */
object Manuscripts {
    fun dir(c: Context) = File(c.filesDir, "naskah").apply { mkdirs() }

    fun list(c: Context): List<File> =
        dir(c).listFiles { f -> f.name.endsWith(".txt") }.orEmpty().sortedByDescending { it.lastModified() }

    fun title(f: File): String = runCatching {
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
        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        box.addView(button("+ Naskah baru", true) { open("${System.currentTimeMillis()}.txt") })
        val files = Manuscripts.list(this)
        if (files.isEmpty()) box.addView(TextView(this).apply { text = "Belum ada naskah." })
        for (file in files) {
            box.addView(button(Manuscripts.title(file), false) { open(file.name) }.apply {
                setOnLongClickListener {
                    AlertDialog.Builder(this@WritingActivity)
                        .setTitle("Hapus naskah ini?")
                        .setMessage(Manuscripts.title(file))
                        .setPositiveButton("Hapus") { _, _ ->
                            file.delete()
                            recreate()
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                    true
                }
            })
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(box)
        })
    }

    private fun button(name: String, main: Boolean, action: () -> Unit) = Button(this).apply {
        text = name
        Ui.style(this, main)
        setOnClickListener { action() }
    }

    private fun open(name: String) =
        startActivity(Intent(this, PageActivity::class.java).putExtra(PageActivity.EXTRA_NAME, name))
}
