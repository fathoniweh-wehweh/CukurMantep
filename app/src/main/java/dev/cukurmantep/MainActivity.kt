package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.ClipRanges
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.EvenSplit
import dev.cukurmantep.plan.ManualPlan
import dev.cukurmantep.plan.MomentPrompt
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlanValidator
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.ProjectFolder
import dev.cukurmantep.plan.SavedSession
import dev.cukurmantep.transcribe.Transcript
import java.io.File

/**
 * Layar utama, urut dari atas:
 *  1) Proyek dan prasyarat: nama, file syarat, video (semua untuk satu folder proyek).
 *  2) Link video.
 *  3) Perintah potong: tanya AI atau potong rata, lalu "Setuju" membuka editor bersekat.
 *  4) Subtitle (opsional): muncul setelah potongan disetujui; glosarium tepat sebelum transkrip.
 */
class MainActivity : Activity() {

    private lateinit var nameInput: EditText
    private lateinit var requirementInput: EditText
    private lateinit var fileButton: Button
    private lateinit var clearFilesButton: Button
    private lateinit var fileInfo: TextView
    private lateinit var folderInfo: TextView
    private lateinit var pickButton: Button
    private lateinit var videoInfo: TextView
    private lateinit var linkInput: EditText
    private lateinit var modeGroup: RadioGroup
    private lateinit var aiBox: LinearLayout
    private lateinit var manualBox: LinearLayout
    private lateinit var lengthSpinner: Spinner
    private lateinit var lengthInput: EditText
    private lateinit var momentButton: Button
    private lateinit var answerInput: EditText
    private lateinit var partInput: EditText
    private lateinit var preview: TextView
    private lateinit var agreeButton: Button
    private lateinit var editorButton: Button
    private lateinit var subtitleCard: LinearLayout
    private lateinit var languageSpinner: Spinner
    private lateinit var glossaryInput: EditText
    private lateinit var mainButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var elapsed: TextView
    private lateinit var status: TextView
    private lateinit var attachButton: Button
    private lateinit var plannerButton: Button
    private lateinit var newButton: Button
    private lateinit var stepView: TextView

    private var videoUri: Uri? = null
    private var videoMs = 0L
    private val requirementFiles = ArrayList<Uri>()
    private val ui = Handler(Looper.getMainLooper())
    private var shownText = ""

    /** Potongan yang sudah disetujui. */
    private var rangesText = ""
        set(value) {
            field = value
            prefs().edit().putString(KEY_RANGES, value).apply()
        }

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
        val prefs = prefs()

        // 1) Proyek dan prasyarat
        nameInput = input("Nama project", KEY_PROJECT)
        requirementInput = input("Syarat kampanye: tempel teks atau link (boleh kosong)", KEY_REQUIREMENT, multi = true)
        fileButton = button("Upload file syarat (PDF/gambar/teks)") { pickRequirementFiles() }
        fileInfo = TextView(this)
        clearFilesButton = button("Hapus file syarat") {
            requirementFiles.clear()
            saveRequirementFiles()
        }
        pickButton = button("Pilih video") { pickVideo() }
        videoInfo = TextView(this)
        folderInfo = TextView(this).apply { textSize = 13f }
        nameInput.addTextChangedListener(afterChange { showFolder() })

