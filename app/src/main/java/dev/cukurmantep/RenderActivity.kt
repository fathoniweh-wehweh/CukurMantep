package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.CaptionText
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.PlanValidator

/** Langkah 5: render, sambil tetap bisa menonton video sumber untuk merencanakan potongan berikutnya. */
class RenderActivity : Activity() {

    private lateinit var player: ExoPlayer
    private lateinit var screen: VideoPreview
    private lateinit var timeline: TimelineView
    private lateinit var body: LinearLayout
    private lateinit var videoPane: LinearLayout
    private lateinit var sidePane: ScrollView
    private lateinit var position: TextView
    private lateinit var playButton: Button
    private lateinit var renderButton: Button
    private lateinit var editButton: Button
    private lateinit var captionButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView

    private var videoMs = 0L
    private var cuts: List<Cut> = emptyList()
    private var selected = 0
    private var stopAt = 0L
    private var hasCampaign = false
    private val ui = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            val now = player.currentPosition
            if (stopAt > 0 && now >= stopAt) {
                player.pause()
                stopAt = 0L
            }
            timeline.playhead = now
            timeline.invalidate()
            position.text = "Posisi ${CutList.time(now)}"
            playButton.text = if (player.playWhenReady) "Jeda" else "Putar"
            showState()
            ui.postDelayed(this, 300)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Render"
        // Dibaca dari simpanan, karena layar ini juga dibuka dari notifikasi.
        val prefs = ProjectFiles.prefs(this)
        val saved = prefs.getString(ProjectFiles.KEY_VIDEO, null) ?: return finish()
        val uri = Uri.parse(saved)
        cuts = CutList.parse(prefs.getString(RenderPlan.KEY_RANGES, "").orEmpty()).orEmpty()
        videoMs = Nav.duration(this, uri)
        if (cuts.isEmpty() || videoMs <= 0) return finish()
        Nav.attach(this, Nav.RENDER)

