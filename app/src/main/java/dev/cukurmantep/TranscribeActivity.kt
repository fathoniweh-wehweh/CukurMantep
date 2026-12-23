package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.RenderedClip
import dev.cukurmantep.plan.TranscriptMerge

/** Langkah 4: transkrip per klip (opsional) dan periksa teks. */
class TranscribeActivity : Activity() {

    private lateinit var languageSpinner: Spinner
    private lateinit var glossaryInput: EditText
    private lateinit var clipList: ClipList
    private lateinit var emptyInfo: TextView
    private lateinit var transcribeButton: Button
    private lateinit var sendButton: Button
    private var clips: List<RenderedClip> = emptyList()
    private var selected = 0
    private lateinit var cancelButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var elapsed: TextView
    private lateinit var status: TextView
    private lateinit var reviewButton: Button
    private lateinit var aiButton: Button

    private lateinit var videoUri: Uri
    private var videoMs = 0L
    private var cuts: List<Cut> = emptyList()
    private var wasRunning = false
    private val ui = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            render()
            ui.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Transkrip dan subtitle"
        Nav.attach(this, Nav.TRANSCRIBE)
        // Dibaca dari simpanan, karena layar ini juga dibuka dari notifikasi.
        val prefs = ProjectFiles.prefs(this)
        val saved = prefs.getString(ProjectFiles.KEY_VIDEO, null) ?: return finish()
        videoUri = Uri.parse(saved)
        cuts = ClipStore.cuts(this)
        videoMs = Nav.duration(this, videoUri)
        if (cuts.isEmpty() || videoMs <= 0) return finish()

