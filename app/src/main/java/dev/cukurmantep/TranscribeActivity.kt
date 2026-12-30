package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.AiSubtitle
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SavedSession
import dev.cukurmantep.transcribe.Segment
import dev.cukurmantep.transcribe.Transcript
import dev.cukurmantep.transcribe.TranscriptNormalizer
import dev.cukurmantep.transcribe.WhisperPrompts
import java.io.File
import dev.cukurmantep.plan.RenderedClip
import dev.cukurmantep.plan.TranscriptMerge

/** Langkah 4: transkrip per klip (opsional) dan periksa teks. */
class TranscribeActivity : Activity() {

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
    private lateinit var linkSendButton: Button
    private lateinit var linkPasteButton: Button
    private lateinit var linkInfo: TextView
    private var link = ""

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
        aiButton = button("Bantuan AI untuk clip ini (bila banyak yang salah)") { review(askAi = true) }

        link = prefs.getString(ProjectFiles.KEY_LINK, "").orEmpty().trim()
        linkSendButton = button("1. Kirim link ke AI") { sendLink() }
        linkPasteButton = button("2. Tempel subtitle dari AI") { pasteSubtitles() }
        linkInfo = TextView(this).apply { textSize = 13f }
        val linkBlock = linkBlock()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@TranscribeActivity, 12)
            setPadding(pad, pad, pad, pad)
            addView(Ui.card(this@TranscribeActivity, "Glosarium", glossaryInput))
            addView(Ui.card(
                this@TranscribeActivity, "Siap transkrip",
                clipList, emptyInfo, linkBlock, transcribeButton, reviewButton, aiButton, sendButton,
                progress, elapsed, cancelButton, status,
            ))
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

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onBackPressed() = StepLock.confirm(this, Nav.PROJECT) { finish() }

    override fun onPause() {
        ui.removeCallbacks(tick)
        if (::glossaryInput.isInitialized) saveInputs()
        super.onPause()
    }

    private fun saveInputs() {
        ProjectFiles.prefs(this).edit()
            .putString(KEY_GLOSSARY, glossaryInput.text.toString())
            .putString(KEY_LANGUAGE, LANGUAGE)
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
        emptyInfo.text = if (clips.isEmpty()) "Semua clip sudah dikirim ke Render clip." else ""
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
        aiButton.isEnabled = done && idle
        val hasLink = link.startsWith("https://")
        linkSendButton.isEnabled = clip != null && idle && hasLink
        linkPasteButton.isEnabled = clip != null && idle && hasLink
        linkInfo.text = if (hasLink) {
            "AI membuat subtitle clip terpilih langsung dari link, tanpa transkrip di HP. " +
                "Tidak semua AI dan video bisa. Cocokkan hasilnya di Render clip."
        } else {
            "Belum ada link video. Isi di Sarat untuk memakai cara ini."
        }
        sendButton.isEnabled = clip != null && idle
        Ui.style(transcribeButton, main = !done)
        Ui.style(sendButton, main = done)
    }

    /** Blok biru muda: cara yang disarankan bila punya link. Tulisannya tetap gelap. */
    private fun linkBlock() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this@TranscribeActivity, 10)
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#E3F2FD"))
            cornerRadius = Ui.dp(this@TranscribeActivity, 10).toFloat()
        }
        addView(TextView(this@TranscribeActivity).apply {
            text = "Disarankan bila punya link video"
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        addView(linkInfo)
        addView(linkSendButton)
        addView(linkPasteButton)
    }

    private fun glossaryTerms() = WhisperPrompts.parseGlossary(glossaryInput.text.toString())

    private fun sendLink() {
        val clip = picked() ?: return
        saveInputs()
        val prompt = AiSubtitle.prompt(link, clip.startMs, clip.endMs, glossaryTerms())
        clipboard().setPrimaryClip(ClipData.newPlainText("Permintaan", prompt))
        toast("Perintah tersalin. Salin jawaban AI, kembali ke sini, tekan tombol 2.")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, prompt)
        }
        startActivity(Intent.createChooser(send, "Kirim ke AI"))
    }

    private fun pasteSubtitles() {
        val clip = picked() ?: return
        val item = clipboard().primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        val answer = item?.coerceToText(this)?.toString().orEmpty()
        val cut = Cut(clip.startMs, clip.endMs)
        when (val r = AiSubtitle.parse(answer, clip.startMs, clip.endMs)) {
            is AiSubtitle.Result.Error -> AlertDialog.Builder(this)
                .setTitle("Jawaban belum bisa dipakai")
                .setMessage(r.message)
                .setPositiveButton("Tutup", null)
                .show()
            is AiSubtitle.Result.Ok -> {
                val warnings = ArrayList<String>()
                if (r.coverage < MIN_COVERAGE) warnings.add("Subtitle hanya menutup sebagian kecil clip.")
                if (RenderPlan.transcribed(RenderPlan.session(this, videoUri.toString()), cut)) {
                    warnings.add("Teks clip ini yang sudah ada akan diganti.")
                }
                if (warnings.isEmpty()) return saveSubtitles(cut, r.segments)
                AlertDialog.Builder(this)
                    .setMessage(warnings.joinToString("\n") + " Lanjutkan?")
                    .setPositiveButton("Lanjutkan") { _, _ -> saveSubtitles(cut, r.segments) }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        }
    }

    /** Disimpan sama seperti hasil transkripsi di HP, lalu dibuka untuk diperiksa. */
    private fun saveSubtitles(cut: Cut, segments: List<Segment>) {
        if (TranscribeState.running || ExportState.running) return toast("Tunggu proses yang berjalan selesai dulu.")
        if (ConvertState.running) return toast("Tunggu konversi selesai dulu.")
        saveInputs()
        val old = RenderPlan.session(this, videoUri.toString())
        val oldText = old?.transcript?.segments.orEmpty()
        val range = listOf(cut.startMs..cut.endMs)
        val merged = TranscriptNormalizer.normalize(
            Transcript(LANGUAGE, "ai-link", TranscriptMerge.segments(oldText, segments, range)), videoMs,
        )
        val done = TranscriptMerge.ranges(if (oldText.isEmpty()) emptyList() else old?.ranges.orEmpty(), range, videoMs)
        val saved = PlannerInputStore.saveInput(
            File(filesDir, PlannerInputStore.INPUT_FILE),
            SavedSession(videoMs, glossaryTerms(), merged, videoUri.toString(), done),
        )
        if (!saved) return toast("Gagal menyimpan. Cek ruang penyimpanan.")
        // Rencana milik video lain dibuang; klip ini disusun ulang dari teks barunya.
        if (old == null) File(filesDir, PlannerInputStore.PLAN_FILE).delete()
        else RenderPlan.forget(this, cut.startMs..cut.endMs)
        showClips()
        review()
    }

    private fun clipboard() = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager

    private fun review(askAi: Boolean = false) {
        val clip = picked() ?: return
        saveInputs()
        RenderPlan.ensure(this, videoMs, LANGUAGE) {
            startActivity(
                Intent(this, SubtitleEditorActivity::class.java)
                    .putExtra(SubtitleEditorActivity.EXTRA_START, clip.startMs)
                    .putExtra(SubtitleEditorActivity.EXTRA_END, clip.endMs)
                    .putExtra(SubtitleEditorActivity.EXTRA_ASK_AI, askAi),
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
        RenderPlan.ensure(this, videoMs, LANGUAGE) {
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
        glossaryInput.isEnabled = !running
    }

    private fun start(cut: Cut) {
        if (TranscribeState.running) return
        // Satu pekerjaan berat saja dalam satu waktu (RAM 4 GB).
        if (ExportState.running) return toast("Tunggu render selesai dulu.")
        if (ConvertState.running) return toast("Tunggu konversi selesai dulu.")
        // Android 13+ butuh izin notifikasi agar progres terlihat saat aplikasi ditinggal.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIF)
        }
        saveInputs()
        val clip = ClipStore.available(this).firstOrNull { it.startMs == cut.startMs && it.endMs == cut.endMs }
            ?: return toast("File klip sudah tidak ada. Render ulang di Motong.")
        TranscribeState.begin()
        val service = Intent(this, TranscribeService::class.java).apply {
            data = videoUri
            putExtra(TranscribeService.EXTRA_GLOSSARY, glossaryInput.text.toString())
            putExtra(TranscribeService.EXTRA_LANGUAGE, LANGUAGE)
            putExtra(TranscribeService.EXTRA_RANGES, CutList.format(listOf(cut)))
            putExtra(TranscribeService.EXTRA_CLIP_FILE, clip.file)
            putExtra(TranscribeService.EXTRA_OFFSET, clip.startMs)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startForegroundService(service)
        render()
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
        const val LANGUAGE = "id"
        const val MIN_COVERAGE = 0.3
    }
}
