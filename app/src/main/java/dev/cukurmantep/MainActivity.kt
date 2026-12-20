package dev.cukurmantep

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import dev.cukurmantep.audio.AudioExtractor
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var status: TextView
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val button = Button(this).apply {
            text = "Pilih video (uji ekstraksi audio)"
            setOnClickListener { pickVideo() }
        }
        status = TextView(this).apply {
            text = "M2: pilih video untuk diekstrak ke WAV 16 kHz mono"
            textSize = 16f
            setPadding(0, 48, 0, 0)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(button)
            addView(status)
        }
        setContentView(root)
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
        if (requestCode != REQUEST_PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        extract(uri)
    }

    private fun extract(uri: Uri) {
        status.text = "Memproses..."
        worker.execute {
            val output = File(cacheDir, "audio16k.wav")
            val start = SystemClock.elapsedRealtime()
            val result = AudioExtractor().extract(
                context = this,
                source = uri,
                output = output,
                onProgress = { p -> runOnUiThread { status.text = "Mengekstrak audio... $p%" } },
                isCancelled = { isFinishing },
            )
            val tookSec = (SystemClock.elapsedRealtime() - start) / 1000.0
            runOnUiThread {
                status.text = when (result) {
                    is AudioExtractor.Result.Success ->
                        "Selesai dalam $tookSec dtk\n" +
                            "Durasi audio: ${result.durationMs / 1000.0} dtk\n" +
                            "Ukuran WAV: ${result.file.length() / 1024} KB"
                    is AudioExtractor.Result.Failure -> "Gagal: ${result.reason}"
                    AudioExtractor.Result.Cancelled -> "Dibatalkan"
                }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private companion object {
        const val REQUEST_PICK = 1001
    }
}
