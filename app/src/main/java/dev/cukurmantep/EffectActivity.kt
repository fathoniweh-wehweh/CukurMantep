package dev.cukurmantep

import android.app.Activity
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import dev.cukurmantep.audio.EffectSettings
import dev.cukurmantep.audio.VoiceEffects
import java.io.File
import kotlin.concurrent.thread

/** Atur efek untuk satu rekaman. File asli tidak pernah ditimpa. */
class EffectActivity : Activity() {

    companion object {
        const val EXTRA_FOLDER = "folder"
        const val EXTRA_NAME = "name"
    }

    private val voices = listOf(
        "Asli" to 1f, "Lebih dalam" to 0.85f, "Sangat dalam" to 0.75f,
        "Lebih tinggi" to 1.2f, "Tinggi (mirip perempuan)" to 1.4f,
    )
    private lateinit var status: TextView
    private lateinit var group: RadioGroup
    private lateinit var keys: Spinner
    private val sliders = ArrayList<SeekBar>()
    private val heavy = ArrayList<Button>()
    private var player: MediaPlayer? = null
    private var visible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Efek suara"
        status = TextView(this).apply { text = intent.getStringExtra(EXTRA_NAME) }
        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val effects = listOf("Bersihkan bising", "Tebal", "Treble (jernih)", "Gema (echo)", "Studio (ruangan)")
            .flatMap { listOf(*slider(it)) }.toTypedArray()
        group = RadioGroup(this)
        voices.forEachIndexed { i, v ->
            group.addView(RadioButton(this).apply { id = i + 1; text = v.first })
        }
        group.check(1)
        val tune = slider("Auto-tune")
        val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        keys = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@EffectActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Semua nada") + names.flatMap { listOf("$it mayor", "$it minor") },
            )
        }
        val tidy = button("Isi otomatis: rapikan suara", false) { fill(40, 25, 25, 0, 10) }
        val reset = button("Kembalikan ke 0", false) { fill(0, 0, 0, 0, 0, 0); group.check(1) }
        val original = button("Dengarkan asli", false) { play(intent.data!!) }
        val preview = button("Dengarkan hasil", true) { run(false) }
        val save = button("Simpan sebagai file baru", false) { run(true) }
        val stop = button("Stop", false) { stopPlayer() }
        heavy.add(preview)
        heavy.add(save)
        box.addView(Ui.card(this, "Efek", tidy, *effects, reset))
        box.addView(Ui.card(this, "Auto-tune (untuk nyanyian)", *tune, keys))
        box.addView(Ui.card(this, "Jenis suara", group))
        box.addView(Ui.card(this, "Hasil", status, original, preview, stop, save))
        setContentView(ScrollView(this).apply { addView(box) })
    }

    private fun slider(name: String): Array<android.view.View> {
        val label = TextView(this).apply { text = "$name: 0%" }
        val bar = SeekBar(this).apply { max = 100 }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                label.text = "$name: $value%"
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        sliders.add(bar)
        return arrayOf(label, bar)
    }

    private fun fill(vararg values: Int) = values.forEachIndexed { i, v -> sliders[i].progress = v }

    private fun button(label: String, main: Boolean, action: () -> Unit) = Button(this).apply {
        text = label
        Ui.style(this, main)
        setOnClickListener { action() }
    }

    private fun run(save: Boolean) {
        if (TranscribeState.running || ExportState.running) {
            status.text = "Tunggu transkripsi atau render selesai dulu."
            return
        }
        stopPlayer()
        val v = sliders.map { it.progress }
        val key = keys.selectedItemPosition - 1
        val settings = EffectSettings(
            v[0], v[1], v[2], v[3], v[4], voices[group.checkedRadioButtonId - 1].second,
            tune = v[5], root = if (key < 0) -1 else key / 2, minor = key >= 0 && key % 2 == 1,
        )
        val base = intent.getStringExtra(EXTRA_NAME).orEmpty().removeSuffix(".wav")
        val name = "$base-efek-${System.currentTimeMillis() / 1000}.wav"
        val output = File(cacheDir, if (save) name else "pratinjau.wav")
        heavy.forEach { it.isEnabled = false }
        status.text = "Memproses..."
        thread {
            val ok = try {
                VoiceEffects.process(contentResolver.openInputStream(intent.data!!)!!, output, settings)
                !save || saveToDownloads(this, output, intent.getStringExtra(EXTRA_FOLDER)!!, name)
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                heavy.forEach { it.isEnabled = true }
                status.text = when {
                    !ok -> "Gagal memproses rekaman."
                    save -> "Tersimpan: $name"
                    else -> "Memutar hasil"
                }
                if (ok && !save && visible) play(Uri.fromFile(output))
            }
        }
    }

    private fun play(uri: Uri) {
        stopPlayer()
        player = MediaPlayer.create(this, uri)?.apply { start() }
    }

    private fun stopPlayer() {
        player?.release()
        player = null
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onStop() {
        visible = false
        stopPlayer()
        super.onStop()
    }
}
