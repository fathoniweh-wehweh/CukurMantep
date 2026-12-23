package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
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
import dev.cukurmantep.plan.ManualPlan
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SavedSession
import dev.cukurmantep.plan.TranscriptMerge
import dev.cukurmantep.transcribe.Transcript
import java.io.File

/** Tahap terakhir: transkrip per klip (opsional), periksa teks, lalu render. */
class TranscribeActivity : Activity() {

    private lateinit var languageSpinner: Spinner
    private lateinit var glossaryInput: EditText
    private lateinit var clipList: LinearLayout
    private lateinit var cancelButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var elapsed: TextView
    private lateinit var status: TextView
    private lateinit var reviewButton: Button
    private lateinit var renderButton: Button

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
        // Dibaca dari simpanan, karena layar ini juga dibuka dari notifikasi.
        val prefs = ProjectFiles.prefs(this)
        val saved = prefs.getString(ProjectFiles.KEY_VIDEO, null) ?: return finish()
        videoUri = Uri.parse(saved)
        cuts = CutList.parse(prefs.getString(KEY_RANGES, "").orEmpty()).orEmpty()
        videoMs = duration(videoUri)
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
        reviewButton = button("Periksa teks, lalu render") { createPlan(cutNow = false) }
        renderButton = button("Render langsung") { createPlan(cutNow = true) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@TranscribeActivity, 12)
            setPadding(pad, pad, pad, pad)
            addView(Ui.steps(this@TranscribeActivity, 4))
            addView(Ui.card(
                this@TranscribeActivity, "Subtitle (opsional), satu klip setiap kali",
                languageSpinner, glossaryInput, clipList, progress, elapsed, cancelButton, status,
            ))
            addView(Ui.card(this@TranscribeActivity, "Hasil", reviewButton, renderButton))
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

    private fun session() = PlannerInputStore.loadInput(File(filesDir, PlannerInputStore.INPUT_FILE))
        ?.takeIf { it.videoUri == videoUri.toString() }

    /** true bila klip sudah punya teks (ranges kosong + ada teks = transkripsi penuh versi lama). */
    private fun done(session: SavedSession?, cut: Cut) = session != null && session.transcript.segments.isNotEmpty() &&
        (session.ranges.isEmpty() || TranscriptMerge.covered(session.ranges, cut.startMs, cut.endMs))

    private fun showClips() {
        val session = session()
        clipList.removeAllViews()
        cuts.forEachIndexed { i, cut ->
            val seconds = (cut.endMs - cut.startMs) / 1000
            val mark = if (done(session, cut)) "Ulangi" else "Transkrip"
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
        for (v in listOf(languageSpinner, glossaryInput, reviewButton, renderButton)) v.isEnabled = !running
        Ui.style(reviewButton, main = !running)
    }

    private fun start(cut: Cut) {
        if (TranscribeState.running) return
        // Satu pekerjaan berat saja, supaya muat di RAM 4 GB.
        if (ExportState.running) return toast("Tunggu pemotongan video selesai dulu.")
        // Android 13+ butuh izin notifikasi agar progres terlihat saat aplikasi ditinggal.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIF)
        }
        saveInputs()
        TranscribeState.begin()
        val service = Intent(this, TranscribeService::class.java).apply {
            data = videoUri
            putExtra(TranscribeService.EXTRA_GLOSSARY, glossaryInput.text.toString())
            putExtra(TranscribeService.EXTRA_LANGUAGE, LANGUAGES[languageSpinner.selectedItemPosition].second)
            putExtra(TranscribeService.EXTRA_RANGES, CutList.format(listOf(cut)))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startForegroundService(service)
        render()
    }

    /** Potongan menjadi rencana klip tanpa AI; teks yang sudah ditranskrip ikut jadi subtitle. */
    private fun createPlan(cutNow: Boolean, confirmed: Boolean = false) {
        if (ExportState.running) return toast("Tunggu pemotongan video selesai dulu.")
        val inputFile = File(filesDir, PlannerInputStore.INPUT_FILE)
        val planFile = File(filesDir, PlannerInputStore.PLAN_FILE)
        val old = session()
        val plan = when (val r = ManualPlan.build(cuts, videoMs, old?.transcript?.segments.orEmpty())) {
            is ManualPlan.Result.Ok -> r.plan
            is ManualPlan.Result.Error -> {
                AlertDialog.Builder(this)
                    .setTitle("Potongan belum pas")
                    .setMessage(r.errors.take(8).joinToString("\n") { "- $it" })
                    .setPositiveButton("Perbaiki", null)
                    .show()
                return
            }
        }

        // Jangan diam-diam membuang hasil edit, atau membuat subtitle bolong.
        val warnings = ArrayList<String>()
        if (planFile.isFile) warnings += "Rencana dan hasil edit subtitle yang tersimpan akan diganti."
        val missing = cuts.indices.filterNot { done(old, cuts[it]) }
        if (missing.isNotEmpty() && missing.size < cuts.size) {
            warnings += "Klip ${missing.joinToString { "${it + 1}" }} belum ditranskrip, jadi subtitlenya tidak lengkap."
        }
        if (!confirmed && warnings.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setMessage(warnings.joinToString("\n\n"))
                .setPositiveButton("Lanjutkan") { _, _ -> createPlan(cutNow, confirmed = true) }
                .setNegativeButton("Batal", null)
                .show()
            return
        }

        val session = old ?: SavedSession(
            videoDurationMs = videoMs,
            glossary = emptyList(),
            transcript = Transcript(LANGUAGES[languageSpinner.selectedItemPosition].second, "manual", emptyList()),
            videoUri = videoUri.toString(),
        )
        val saved = PlannerInputStore.saveInput(inputFile, session) &&
            PlannerInputStore.writeAtomic(planFile, PlanJson.encode(plan))
        if (!saved) return toast("Gagal menyimpan. Cek ruang penyimpanan.")
        ExportState.text = ""

        // Teks wajib dari kampanye sebelumnya tidak boleh ikut tertempel tanpa sengaja.
        val prefs = ProjectFiles.prefs(this)
        if (prefs.getBoolean(PlannerActivity.KEY_TEXT_FROM_CAMPAIGN, false)) {
            HeaderText.save(this, "")
            prefs.edit().putBoolean(PlannerActivity.KEY_TEXT_FROM_CAMPAIGN, false).apply()
        }
        startActivity(Intent(this, PlannerActivity::class.java).putExtra(PlannerActivity.EXTRA_CUT_NOW, cutNow))
    }

    private fun duration(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            retriever.release()
        }
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        Ui.style(this, main = false)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val KEY_RANGES = "cut_ranges"
        const val KEY_GLOSSARY = "glossary"
        const val KEY_LANGUAGE = "video_language"
        const val REQUEST_NOTIF = 1003

        /** Nama di layar dan kode Whisper. */
        val LANGUAGES = listOf("Indonesia" to "id", "Inggris" to "en", "Deteksi otomatis" to "auto")
    }
}
