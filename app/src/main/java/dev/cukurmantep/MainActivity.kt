package dev.cukurmantep

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.cukurmantep.audio.AudioExtractor
import dev.cukurmantep.audio.WavInfo
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SavedSession
import dev.cukurmantep.plan.ValidationResult
import dev.cukurmantep.transcribe.ModelManager
import dev.cukurmantep.transcribe.NativeWhisperEngine
import dev.cukurmantep.transcribe.Transcriber
import dev.cukurmantep.transcribe.TranscriptNormalizer
import dev.cukurmantep.transcribe.TranscriptValidator
import dev.cukurmantep.transcribe.WhisperModels
import dev.cukurmantep.transcribe.WhisperPrompts
import dev.cukurmantep.transcribe.WhisperTranscriber
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var glossaryInput: EditText
    private val worker = Executors.newSingleThreadExecutor()

    @Volatile private var cancelRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Layar ini hanya untuk uji; jaga layar tetap menyala selama proses panjang.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val extractButton = Button(this).apply {
            text = "M2: uji ekstraksi audio"
            setOnClickListener { pickVideo(REQUEST_PICK_EXTRACT) }
        }
        val transcribeButton = Button(this).apply {
            text = "M3: uji transkripsi (unduh model + Whisper)"
            setOnClickListener { pickVideo(REQUEST_PICK_TRANSCRIBE) }
        }
        val plannerButton = Button(this).apply {
            text = "M4: perencana (salin permintaan, tempel jawaban)"
            setOnClickListener { startActivity(Intent(this@MainActivity, PlannerActivity::class.java)) }
        }
        val cancelButton = Button(this).apply {
            text = "Batal"
            setOnClickListener { cancelRequested = true }
        }
        // Nama pembicara/channel dan istilah khas video; dimasukkan ke prompt Whisper (M3).
        val savedGlossary = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_GLOSSARY, "") ?: ""
        glossaryInput = EditText(this).apply {
            hint = "Glosarium (opsional): nama dan istilah, pisahkan dengan koma"
            setText(savedGlossary)
        }
        status = TextView(this).apply {
            text = "Pilih video untuk menguji."
            textSize = 15f
            setPadding(0, 32, 0, 0)
            setTextIsSelectable(true)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(extractButton)
            addView(transcribeButton)
            addView(plannerButton)
            addView(cancelButton)
            addView(glossaryInput)
            addView(status)
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun pickVideo(request: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, request)
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_PICK_EXTRACT -> extract(uri)
            REQUEST_PICK_TRANSCRIBE -> transcribe(uri)
        }
    }

    private fun show(text: String) = runOnUiThread { status.text = text }

    private fun extract(uri: Uri) {
        cancelRequested = false
        show("Memproses...")
        worker.execute {
            val output = File(cacheDir, "audio16k.wav")
            val start = SystemClock.elapsedRealtime()
            val result = AudioExtractor().extract(
                context = this,
                source = uri,
                output = output,
                onProgress = { p -> show("Mengekstrak audio... $p%") },
                isCancelled = { cancelRequested || isFinishing },
            )
            val tookSec = (SystemClock.elapsedRealtime() - start) / 1000.0
            show(
                when (result) {
                    is AudioExtractor.Result.Success ->
                        "Selesai dalam $tookSec dtk\n" +
                            "Durasi audio: ${result.durationMs / 1000.0} dtk\n" +
                            "Ukuran WAV: ${result.file.length() / 1024} KB"
                    is AudioExtractor.Result.Failure -> "Gagal: ${result.reason}"
                    AudioExtractor.Result.Cancelled -> "Dibatalkan"
                },
            )
        }
    }

    /** Alur uji M3: ekstrak audio -> pastikan model ada -> transkripsi -> normalisasi + validasi. */
    private fun transcribe(uri: Uri) {
        cancelRequested = false
        show("Memproses...")
        // Dibaca di thread UI (fungsi ini dipanggil dari onActivityResult), lalu disimpan untuk uji berikutnya.
        val glossaryRaw = glossaryInput.text.toString()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_GLOSSARY, glossaryRaw).apply()
        val glossary = WhisperPrompts.parseGlossary(glossaryRaw)
        worker.execute {
            val cancelled = { cancelRequested || isFinishing }
            val wav = File(cacheDir, "audio16k.wav")
            val timeStart = SystemClock.elapsedRealtime()

            // 1) Audio
            val extracted = AudioExtractor().extract(
                context = this,
                source = uri,
                output = wav,
                onProgress = { p -> show("1/3 Mengekstrak audio... $p%") },
                isCancelled = cancelled,
            )
            when (extracted) {
                is AudioExtractor.Result.Failure -> return@execute show("Gagal (audio): ${extracted.reason}")
                AudioExtractor.Result.Cancelled -> return@execute show("Dibatalkan")
                is AudioExtractor.Result.Success -> Unit
            }
            val audioSec = WavInfo.durationMs(wav) / 1000.0
            val afterAudio = SystemClock.elapsedRealtime()

            // 2) Model
            val spec = WhisperModels.DEFAULT
            var lastUpdate = 0L
            val model = ModelManager(File(filesDir, "models")).ensure(
                spec,
                onProgress = { done, total ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastUpdate > 300) {
                        lastUpdate = now
                        val totalText = if (total > 0) "${total / 1_000_000}" else "?"
                        show("2/3 Mengunduh model ${spec.id}... ${done / 1_000_000} / $totalText MB")
                    }
                },
                isCancelled = cancelled,
            )
            val modelFile = when (model) {
                is ModelManager.Result.Ready -> model.file
                is ModelManager.Result.Failure -> return@execute show("Gagal (model): ${model.reason}")
                ModelManager.Result.Cancelled -> return@execute show("Dibatalkan")
            }
            val afterModel = SystemClock.elapsedRealtime()

            // 3) Transkripsi
            val result = WhisperTranscriber(
                modelId = spec.id,
                engineFactory = { NativeWhisperEngine(modelFile, glossary = glossary) },
            ).transcribe(
                wav,
                onProgress = { p -> show("3/3 Transkripsi... $p%") },
                isCancelled = cancelled,
            )
            val transcript = when (result) {
                is Transcriber.Result.Success -> result.transcript
                is Transcriber.Result.Failure -> return@execute show("Gagal (transkripsi): ${result.reason}")
                Transcriber.Result.Cancelled -> return@execute show("Dibatalkan")
            }
            val afterTranscribe = SystemClock.elapsedRealtime()

            val durationMs = WavInfo.durationMs(wav)
            val clean = TranscriptNormalizer.normalize(transcript, durationMs)
            val validation = TranscriptValidator.validate(clean, durationMs)

            // Bahan untuk M4 (layar perencana): hanya disimpan bila transkrip valid.
            val savedForPlanner = validation == ValidationResult.Ok && PlannerInputStore.saveInput(
                File(filesDir, PlannerInputStore.INPUT_FILE),
                SavedSession(durationMs, glossary, clean),
            )

            val mem = Debug.MemoryInfo()
            Debug.getMemoryInfo(mem)
            val transcribeSec = (afterTranscribe - afterModel) / 1000.0

            val sb = StringBuilder()
            sb.append("Selesai. Model: ${spec.id}\n")
            sb.append("Glosarium: ${glossary.size} istilah\n")
            sb.append("Durasi audio: ${"%.1f".format(audioSec)} dtk\n")
            sb.append("Ekstrak audio: ${"%.1f".format((afterAudio - timeStart) / 1000.0)} dtk\n")
            sb.append("Siapkan model: ${"%.1f".format((afterModel - afterAudio) / 1000.0)} dtk\n")
            sb.append("Transkripsi: ${"%.1f".format(transcribeSec)} dtk")
            if (audioSec > 0) sb.append(" (${"%.2f".format(transcribeSec / audioSec)}x durasi audio)")
            sb.append("\nMemori (PSS): ${mem.totalPss / 1024} MB\n")
            sb.append("Segmen: ${clean.segments.size}\n")
            sb.append(
                when (validation) {
                    ValidationResult.Ok -> "Validasi: OK\n"
                    is ValidationResult.Rejected -> "Validasi DITOLAK:\n" + validation.errors.joinToString("\n") + "\n"
                },
            )
            if (savedForPlanner) sb.append("Tersimpan untuk M4 (tombol perencana).\n")
            sb.append("\n")
            for (s in clean.segments.take(MAX_SHOWN_SEGMENTS)) {
                val sec = s.startMs / 1000
                sb.append("[%02d:%02d] %s\n".format(sec / 60, sec % 60, s.text))
            }
            if (clean.segments.size > MAX_SHOWN_SEGMENTS) {
                sb.append("... (${clean.segments.size - MAX_SHOWN_SEGMENTS} segmen lagi)")
            }
            show(sb.toString())
        }
    }

    override fun onDestroy() {
        cancelRequested = true
        worker.shutdownNow()
        super.onDestroy()
    }

    private companion object {
        const val REQUEST_PICK_EXTRACT = 1001
        const val REQUEST_PICK_TRANSCRIBE = 1002
        const val MAX_SHOWN_SEGMENTS = 12
        const val PREFS = "cukurmantep"
        const val KEY_GLOSSARY = "glossary"
    }
}
