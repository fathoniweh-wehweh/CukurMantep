package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList

/** Layar potong: memeriksa dan menggeser momen sebelum transkripsi. Tidak membuat file video. */
class CutActivity : Activity() {

    private lateinit var player: ExoPlayer
    private lateinit var overview: TimelineView
    private lateinit var detail: TimelineView
    private lateinit var info: TextView
    private lateinit var textInput: EditText
    private lateinit var minInput: EditText
    private lateinit var maxInput: EditText
    private lateinit var playButton: Button

    private val cuts = ArrayList<Cut>()
    private var selected = -1
    private var durationMs = 0L
    private var stopAt = 0L
    private var writtenText = ""
    private val ui = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            val now = player.currentPosition
            if (stopAt > 0 && now >= stopAt) {
                player.pause()
                stopAt = 0L
            }
            overview.playhead = now
            detail.playhead = now
            overview.invalidate()
            detail.invalidate()
            playButton.text = if (player.playWhenReady) "Jeda" else "Putar"
            showInfo()
            ui.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Potong klip"
        val uri = intent.data ?: return finish()
        durationMs = intent.getLongExtra(EXTRA_DURATION, 0L)
        val raw = intent.getStringExtra(EXTRA_RANGES) ?: ""
        cuts.addAll(CutList.parse(raw) ?: emptyList())

