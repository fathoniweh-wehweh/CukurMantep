package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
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
import dev.cukurmantep.plan.ClipRanges
import dev.cukurmantep.plan.MomentPrompt

/**
 * Layar utama, sengaja minim tombol:
 *  1) Pilih video  -> transkripsi berjalan sendiri di latar (aman ditinggal).
 *  2) Buat rencana -> muncul hanya setelah transkrip siap.
 * Selama proses berjalan, tombol pertama berubah menjadi "Batal".
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var glossaryInput: EditText
    private lateinit var rangesInput: EditText
    private lateinit var mainButton: Button
    private lateinit var linkInput: EditText
    private lateinit var momentButton: Button
    private lateinit var plannerButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var languageSpinner: Spinner
    private lateinit var elapsed: TextView
    private val ui = Handler(Looper.getMainLooper())
    private var shownText = ""

    private val tick = object : Runnable {
        override fun run() {
            render()
            ui.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "CukurMantep v" + (runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "?")

        mainButton = Button(this).apply {
            setOnClickListener {
                if (TranscribeState.running) TranscribeState.cancelRequested = true else pickVideo()
            }
        }
        plannerButton = Button(this).apply {
            text = "Lanjut: buat klip"
            visibility = View.GONE
            setOnClickListener { startActivity(Intent(this@MainActivity, PlannerActivity::class.java)) }
        }
        val savedGlossary = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_GLOSSARY, "") ?: ""
        glossaryInput = EditText(this).apply {
            hint = "Nama dan istilah khusus (opsional), pisahkan dengan koma"
            setText(savedGlossary)
        }
        rangesInput = EditText(this).apply {
            hint = "Rentang klip (opsional), satu per baris: 02:10-03:40"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
        }
        linkInput = EditText(this).apply {
            hint = "Link video YouTube (untuk minta momen ke AI)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        momentButton = Button(this).apply {
            text = "1. Minta momen ke AI"
            setOnClickListener { askMoments() }
        }
        Ui.style(momentButton, main = false)
        val savedLanguage = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LANGUAGE, "id")
        languageSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                LANGUAGES.map { "Bahasa video: ${it.first}" },
            )
            setSelection(LANGUAGES.indexOfFirst { it.second == savedLanguage }.coerceAtLeast(0))
        }
        elapsed = TextView(this).apply { visibility = View.GONE }
        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, 32, 0, 0)
            setTextIsSelectable(true)
        }
        status.setPadding(0, 0, 0, 0)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { visibility = View.GONE }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@MainActivity, 12)
            setPadding(pad, pad, pad, pad)
            addView(Ui.steps(this@MainActivity, 1))
            addView(Ui.card(this@MainActivity, "Video", languageSpinner, glossaryInput, linkInput, momentButton, rangesInput, mainButton, progress, elapsed, plannerButton, status))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
        render()
    }

    override fun onResume() {
        super.onResume()
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        super.onPause()
    }

    private fun render() {
        val running = TranscribeState.running
        mainButton.text = if (running) "Batal" else "Pilih video"
        plannerButton.visibility = if (!running && TranscribeState.ready) View.VISIBLE else View.GONE
        glossaryInput.isEnabled = !running
        rangesInput.isEnabled = !running
        linkInput.isEnabled = !running
        momentButton.isEnabled = !running
        progress.visibility = if (running) View.VISIBLE else View.GONE
        val percent = TranscribeState.percent
        // Selama persen belum naik, garisnya dibuat bergerak supaya terlihat masih bekerja.
        progress.isIndeterminate = percent <= 0
        if (percent > 0) progress.progress = percent
        languageSpinner.isEnabled = !running
        elapsed.visibility = progress.visibility
        val seconds = (SystemClock.elapsedRealtime() - TranscribeState.startedAt) / 1000
        elapsed.text = "Sudah berjalan %d:%02d".format(seconds / 60, seconds % 60)
        val ready = plannerButton.visibility == View.VISIBLE
        Ui.style(mainButton, main = !running && !ready)
        Ui.style(plannerButton, main = ready)
        val t = TranscribeState.text
        if (t != shownText) {
            shownText = t
            status.text = t
        }
    }

    /** AI ke-1: memilih momen dari link, sebelum transkripsi. Jawabannya ditempel ke kolom rentang. */
    private fun askMoments() {
        val link = linkInput.text.toString().trim()
        if (!link.startsWith("https://") || link.any { it.isWhitespace() }) {
            Toast.makeText(this, "Isi link video yang diawali https://", Toast.LENGTH_LONG).show()
            return
        }
        val prompt = MomentPrompt.build(link)
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Permintaan momen", prompt))
        Toast.makeText(
            this,
            "Tersalin. Lampirkan file syarat di chat AI, lalu tempel jawabannya ke kolom rentang.",
            Toast.LENGTH_LONG,
        ).show()
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, prompt)
        }
        startActivity(Intent.createChooser(send, "Kirim ke AI"))
    }

    private fun pickVideo() {
        // Satu pekerjaan berat saja, supaya muat di RAM 4 GB.
        if (ExportState.running) {
            Toast.makeText(this, "Tunggu pemotongan video selesai dulu.", Toast.LENGTH_LONG).show()
            return
        }
        // Salah ketik diketahui sekarang, bukan setelah menunggu lama.
        if (ClipRanges.parse(rangesInput.text.toString()) == null) {
            Toast.makeText(this, "Rentang klip tidak terbaca. Contoh: 02:10-03:40", Toast.LENGTH_LONG).show()
            return
        }
        // Android 13+ butuh izin notifikasi agar progres terlihat saat aplikasi ditinggal.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIF)
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_PICK)
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (TranscribeState.running) return

        // Agar service tetap boleh membaca video walau layar ini sudah ditinggal.
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }

        val glossaryRaw = glossaryInput.text.toString()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_GLOSSARY, glossaryRaw).apply()

        val language = LANGUAGES[languageSpinner.selectedItemPosition].second
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_LANGUAGE, language).apply()

        TranscribeState.begin()
        val svc = Intent(this, TranscribeService::class.java).apply {
            setData(uri)
            putExtra(TranscribeService.EXTRA_GLOSSARY, glossaryRaw)
            putExtra(TranscribeService.EXTRA_LANGUAGE, language)
            putExtra(TranscribeService.EXTRA_RANGES, rangesInput.text.toString())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startForegroundService(svc)
        render()
    }

    private companion object {
        const val REQUEST_PICK = 1002
        const val REQUEST_NOTIF = 1003
        const val PREFS = "cukurmantep"
        const val KEY_GLOSSARY = "glossary"
        const val KEY_LANGUAGE = "video_language"

        /** Nama di layar dan kode Whisper. */
        val LANGUAGES = listOf("Indonesia" to "id", "Inggris" to "en", "Deteksi otomatis" to "auto")
    }
}
