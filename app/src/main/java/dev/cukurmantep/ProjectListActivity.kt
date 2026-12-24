package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Daftar proyek satu jenis (kliping atau editor): buka, buat baru, hapus. */
class ProjectListActivity : Activity() {

    private var editor = false

    private lateinit var listBox: LinearLayout
    private lateinit var createButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editor = intent.getBooleanExtra(EXTRA_EDITOR, false)
        title = if (editor) "Editor video" else "Proyek kliping"
        ProjectLibrary.prepare(this)

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        createButton = Button(this).apply {
            text = "Buat proyek baru"
            setOnClickListener { askName() }
            Ui.style(this, main = true)
        }
        val pad = Ui.dp(this, 12)
        val scroll = ScrollView(this).apply { addView(listBox) }
        // Tombol utama menetap di bawah, mudah dijangkau jempol.
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(pad, pad, pad, pad)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(createButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad })
        })
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    private fun busy() = TranscribeState.running || ExportState.running

    private fun show() {
        listBox.removeAllViews()
        val items = ProjectLibrary.list(this).filter { it.editor == editor }
        if (items.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "Belum ada proyek.\nBuat satu untuk mulai memotong video."
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(context, 64), 0, 0)
            })
        }
        for (item in items) listBox.addView(row(item), LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = Ui.dp(this@ProjectListActivity, 8)
        })
    }

    private fun row(item: ProjectLibrary.Item): View {
        val video = item.video?.let { ProjectFiles.displayName(this, Uri.parse(it)) }
        val status = when {
            item.video == null -> "Belum ada video"
            video == null -> "Video tidak bisa dibuka, pilih ulang"
            item.editor -> "Siap diedit"
            item.cuts == 0 -> "Potongan belum disetujui"
            else -> "${item.cuts} potongan disetujui"
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = label(item.name)
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#00695C"))
            })
            if (video != null) addView(TextView(context).apply {
                text = video
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })
            addView(TextView(context).apply {
                text = if (item.active && busy()) "Sedang diproses" else status
                textSize = 13f
            })
        }
        val delete = Button(this).apply {
            text = "Hapus"
            setOnClickListener { confirmDelete(item) }
            Ui.style(this, main = false)
            textSize = 14f
        }
        return Ui.panel(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            addView(delete, LinearLayout.LayoutParams(-2, -2))
            setOnClickListener { openProject(item) }
        }
    }

    private fun label(name: String) = name.ifBlank { "Tanpa nama" }

    private fun openProject(item: ProjectLibrary.Item) {
        // Proses di latar menulis ke proyek aktif, jadi tidak boleh diganti di tengah jalan.
        if (busy() && !item.active) return toast("Tunggu transkripsi atau render selesai dulu.")
        if (!ProjectLibrary.open(this, item.id)) return toast("Proyek gagal dibuka. Cek ruang penyimpanan.")
        startActivity(Intent(this, screenFor(item.editor)))
    }

    private fun screenFor(editor: Boolean) =
        if (editor) EditorActivity::class.java else MainActivity::class.java

    private fun askName() {
        if (busy()) return toast("Tunggu transkripsi atau render selesai dulu.")
        val input = EditText(this).apply {
            hint = "Nama proyek"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val box = FrameLayout(this).apply {
            val side = Ui.dp(context, 20)
            setPadding(side, 0, side, 0)
            addView(input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Proyek baru")
            .setView(box)
            .setPositiveButton("Buat", null)
            .setNegativeButton("Batal", null)
            .show()
        // Dipasang setelah tampil supaya dialog tidak tertutup saat nama ditolak.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = input.text.toString().trim()
            when {
                name.isEmpty() -> input.error = "Isi nama proyek"
                ProjectLibrary.nameTaken(this, name) -> input.error = "Nama sudah dipakai"
                !ProjectLibrary.create(this, name, editor) -> toast("Gagal membuat proyek. Cek ruang penyimpanan.")
                else -> {
                    dialog.dismiss()
                    startActivity(Intent(this, screenFor(editor)))
                }
            }
        }
    }

    private fun confirmDelete(item: ProjectLibrary.Item) {
        if (busy()) return toast("Tunggu transkripsi atau render selesai dulu.")
        val shared = ProjectLibrary.folderShared(this, item)
        val builder = AlertDialog.Builder(this)
            .setTitle("Hapus \"${label(item.name)}\"?")
            .setMessage(
                if (shared) "Proyek dihapus dari daftar. File di HP tetap ada karena foldernya dipakai proyek lain."
                else "\"Dari daftar saja\" menyimpan klip di HP. \"Beserta file\" juga menghapus isi folder " +
                    "proyek, termasuk klip siap upload.",
            )
            .setPositiveButton("Dari daftar saja") { _, _ -> delete(item, withFiles = false) }
            .setNegativeButton("Batal", null)
        if (!shared) builder.setNeutralButton("Beserta file") { _, _ -> delete(item, withFiles = true) }
        builder.show()
    }

    private fun delete(item: ProjectLibrary.Item, withFiles: Boolean) {
        ProjectLibrary.delete(this, item, withFiles)
        show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_EDITOR = "editor"
    }
}