        val texture = TextureView(this)
        val screen = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(texture, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        }
        player = ExoPlayer.Builder(this).build()
        player.setVideoTextureView(texture)
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0 || screen.width == 0) return
                val ratio = size.width * size.pixelWidthHeightRatio / size.height
                val w = minOf(screen.width, (screen.height * ratio).toInt())
                texture.layoutParams = FrameLayout.LayoutParams(w, (w / ratio).toInt(), Gravity.CENTER)
            }

            override fun onPlayerError(error: PlaybackException) {
                toast("Video tidak bisa diputar: ${error.errorCodeName}")
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && durationMs <= 0) {
                    durationMs = player.duration
                    refresh()
                }
            }
        })
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()

        overview = TimelineView(this, draggable = false).apply {
            onSeek = { ms ->
                stopAt = 0L
                player.seekTo(ms)
                val i = cuts.indexOfFirst { ms >= it.startMs && ms <= it.endMs }
                if (i >= 0 && i != selected) {
                    selected = i
                    refresh()
                }
            }
        }
        detail = TimelineView(this, draggable = true).apply {
            onSeek = { ms ->
                stopAt = 0L
                player.seekTo(ms)
            }
            onEdge = { start, ms -> moveEdge(start, ms) }
            onRelease = { refresh(keepWindow = false) }
        }

        info = TextView(this)
        playButton = button("Putar") {
            stopAt = 0L
            if (player.playWhenReady) player.pause() else player.play()
        }
        val transport = row(
            button("-5 dtk") { player.seekTo(maxOf(0L, player.currentPosition - 5000)) },
            playButton,
            button("+5 dtk") { player.seekTo(player.currentPosition + 5000) },
        )
        val speeds = row(*(1..5).map { s -> button("${s}x") { player.setPlaybackSpeed(s.toFloat()) } }.toTypedArray())
        val edges = row(
            button("Awal = sini") { moveEdge(true, player.currentPosition); refresh() },
            button("Akhir = sini") { moveEdge(false, player.currentPosition); refresh() },
        )
        val manage = row(
            button("Putar clip") { playSelected() },
            button("+ Clip") { addCut() },
            button("Hapus") { removeCut() },
        )

        val prefs = getSharedPreferences("cukurmantep", MODE_PRIVATE)
        minInput = number(prefs.getInt(KEY_MIN, 0))
        maxInput = number(prefs.getInt(KEY_MAX, 0))
        val limits = row(label("Min dtk (0 = bebas)"), minInput, label("Maks dtk (0 = bebas)"), maxInput)

        textInput = EditText(this).apply {
            hint = "Tempel momen dari AI atau ketik: Clip 1 02:10-03:05 | judul"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
        }
        val apply = button("Terapkan teks") { applyText() }
        val done = button("Potong video") { finishWithCuts(cutNow = true) }
        Ui.style(done, main = true)
        val later = button("Simpan dulu (tambah subtitle nanti)") { finishWithCuts(cutNow = false) }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@CutActivity, 10)
            setPadding(pad, pad, pad, pad)
            addView(Ui.steps(this@CutActivity, 3))
            addView(screen, LinearLayout.LayoutParams(-1, Ui.dp(this@CutActivity, 200)))
            addView(info)
            addView(overview, LinearLayout.LayoutParams(-1, Ui.dp(this@CutActivity, 40)))
            addView(detail, LinearLayout.LayoutParams(-1, Ui.dp(this@CutActivity, 56)).apply {
                topMargin = Ui.dp(this@CutActivity, 8)
            })
            for (v in listOf<View>(transport, speeds, edges, manage, limits, textInput, apply, done, later)) addView(v)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(body)
        })
        if (cuts.isNotEmpty()) {
            selected = 0
            player.seekTo(cuts[0].startMs)
        }
        refresh()
    }

    private fun moveEdge(start: Boolean, ms: Long) {
        if (selected !in cuts.indices) return
        val moved = CutList.moveEdge(cuts, selected, start, ms, durationMs)
        cuts.clear()
        cuts.addAll(moved)
        player.seekTo(if (start) cuts[selected].startMs else cuts[selected].endMs)
        refresh(keepWindow = true)
    }

    private fun addCut() {
        val start = player.currentPosition / 1000 * 1000
        val end = if (durationMs > 0) minOf(start + 30_000, durationMs) else start + 30_000
        if (end - start < 1000) return toast("Sudah di ujung video.")
        val cut = Cut(start, end)
        cuts.add(cut)
        cuts.sortBy { it.startMs }
        selected = cuts.indexOf(cut)
        refresh()
    }

    private fun removeCut() {
        if (selected !in cuts.indices) return
        cuts.removeAt(selected)
        selected = minOf(selected, cuts.size - 1)
        refresh()
    }

    private fun playSelected() {
        val c = cuts.getOrNull(selected) ?: return toast("Pilih atau tambah clip dulu.")
        player.seekTo(c.startMs)
        stopAt = c.endMs
        player.play()
    }

    /** [keepWindow]: saat tepi digeser, skala tampilan dekat tidak boleh ikut bergerak. */
    private fun refresh(keepWindow: Boolean = false) {
        if (!keepWindow) {
            val current = cuts.getOrNull(selected)
            cuts.sortBy { it.startMs }
            selected = if (current == null) -1 else cuts.indexOf(current)
        }
        val end = maxOf(durationMs, cuts.maxOfOrNull { it.endMs } ?: 0L, 1L)
        overview.from = 0L
        overview.to = end
        if (!keepWindow) {
            val c = cuts.getOrNull(selected)
            detail.from = if (c == null) 0L else maxOf(0L, c.startMs - 30_000)
            detail.to = if (c == null) end else minOf(end, c.endMs + 30_000)
        }
        for (t in listOf(overview, detail)) {
            t.cuts = cuts.toList()
            t.selected = selected
            t.invalidate()
        }
        writtenText = CutList.format(cuts)
        textInput.setText(writtenText)
        showInfo()
    }

    private fun showInfo() {
        val now = CutList.time(player.currentPosition)
        val c = cuts.getOrNull(selected)
        info.text = if (c == null) "Posisi $now. Belum ada clip dipilih." else {
            val sec = (c.endMs - c.startMs) / 1000
            "Posisi $now. Clip ${selected + 1}: ${sec} dtk${warning(sec)}"
        }
    }

    private fun warning(sec: Long): String {
        val min = minInput.text.toString().toIntOrNull() ?: 0
        val max = maxInput.text.toString().toIntOrNull() ?: 0
        return when {
            sec < min -> " (terlalu pendek)"
            max > 0 && sec > max -> " (terlalu panjang)"
            else -> ""
        }
    }

    private fun applyText(): Boolean {
        val parsed = CutList.parse(textInput.text.toString())
        if (parsed == null || (durationMs > 0 && parsed.any { it.endMs > durationMs })) {
            toast("Waktu tidak terbaca atau melewati durasi video.")
            return false
        }
        cuts.clear()
        cuts.addAll(parsed)
        selected = if (cuts.isEmpty()) -1 else selected.coerceIn(0, cuts.size - 1)
        refresh()
        return true
    }

    private fun finishWithCuts(cutNow: Boolean) {
        // Teks yang diketik tetapi belum diterapkan tidak boleh hilang.
        if (textInput.text.toString() != writtenText && !applyText()) return
        val bad = cuts.indices.filter { warning((cuts[it].endMs - cuts[it].startMs) / 1000).isNotEmpty() }
        if (bad.isEmpty()) return save(cutNow)
        AlertDialog.Builder(this)
            .setTitle("Durasi di luar batas")
            .setMessage("Periksa clip ${bad.joinToString { "${it + 1}" }}.")
            .setNegativeButton("Perbaiki", null)
            .setPositiveButton("Tetap pakai") { _, _ -> save(cutNow) }
            .show()
    }

    private fun save(cutNow: Boolean) {
        getSharedPreferences("cukurmantep", MODE_PRIVATE).edit()
            .putInt(KEY_MIN, minInput.text.toString().toIntOrNull() ?: 0)
            .putInt(KEY_MAX, maxInput.text.toString().toIntOrNull() ?: 0)
            .apply()
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_RANGES, CutList.format(cuts)).putExtra(EXTRA_CUT_NOW, cutNow),
        )
        finish()
    }

    override fun onResume() {
        super.onResume()
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        player.pause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        Ui.style(this, main = false)
        textSize = 14f
        minWidth = 0
        minimumWidth = 0
    }

    private fun label(value: String) = TextView(this).apply { text = value }

    private fun number(value: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(value.toString())
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, Ui.dp(this@CutActivity, 6), 0, 0)
        for (v in views) {
            val weight = if (v is TextView && v !is Button && v !is EditText) 0f else 1f
            addView(v, LinearLayout.LayoutParams(if (weight > 0) 0 else -2, -2, weight))
        }
    }

    companion object {
        const val EXTRA_RANGES = "ranges"
        const val EXTRA_DURATION = "duration"
        const val EXTRA_CUT_NOW = "cut_now"
        private const val KEY_MIN = "cut_min_sec"
        private const val KEY_MAX = "cut_max_sec"
    }
}