        val savedLanguage = prefs.getString(KEY_LANGUAGE, "id")
        languageSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@TranscribeActivity,
                android.R.layout.simple_spinner_dropdown_item,
                LANGUAGES.map { "Bahasa video: ${it.first}" },
            )
            setSelection(LANGUAGES.indexOfFirst { it.second == savedLanguage }.coerceAtLeast(0))
        }
        glossaryInput = EditText(this).apply {
            hint = "Glosarium: nama dan istilah khusus, pisahkan dengan koma (opsional)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
            setText(prefs.getString(KEY_GLOSSARY, ""))
        }
        clipList = ClipList(this) {
            selected = it
            showButtons()
        }
        emptyInfo = TextView(this)
        transcribeButton = button("Transkrip clip ini") { picked()?.let { start(Cut(it.startMs, it.endMs)) } }
        sendButton = button("Kirim ke siap render") { send() }
        cancelButton = button("Batalkan") { TranscribeState.cancelRequested = true }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        elapsed = TextView(this)
        status = TextView(this).apply { setTextIsSelectable(true) }
        reviewButton = button("Periksa teks clip ini") { review() }
        aiButton = button("Opsi bantuan pake AI (jika subtitle terlalu banyak yang salah)") { openWithPlan(PlannerActivity::class.java) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@TranscribeActivity, 12)
            setPadding(pad, pad, pad, pad)
            addView(Ui.card(
                this@TranscribeActivity, "Siap transkrip",
                clipList, emptyInfo, transcribeButton, reviewButton, sendButton,
                progress, elapsed, cancelButton, status,
            ))
            addView(Ui.card(this@TranscribeActivity, "Pengaturan", languageSpinner, glossaryInput, aiButton))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isFocusableInTouchMode = true
            addView(root)
        })
        showClips()
    }

    override fun onResume() {
        super.onResume()
        if (::clipList.isInitialized) {
            showClips()
            ui.post(tick)
        }
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        if (::glossaryInput.isInitialized) saveInputs()
        super.onPause()
    }

    private fun saveInputs() {
        ProjectFiles.prefs(this).edit()
            .putString(KEY_GLOSSARY, glossaryInput.text.toString())
            .putString(KEY_LANGUAGE, LANGUAGES[languageSpinner.selectedItemPosition].second)
            .apply()
    }

    private fun picked() = clips.getOrNull(selected)

    private fun showClips() {
        val session = RenderPlan.session(this, videoUri.toString())
        val all = ClipStore.available(this)
        cuts = all.map { Cut(it.startMs, it.endMs, it.title) }
        clips = all.filterNot { it.approved }
        selected = selected.coerceIn(0, maxOf(0, clips.size - 1))
        clipList.show(
            clips.map {
                val number = all.indexOf(it) + 1
                val text = if (RenderPlan.transcribed(session, Cut(it.startMs, it.endMs))) " \u2713 teks" else ""
                "Clip siap transkrip $number  ${CutList.time(it.startMs)}-${CutList.time(it.endMs)}$text"
            },
            selected,
        )
        emptyInfo.text = if (clips.isEmpty()) "Semua clip sudah dikirim ke 5 Render." else ""
        emptyInfo.visibility = if (clips.isEmpty()) View.VISIBLE else View.GONE
        showButtons()
    }

    private fun showButtons() {
        val clip = picked()
        val idle = !TranscribeState.running
        val done = clip != null &&
            RenderPlan.transcribed(RenderPlan.session(this, videoUri.toString()), Cut(clip.startMs, clip.endMs))
        val tooLong = clip != null && clip.endMs - clip.startMs > TranscriptMerge.MAX_CLIP_MS
        transcribeButton.text = when {
            tooLong -> "Lebih dari 3 menit, tidak bisa ditranskrip"
            done -> "Ulangi transkrip clip ini"
            else -> "Transkrip clip ini"
        }
        transcribeButton.isEnabled = clip != null && idle && !tooLong
        reviewButton.isEnabled = done && idle
        sendButton.isEnabled = clip != null && idle
        Ui.style(transcribeButton, main = !done)
        Ui.style(sendButton, main = done)
    }

    private fun review() {
        val clip = picked() ?: return
        saveInputs()
        RenderPlan.ensure(this, videoMs, LANGUAGES[languageSpinner.selectedItemPosition].second) {
            startActivity(
                Intent(this, SubtitleEditorActivity::class.java)
                    .putExtra(SubtitleEditorActivity.EXTRA_START, clip.startMs)
                    .putExtra(SubtitleEditorActivity.EXTRA_END, clip.endMs),
            )
        }
    }

    private fun send(confirmed: Boolean = false) {
        val clip = picked() ?: return
        val session = RenderPlan.session(this, videoUri.toString())
        if (!confirmed && !RenderPlan.transcribed(session, Cut(clip.startMs, clip.endMs))) {
            AlertDialog.Builder(this)
                .setMessage("Clip ini belum ditranskrip. Kirim tanpa subtitle?")
                .setPositiveButton("Kirim") { _, _ -> send(confirmed = true) }
                .setNegativeButton("Batal", null)
                .show()
            return
        }
        saveInputs()
        RenderPlan.ensure(this, videoMs, LANGUAGES[languageSpinner.selectedItemPosition].second) {
            ClipStore.setApproved(this, clip.file, true)
            showClips()
            toast("Masuk daftar siap render.")
        }
    }

    private fun render() {
        val running = TranscribeState.running
        if (running != wasRunning) {
            wasRunning = running
            showClips()
        }
        val visible = if (running) View.VISIBLE else View.GONE
        progress.visibility = visible
        elapsed.visibility = visible
        cancelButton.visibility = visible
        progress.isIndeterminate = TranscribeState.percent <= 0
        if (TranscribeState.percent > 0) progress.progress = TranscribeState.percent
        val seconds = (SystemClock.elapsedRealtime() - TranscribeState.startedAt) / 1000
        elapsed.text = "Sudah berjalan %d:%02d".format(seconds / 60, seconds % 60)
        status.text = TranscribeState.text
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
        for (v in listOf(languageSpinner, glossaryInput, aiButton)) v.isEnabled = !running
    }

    private fun start(cut: Cut) {
        if (TranscribeState.running) return
        // Satu pekerjaan berat saja dalam satu waktu (RAM 4 GB).
        if (ExportState.running) return toast("Tunggu render selesai dulu.")
        // Android 13+ butuh izin notifikasi agar progres terlihat saat aplikasi ditinggal.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIF)
        }
        saveInputs()
        val clip = ClipStore.available(this).firstOrNull { it.startMs == cut.startMs && it.endMs == cut.endMs }
            ?: return toast("File klip sudah tidak ada. Render ulang di 3 Potong.")
        TranscribeState.begin()
        val service = Intent(this, TranscribeService::class.java).apply {
            data = videoUri
            putExtra(TranscribeService.EXTRA_GLOSSARY, glossaryInput.text.toString())
            putExtra(TranscribeService.EXTRA_LANGUAGE, LANGUAGES[languageSpinner.selectedItemPosition].second)
            putExtra(TranscribeService.EXTRA_RANGES, CutList.format(listOf(cut)))
            putExtra(TranscribeService.EXTRA_CLIP_FILE, clip.file)
            putExtra(TranscribeService.EXTRA_OFFSET, clip.startMs)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startForegroundService(service)
        render()
    }

    private fun openWithPlan(target: Class<*>) {
        saveInputs()
        RenderPlan.ensure(this, videoMs, LANGUAGES[languageSpinner.selectedItemPosition].second) {
            startActivity(Intent(this, target))
        }
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        Ui.style(this, main = false)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val KEY_GLOSSARY = "glossary"
        const val KEY_LANGUAGE = "video_language"
        const val REQUEST_NOTIF = 1003

        /** Nama di layar dan kode Whisper. */
        val LANGUAGES = listOf("Indonesia" to "id", "Inggris" to "en", "Deteksi otomatis" to "auto")
    }
}
