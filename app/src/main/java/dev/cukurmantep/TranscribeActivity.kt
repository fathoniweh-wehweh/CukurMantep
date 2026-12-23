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
import dev.cukurmantep.plan.TranscriptMerge

/** Langkah 4: transkrip per klip (opsional) dan periksa teks. */
class TranscribeActivity : Activity() {

    private lateinit var languageSpinner: Spinner
    private lateinit var glossaryInput: EditText
    private lateinit var clipList: LinearLayout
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
        clipList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        cancelButton = button("Batalkan") { TranscribeState.cancelRequested = true }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        elapsed = TextView(this)
        status = TextView(this).apply { setTextIsSelectable(true) }
        reviewButton = button("Periksa teks subtitle") { openWithPlan(SubtitleEditorActivity::class.java) }
        aiButton = button("Rapikan dengan AI (opsional)") { openWithPlan(PlannerActivity::class.java) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@TranscribeActivity, 12)
            setPadding(pad, pad, pad, pad)
            addView(Ui.card(
                this@TranscribeActivity, "Subtitle (opsional), satu klip setiap kali",
                languageSpinner, glossaryInput, clipList, progress, elapsed, cancelButton, status,
            ))
            addView(Ui.card(this@TranscribeActivity, "Teks", reviewButton, aiButton))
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

    private fun showClips() {
        val session = RenderPlan.session(this, videoUri.toString())
        clipList.removeAllViews()
        cuts.forEachIndexed { i, cut ->
            val seconds = (cut.endMs - cut.startMs) / 1000
            val mark = if (RenderPlan.transcribed(session, cut)) "Ulangi" else "Transkrip"
            val tooLong = cut.endMs - cut.startMs > TranscriptMerge.MAX_CLIP_MS
            val text = "$mark klip ${i + 1}: ${CutList.time(cut.startMs)}-${CutList.time(cut.endMs)} ($seconds dtk)" +
                if (tooLong) ", terlalu panjang (maks 3 menit)" else ""
            val b = button(text) { start(cut) }
            b.isEnabled = !tooLong && !TranscribeState.running
            clipList.addView(b)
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
        for (v in listOf(languageSpinner, glossaryInput, reviewButton, aiButton)) v.isEnabled = !running
        Ui.style(reviewButton, main = !running)
    }

    private fun start(cut: Cut, confirmed: Boolean = false) {
        if (TranscribeState.running) return
        // Di RAM 4 GB sebaiknya satu pekerjaan berat saja; pengguna boleh memaksa setelah diperingatkan.
        if (ExportState.running && !confirmed) {
            AlertDialog.Builder(this)
                .setTitle("Render masih berjalan")
                .setMessage(
                    "Transkripsi bersamaan dengan render bisa membuat HP panas, sangat lambat, macet, " +
                        "atau aplikasi ditutup Android karena RAM penuh. Kedua proses bisa gagal.\n\n" +
                        "Lebih aman menunggu render selesai.",
                )
                .setPositiveButton("Saya yakin, transkrip") { _, _ -> start(cut, confirmed = true) }
                .setNegativeButton("Tunggu dulu", null)
                .show()
            return
        }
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