        // 2) Link
        linkInput = input("Link video YouTube", KEY_LINK).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }

        // 3) Perintah potong
        val aiOption = RadioButton(this).apply { id = View.generateViewId(); text = "Opsi 1: Tanya AI" }
        val manualOption = RadioButton(this).apply { id = View.generateViewId(); text = "Opsi 2: Potong rata sendiri" }
        modeGroup = RadioGroup(this).apply {
            addView(aiOption)
            addView(manualOption)
        }
        lengthInput = input("Detik per klip", KEY_AI_SECONDS).apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val savedLength = prefs.getInt(KEY_AI_LENGTH, 0)
        lengthSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                AI_LENGTHS.map { "Durasi tiap klip: ${it.first}" },
            )
            setSelection(savedLength.coerceIn(0, AI_LENGTHS.lastIndex))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    lengthInput.visibility = if (AI_LENGTHS[position].second < 0) View.VISIBLE else View.GONE
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        momentButton = button("Tanya AI") { askMoments() }
        answerInput = input(
            "Balasan AI (terisi otomatis setelah disalin), mis. 00:00-01:00 | judul",
            KEY_ANSWER,
            multi = true,
        ).apply {
            minLines = 4
            maxLines = 10
            gravity = Gravity.TOP
        }
        aiBox = column(lengthSpinner, lengthInput, momentButton, answerInput)

        partInput = input("Detik per bagian, mis. 60", KEY_PART_SECONDS).apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val quick = LinearLayout(this).apply {
            for ((label, seconds) in listOf("30 dtk" to 30, "1 mnt" to 60, "90 dtk" to 90, "3 mnt" to 180)) {
                val chip = button(label) { partInput.setText(seconds.toString()) }
                chip.textSize = 14f
                chip.minWidth = 0
                chip.minimumWidth = 0
                addView(chip, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        manualBox = column(partInput, quick)

        preview = TextView(this)
        agreeButton = button("Setuju, buka editor") { approve() }
        editorButton = button("Buka editor lagi") { openCutter() }
        answerInput.addTextChangedListener(afterChange { showPreview() })
        partInput.addTextChangedListener(afterChange { showPreview() })
        modeGroup.check(if (prefs.getBoolean(KEY_MANUAL, false)) manualOption.id else aiOption.id)
        modeGroup.setOnCheckedChangeListener { _, _ -> showMode() }

        // 4) Subtitle. Glosarium sengaja di sini, tepat sebelum transkrip.
        val savedLanguage = prefs.getString(KEY_LANGUAGE, "id")
        languageSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                LANGUAGES.map { "Bahasa video: ${it.first}" },
            )
            setSelection(LANGUAGES.indexOfFirst { it.second == savedLanguage }.coerceAtLeast(0))
        }
        glossaryInput = input("Glosarium: nama dan istilah khusus, pisahkan dengan koma (opsional)", KEY_GLOSSARY, multi = true)
        mainButton = button("Tulis transkrip") {
            if (TranscribeState.running) TranscribeState.cancelRequested = true else confirmTranscribe()
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { visibility = View.GONE }
        elapsed = TextView(this).apply { visibility = View.GONE }
        status = TextView(this).apply {
            textSize = 15f
            setTextIsSelectable(true)
        }
        attachButton = button("Pasang subtitle ke potongan") { createManualPlan(cutNow = false) }
        plannerButton = button("Rapikan subtitle dengan AI") {
            startActivity(Intent(this, PlannerActivity::class.java))
        }
        newButton = button("Proyek baru") { confirmNewProject() }

        prefs.getString(KEY_REQUIREMENT_FILES, "").orEmpty()
            .lines().filter { it.isNotEmpty() }.forEach { requirementFiles.add(Uri.parse(it)) }

        stepView = Ui.steps(this, 1)
        subtitleCard = Ui.card(
            this, "Subtitle (opsional)",
            languageSpinner, glossaryInput, mainButton, progress, elapsed, status, attachButton, plannerButton,
        )
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@MainActivity, 12)
            setPadding(pad, pad, pad, pad)
            addView(stepView)
            addView(Ui.card(
                this@MainActivity, "1. Proyek dan prasyarat",
                nameInput, fileButton, fileInfo, clearFilesButton, requirementInput, pickButton, videoInfo, folderInfo,
            ))
            addView(Ui.card(this@MainActivity, "2. Link video", linkInput))
            addView(Ui.card(
                this@MainActivity, "3. Perintah potong",
                modeGroup, aiBox, manualBox, preview, agreeButton, editorButton,
            ))
            addView(subtitleCard)
            addView(newButton)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            // Supaya keyboard tidak langsung terbuka saat aplikasi dibuka.
            isFocusableInTouchMode = true
            addView(root)
        })

        rangesText = prefs.getString(KEY_RANGES, "").orEmpty()
        prefs.getString(KEY_VIDEO, null)?.let { showVideo(Uri.parse(it)) } ?: run { videoInfo.text = "Belum ada video." }
        showRequirementFiles()
        showFolder()
        showMode()
        render()
    }

    override fun onResume() {
        super.onResume()
        ui.post(tick)
    }

    override fun onPause() {
        saveInputs()
        ui.removeCallbacks(tick)
        super.onPause()
    }

    /** Kembali dari aplikasi AI: isi balasan dari clipboard bila berisi daftar waktu. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || manualMode() || answerInput.text.isNotBlank()) return
        val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
        if (!clip.startsWith("Tonton video ini") && !CutList.parse(clip).isNullOrEmpty()) answerInput.setText(clip)
    }

    private fun prefs() = getSharedPreferences(PREFS, MODE_PRIVATE)

    private fun saveInputs() {
        prefs().edit()
            .putString(KEY_PROJECT, nameInput.text.toString())
            .putString(KEY_REQUIREMENT, requirementInput.text.toString())
            .putString(KEY_LINK, linkInput.text.toString())
            .putBoolean(KEY_MANUAL, manualMode())
            .putInt(KEY_AI_LENGTH, lengthSpinner.selectedItemPosition)
            .putString(KEY_AI_SECONDS, lengthInput.text.toString())
            .putString(KEY_ANSWER, answerInput.text.toString())
            .putString(KEY_PART_SECONDS, partInput.text.toString())
            .putString(KEY_GLOSSARY, glossaryInput.text.toString())
            .putString(KEY_LANGUAGE, LANGUAGES[languageSpinner.selectedItemPosition].second)
            .apply()
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        Ui.style(this, main = false)
    }

    private fun input(label: String, key: String, multi: Boolean = false) = EditText(this).apply {
        hint = label
        inputType = InputType.TYPE_CLASS_TEXT or if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        if (multi) maxLines = 6
        setText(prefs().getString(key, ""))
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        for (v in views) addView(v)
    }

    private fun afterChange(action: () -> Unit) = object : TextWatcher {
        override fun afterTextChanged(s: Editable?) = action()
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
    }

    private fun manualMode() = (modeGroup.getChildAt(1) as RadioButton).isChecked

    private fun showMode() {
        aiBox.visibility = if (manualMode()) View.GONE else View.VISIBLE
        manualBox.visibility = if (manualMode()) View.VISIBLE else View.GONE
        showPreview()
    }

    /** Potongan yang akan disetujui menurut opsi yang dipilih; null bila balasan AI tidak terbaca. */
    private fun proposedCuts(): List<Cut>? =
        if (manualMode()) {
            EvenSplit.cuts(videoMs, (partInput.text.toString().toLongOrNull() ?: 0L) * 1000)
        } else {
            CutList.parse(answerInput.text.toString())
        }

    private fun showPreview() {
        val cuts = proposedCuts()
        preview.text = when {
            manualMode() && videoMs <= 0 -> "Pilih video dulu supaya bisa dihitung."
            cuts == null -> "Ada baris waktu yang belum lengkap: ${badLine()}"
            cuts.isEmpty() -> ""
            else -> {
                val shown = cuts.take(PREVIEW_LINES).joinToString("\n") {
                    "${CutList.time(it.startMs)}-${CutList.time(it.endMs)} ${it.title}".trim()
                }
                val rest = if (cuts.size > PREVIEW_LINES) "\n... dan ${cuts.size - PREVIEW_LINES} lagi" else ""
                "${cuts.size} bagian:\n$shown$rest"
            }
        }
        preview.visibility = if (preview.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun badLine(): String =
        answerInput.text.toString().lines().firstOrNull { ClipRanges.parse(it) == null }?.trim()?.take(60).orEmpty()

    private fun approve(confirmed: Boolean = false) {
        if (videoUri == null) return toast("Pilih video dulu (bagian 1).")
        if (videoMs <= 0) return toast("Durasi video tidak terbaca.")
        var cuts = proposedCuts() ?: return toast("Perbaiki baris ini: ${badLine()}")
        if (cuts.isEmpty()) {
            return toast(if (manualMode()) "Isi detik per bagian." else "Belum ada waktu potong di balasan AI.")
        }
        if (cuts.size > PlanValidator.MAX_CLIPS) {
            return toast("Terlalu banyak bagian (${cuts.size}). Maksimal ${PlanValidator.MAX_CLIPS}.")
        }
        // Waktu dari AI boleh meleset sedikit di ujung video, lebih dari itu berarti salah video.
        if (cuts.any { it.startMs >= videoMs - 1000 || it.endMs > videoMs + END_SLACK_MS }) {
            return toast("Ada waktu yang melewati durasi video. Cek videonya sama dengan yang di link.")
        }
        cuts = cuts.map { it.copy(endMs = minOf(it.endMs, videoMs)) }
        val text = CutList.format(cuts)
        if (!confirmed && rangesText.isNotEmpty() && rangesText != text) {
            AlertDialog.Builder(this)
                .setMessage("Potongan yang sudah disetujui sebelumnya akan diganti.")
                .setPositiveButton("Ganti") { _, _ -> approve(confirmed = true) }
                .setNegativeButton("Batal", null)
                .show()
            return
        }
        rangesText = text
        // Batas min/maks lama di editor tidak berlaku untuk potongan baru.
        prefs().edit().remove("cut_min_sec").remove("cut_max_sec").apply()
        saveInputs()
        archiveFiles()
        openCutter()
    }

    private fun confirmNewProject() {
        AlertDialog.Builder(this)
            .setTitle("Mulai proyek baru?")
            .setMessage("Isian di layar ini dikosongkan. File dan klip yang sudah tersimpan di HP tidak dihapus.")
            .setPositiveButton("Kosongkan") { _, _ ->
                for (field in listOf(nameInput, requirementInput, linkInput, answerInput, partInput, glossaryInput)) {
                    field.setText("")
                }
                requirementFiles.clear()
                saveRequirementFiles()
                videoUri = null
                videoMs = 0L
                videoInfo.text = "Belum ada video."
                rangesText = ""
                TranscribeState.ready = false
                TranscribeState.text = ""
                prefs().edit().remove(KEY_VIDEO).apply()
                HeaderText.save(this, "")
                saveInputs()
                showPreview()
                render()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showFolder() {
        folderInfo.text = "Folder proyek: ${ProjectFolder.path(nameInput.text.toString())}"
    }

    /** Salin file syarat ke folder proyek, di thread terpisah. Yang sudah tersalin dilewati. */
    private fun archiveFiles() {
        val folder = ProjectFolder.path(nameInput.text.toString()) + "/syarat"
        val done = HashSet(prefs().getStringSet(KEY_ARCHIVED, emptySet()).orEmpty())
        val todo = requirementFiles.filter { "$folder|$it" !in done }
        if (todo.isEmpty()) return
        val app = applicationContext
        Thread {
            var failed = 0
            for (uri in todo) {
                var target: Uri? = null
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName(uri) ?: error("nama"))
                        app.contentResolver.getType(uri)?.let { put(MediaStore.MediaColumns.MIME_TYPE, it) }
                        put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                    }
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    target = app.contentResolver.insert(collection, values) ?: error("buat")
                    val output = app.contentResolver.openOutputStream(target) ?: error("tulis")
                    output.use { out ->
                        (app.contentResolver.openInputStream(uri) ?: error("baca")).use { it.copyTo(out) }
                    }
                    done.add("$folder|$uri")
                } catch (_: Exception) {
                    target?.let { runCatching { app.contentResolver.delete(it, null, null) } }
                    failed++
                }
            }
            app.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putStringSet(KEY_ARCHIVED, done).apply()
            if (failed > 0) ui.post { toast("$failed file syarat gagal disalin ke folder proyek.") }
        }.start()
    }

    private fun render() {
        val running = TranscribeState.running
        val approved = rangesText.isNotEmpty() && videoUri != null
        mainButton.text = if (running) "Batal" else "Tulis transkrip"
        pickButton.text = if (videoUri == null) "Pilih video" else "Ganti video"
        for (v in listOf(
            nameInput, requirementInput, fileButton, clearFilesButton, pickButton, linkInput, momentButton,
            answerInput, partInput, agreeButton, editorButton, glossaryInput, languageSpinner, newButton, attachButton,
        )) v.isEnabled = !running
        editorButton.visibility = if (approved) View.VISIBLE else View.GONE
        subtitleCard.visibility = if (running || approved) View.VISIBLE else View.GONE
        val ready = !running && TranscribeState.ready
        attachButton.visibility = if (ready) View.VISIBLE else View.GONE
        plannerButton.visibility = if (ready) View.VISIBLE else View.GONE
        progress.visibility = if (running) View.VISIBLE else View.GONE
        val percent = TranscribeState.percent
        // Selama persen belum naik, garisnya dibuat bergerak supaya terlihat masih bekerja.
        progress.isIndeterminate = percent <= 0
        if (percent > 0) progress.progress = percent
        elapsed.visibility = progress.visibility
        val seconds = (SystemClock.elapsedRealtime() - TranscribeState.startedAt) / 1000
        elapsed.text = "Sudah berjalan %d:%02d".format(seconds / 60, seconds % 60)
        Ui.style(agreeButton, main = !running && !approved)
        Ui.style(editorButton, main = !running && approved && !ready)
        Ui.style(attachButton, main = ready)
        Ui.showStep(stepView, if (approved) 3 else if (videoUri != null) 2 else 1)
        val t = TranscribeState.text
        if (t != shownText) {
            shownText = t
            status.text = t
        }
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Opsi 1: AI memilih momen dari link sesuai syarat kampanye. */
    private fun askMoments(confirmed: Boolean = false) {
        val link = linkInput.text.toString().trim()
        if (!link.startsWith("https://") || link.any { it.isWhitespace() }) {
            return toast("Isi link video di bagian 2, diawali https://")
        }
        val length = AI_LENGTHS[lengthSpinner.selectedItemPosition].second
        val seconds = if (length >= 0) length else lengthInput.text.toString().toIntOrNull() ?: 0
        if (length < 0 && seconds <= 0) return toast("Isi detik per klip.")
        val requirements = requirementInput.text.toString().trim()
        saveInputs()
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
            return toast("Ada file syarat yang tidak bisa dibuka. Hapus lalu tambahkan lagi.")
        }
        archiveFiles()
        val prompt = MomentPrompt.build(link, requirements, names.filterNotNull(), seconds)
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
            if (data.getBooleanExtra(CutActivity.EXTRA_CUT_NOW, false)) createManualPlan(cutNow = true)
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
            TranscribeState.text = ""
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_VIDEO, uri.toString()).apply()
        showVideo(uri)
        showPreview()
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
    private fun createManualPlan(cutNow: Boolean, confirmed: Boolean = false) {
        val uri = videoUri ?: return
        if (ExportState.running) return toast("Tunggu pemotongan video selesai dulu.")
        if (videoMs <= 0) return toast("Durasi video tidak terbaca.")
        val cuts = CutList.parse(rangesText)
        if (cuts.isNullOrEmpty()) {
            return toast("Belum ada potongan yang disetujui.")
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
                .setPositiveButton("Lanjutkan") { _, _ -> createManualPlan(cutNow, confirmed = true) }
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
        startActivity(Intent(this, PlannerActivity::class.java).putExtra(PlannerActivity.EXTRA_CUT_NOW, cutNow))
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
        // Yang dihitung lama potongannya: potong rata seluruh video tetap berarti transkripsi penuh.
        val total = if (ranges.isEmpty()) videoMs else ranges.sumOf { it.last - it.first }
        if (total < LONG_VIDEO_MS) return startTranscribe()
        AlertDialog.Builder(this)
            .setTitle("Transkrip bagian yang panjang?")
            .setMessage("Yang akan ditranskrip lebih dari 20 menit. Prosesnya lama dan HP bisa panas.")
            .setNegativeButton("Batal", null)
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

    companion object {
        const val KEY_PROJECT = "project_name"
        private const val REQUEST_PICK = 1002
        private const val REQUEST_CUT = 1004
        private const val REQUEST_FILES = 1005
        private const val REQUEST_NOTIF = 1003
        private const val PREFS = "cukurmantep"
        private const val KEY_GLOSSARY = "glossary"
        private const val KEY_LANGUAGE = "video_language"
        private const val KEY_VIDEO = "video_uri"
        private const val KEY_RANGES = "cut_ranges"
        private const val KEY_REQUIREMENT = "campaign_requirement"
        private const val KEY_REQUIREMENT_FILES = "campaign_files"
        private const val KEY_ARCHIVED = "campaign_archived"
        private const val KEY_LINK = "video_link"
        private const val KEY_MANUAL = "cut_manual_mode"
        private const val KEY_AI_LENGTH = "ai_length"
        private const val KEY_AI_SECONDS = "ai_seconds"
        private const val KEY_ANSWER = "ai_answer"
        private const val KEY_PART_SECONDS = "part_seconds"
        private const val LONG_VIDEO_MS = 20L * 60 * 1000
        private const val END_SLACK_MS = 5_000L
        private const val PREVIEW_LINES = 6

        /** Nama di layar dan kode Whisper. */
        private val LANGUAGES = listOf("Indonesia" to "id", "Inggris" to "en", "Deteksi otomatis" to "auto")

        /** Nama di layar dan detik; 0 = bebas, -1 = isi sendiri. */
        private val AI_LENGTHS = listOf(
            "bebas, ikut syarat" to 0, "30 detik" to 30, "1 menit" to 60,
            "90 detik" to 90, "3 menit" to 180, "atur sendiri" to -1,
        )
    }
}
