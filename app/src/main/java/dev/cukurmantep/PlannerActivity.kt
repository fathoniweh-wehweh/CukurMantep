package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.CaptionText
import dev.cukurmantep.plan.ClipLength
import dev.cukurmantep.plan.ClipOptions
import dev.cukurmantep.plan.DecodeResult
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.Plan
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlanRequest
import dev.cukurmantep.plan.PlanRequestBuilder
import dev.cukurmantep.plan.PlanSession
import dev.cukurmantep.plan.PlanSummary
import dev.cukurmantep.plan.PlanValidator
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SavedSession
import dev.cukurmantep.plan.ValidationResult
import java.io.File

/**
 * Layar M4, versi ringkas. Tanpa jaringan dan tanpa API key.
 *
 *  1) "Kirim ke AI"  : bagikan paket permintaan ke aplikasi AI pilihan (Gemini, ChatGPT, dst).
 *  2) Salin jawaban AI, kembali ke sini: kolom jawaban terisi otomatis (atau tempel manual).
 *  3) "Periksa jawaban": diterima lalu halaman edit subtitle terbuka, atau ditolak dan
 *     muncul dialog "Kirim koreksi ke AI" (maks 3 kali).
 *  4) Simpan di halaman edit, lalu "Potong video".
 *
 * Tombol lain hanya muncul saat dibutuhkan.
 */
class PlannerActivity : Activity() {

    private var saved: SavedSession? = null
    private var request: PlanRequest? = null
    private var session: PlanSession? = null
    private var lastCorrection: String = ""

    private lateinit var requestInfo: TextView
    private lateinit var sendButton: Button
    private lateinit var answerInput: EditText
    private lateinit var checkButton: Button
    private lateinit var correctionButton: Button
    private lateinit var resetButton: Button
    private lateinit var resultView: TextView
    private lateinit var exportButton: Button
    private lateinit var exportView: TextView

    private var hasPlan = false
    private var hasCampaign = false
    private var options = ClipOptions()
    private lateinit var lengthSpinner: Spinner
    private lateinit var countInfo: TextView
    private lateinit var stepView: TextView
    private lateinit var translateSpinner: Spinner
    private lateinit var videoInfo: TextView
    private lateinit var editButton: Button
    private lateinit var scroll: ScrollView
    private lateinit var subtitleCard: LinearLayout
    private lateinit var progress: ProgressBar
    private lateinit var customRow: LinearLayout
    private lateinit var urlInput: EditText
    private lateinit var styleBox: LinearLayout
    private lateinit var wishInput: EditText
    private lateinit var campaignCheck: CheckBox
    private lateinit var captionButton: Button
    private lateinit var persistentInput: EditText
    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            renderExport()
            ui.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "CukurMantep v" + (runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "?")

        saved = PlannerInputStore.loadInput(File(filesDir, PlannerInputStore.INPUT_FILE))
        val data = saved

