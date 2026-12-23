package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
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
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.ManualPlan
import dev.cukurmantep.plan.MomentPrompt
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SavedSession
import dev.cukurmantep.transcribe.Transcript
import java.io.File

/**
 * Layar utama, sengaja minim tombol:
 *  1) Pilih video   -> hanya disimpan, belum diproses.
 *  2) Minta momen   -> jawaban AI ditempel ke kolom rentang.
 *  3) Tulis subtitle -> transkripsi di latar (aman ditinggal), tombolnya menjadi "Batal".
 *  4) Buat klip     -> muncul hanya setelah transkrip siap.
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var glossaryInput: EditText
    /** Potongan dibuat di layar potongan; di sini hanya disimpan. */
    private var rangesText = ""
        set(value) {
            field = value
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_RANGES, value).apply()
            val count = CutList.parse(value)?.size ?: 0
            cutButton.text = if (count > 0) "Potongan clip ($count)" else "Potongan clip"
        }
    private lateinit var mainButton: Button
    private lateinit var pickButton: Button
    private lateinit var videoInfo: TextView
    private lateinit var cutButton: Button
    private lateinit var manualButton: Button
    private var videoUri: Uri? = null
    private var videoMs = 0L
    private lateinit var linkInput: EditText
    private lateinit var momentButton: Button
    private lateinit var requirementInput: EditText
    private lateinit var fileButton: Button
    private lateinit var clearFilesButton: Button
    private lateinit var fileInfo: TextView
    private val requirementFiles = ArrayList<Uri>()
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

        pickButton = Button(this).apply { setOnClickListener { pickVideo() } }
        videoInfo = TextView(this)
        cutButton = Button(this).apply {
            text = "Potongan clip"
            setOnClickListener { openCutter() }
        }
        Ui.style(cutButton, main = false)
        manualButton = Button(this).apply {
            text = "Buat klip tanpa AI"
            setOnClickListener { createManualPlan() }
        }
        Ui.style(manualButton, main = false)
        mainButton = Button(this).apply {
            setOnClickListener {
                if (TranscribeState.running) TranscribeState.cancelRequested = true else confirmTranscribe()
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
        linkInput = EditText(this).apply {
            hint = "Link video YouTube (untuk minta momen ke AI)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        requirementInput = EditText(this).apply {
            hint = "Syarat kampanye: tempel link atau teksnya"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 6
            setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_REQUIREMENT, ""))
        }
        fileInfo = TextView(this)
        fileButton = Button(this).apply {
            text = "Tambah file syarat (PDF/gambar/teks)"
            setOnClickListener { pickRequirementFiles() }
        }
        Ui.style(fileButton, main = false)
        clearFilesButton = Button(this).apply {
            text = "Hapus file syarat"
            setOnClickListener {
                requirementFiles.clear()
                saveRequirementFiles()
            }
        }
        Ui.style(clearFilesButton, main = false)
        getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_REQUIREMENT_FILES, "").orEmpty()
            .lines().filter { it.isNotEmpty() }.forEach { requirementFiles.add(Uri.parse(it)) }
        showRequirementFiles()
        momentButton = Button(this).apply {
            text = "2. Minta momen ke AI"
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
            addView(Ui.card(this@MainActivity, "Video", languageSpinner, pickButton, videoInfo, glossaryInput, linkInput, requirementInput, fileButton, fileInfo, clearFilesButton, momentButton, cutButton, manualButton, mainButton, progress, elapsed, plannerButton, status))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
        rangesText = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_RANGES, "").orEmpty()
        getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_VIDEO, null)?.let { showVideo(Uri.parse(it)) }
        render()
    }

    override fun onResume() {
        super.onResume()
        ui.post(tick)
    }

    private fun render() {
        val running = TranscribeState.running
        mainButton.text = if (running) "Batal" else "3. Tulis subtitle"
        mainButton.isEnabled = running || videoUri != null
        pickButton.text = if (videoUri == null) "1. Pilih video" else "1. Ganti video"
        pickButton.isEnabled = !running
        cutButton.isEnabled = !running && videoUri != null
        manualButton.isEnabled = !running && videoUri != null
        plannerButton.visibility = if (!running && TranscribeState.ready) View.VISIBLE else View.GONE
        glossaryInput.isEnabled = !running
        linkInput.isEnabled = !running
        momentButton.isEnabled = !running
        requirementInput.isEnabled = !running
        fileButton.isEnabled = !running
        clearFilesButton.isEnabled = !running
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
        Ui.style(pickButton, main = !running && videoUri == null)
        Ui.style(mainButton, main = !running && !ready && videoUri != null)
        Ui.style(plannerButton, main = ready)
        val t = TranscribeState.text
        if (t != shownText) {
            shownText = t
            status.text = t
        }
    }

    /** AI ke-1: memilih momen dari link sesuai syarat kampanye. Jawabannya ditempel di layar potongan. */
    private fun askMoments(confirmed: Boolean = false) {
        val link = linkInput.text.toString().trim()
        if (!link.startsWith("https://") || link.any { it.isWhitespace() }) {
            toast("Isi link video yang diawali https://")
            return
        }
        val requirements = requirementInput.text.toString().trim()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_REQUIREMENT, requirements).apply()
        if (!confirmed && requirements.isEmpty() && requirementFiles.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Belum ada syarat kampanye")
                .setMessage("AI akan memilih momen tanpa aturan dari pemilik kampanye.")
                .setNegativeButton("Isi syarat dulu", null)
                .setPositiveButton("Tetap lanjut") { _, _ -> askMoments(confirmed = true) }
                .show()
            return
        }
        val names = requirementFiles.map { displayName(it) }
        if (names.any { it == null }) {
            toast("Ada file syarat yang tidak bisa dibuka. Hapus lalu tambahkan lagi.")
            return
        }
        val prompt = MomentPrompt.build(link, requirements, names.filterNotNull())
        val clip = ClipData.newPlainText("Permintaan momen", prompt)
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)

        val send = if (requirementFiles.isEmpty()) {
            Intent(Intent.ACTION_SEND).apply { type = "text/plain" }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(requirementFiles))
                // ClipData diperlukan supaya izin baca ikut diteruskan ke aplikasi AI.
                val grant = ClipData.newRawUri("Syarat", requirementFiles[0])
                requirementFiles.drop(1).forEach { grant.addItem(ClipData.Item(it)) }
                clipData = grant
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        send.putExtra(Intent.EXTRA_TEXT, prompt)
        toast("Perintah tersalin. Cek di chat AI: file sudah terlampir? Bila teksnya kosong, tempel.")
        startActivity(Intent.createChooser(send, "Kirim ke AI"))
    }

    private fun pickRequirementFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/pdf", "image/*", "text/*"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_FILES)
    }

    private fun addRequirementFiles(data: Intent) {
        val many = data.clipData
        val picked = if (many != null) {
            (0 until many.itemCount).map { many.getItemAt(it).uri }
        } else {
            listOfNotNull(data.data)
        }
        for (uri in picked) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            if (uri !in requirementFiles) requirementFiles.add(uri)
        }
        saveRequirementFiles()
    }

    private fun saveRequirementFiles() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_REQUIREMENT_FILES, requirementFiles.joinToString("\n")).apply()
        showRequirementFiles()
    }

    private fun showRequirementFiles() {
        fileInfo.text = requirementFiles.joinToString("\n") { displayName(it) ?: "(file tidak bisa dibuka)" }
        val visible = if (requirementFiles.isEmpty()) View.GONE else View.VISIBLE
        fileInfo.visibility = visible
        clearFilesButton.visibility = visible
    }

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    override fun onPause() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_REQUIREMENT, requirementInput.text.toString()).apply()
        ui.removeCallbacks(tick)
        super.onPause()
    }

    private fun pickVideo() {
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
        if (requestCode == REQUEST_CUT && resultCode == RESULT_OK) {
            val ranges = data?.getStringExtra(CutActivity.EXTRA_RANGES) ?: return
            rangesText = ranges
            return
        }
        if (requestCode == REQUEST_FILES && resultCode == RESULT_OK) {
            data?.let { addRequirementFiles(it) }
            return
        }
        if (requestCode != REQUEST_PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (TranscribeState.running) return

        // Agar video tetap bisa dibaca setelah aplikasi ditutup.
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }

        // Rentang dan transkrip milik video lama tidak berlaku untuk video lain.
        if (uri != videoUri) {
            rangesText = ""
            TranscribeState.ready = false
            TranscribeState.text = "Video siap. Minta momen ke AI, lalu tulis subtitle."
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_VIDEO, uri.toString()).apply()
        showVideo(uri)
        render()
    }

    private fun openCutter() {
        val uri = videoUri ?: return
        // Pemutar dan ekspor sama-sama memakai codec video, jadi bergantian saja.
        if (ExportState.running) {
            Toast.makeText(this, "Tunggu pemotongan video selesai dulu.", Toast.LENGTH_LONG).show()
            return
        }
        if (ClipRanges.parse(rangesText) == null) {
            Toast.makeText(this, "Potongan tidak terbaca.", Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(this, CutActivity::class.java).apply {
            setData(uri)
            putExtra(CutActivity.EXTRA_RANGES, rangesText)
            putExtra(CutActivity.EXTRA_DURATION, videoMs)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_CUT)
    }

    /**
     * Potongan di kolom rentang langsung jadi rencana klip, tanpa AI. Bila video ini sudah
     * ditranskrip di HP, teksnya ikut menjadi subtitle.
     */
    private fun createManualPlan(confirmed: Boolean = false) {
        val uri = videoUri ?: return
        if (ExportState.running) return toast("Tunggu pemotongan video selesai dulu.")
        if (videoMs <= 0) return toast("Durasi video tidak terbaca.")
        val cuts = CutList.parse(rangesText)
        if (cuts.isNullOrEmpty()) {
            return toast("Tandai clip dulu di \"Potongan clip\".")
        }

        val inputFile = File(filesDir, PlannerInputStore.INPUT_FILE)
        val planFile = File(filesDir, PlannerInputStore.PLAN_FILE)
        val old = PlannerInputStore.loadInput(inputFile)?.takeIf { it.videoUri == uri.toString() }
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

        // Jangan diam-diam membuang rencana atau hasil edit, atau membuat subtitle bolong.
        val warnings = ArrayList<String>()
        if (planFile.isFile) warnings += "Rencana dan hasil edit subtitle yang tersimpan akan diganti."
        val ranges = old?.ranges.orEmpty()
        if (ranges.isNotEmpty() && plan.clips.any { c -> ranges.none { c.startMs >= it[0] && c.endMs <= it[1] } }) {
            warnings += "Ada potongan di luar bagian yang sudah ditranskrip, jadi subtitlenya tidak lengkap. " +
                "Tulis subtitle lagi bila perlu."
        }
        if (!confirmed && warnings.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setMessage(warnings.joinToString("\n\n"))
                .setPositiveButton("Lanjutkan") { _, _ -> createManualPlan(confirmed = true) }
                .setNegativeButton("Batal", null)
                .show()
            return
        }

        val session = old ?: SavedSession(
            videoDurationMs = videoMs,
            glossary = emptyList(),
            transcript = Transcript(LANGUAGES[languageSpinner.selectedItemPosition].second, "manual", emptyList()),
            videoUri = uri.toString(),
        )
        val saved = PlannerInputStore.saveInput(inputFile, session) &&
            PlannerInputStore.writeAtomic(planFile, PlanJson.encode(plan))
        if (!saved) return toast("Gagal menyimpan. Cek ruang penyimpanan.")
        ExportState.text = ""

        // Teks wajib dari kampanye sebelumnya tidak boleh ikut tertempel tanpa sengaja.
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(PlannerActivity.KEY_TEXT_FROM_CAMPAIGN, false)) {
            HeaderText.save(this, "")
            prefs.edit().putBoolean(PlannerActivity.KEY_TEXT_FROM_CAMPAIGN, false).apply()
        }
        startActivity(Intent(this, PlannerActivity::class.java))
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    /** Nama dan durasi, untuk dicocokkan dengan video di link. */
    private fun showVideo(uri: Uri) {
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        if (name == null) {
            videoUri = null
            videoMs = 0L
            videoInfo.text = "Belum ada video."
            return
        }
        val retriever = MediaMetadataRetriever()
        videoMs = try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            retriever.release()
        }
        videoUri = uri
        val sec = videoMs / 1000
        videoInfo.text = if (videoMs > 0) "%s (%d:%02d)".format(name, sec / 60, sec % 60) else name
    }

    /** Video panjang tanpa rentang berarti transkripsi penuh: diingatkan dulu. */
    private fun confirmTranscribe() {
        val ranges = ClipRanges.parse(rangesText)
        // Salah ketik diketahui sekarang, bukan setelah menunggu lama.
        if (ranges == null) {
            Toast.makeText(this, "Rentang klip tidak terbaca. Contoh: 02:10-03:40", Toast.LENGTH_LONG).show()
            return
        }
        if (ranges.isNotEmpty() || videoMs < LONG_VIDEO_MS) return startTranscribe()
        AlertDialog.Builder(this)
            .setTitle("Transkrip seluruh video?")
            .setMessage("Video ini panjang dan potongan clip masih kosong. Prosesnya lama dan HP bisa panas.")
            .setNegativeButton("Potong dulu", null)
            .setPositiveButton("Tetap lanjut") { _, _ -> startTranscribe() }
            .show()
    }

    private fun startTranscribe() {
        val uri = videoUri ?: return
        if (TranscribeState.running) return
        // Satu pekerjaan berat saja, supaya muat di RAM 4 GB.
        if (ExportState.running) {
            Toast.makeText(this, "Tunggu pemotongan video selesai dulu.", Toast.LENGTH_LONG).show()
            return
        }
        // Android 13+ butuh izin notifikasi agar progres terlihat saat aplikasi ditinggal.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIF)
        }

        val glossaryRaw = glossaryInput.text.toString()
        val language = LANGUAGES[languageSpinner.selectedItemPosition].second
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_GLOSSARY, glossaryRaw)
            .putString(KEY_LANGUAGE, language)
            .apply()

        TranscribeState.begin()
        val svc = Intent(this, TranscribeService::class.java).apply {
            setData(uri)
            putExtra(TranscribeService.EXTRA_GLOSSARY, glossaryRaw)
            putExtra(TranscribeService.EXTRA_LANGUAGE, language)
            putExtra(TranscribeService.EXTRA_RANGES, rangesText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startForegroundService(svc)
        render()
    }

    private companion object {
        const val REQUEST_PICK = 1002
        const val REQUEST_CUT = 1004
        const val REQUEST_FILES = 1005
        const val REQUEST_NOTIF = 1003
        const val PREFS = "cukurmantep"
        const val KEY_GLOSSARY = "glossary"
        const val KEY_LANGUAGE = "video_language"
        const val KEY_VIDEO = "video_uri"
        const val KEY_RANGES = "cut_ranges"
        const val KEY_REQUIREMENT = "campaign_requirement"
        const val KEY_REQUIREMENT_FILES = "campaign_files"
        const val LONG_VIDEO_MS = 20L * 60 * 1000

        /** Nama di layar dan kode Whisper. */
        val LANGUAGES = listOf("Indonesia" to "id", "Inggris" to "en", "Deteksi otomatis" to "auto")
    }
}
