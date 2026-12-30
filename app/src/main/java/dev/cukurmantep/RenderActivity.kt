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
import dev.cukurmantep.plan.ClipFlow
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.Subtitle
import dev.cukurmantep.plan.SubtitleCues
import dev.cukurmantep.plan.PlanValidator
import dev.cukurmantep.plan.RenderedClip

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
    private lateinit var clipList: ClipList
    private lateinit var emptyInfo: TextView
    private lateinit var backButton: Button
    private lateinit var captionButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView

    private var videoMs = 0L
    private var cuts: List<Cut> = emptyList()
    private var selected = 0
    private var stopAt = 0L
    private var hasCampaign = false
    private var clips: List<RenderedClip> = emptyList()
    private var subtitles: List<Subtitle> = emptyList()
    private var drawn = ""
    private var wasRunning = false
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
            showSubtitle()
            ui.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Render clip"
        // Dibaca dari simpanan, karena layar ini juga dibuka dari notifikasi.
        val prefs = ProjectFiles.prefs(this)
        val saved = prefs.getString(ProjectFiles.KEY_VIDEO, null) ?: return finish()
        val uri = Uri.parse(saved)
        videoMs = Nav.duration(this, uri)
        if (videoMs <= 0) return finish()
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

        renderButton = button("Render clip ini") { toggleRender() }
        // Pilihan alur yang berbeda tiap klip.
        val flow = ClipFlowStore.load(this)
        val imageButton = button("Gambar awal klip ini") { withPlan { pickImage() } }
        imageButton.visibility =
            if (!ProjectType.editor(this) && ClipFlowStore.images(this).isNotEmpty()) View.VISIBLE else View.GONE
        val teaserButton = button("Momen cuplikan klip ini") { withPlan { pickTeaser {} } }
        teaserButton.visibility =
            if (!ProjectType.editor(this) && flow.hook == ClipFlow.HOOK_TEASER) View.VISIBLE else View.GONE
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        status = TextView(this).apply { setTextIsSelectable(true) }
        clipList = ClipList(this) { pick(it) }
        emptyInfo = TextView(this).apply { text = "Belum ada clip. Kirim dari Transkrip." }
        backButton = button("Kembalikan ke transkrip") {
            clips.getOrNull(selected)?.let {
                ClipStore.setApproved(this, it.file, false)
                showClips()
            }
        }
        captionButton = button("Salin caption") { copyCaption() }

        videoPane = column(screen, position, timeline, transport)
        timeline.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 36))
        sidePane = ScrollView(this).apply {
            addView(column(
                Ui.card(
                    this@RenderActivity, "Siap render",
                    clipList, emptyInfo, imageButton, teaserButton, renderButton, progress, status, backButton, captionButton,
                ),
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
        showClips()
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
        val title = cuts.getOrNull(selected)?.title.orEmpty().take(PlanValidator.MAX_CONTEXT_CHARS)
        drawn = subtitleNow()
        screen.show(title, drawn)
    }

    /** Gambar ulang hanya saat teksnya berganti, supaya tetap ringan. */
    private fun showSubtitle() {
        if (subtitleNow() != drawn) drawLayer()
    }

    private fun subtitleNow(): String {
        val cut = cuts.getOrNull(selected) ?: return ""
        val now = player.currentPosition
        val text = SubtitleCues.textAt(subtitles, now)
        // Saat diam di awal clip, ucapan belum mulai; tampilkan baris pertama sebagai contoh.
        if (text.isEmpty() && !player.playWhenReady && now <= cut.startMs + 500) {
            return subtitles.firstOrNull { it.startMs >= cut.startMs && it.startMs < cut.endMs }?.text.orEmpty()
        }
        return text
    }

    private fun showClips() {
        val all = ClipStore.available(this)
        clips = all.filter { it.approved }
        cuts = clips.map { Cut(it.startMs, it.endMs, it.title) }
        selected = selected.coerceIn(0, maxOf(0, clips.size - 1))
        clipList.show(
            clips.map {
                val done = if (it.done.isEmpty()) "" else " \u2713 jadi"
                "Clip siap render ${all.indexOf(it) + 1}  ${CutList.time(it.startMs)}-${CutList.time(it.endMs)}$done"
            },
            selected,
        )
        emptyInfo.visibility = if (clips.isEmpty()) View.VISIBLE else View.GONE
        timeline.cuts = cuts
        subtitles = RenderPlan.load(this, videoMs)?.clips?.flatMap { it.subtitles }.orEmpty().sortedBy { it.startMs }
        pick(selected)
    }

    private fun pick(index: Int) {
        selected = index
        timeline.selected = index
        timeline.invalidate()
        drawLayer()
        val cut = cuts.getOrNull(index) ?: return
        stopAt = 0L
        player.pause()
        player.seekTo(cut.startMs)
    }

    private fun toggleRender() {
        if (ExportState.running) {
            AlertDialog.Builder(this)
                .setMessage("Batalkan render?")
                .setPositiveButton("Batalkan render") { _, _ -> ExportState.cancelRequested = true }
                .setNegativeButton("Lanjutkan render", null)
                .show()
            return
        }
        // Satu pekerjaan berat saja dalam satu waktu (RAM 4 GB).
        if (TranscribeState.running) return toast("Tunggu transkrip selesai dulu.")
        if (ConvertState.running) return toast("Tunggu konversi selesai dulu.")
        val clip = clips.getOrNull(selected) ?: return
        if (clip.done.isEmpty()) return prepare(clip.file)
        AlertDialog.Builder(this)
            .setMessage("Clip ini sudah pernah dirender. Render ulang?")
            .setPositiveButton("Render ulang") { _, _ -> prepare(clip.file) }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Klip di rencana untuk klip yang dipilih. */
    private fun planned(): dev.cukurmantep.plan.Clip? {
        val file = clips.getOrNull(selected) ?: return null
        return RenderPlan.load(this, videoMs)?.clips
            ?.firstOrNull { it.startMs >= file.startMs && it.endMs <= file.endMs }
    }

    private fun withPlan(then: () -> Unit) {
        if (ExportState.running) return toast("Tunggu render selesai dulu.")
        if (clips.getOrNull(selected) == null) return toast("Pilih klip dulu.")
        RenderPlan.ensure(this, videoMs, language(), then)
    }

    private fun pickImage() {
        val clip = planned() ?: return
        val images = ClipFlowStore.images(this)
        val names = images.indices.map { "Gambar ${it + 1}" } + "Tanpa gambar"
        val now = images.indexOf(ClipFlowStore.imageFor(this, clip.startMs)).let { if (it < 0) images.size else it }
        AlertDialog.Builder(this)
            .setTitle("Gambar awal klip ini")
            .setSingleChoiceItems(names.toTypedArray(), now) { dialog, i ->
                dialog.dismiss()
                ClipFlowStore.pickImage(this, clip.startMs, images.getOrNull(i).orEmpty())
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Cuplikan mulai dari salah satu baris ucapan di klip ini. */
    private fun pickTeaser(then: () -> Unit) {
        val clip = planned() ?: return
        val flow = ClipFlowStore.load(this)
        val length = clip.endMs - clip.startMs
        val lines = clip.subtitles.sortedBy { it.startMs }
        // Tanpa subtitle: pilih titik tiap 5 detik.
        val choices: List<Pair<Long, String>> =
            if (lines.isNotEmpty()) lines.map { (it.startMs - clip.startMs) to it.text }
            else (0L until length step 5000).map { it to "" }
        AlertDialog.Builder(this)
            .setTitle("Cuplikan mulai dari mana?")
            .setItems(choices.map { "${CutList.time(maxOf(0L, it.first))}  ${it.second}" }.toTypedArray()) { _, i ->
                ClipFlowStore.pickTeaser(this, clip.startMs, flow.teaserStart(choices[i].first, length))
                toast("Cuplikan klip ini tersimpan.")
                then()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Pastikan cuplikan sudah dipilih dan durasi hasil tidak melewati batas kampanye. */
    private fun checkFlow(go: () -> Unit) {
        val clip = planned()
        if (clip == null || ProjectType.editor(this)) return go()
        val flow = ClipFlowStore.load(this)
        if (flow.hook == ClipFlow.HOOK_TEASER && ClipFlowStore.teaser(this, clip.startMs) == null) {
            return pickTeaser { checkFlow(go) }
        }
        val total = flow.total(clip.endMs - clip.startMs, ClipFlowStore.imageFor(this, clip.startMs) != null)
        val max = (RenderPlan.load(this, videoMs)?.campaign?.maxSeconds ?: 0) * 1000L
        if (max <= 0 || total <= max) return go()
        AlertDialog.Builder(this)
            .setTitle("Melewati batas durasi")
            .setMessage("Dengan alur klip, hasilnya ${total / 1000.0} detik; batas kampanye ${max / 1000} detik.")
            .setPositiveButton("Tetap render") { _, _ -> go() }
            .setNegativeButton("Jangan dulu", null)
            .show()
    }

    private fun prepare(file: String) = RenderPlan.ensure(this, videoMs, language()) { checkFlow { confirmAndRender(file) } }

    private fun confirmAndRender(file: String) {
        val ban = RenderPlan.load(this, videoMs)?.campaign?.aiBan.orEmpty()
        if (ban.isBlank()) {
            startRender(file)
        } else {
            AlertDialog.Builder(this)
                .setTitle("Syarat melarang editing AI")
                .setMessage("\"$ban\"\n\nKlip ini dipilih oleh AI. Pastikan dulu ke penyelenggara.")
                .setPositiveButton("Tetap render") { _, _ -> startRender(file) }
                .setNegativeButton("Jangan dulu", null)
                .show()
        }
    }

    private fun startRender(file: String) {
        if (ExportState.running || TranscribeState.running) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1003)
        }
        player.pause()
        ExportState.begin()
        startForegroundService(Intent(this, ExportService::class.java).putExtra(ExportService.EXTRA_FILE, file))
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
        renderButton.text = if (running) "Batalkan render" else "Render clip ini"
        Ui.style(renderButton, main = !running)
        if (running != wasRunning) {
            wasRunning = running
            showClips()
        }
        clipList.isEnabled = !running
        renderButton.isEnabled = running || clips.isNotEmpty()
        backButton.isEnabled = !running && clips.isNotEmpty()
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
        showClips()
        ui.post(tick)
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onBackPressed() = StepLock.confirm(this, Nav.PROJECT) { finish() }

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