        requestInfo = TextView(this).apply { textSize = 14f }
        options = loadOptions()
        val preset = ClipLength.PRESETS.indexOf(options.length)
        val minInput = secondsField("Minimal (detik)", savedSeconds(KEY_MIN, 60))
        val maxInput = secondsField("Maksimal (detik)", savedSeconds(KEY_MAX, 90))
        val watcher = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val min = minInput.text.toString().toIntOrNull() ?: return
                val max = maxInput.text.toString().toIntOrNull() ?: return
                if (min !in ClipLength.CUSTOM_SECONDS || max !in ClipLength.CUSTOM_SECONDS || min > max) return
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_MIN, min).putInt(KEY_MAX, max).apply()
                if (customRow.visibility == View.VISIBLE) changeOptions(options.copy(length = ClipLength.custom(min, max)))
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        }
        minInput.addTextChangedListener(watcher)
        maxInput.addTextChangedListener(watcher)
        val fields = LinearLayout(this).apply {
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(minInput, half)
            addView(maxInput, half)
        }
        customRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(fields)
            addView(TextView(this@PlannerActivity).apply {
                text = "Isi sama untuk durasi pas (mis. 120 dan 120)."
            })
            visibility = if (preset < 0) View.VISIBLE else View.GONE
        }
        val lengths = listOf("15-30 detik", "30-60 detik", "60-90 detik", "Atur sendiri")
        lengthSpinner = spinner(lengths.map { "Panjang klip: $it" }, if (preset < 0) ClipLength.PRESETS.size else preset) {
            val custom = it == ClipLength.PRESETS.size
            customRow.visibility = if (custom) View.VISIBLE else View.GONE
            val length = if (custom) savedCustom() else ClipLength.PRESETS[it]
            changeOptions(options.copy(length = length))
        }
        videoInfo = TextView(this).apply {
            textSize = 16f
            text = "Panjang video: " + (data?.let { PlanSummary.clock(it.videoDurationMs) } ?: "-")
        }
        countInfo = TextView(this).apply { textSize = 16f }
        sendButton = Button(this).apply {
            text = "Kirim ke AI"
            setOnClickListener { sendRequest(copyOnly = false) }
        }
        // Untuk AI yang dibuka lewat browser, yang tidak muncul di menu Bagikan.
        val copyButton = Button(this).apply {
            text = "Salin (untuk AI di browser)"
            isEnabled = data != null
            setOnClickListener {
                if (lastCorrection.isNotEmpty()) copyForBrowser(lastCorrection) else sendRequest(copyOnly = true)
            }
        }
        // Link dan permintaan disimpan per video, supaya link lama tidak terbawa ke video baru.
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val sameVideo = prefs.getString(KEY_URL_VIDEO, null) == data?.videoUri
        urlInput = EditText(this).apply {
            hint = "Link video, mis. YouTube (opsional)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            if (sameVideo) setText(prefs.getString(KEY_URL, ""))
        }
        wishInput = EditText(this).apply {
            hint = "Perintah untuk AI (opsional), mis. ambil bagian paling lucu"
            setText(prefs.getString(KEY_WISH, ""))
        }
        // Pilihan ini juga disimpan per video, sama seperti link.
        translateSpinner = spinner(
            listOf("Subtitle: sesuai ucapan", "Subtitle: terjemahkan ke Indonesia"),
            if (sameVideo && prefs.getBoolean(KEY_TRANSLATE, false)) 1 else 0,
        ) {}
        answerInput = EditText(this).apply {
            hint = "Jawaban AI: salin dari AI lalu kembali ke sini (terisi otomatis), atau tempel manual"
            minLines = 6
            maxLines = 12
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        checkButton = Button(this).apply {
            text = "Periksa jawaban"
            setOnClickListener { check() }
        }
        correctionButton = Button(this).apply {
            text = "Kirim perbaikan ke AI"
            visibility = View.GONE
            setOnClickListener { sendToAi(lastCorrection, false, false) }
        }
        resetButton = Button(this).apply {
            text = "Mulai ulang"
            visibility = View.GONE
            setOnClickListener { resetSession() }
        }
        resultView = TextView(this).apply {
            textSize = 15f
            setTextIsSelectable(true)
        }

        exportButton = Button(this).apply {
            setOnClickListener { toggleExport() }
        }
        exportView = TextView(this).apply {
            textSize = 15f
            setTextIsSelectable(true)
        }

        editButton = Button(this).apply {
            text = "Edit subtitle"
            setOnClickListener { openEditor() }
        }

        styleBox = buildStyleBox()
        styleBox.visibility = View.GONE
        val styleButton = Button(this).apply {
            text = "Gaya subtitle & teks atas"
            setOnClickListener {
                styleBox.visibility = if (styleBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        campaignCheck = CheckBox(this).apply {
            text = "Ada syarat kampanye (lampirkan file di chat AI)"
            isChecked = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_CAMPAIGN, false)
            setOnCheckedChangeListener { _, checked ->
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_CAMPAIGN, checked).apply()
                saved?.let {
                    if (!hasPlan) resetSession()
                    prepareRequest(it)
                }
            }
        }
        captionButton = Button(this).apply {
            text = "Salin caption"
            setOnClickListener { copyCaption() }
        }

        // Opsi yang jarang dipakai disembunyikan, tapi terbuka bila sudah ada isinya.
        val advanced = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(urlInput)
            addView(wishInput)
            val filled = urlInput.text.isNotEmpty() || wishInput.text.isNotEmpty()
            visibility = if (filled) View.VISIBLE else View.GONE
        }
        val advancedButton = Button(this).apply {
            fun label() = if (advanced.visibility == View.VISIBLE) "Tutup opsi lanjutan" else "Opsi lanjutan"
            text = label()
            setOnClickListener {
                advanced.visibility = if (advanced.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                text = label()
            }
        }

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { visibility = View.GONE }
        subtitleCard = Ui.card(this, "Hasil", styleButton, styleBox, captionButton, editButton, exportButton, progress, exportView)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@PlannerActivity, 12)
            setPadding(pad, pad, pad, pad)
            stepView = Ui.steps(this@PlannerActivity, 3)
            addView(stepView)
            addView(subtitleCard)
            // Klip manual tanpa transkrip: tidak ada yang bisa dikirim ke AI, jadi kartunya tidak ditampilkan.
            if (data != null && data.transcript.segments.isEmpty()) {
                addView(Ui.card(this@PlannerActivity, "Potongan", videoInfo, resultView))
            } else {
                addView(Ui.card(this@PlannerActivity, "Pengaturan klip", videoInfo, lengthSpinner, customRow, countInfo, requestInfo))
                addView(Ui.card(this@PlannerActivity, "Kirim ke AI", campaignCheck, translateSpinner, advancedButton, advanced, sendButton, copyButton))
                addView(Ui.card(this@PlannerActivity, "Jawaban AI", answerInput, checkButton, correctionButton, resetButton, resultView))
            }
        }
        for (b in listOf(sendButton, copyButton, checkButton, correctionButton, resetButton, editButton, exportButton, advancedButton, styleButton, captionButton)) {
            Ui.style(b, main = false)
        }
        scroll = ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        }
        setContentView(scroll)

        if (data == null) {
            requestInfo.visibility = View.VISIBLE
            requestInfo.text = "Teks video belum ada. Di layar utama, pilih video lalu tulis subtitle sampai selesai, " +
                "lalu tekan \"Lanjut: buat klip\"."
            sendButton.isEnabled = false
            checkButton.isEnabled = false
            countInfo.text = "Jumlah klip: -"
            return
        }

        prepareRequest(data)

        // Plan yang sudah diterima tetap bisa dipotong walau layar ini sempat ditutup.
        val stored = loadStoredPlan(data.videoDurationMs)
        if (stored != null) {
            hasPlan = true
            resetButton.visibility = View.VISIBLE
            showPlan(stored)
            // Datang dari tombol "Potong video" di editor: langsung mulai, sekali saja.
            if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_CUT_NOW, false) && !ExportState.running) {
                toggleExport()
            }
        }
    }

    /** Permintaan baru: rakit dengan isian terbaru, buang Plan dan jawaban lama. */
    private fun sendRequest(copyOnly: Boolean, confirmed: Boolean = false) {
        if (hasPlan && !confirmed) {
            AlertDialog.Builder(this)
                .setMessage("Rencana dan hasil edit subtitle yang tersimpan akan dibuang. Lanjutkan?")
                .setPositiveButton("Lanjutkan") { _, _ -> sendRequest(copyOnly, confirmed = true) }
                .setNegativeButton("Batal", null)
                .show()
            return
        }
        val data = saved ?: return
        val url = urlInput.text.toString().trim()
        if (url.isNotEmpty() && (!url.startsWith("https://") || url.any { it.isWhitespace() })) {
            return toast("Link harus diawali https:// dan tanpa spasi.")
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_URL, url)
            .putString(KEY_URL_VIDEO, data.videoUri)
            .putString(KEY_WISH, wishInput.text.toString())
            .putBoolean(KEY_TRANSLATE, translateSpinner.selectedItemPosition == 1)
            .apply()
        File(filesDir, PlannerInputStore.PLAN_FILE).delete()
        resetSession()
        prepareRequest(data)
        request?.let {
            val deliver = {
                if (!copyOnly) sendToAi(it.text, it.tooLargeToShare, it.tooLargeToCopy)
                else if (it.tooLargeToCopy) toast("Terlalu panjang untuk disalin.")
                else copyForBrowser(it.text)
            }
            if (!campaignCheck.isChecked) {
                deliver()
            } else {
                AlertDialog.Builder(this)
                    .setMessage("Di chat AI, lampirkan file syarat kampanye SEBELUM menekan kirim.")
                    .setPositiveButton("Mengerti") { _, _ -> deliver() }
                    .show()
            }
        }
    }

    private fun copyForBrowser(text: String) {
        clipboard().setPrimaryClip(ClipData.newPlainText("Permintaan", text))
        toast("Tersalin. Buka AI di browser, tempel, lalu salin jawabannya dan kembali ke sini.")
    }

    /** Rakit paket permintaan dan sesi baru sesuai pilihan klip saat ini. */
    private fun prepareRequest(data: SavedSession) {
        val schema = assets.open(SCHEMA_ASSET).bufferedReader().use { it.readText() }
        val req = PlanRequestBuilder.build(
            data.transcript, data.videoDurationMs, data.glossary, schema, options,
            urlInput.text.toString(), wishInput.text.toString(),
            translateToIndonesian = translateSpinner.selectedItemPosition == 1,
            hasCampaign = campaignCheck.isChecked,
            ranges = data.ranges,
        )
        request = req
        session = newSession(data)
        requestInfo.text = when {
            req.tooLargeToCopy -> "Video terlalu panjang untuk sekali kirim. Pakai video yang lebih pendek."
            req.isLong -> "Video panjang: chatbot gratis bisa menolak atau memotong jawaban."
            else -> ""
        }
        requestInfo.visibility = if (requestInfo.text.isEmpty()) View.GONE else View.VISIBLE
        sendButton.isEnabled = !req.tooLargeToCopy
        if (!hasPlan) showEstimate()
    }

    private fun newSession(data: SavedSession) =
        PlanSession(data.videoDurationMs, options = options, requireCampaign = campaignCheck.isChecked, ranges = data.ranges)

    /** Teks wajib dari kampanye mengisi kolom teks atas; dibersihkan lagi untuk video tanpa kampanye. */
    private fun applyCampaignText(plan: Plan) {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val campaign = plan.campaign
        if (campaign != null) {
            persistentInput.setText(campaign.persistentText)
        } else if (prefs.getBoolean(KEY_TEXT_FROM_CAMPAIGN, false)) {
            persistentInput.setText("")
        }
        prefs.edit().putBoolean(KEY_TEXT_FROM_CAMPAIGN, campaign != null).apply()
    }

    private fun copyCaption() {
        val data = saved ?: return
        val campaign = loadStoredPlan(data.videoDurationMs)?.campaign ?: return
        clipboard().setPrimaryClip(ClipData.newPlainText("Caption", CaptionText.post(campaign)))
        toast("Caption tersalin.")
    }

    /** Langsung potong. Bila syarat melarang editing AI, pengguna ditanya dulu. */
    private fun startAfterAccept(plan: Plan) {
        applyCampaignText(plan)
        val campaign = plan.campaign
        val notes = campaign?.todo.orEmpty().joinToString("\n") { "- $it" }
        if (campaign != null && campaign.aiBan.isNotBlank()) {
            AlertDialog.Builder(this)
                .setTitle("Syarat melarang editing AI")
                .setMessage("\"${campaign.aiBan}\"\n\nKlip ini dipilih oleh AI. Pastikan dulu ke penyelenggara.")
                .setPositiveButton("Tetap potong") { _, _ -> if (!ExportState.running) toggleExport() }
                .setNegativeButton("Jangan dulu", null)
                .show()
            return
        }
        if (!ExportState.running) toggleExport()
        if (notes.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("Perlu kamu lakukan").setMessage(notes)
                .setPositiveButton("Tutup", null).show()
        }
    }

    private fun showEstimate() {
        val data = saved ?: return
        val range = options.countRange(data.videoDurationMs)
        val estimate = if (range.first == range.last) "${range.last}" else "${range.first}-${range.last}"
        countInfo.text = "Jumlah klip: otomatis, perkiraan $estimate"
    }

    private fun showPlan(plan: Plan, note: String = "Rencana tersimpan.") {
        hasCampaign = plan.campaign != null
        countInfo.text = "Jumlah klip: ${plan.clips.size} (hasil dari AI)"
        resultView.text = note + "\n\n" + PlanSummary.describe(plan)
    }

    private fun openEditor() = startActivity(Intent(this, SubtitleEditorActivity::class.java))

    private fun spinner(items: List<String>, selected: Int, onPick: (Int) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(this@PlannerActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected.coerceAtLeast(0))
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = onPick(position)
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    /** Pilihan berubah: rakit permintaan baru. Rencana tersimpan baru dibuang saat "Kirim ke AI". */
    private fun changeOptions(new: ClipOptions) {
        if (new == options) return
        options = new
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putInt(KEY_LENGTH, ClipLength.PRESETS.indexOf(new.length))
            .apply()
        val data = saved ?: return
        if (!hasPlan) resetSession()
        prepareRequest(data)
    }

    private fun savedSeconds(key: String, fallback: Int): Int =
        getSharedPreferences(PREFS, MODE_PRIVATE).getInt(key, fallback)

    private fun savedCustom() = ClipLength.custom(savedSeconds(KEY_MIN, 60), savedSeconds(KEY_MAX, 90))

    /** Kolom angka kecil; label tetap terlihat sebagai hint saat kosong. */
    private fun secondsField(label: String, value: Int) = EditText(this).apply {
        hint = label
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(value.toString())
    }

    private fun loadOptions(): ClipOptions {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        // -1 = atur sendiri. Kunci baru, supaya pilihan versi lama tidak salah baca.
        val preset = prefs.getInt(KEY_LENGTH, 1)
        val length = ClipLength.PRESETS.getOrNull(preset) ?: savedCustom()
        return ClipOptions(length)
    }

    override fun onResume() {
        super.onResume()
        // Kembali dari halaman edit: ringkasan mengikuti rencana yang disimpan.
        val data = saved
        if (hasPlan && data != null) loadStoredPlan(data.videoDurationMs)?.let { showPlan(it) }
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        super.onPause()
    }

    private fun loadStoredPlan(durationMs: Long): Plan? {
        val file = File(filesDir, PlannerInputStore.PLAN_FILE)
        if (!file.isFile) return null
        val plan = (PlanJson.decode(file.readText()) as? DecodeResult.Ok)?.plan ?: return null
        return plan.takeIf { PlanValidator.validate(it, durationMs) == ValidationResult.Ok }
    }

    private fun renderExport() {
        val running = ExportState.running
        editButton.visibility = if (!running && hasPlan) View.VISIBLE else View.GONE
        captionButton.visibility = if (hasPlan && hasCampaign) View.VISIBLE else View.GONE
        exportButton.visibility = if (running || hasPlan) View.VISIBLE else View.GONE
        exportButton.text = if (running) "Batal potong" else "Potong video"
        if (exportView.text.toString() != ExportState.text) exportView.text = ExportState.text
        progress.visibility = if (running) View.VISIBLE else View.GONE
        val percent = ExportState.percent
        progress.isIndeterminate = percent < 0
        if (percent >= 0) progress.progress = percent
        highlightNextStep()
        Ui.showStep(stepView, if (running || hasPlan) 4 else 3)
    }

    /** Hanya satu tombol berwarna penuh: langkah yang sebaiknya ditekan sekarang. */
    private fun highlightNextStep() {
        val next = when {
            ExportState.running -> null
            hasPlan -> exportButton
            answerInput.text.isNotBlank() -> checkButton
            lastCorrection.isNotEmpty() -> correctionButton
            else -> sendButton
        }
        for (b in listOf(sendButton, checkButton, correctionButton, exportButton)) Ui.style(b, b === next)
    }

    /** Pilihan font, warna, dan efek subtitle, dengan contoh di atas latar abu-abu. */
    private fun buildStyleBox(): LinearLayout {
        var style = SubtitleStyle.load(this)
        val preview = ImageView(this).apply {
            setBackgroundColor(0xFF808080.toInt())
            adjustViewBounds = true
        }
        fun show() = preview.setImageBitmap(style.draw(this, "Contoh subtitle klip kamu", 640, 48f))
        fun change(new: SubtitleStyle) {
            style = new
            style.save(this)
            show()
        }
        show()
        persistentInput = EditText(this).apply {
            hint = "Teks wajib di atas video (boleh kosong)"
            filters = arrayOf(InputFilter.LengthFilter(HeaderLayout.MAX_PERSISTENT_CHARS))
            setText(HeaderText.load(this@PlannerActivity))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = HeaderText.save(this@PlannerActivity, s.toString())
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(persistentInput)
            addView(TextView(this@PlannerActivity).apply {
                text = "Tampil dari awal sampai akhir tiap klip. Bila ada teks di atas, " +
                    "subtitle posisi \"Atas\" dipindah ke bawah."
            })
            addView(spinner(SubtitleStyle.FONTS.map { "Font: ${it.label}" }, style.font) { change(style.copy(font = it)) })
            addView(spinner(SubtitleStyle.COLORS.map { "Warna: ${it.first}" }, style.color) { change(style.copy(color = it)) })
            addView(spinner(SubtitleStyle.EFFECTS.map { "Efek: $it" }, style.effect) { change(style.copy(effect = it)) })
            addView(spinner(SubtitleStyle.SIZES.map { "Ukuran: ${it.first}" }, style.size) { change(style.copy(size = it)) })
            addView(spinner(SubtitleStyle.POSITIONS.map { "Posisi: $it" }, style.position) { change(style.copy(position = it)) })
            addView(preview)
        }
    }

    private fun toggleExport() {
        if (ExportState.running) {
            ExportState.cancelRequested = true
            return
        }
        if (TranscribeState.running) return toast("Tunggu transkripsi selesai dulu.")
        if (saved?.videoUri.isNullOrEmpty()) {
            return toast("Video sumber belum tercatat. Pilih videonya lagi di layar utama.")
        }
        ExportState.begin()
        startForegroundService(Intent(this, ExportService::class.java))
        renderExport()
    }

    /** Saat pengguna kembali dari aplikasi AI, isi kolom jawaban dari clipboard (bila terlihat seperti JSON). */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || hasPlan || session == null || session?.isFinished == true) return
        if (answerInput.text.isNotBlank()) return
        val clip = readClipboard()
        if (clip.length >= MIN_ANSWER_CHARS && '{' in clip && '}' in clip && !clip.startsWith("=== INSTRUKSI") && !clip.startsWith("Plan ditolak")) {
            answerInput.setText(clip)
        }
    }

    private fun check() {
        val s = session ?: return
        if (s.isFinished) {
            resultView.text = "Sesi sudah selesai. Tekan \"Mulai ulang\" untuk mencoba lagi."
            return
        }
        when (val o = s.submit(answerInput.text.toString())) {
            PlanSession.Outcome.Empty -> {
                resultView.text = "Isi jawaban AI dulu."
            }
            is PlanSession.Outcome.Accepted -> {
                showFinished()
                val ok = PlannerInputStore.writeAtomic(
                    File(filesDir, PlannerInputStore.PLAN_FILE),
                    PlanJson.encode(o.plan),
                )
                hasPlan = ok
                if (!ExportState.running) ExportState.text = ""
                renderExport()
                showPlan(
                    o.plan,
                    (if (ok) "Rencana siap dan tersimpan." else "Rencana siap, tetapi gagal disimpan.") +
                        (if (o.subtitlesSplit > 0) "\n(${o.subtitlesSplit} subtitle terlalu panjang dipecah otomatis.)" else ""),
                )
                if (ok) {
                    scroll.scrollTo(0, 0)
                    startAfterAccept(o.plan)
                }
            }
            is PlanSession.Outcome.NeedsCorrection -> {
                lastCorrection = o.message
                correctionButton.visibility = View.VISIBLE
                resultView.text = "Jawaban AI belum pas (perbaikan ${o.number} dari ${o.max}):\n" +
                    errorLines(o.errors) +
                    "\n\nTekan \"Kirim perbaikan ke AI\", lalu salin jawaban barunya dan kembali ke sini."
                answerInput.setText("")
                AlertDialog.Builder(this)
                    .setTitle("Jawaban belum pas (${o.number} dari ${o.max})")
                    .setMessage(errorLines(o.errors) + "\n\nKirim perbaikan, salin jawaban barunya, lalu kembali ke sini.")
                    .setPositiveButton("Kirim perbaikan ke AI") { _, _ -> sendToAi(o.message, false, false) }
                    .setNegativeButton("Tutup", null)
                    .show()
            }
            is PlanSession.Outcome.Failed -> {
                showFinished()
                resultView.text = "Masih belum pas setelah ${o.correctionsUsed} perbaikan. Masalah terakhir:\n" +
                    errorLines(o.errors) +
                    "\n\nCoba chat AI baru (atau AI lain), lalu tekan \"Mulai ulang\"."
                AlertDialog.Builder(this).setMessage(resultView.text).setPositiveButton("Tutup", null).show()
            }
        }
    }

    private fun errorLines(errors: List<String>): String =
        errors.take(MAX_ERRORS_ON_SCREEN).joinToString("\n") { "- $it" } +
            (if (errors.size > MAX_ERRORS_ON_SCREEN) "\n- ...dan ${errors.size - MAX_ERRORS_ON_SCREEN} lainnya" else "")

    private fun showFinished() {
        correctionButton.visibility = View.GONE
        resetButton.visibility = View.VISIBLE
        lastCorrection = ""
    }

    private fun resetSession() {
        val data = saved ?: return
        hasPlan = false
        if (!ExportState.running) ExportState.text = ""
        renderExport()
        session = newSession(data)
        answerInput.setText("")
        resultView.text = ""
        correctionButton.visibility = View.GONE
        resetButton.visibility = View.GONE
        lastCorrection = ""
        showEstimate()
    }

    private fun clipboard() = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun readClipboard(): String {
        val clip = clipboard().primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(this)?.toString() ?: ""
    }

    /** Satu jalur kirim: Bagikan. Bila terlalu panjang untuk Bagikan, otomatis disalin ke clipboard. */
    private fun sendToAi(text: String, tooLargeToShare: Boolean, tooLargeToCopy: Boolean) {
        if (text.isEmpty()) return
        if (tooLargeToCopy) return toast("Terlalu panjang untuk dikirim.")
        if (tooLargeToShare) {
            clipboard().setPrimaryClip(ClipData.newPlainText("Permintaan", text))
            return toast("Terlalu panjang untuk Bagikan, sudah disalin. Tempel di aplikasi AI.")
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Kirim ke AI"))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_CUT_NOW = "cut_now"
        const val KEY_TEXT_FROM_CAMPAIGN = "text_from_campaign"
        private const val PREFS = "cukurmantep"
        private const val KEY_LENGTH = "clip_preset"
        private const val KEY_MIN = "clip_min_seconds"
        private const val KEY_MAX = "clip_max_seconds"
        private const val KEY_URL = "video_url"
        private const val KEY_URL_VIDEO = "video_url_for"
        private const val KEY_WISH = "ai_wish"
        private const val KEY_TRANSLATE = "translate_id"
        private const val KEY_CAMPAIGN = "has_campaign"
        private const val SCHEMA_ASSET = "plan.schema.json"
        private const val MAX_ERRORS_ON_SCREEN = 12
        private const val MIN_ANSWER_CHARS = 30
    }
}
