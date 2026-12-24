package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.audio.WavWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs

/** Proyek rekam audio: rekam suara ke WAV, lalu putar atau hapus. */
class AudioActivity : Activity() {

    private lateinit var name: EditText
    private lateinit var status: TextView
    private lateinit var level: ProgressBar
    private lateinit var record: Button
    private lateinit var list: LinearLayout

    @Volatile private var recording = false
    private var worker: Thread? = null
    private var player: MediaPlayer? = null

    private val prefs by lazy { getSharedPreferences("rekam_audio", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Rekam audio"
        name = EditText(this).apply {
            hint = "Nama proyek"
            isSingleLine = true
            setText(prefs.getString("proyek", "podcast"))
        }
        status = TextView(this).apply { text = "Siap merekam"; textSize = 18f }
        level = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        record = Button(this).apply {
            text = "Mulai rekam"
            Ui.style(this, true)
            setOnClickListener { if (recording) stopRecording() else startRecording() }
        }
        val show = Button(this).apply {
            text = "Tampilkan rekaman proyek ini"
            Ui.style(this, false)
            setOnClickListener { refresh() }
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(Ui.card(this@AudioActivity, "Proyek", name, show))
            addView(Ui.card(this@AudioActivity, "Rekam", status, level, record))
            val narrator = Button(this@AudioActivity).apply {
                text = "Narator (teks jadi suara)"
                Ui.style(this, false)
                setOnClickListener { askNarrator() }
            }
            addView(Ui.card(this@AudioActivity, "Fitur narator", narrator))
            addView(Ui.card(this@AudioActivity, "Hasil rekaman", list))
        }
        setContentView(ScrollView(this).apply { addView(box) })
        refresh()
    }

    /** Folder per proyek di dalam Download. */
    private fun folder(): String {
        val clean = name.text.toString().replace(Regex("[^A-Za-z0-9 _-]"), "").trim()
        val project = clean.ifEmpty { "tanpa-nama" }
        prefs.edit().putString("proyek", project).apply()
        return "Download/CukurMantep/rekaman-audio/$project/"
    }

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (TranscribeState.running || ExportState.running) {
            return toast("Tunggu transkripsi atau render selesai dulu.")
        }
        stopPlayer()
        val rate = 48_000
        val size = maxOf(
            AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT),
            rate / 5,
        )
        val mic = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2,
            )
        } catch (e: Exception) {
            return toast("Mikrofon tidak bisa dibuka.")
        }
        if (mic.state != AudioRecord.STATE_INITIALIZED) {
            mic.release()
            return toast("Mikrofon tidak bisa dibuka.")
        }
        val target = folder()
        val fileName = "rekam-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".wav"
        val temp = File(cacheDir, fileName)
        recording = true
        record.text = "Berhenti"
        name.isEnabled = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        worker = thread {
            var error: String? = null
            var clipped = false
            try {
                WavWriter(temp, rate).use { wav ->
                    val buffer = ShortArray(rate / 10)
                    mic.startRecording()
                    while (recording) {
                        val n = mic.read(buffer, 0, buffer.size)
                        if (n < 0) error("Mikrofon berhenti")
                        wav.write(buffer, n)
                        var peak = 0
                        for (i in 0 until n) peak = maxOf(peak, abs(buffer[i].toInt()))
                        if (peak >= 32_000) clipped = true
                        val seconds = wav.samplesWritten / rate
                        val warning = if (clipped) "  (pernah pecah, jauhkan mik)" else ""
                        runOnUiThread {
                            level.progress = peak * 100 / 32_768
                            status.text = "Merekam %02d:%02d%s".format(seconds / 60, seconds % 60, warning)
                        }
                    }
                }
            } catch (e: Exception) {
                error = e.message
            } finally {
                mic.release()
            }
            // Rekaman yang sudah ada tetap disimpan walau mikrofon bermasalah.
            val saved = saveToDownloads(this, temp, target, fileName)
            runOnUiThread {
                recording = false
                record.text = "Mulai rekam"
                record.isEnabled = true
                name.isEnabled = true
                level.progress = 0
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                status.text = when {
                    !saved -> "Gagal menyimpan rekaman"
                    error != null -> "Berhenti karena masalah, sebagian tersimpan"
                    else -> "Tersimpan di $target"
                }
                refresh()
            }
        }
    }

    private fun stopRecording() {
        recording = false
        record.isEnabled = false
        status.text = "Menyimpan..."
    }

    private fun refresh() {
        list.removeAllViews()
        val downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        contentResolver.query(
            downloads,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            MediaStore.MediaColumns.RELATIVE_PATH + "=?",
            arrayOf(folder()),
            MediaStore.MediaColumns.DATE_ADDED + " DESC",
        )?.use {
            while (it.moveToNext()) {
                val uri = ContentUris.withAppendedId(downloads, it.getLong(0))
                addRow(it.getString(1), uri)
            }
        }
        if (list.childCount == 0) list.addView(TextView(this).apply { text = "Belum ada rekaman." })
    }

    private fun addRow(fileName: String, uri: Uri) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        row.addView(TextView(this).apply { text = fileName })
        val buttons = LinearLayout(this)
        fun button(label: String, action: () -> Unit) {
            val b = Button(this).apply {
                text = label
                Ui.style(this, false)
                setOnClickListener { if (recording) toast("Sedang merekam.") else action() }
            }
            buttons.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        button("Putar") { play(uri) }
        button("Stop") { stopPlayer() }
        button("Efek") {
            stopPlayer()
            startActivity(
                Intent(this, EffectActivity::class.java).setData(uri)
                    .putExtra(EffectActivity.EXTRA_FOLDER, folder())
                    .putExtra(EffectActivity.EXTRA_NAME, fileName),
            )
        }
        button("Hapus") {
            AlertDialog.Builder(this)
                .setMessage("Hapus $fileName?")
                .setPositiveButton("Hapus") { _, _ ->
                    stopPlayer()
                    contentResolver.delete(uri, null, null)
                    refresh()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
        row.addView(buttons)
        list.addView(row)
    }

    private fun play(uri: Uri) {
        stopPlayer()
        player = MediaPlayer.create(this, uri)?.apply {
            setOnCompletionListener { stopPlayer() }
            start()
        }
        if (player == null) toast("Rekaman tidak bisa diputar.")
    }

    private fun stopPlayer() {
        player?.release()
        player = null
    }

    private fun askNarrator() {
        if (recording) return toast("Sedang merekam.")
        AlertDialog.Builder(this)
            .setTitle("Peringatan lisensi")
            .setMessage(
                "Narator memakai suara bawaan HP. Gratis dicoba, tapi izin untuk video yang " +
                    "menghasilkan uang belum jelas. Pakai untuk belajar dan coba-coba saja. " +
                    "Suara Indonesia mungkin perlu diunduh lewat pengaturan HP.",
            )
            .setPositiveButton("Ya, lanjut") { _, _ ->
                startActivity(
                    Intent(this, NarratorActivity::class.java)
                        .putExtra(NarratorActivity.EXTRA_FOLDER, folder()),
                )
            }
            .setNegativeButton("Lewati", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        // Tidak merekam di latar belakang: simpan begitu layar ditinggal.
        if (recording) stopRecording()
        stopPlayer()
        super.onStop()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

/** Menyalin file sementara ke folder Download, lalu menghapus yang sementara. */
fun saveToDownloads(context: Context, temp: File, target: String, fileName: String, mime: String = "audio/x-wav"): Boolean {
    if (!temp.exists()) return false
    var uri: Uri? = null
    return try {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, target)
        }
        val item = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
        uri = item
        context.contentResolver.openOutputStream(item)!!.use { out -> temp.inputStream().use { it.copyTo(out) } }
        temp.delete()
        true
    } catch (e: Exception) {
        uri?.let { context.contentResolver.delete(it, null, null) }
        false
    }
}
