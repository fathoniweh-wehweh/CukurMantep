package dev.cukurmantep

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.ClipLength
import dev.cukurmantep.plan.ClipOptions
import dev.cukurmantep.plan.DecodeResult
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
 *  3) "Periksa jawaban": diterima, atau muncul tombol "Kirim koreksi ke AI" (maks 3 kali).
 *  4) "Potong video"   : muncul setelah Plan diterima.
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
    private var options = ClipOptions()
    private lateinit var lengthSpinner: Spinner
    private lateinit var countSpinner: Spinner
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
        lengthSpinner = spinner(ClipLength.entries.map { "Panjang klip: ${it.label}" }, options.length.ordinal) {
            changeOptions(options.copy(length = ClipLength.entries[it]))
        }
        countSpinner = spinner(ClipOptions.COUNTS.map { "Jumlah klip: $it" }, ClipOptions.COUNTS.indexOf(options.count)) {
            changeOptions(options.copy(count = ClipOptions.COUNTS[it]))
        }
        sendButton = Button(this).apply {
            text = "Kirim ke AI"
            setOnClickListener { request?.let { sendToAi(it.text, it.tooLargeToShare, it.tooLargeToCopy) } }
        }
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
            text = "Kirim koreksi ke AI"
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
            setPadding(0, 24, 0, 0)
            setTextIsSelectable(true)
        }

        exportButton = Button(this).apply {
            setOnClickListener { toggleExport() }
        }
        exportView = TextView(this).apply {
            textSize = 15f
            setTextIsSelectable(true)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(requestInfo)
            addView(exportButton)
            addView(exportView)
            addView(lengthSpinner)
            addView(countSpinner)
            addView(sendButton)
            addView(answerInput)
            addView(checkButton)
            addView(correctionButton)
            addView(resetButton)
            addView(resultView)
        }
        setContentView(ScrollView(this).apply { addView(root) })

        if (data == null) {
            requestInfo.text = "Belum ada transkrip. Pilih video di layar utama sampai selesai, " +
                "lalu tekan \"Lanjut: buat rencana\"."
            sendButton.isEnabled = false
            checkButton.isEnabled = false
            return
        }

        prepareRequest(data)

        // Plan yang sudah diterima tetap bisa dipotong walau layar ini sempat ditutup.
        val stored = loadStoredPlan(data.videoDurationMs)
        if (stored != null) {
            hasPlan = true
            resetButton.visibility = View.VISIBLE
            resultView.text = "Plan tersimpan.\n\n" + PlanSummary.describe(stored)
        }
    }

    /** Rakit paket permintaan dan sesi baru sesuai pilihan klip saat ini. */
    private fun prepareRequest(data: SavedSession) {
        val schema = assets.open(SCHEMA_ASSET).bufferedReader().use { it.readText() }
        val req = PlanRequestBuilder.build(data.transcript, data.videoDurationMs, data.glossary, schema, options)
        request = req
        session = PlanSession(data.videoDurationMs, options = options)
        requestInfo.text = buildString {
            append("${req.segmentCount} segmen, sekitar ${req.approxTokens} token.")
            if (req.isLong) append("\nPanjang: chatbot gratis bisa menolak atau memotong jawaban.")
            if (req.tooLargeToCopy) append("\nTerlalu panjang untuk satu permintaan; pakai video yang lebih pendek.")
        }
        sendButton.isEnabled = !req.tooLargeToCopy
    }

    private fun spinner(items: List<String>, selected: Int, onPick: (Int) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(this@PlannerActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected.coerceAtLeast(0))
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = onPick(position)
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    /** Pilihan berubah: Plan lama tidak berlaku lagi, minta yang baru ke AI. */
    private fun changeOptions(new: ClipOptions) {
        if (new == options) return
        options = new
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_LENGTH, new.length.name)
            .putInt(KEY_COUNT, new.count)
            .apply()
        val data = saved ?: return
        File(filesDir, PlannerInputStore.PLAN_FILE).delete()
        resetSession()
        prepareRequest(data)
    }

    private fun loadOptions(): ClipOptions {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val name = prefs.getString(KEY_LENGTH, null)
        val length = ClipLength.entries.firstOrNull { it.name == name } ?: ClipLength.MEDIUM
        val count = prefs.getInt(KEY_COUNT, 1).takeIf { it in ClipOptions.COUNTS } ?: 1
        return ClipOptions(length, count)
    }

    override fun onResume() {
        super.onResume()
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
        exportButton.visibility = if (running || hasPlan) View.VISIBLE else View.GONE
        exportButton.text = if (running) "Batal potong" else "Potong video"
        if (exportView.text.toString() != ExportState.text) exportView.text = ExportState.text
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
        if (clip.length >= MIN_ANSWER_CHARS && '{' in clip && '}' in clip && !clip.startsWith("=== INSTRUKSI")) {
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
                resultView.text = "Plan DITERIMA" + (if (ok) " dan disimpan." else ", tetapi gagal menyimpan.") +
                    (if (o.subtitlesSplit > 0) "\n(${o.subtitlesSplit} subtitle terlalu panjang dipecah otomatis.)" else "") +
                    "\n\n" + PlanSummary.describe(o.plan)
            }
            is PlanSession.Outcome.NeedsCorrection -> {
                lastCorrection = o.message
                correctionButton.visibility = View.VISIBLE
                resultView.text = "Plan DITOLAK (koreksi ${o.number}/${o.max}):\n" +
                    errorLines(o.errors) +
                    "\n\nTekan \"Kirim koreksi ke AI\", lalu salin jawaban barunya dan kembali ke sini."
                answerInput.setText("")
            }
            is PlanSession.Outcome.Failed -> {
                showFinished()
                resultView.text = "GAGAL setelah ${o.correctionsUsed} koreksi. Kesalahan terakhir:\n" +
                    errorLines(o.errors) +
                    "\n\nCoba chat AI baru (atau AI lain), lalu tekan \"Mulai ulang\"."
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
        session = PlanSession(data.videoDurationMs, options = options)
        answerInput.setText("")
        resultView.text = ""
        correctionButton.visibility = View.GONE
        resetButton.visibility = View.GONE
        lastCorrection = ""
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

    private companion object {
        const val PREFS = "cukurmantep"
        const val KEY_LENGTH = "clip_length"
        const val KEY_COUNT = "clip_count"
        const val SCHEMA_ASSET = "plan.schema.json"
        const val MAX_ERRORS_ON_SCREEN = 12
        const val MIN_ANSWER_CHARS = 30
    }
}
