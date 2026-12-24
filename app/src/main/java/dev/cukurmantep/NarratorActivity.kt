package dev.cukurmantep

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Narator memakai suara bawaan HP (TextToSpeech), tanpa pustaka atau model tambahan di aplikasi. */
class NarratorActivity : Activity() {

    companion object {
        const val EXTRA_FOLDER = "folder"
        private const val GOOGLE = "com.google.android.tts"
    }

    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var listen: Button
    private lateinit var save: Button
    private lateinit var speed: SeekBar
    private var tts: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Narator"
        status = TextView(this).apply { text = "Menyiapkan suara..." }
        input = EditText(this).apply {
            hint = "Tulis naskah di sini"
            minLines = 5
            gravity = Gravity.TOP
            setText(getSharedPreferences("rekam_audio", MODE_PRIVATE).getString("naskah", ""))
        }
        // 0..10 berarti kecepatan 0,5x sampai 1,5x.
        speed = SeekBar(this).apply { max = 10; progress = 5 }
        listen = button("Dengarkan", true) { speak() }
        val stop = button("Stop", false) { tts?.stop() }
        save = button("Simpan jadi file", false) { export() }
        val engine = button("1. Pasang Google Speech Services", false) { openStore() }
        val download = button("2. Unduh suara Indonesia", false) {
            open(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(GOOGLE))
        }
        val settings = button("Pengaturan suara HP", false) { open(Intent("com.android.settings.TTS_SETTINGS")) }
        listen.isEnabled = false
        save.isEnabled = false
        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(Ui.card(this@NarratorActivity, "Naskah", input))
            addView(Ui.card(this@NarratorActivity, "Kecepatan bicara", speed))
            addView(Ui.card(this@NarratorActivity, "Suara", status, listen, stop, save, engine, download, settings))
        }
        setContentView(ScrollView(this).apply { addView(box) })
    }

    private fun button(label: String, main: Boolean, action: () -> Unit) = Button(this).apply {
        text = label
        Ui.style(this, main)
        setOnClickListener { action() }
    }

    override fun onResume() {
        super.onResume()
        // Dibuat ulang supaya suara yang baru diunduh langsung terbaca.
        tts?.shutdown()
        listen.isEnabled = false
        save.isEnabled = false
        // Pakai mesin Google bila terpasang, walau mesin utama HP lain.
        val google = runCatching { packageManager.getPackageInfo(GOOGLE, 0) }.isSuccess
        tts = TextToSpeech(
            applicationContext, { result -> runOnUiThread { ready(result) } }, if (google) GOOGLE else null,
        )
    }

    private fun ready(result: Int) {
        val engine = tts ?: return
        val language = if (result == TextToSpeech.SUCCESS) {
            engine.setLanguage(Locale("id", "ID"))
        } else {
            TextToSpeech.LANG_NOT_SUPPORTED
        }
        if (language < TextToSpeech.LANG_AVAILABLE) {
            status.text = "Suara Indonesia belum ada. Tekan tombol unduh di bawah."
            return
        }
        // Utamakan suara yang sudah terpasang dan tidak butuh internet.
        val offline = runCatching {
            engine.voices.orEmpty().firstOrNull {
                (it.locale.language == "id" || it.locale.language == "in") &&
                    !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
        }.getOrNull()
        if (offline != null) engine.voice = offline
        status.text = if (offline != null) "Siap (suara offline)" else "Siap, tapi mungkin butuh internet. Unduh suara offline."
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                if (id != null && id.endsWith(".wav")) store(id)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                runOnUiThread {
                    save.isEnabled = true
                    status.text = "Gagal membuat suara."
                }
            }
        })
        listen.isEnabled = true
        save.isEnabled = true
    }

    private fun script(): String? {
        val text = input.text.toString().trim()
        getSharedPreferences("rekam_audio", MODE_PRIVATE).edit().putString("naskah", text).apply()
        val max = TextToSpeech.getMaxSpeechInputLength()
        if (text.isEmpty()) status.text = "Naskah masih kosong."
        if (text.length > max) status.text = "Naskah terlalu panjang (maksimal $max huruf). Bagi jadi beberapa bagian."
        return text.takeIf { it.isNotEmpty() && it.length <= max }
    }

    private fun speak() {
        val text = script() ?: return
        tts?.setSpeechRate(0.5f + speed.progress / 10f)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dengar")
    }

    private fun export() {
        val text = script() ?: return
        val name = "narator-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".wav"
        tts?.setSpeechRate(0.5f + speed.progress / 10f)
        save.isEnabled = false
        status.text = "Membuat file..."
        if (tts?.synthesizeToFile(text, Bundle(), File(cacheDir, name), name) != TextToSpeech.SUCCESS) {
            save.isEnabled = true
            status.text = "Gagal membuat file."
        }
    }

    private fun store(name: String) {
        val folder = intent.getStringExtra(EXTRA_FOLDER) ?: return
        val ok = saveToDownloads(this, File(cacheDir, name), folder, name)
        runOnUiThread {
            save.isEnabled = true
            status.text = if (ok) "Tersimpan di $folder" else "Gagal menyimpan."
        }
    }

    private fun openStore() {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$GOOGLE"))
        runCatching { startActivity(market) }.onFailure {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$GOOGLE")))
        }
    }

    private fun open(target: Intent) {
        runCatching { startActivity(target) }.onFailure {
            status.text = "Tidak bisa dibuka. Di Pengaturan HP, cari: Text-to-speech."
        }
    }

    override fun onPause() {
        tts?.stop()
        super.onPause()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
