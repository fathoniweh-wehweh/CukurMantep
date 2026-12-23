package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.DecodeResult
import dev.cukurmantep.plan.Plan
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SubtitleText
import java.io.File

/** Halaman cek subtitle sebelum dipotong: editor teks biasa dengan ukuran huruf yang bisa diatur. */
class SubtitleEditorActivity : Activity() {

    private lateinit var editor: EditText
    private lateinit var plan: Plan
    private lateinit var whole: Plan
    private var durationMs = 0L
    private var original = ""
    private var fontSize = DEFAULT_SIZE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Edit subtitle"
        Nav.attach(this, Nav.TRANSCRIBE, subPage = true) { _, go -> discardThen(go) }

        val session = PlannerInputStore.loadInput(File(filesDir, PlannerInputStore.INPUT_FILE))
        val file = File(filesDir, PlannerInputStore.PLAN_FILE)
        val stored = if (file.isFile) (PlanJson.decode(file.readText()) as? DecodeResult.Ok)?.plan else null
        if (session == null || stored == null) {
            toast("Belum ada rencana untuk diedit.")
            finish()
            return
        }
        whole = stored
        val start = intent.getLongExtra(EXTRA_START, 0L)
        val end = intent.getLongExtra(EXTRA_END, Long.MAX_VALUE)
        // Hanya klip yang dipilih; klip lain tidak ikut berubah.
        plan = stored.copy(clips = stored.clips.filter { it.startMs >= start && it.endMs <= end })
        if (plan.clips.isEmpty()) {
            toast("Klip ini belum ada di rencana.")
            finish()
            return
        }
        durationMs = session.videoDurationMs
        original = SubtitleText.toText(plan)
        fontSize = prefs().getFloat(KEY_SIZE, DEFAULT_SIZE)

        editor = EditText(this).apply {
            // Id tetap supaya isi yang belum disimpan dipulihkan bila layar dibuat ulang.
            id = android.R.id.edit
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            textSize = fontSize
            setText(original)
        }
        val wide = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val tools = LinearLayout(this).apply {
            addView(button("A-") { resize(-2f) }, wide)
            addView(button("A+") { resize(2f) }, LinearLayout.LayoutParams(wide))
            addView(button("Ganti kata") { askReplace() }, LinearLayout.LayoutParams(wide))
        }
        editor.background = null
        val panel = Ui.panel(this)
        panel.addView(TextView(this).apply {
            text = "Ubah teks setelah tanda |. Waktu di dalam [ ] boleh diubah, contoh [0:22-0:33]. " +
                "Kosongkan teks untuk membuang subtitle. Baris K| adalah teks konteks di atas video."
        })
        panel.addView(editor, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@SubtitleEditorActivity, 12)
            setPadding(pad, pad, pad, pad)
            addView(tools)
            addView(panel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(button("Simpan") { save() }.also { Ui.style(it, main = true) })
        }
        // Bungkus terpisah: fitsSystemWindows menimpa padding view yang memakainya.
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
    }

    private fun save() {
        // Jangan mengganti Plan di tengah pemotongan.
        if (ExportState.running) return toast("Tunggu pemotongan video selesai dulu.")
        when (val r = SubtitleText.apply(plan, editor.text.toString(), durationMs)) {
            is SubtitleText.Result.Error -> AlertDialog.Builder(this)
                .setTitle("Belum bisa disimpan")
                .setMessage(r.errors.take(8).joinToString("\n") { "- $it" })
                .setPositiveButton("Perbaiki", null)
                .show()
            is SubtitleText.Result.Ok -> {
                val ok = PlannerInputStore.writeAtomic(
                    File(filesDir, PlannerInputStore.PLAN_FILE),
                    PlanJson.encode(
                        whole.copy(
                            clips = (whole.clips.filterNot { c -> plan.clips.any { it.id == c.id } } + r.plan.clips)
                                .sortedBy { it.startMs },
                        ),
                    ),
                )
                if (!ok) return toast("Gagal menyimpan. Cek ruang penyimpanan.")
                toast("Tersimpan. Kalau sudah yakin, kirim ke siap render.")
                finish()
            }
        }
    }

    private fun resize(delta: Float) {
        fontSize = (fontSize + delta).coerceIn(MIN_SIZE, MAX_SIZE)
        editor.textSize = fontSize
        prefs().edit().putFloat(KEY_SIZE, fontSize).apply()
    }

    /** Untuk nama atau istilah yang salah di banyak baris sekaligus. */
    private fun askReplace() {
        val find = EditText(this).apply { hint = "Kata yang salah" }
        val replacement = EditText(this).apply { hint = "Ganti dengan" }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
            addView(find)
            addView(replacement)
        }
        AlertDialog.Builder(this)
            .setTitle("Ganti semua")
            .setView(box)
            .setPositiveButton("Ganti") { _, _ ->
                val (text, count) = SubtitleText.replaceAll(
                    editor.text.toString(), find.text.toString(), replacement.text.toString(),
                )
                if (count > 0) editor.setText(text)
                toast("$count kata diganti.")
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onBackPressed() = discardThen { finish() }

    private fun discardThen(go: () -> Unit) {
        if (!::editor.isInitialized || editor.text.toString() == original) return go()
        AlertDialog.Builder(this)
            .setMessage("Perubahan belum disimpan. Buang?")
            .setPositiveButton("Buang") { _, _ -> go() }
            .setNegativeButton("Lanjut edit", null)
            .show()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
        Ui.style(this, main = false)
    }

    private fun prefs() = getSharedPreferences("cukurmantep", MODE_PRIVATE)

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_START = "clip_start"
        const val EXTRA_END = "clip_end"
        private const val KEY_SIZE = "editor_text_size"
        private const val DEFAULT_SIZE = 18f
        private const val MIN_SIZE = 14f
        private const val MAX_SIZE = 34f
    }
}