        screen = VideoPreview(this)
        player = ExoPlayer.Builder(this).build()
        player.setVideoTextureView(screen.texture)
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0) return
                screen.videoRatio = size.width * size.pixelWidthHeightRatio / size.height
                drawLayer()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Sebagian HP tidak sanggup memutar sambil merender; render tetap berjalan.
                toast("Video tidak bisa diputar sekarang: ${error.errorCodeName}")
            }
        })
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()

        timeline = TimelineView(this, draggable = false).apply {
            from = 0L
            to = maxOf(videoMs, 1L)
            cuts = this@RenderActivity.cuts
            onSeek = { ms ->
                stopAt = 0L
                player.seekTo(ms)
            }
        }
        position = TextView(this)
        playButton = button("Putar") {
            stopAt = 0L
            if (player.playWhenReady) player.pause() else player.play()
        }
        val transport = row(
            button("-30 dtk") { player.seekTo(maxOf(0L, player.currentPosition - 30_000)) },
            button("-5 dtk") { player.seekTo(maxOf(0L, player.currentPosition - 5000)) },
            playButton,
            button("+5 dtk") { player.seekTo(player.currentPosition + 5000) },
            button("+30 dtk") { player.seekTo(player.currentPosition + 30_000) },
        )

        renderButton = button("Mulai render") { toggleRender() }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        status = TextView(this).apply { setTextIsSelectable(true) }
        val keepRaw = CheckBox(this).apply {
            text = "Simpan juga potongan mentah (lebih lama)"
            isChecked = prefs.getBoolean(CutActivity.KEY_KEEP_RAW, true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(CutActivity.KEY_KEEP_RAW, on).apply() }
        }
        editButton = button("Edit subtitle") {
            RenderPlan.ensure(this, videoMs, language()) {
                startActivity(Intent(this, SubtitleEditorActivity::class.java))
            }
        }
        captionButton = button("Salin caption") { copyCaption() }
        val clips = column()
        cuts.forEachIndexed { i, cut ->
            clips.addView(button("Tonton klip ${i + 1}: ${CutList.time(cut.startMs)}-${CutList.time(cut.endMs)}") {
                selected = i
                timeline.selected = i
                drawLayer()
                player.seekTo(cut.startMs)
                stopAt = cut.endMs
                player.play()
            })
        }

        videoPane = column(screen, position, timeline, transport)
        timeline.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 36))
        sidePane = ScrollView(this).apply {
            addView(column(
                Ui.card(this@RenderActivity, "Render", keepRaw, renderButton, progress, status, editButton, captionButton),
                Ui.card(this@RenderActivity, "Klip", clips),
            ))
        }
        body = LinearLayout(this).apply {
            fitsSystemWindows = true
            val pad = Ui.dp(this@RenderActivity, 10)
            setPadding(pad, pad, pad, pad)
            addView(videoPane)
            addView(sidePane)
        }
        arrange(resources.configuration)
        setContentView(body)
        timeline.selected = 0
        player.seekTo(cuts[0].startMs)
    }

    private fun arrange(config: Configuration) {
        val wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        body.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (wide) {
            videoPane.layoutParams = LinearLayout.LayoutParams(0, -1, 1.3f)
            sidePane.layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = Ui.dp(this@RenderActivity, 10) }
        } else {
            videoPane.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            sidePane.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        screen.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::body.isInitialized) return
        Nav.attach(this, Nav.RENDER)
        arrange(newConfig)
    }

    private fun language() = ProjectFiles.prefs(this).getString("video_language", "id") ?: "id"

    private fun drawLayer() {
        screen.show(cuts.getOrNull(selected)?.title.orEmpty().take(PlanValidator.MAX_CONTEXT_CHARS))
    }

    private fun toggleRender() {
        if (ExportState.running) {
            AlertDialog.Builder(this)
                .setMessage("Batalkan render? Klip yang sudah selesai tetap tersimpan.")
                .setPositiveButton("Batalkan render") { _, _ -> ExportState.cancelRequested = true }
                .setNegativeButton("Lanjutkan render", null)
                .show()
            return
        }
        if (!TranscribeState.running) return prepare()
        AlertDialog.Builder(this)
            .setTitle("Transkripsi masih berjalan")
            .setMessage(
                "Render bersamaan dengan transkripsi bisa membuat HP panas, sangat lambat, macet, " +
                    "atau aplikasi ditutup Android karena RAM penuh. Kedua proses bisa gagal.\n\n" +
                    "Lebih aman menunggu transkripsi selesai.",
            )
            .setPositiveButton("Saya yakin, render") { _, _ -> prepare() }
            .setNegativeButton("Tunggu dulu", null)
            .show()
    }

    private fun prepare() = RenderPlan.ensure(this, videoMs, language()) {
        val ban = RenderPlan.load(this, videoMs)?.campaign?.aiBan.orEmpty()
        if (ban.isBlank()) {
            startRender()
        } else {
            AlertDialog.Builder(this)
                .setTitle("Syarat melarang editing AI")
                .setMessage("\"$ban\"\n\nKlip ini dipilih oleh AI. Pastikan dulu ke penyelenggara.")
                .setPositiveButton("Tetap render") { _, _ -> startRender() }
                .setNegativeButton("Jangan dulu", null)
                .show()
        }
    }

    private fun startRender() {
        if (ExportState.running) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1003)
        }
        ExportState.begin()
        startForegroundService(Intent(this, ExportService::class.java))
        showState()
    }

    private fun copyCaption() {
        val campaign = RenderPlan.load(this, videoMs)?.campaign ?: return
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Caption", CaptionText.post(campaign)))
        toast("Caption tersalin.")
    }

    private fun showState() {
        val running = ExportState.running
        renderButton.text = if (running) "Batalkan render" else "Mulai render"
        Ui.style(renderButton, main = !running)
        editButton.isEnabled = !running
        captionButton.visibility = if (hasCampaign) View.VISIBLE else View.GONE
        progress.visibility = if (running) View.VISIBLE else View.GONE
        val percent = ExportState.percent
        progress.isIndeterminate = percent < 0
        if (percent >= 0) progress.progress = percent
        if (status.text.toString() != ExportState.text) status.text = ExportState.text
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        if (!::screen.isInitialized) return
        hasCampaign = RenderPlan.load(this, videoMs)?.campaign != null
        screen.reload()
        drawLayer()
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        if (::player.isInitialized) player.pause()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        if (::player.isInitialized) player.prepare()
    }

    override fun onStop() {
        if (::player.isInitialized) player.stop()
        super.onStop()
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

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        for (v in views) addView(v)
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        for (v in views) addView(v, LinearLayout.LayoutParams(0, -2, 1f))
    }
}
