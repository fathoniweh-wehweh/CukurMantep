package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import android.widget.ScrollView
import android.text.TextUtils
import android.view.MotionEvent
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.ManualCut
import dev.cukurmantep.plan.PlanValidator
import dev.cukurmantep.plan.RenderedClip
import dev.cukurmantep.plan.TranscriptMerge
import dev.cukurmantep.plan.UsedAreas

/** Layar potong: pilih momen, lalu render satu klip ke folder siap-transkrip. */
class CutActivity : Activity() {

    private lateinit var player: ExoPlayer
    private lateinit var overview: TimelineView
    private lateinit var detail: TimelineView
    private lateinit var info: TextView
    private lateinit var playButton: Button
    private lateinit var renderButton: Button
    private lateinit var status: TextView
    private lateinit var count: TextView
    private lateinit var jumpInput: EditText
    private lateinit var manualInput: EditText
    private var manualShown = ""
    private lateinit var list: ListView
    private lateinit var rows: ArrayAdapter<String>
    private lateinit var screen: VideoPreview
    private var drawnKey = ""
    private lateinit var body: LinearLayout
    private lateinit var topPane: LinearLayout
    private lateinit var sidePane: LinearLayout
    private lateinit var sideScroll: ScrollView
    private lateinit var timelines: LinearLayout
    private var fullHeight = 0

    private val cuts = ArrayList<Cut>()
    private var rendered: List<RenderedClip> = emptyList()
    private var selected = -1
    private var listed = -1
    private var durationMs = 0L
    private var stopAt = 0L
    private var speed = 1f
    private var wasRendering = false
    private val speedButtons = ArrayList<Pair<Float, Button>>()
    private val ui = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            val now = player.currentPosition
            if (stopAt > 0 && now >= stopAt) {
                player.pause()
                stopAt = 0L
            } else if (stopAt == 0L && player.isPlaying) {
                // Klip yang sedang diputar otomatis terpilih, jadi tombol render mengikutinya.
                val i = cuts.indexOfFirst { now >= it.startMs && now < it.endMs }
                if (i >= 0 && i != selected) {
                    selected = i
                    refresh()
                }
            }
            overview.playhead = now
            detail.playhead = now
            overview.invalidate()
            detail.invalidate()
            playButton.text = if (player.playWhenReady) "Jeda" else "Putar"
            showInfo()
            showRender()
            ui.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Potong klip"
        Nav.attach(this, Nav.CUT) { _, go -> saveThen(go) }
        val uri = intent.data ?: return finish()
        durationMs = intent.getLongExtra(EXTRA_DURATION, 0L)
        val raw = intent.getStringExtra(EXTRA_RANGES) ?: ""
        cuts.addAll(CutList.parse(raw) ?: emptyList())

        screen = VideoPreview(this)
        // Alur klip diatur di Tata letak; di sini hanya terlihat.
        val flowTrack = if (!ProjectType.editor(this) && ClipFlowStore.saved(this)) FlowTimelineView(this).also {
            it.locked = true
            it.flow = ClipFlowStore.load(this)
            it.hasImage = ClipFlowStore.images(this).isNotEmpty()
        } else null
        player = ExoPlayer.Builder(this).build()
        player.setVideoTextureView(screen.texture)
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0) return
                screen.videoRatio = size.width * size.pixelWidthHeightRatio / size.height
                drawLayer()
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
        for ((label, value) in listOf("<" to 0.2f, "||" to 1f, ">" to 5f)) {
            speedButtons.add(value to button(label) { setSpeed(value) })
        }
        val speeds = row(*speedButtons.map { it.second }.toTypedArray())
        val manage = row(
            button("Putar clip") { playSelected() },
            button("+ Clip") { addCut() },
            button("Hapus") { removeCut() },
        )
        renderButton = button("Render clip") { renderTapped() }
        status = TextView(this)

        count = TextView(this).apply {
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        jumpInput = EditText(this).apply {
            hint = "Loncat ke clip..."
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ ->
                jump()
                true
            }
        }
        val jumpRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(jumpInput, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("Loncat") { jump() }, LinearLayout.LayoutParams(-2, -2))
        }
        // ListView memakai ulang barisnya, jadi ratusan klip tetap ringan.
        rows = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                super.getView(position, convertView, parent).apply {
                    // Satu clip satu baris, supaya tiga baris selalu pas.
                    (this as TextView).apply {
                        textSize = 14f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    val cut = cuts.getOrNull(position)
                    setBackgroundColor(
                        when {
                            position == selected -> Color.parseColor("#F8BBD0")
                            cut != null && usedShare(cut) > 0.5 -> Color.parseColor("#FFE082")
                            else -> Color.TRANSPARENT
                        },
                    )
                }
        }
        list = object : ListView(this) {
            // Di dalam bagian yang juga bisa digulir, jari di daftar menggulir daftarnya.
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
                return super.dispatchTouchEvent(event)
            }
        }.apply {
            adapter = rows
            setOnItemClickListener { _, _, position, _ -> goTo(position) }
        }
        manualInput = EditText(this).apply {
            hint = "clip 1 01:00-02:30"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ ->
                applyManual()
                true
            }
        }
        val manualRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(manualInput, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("Terapkan") { applyManual() }, LinearLayout.LayoutParams(-2, -2))
        }
        val manualHelp = TextView(this).apply {
            textSize = 12f
            text = "Atur waktu manual. Nomor yang ada = ubah clip itu; tanpa nomor = clip baru."
        }
        // Bagian atas tidak ikut digulir, jadi video selalu terlihat.
        val timelines = column(info, overview, detail, transport)
        overview.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 46))
        detail.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 62)).apply { topMargin = Ui.dp(this@CutActivity, 6) }
        this.timelines = timelines
        topPane = column(screen, timelines)
        sidePane = column(speeds, manage, renderButton, status, count, jumpRow, list, manualHelp, manualRow)
        flowTrack?.let { track ->
            // Contoh panjang klip: klip pertama.
            cuts.firstOrNull()?.let { track.length = maxOf(1000L, it.endMs - it.startMs) }
            sidePane.addView(TextView(this).apply { text = "Alur klip (dari Tata letak, hanya dilihat)" })
            sidePane.addView(track, LinearLayout.LayoutParams(-1, -2))
        }
        list.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 48) * LIST_ROWS + list.dividerHeight * (LIST_ROWS - 1))
        sideScroll = ScrollView(this).apply { addView(sidePane) }
        body = LinearLayout(this).apply {
            fitsSystemWindows = true
            // Supaya keyboard tidak terbuka sendiri dan fokus tidak pindah ke kolom lain.
            isFocusableInTouchMode = true
            val pad = Ui.dp(this@CutActivity, 10)
            setPadding(pad, pad, pad, pad)
            addView(topPane)
            addView(sideScroll)
        }
        // Saat keyboard terbuka, garis waktu disembunyikan supaya kolom isian dan video muat.
        body.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            fullHeight = maxOf(fullHeight, v.height)
            val wanted = if (v.height < fullHeight * 3 / 4) View.GONE else View.VISIBLE
            if (timelines.visibility != wanted) v.post { timelines.visibility = wanted }
        }
        arrange(resources.configuration)
        setContentView(body)
        if (cuts.isNotEmpty()) {
            selected = 0
            player.seekTo(cuts[0].startMs)
        }
        rendered = ClipStore.forVideo(this)
        setSpeed(1f)
        refresh()
    }

    /** Tegak: video di atas, tombol di bawah. Mendatar: video di kiri, tombol di kanan. */
    private fun arrange(config: Configuration) {
        val wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val gap = Ui.dp(this, 10)
        body.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (wide) {
            topPane.layoutParams = LinearLayout.LayoutParams(0, -1, 1.2f)
            sideScroll.layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = gap }
            screen.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        } else {
            // Tablet punya ruang lebih, jadi videonya dibuat lebih besar daripada di HP.
            val height = Ui.dp(this, config.screenHeightDp)
            val videoHeight = if (config.smallestScreenWidthDp >= 600) height * 2 / 5
            else minOf(Ui.dp(this, 210), height * 3 / 10)
            topPane.layoutParams = LinearLayout.LayoutParams(-1, -2)
            sideScroll.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            screen.layoutParams = LinearLayout.LayoutParams(-1, videoHeight)
        }
        fullHeight = 0
        timelines.visibility = View.VISIBLE
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::body.isInitialized) return
        Nav.attach(this, Nav.CUT) { _, go -> saveThen(go) }
        arrange(newConfig)
    }

    /** Teks konteks klip terpilih ikut tampil di pratinjau. */
    private fun drawLayer() {
        screen.show(cuts.getOrNull(selected)?.title.orEmpty().take(PlanValidator.MAX_CONTEXT_CHARS))
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        for (v in views) addView(v)
    }

    private fun setSpeed(value: Float) {
        speed = value
        player.setPlaybackSpeed(value)
        for ((v, button) in speedButtons) {
            Ui.style(button, main = v == speed)
            button.textSize = 13f
        }
    }

    private fun goTo(index: Int) {
        val c = cuts.getOrNull(index) ?: return
        selected = index
        stopAt = 0L
        player.seekTo(c.startMs)
        refresh()
    }

    private fun jump() {
        val number = jumpInput.text.toString().toIntOrNull()
        if (number == null || number !in 1..cuts.size) return toast("Isi nomor clip 1 sampai ${cuts.size}.")
        goTo(number - 1)
        list.setSelection(number - 1)
        jumpInput.setText("")
        jumpInput.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(jumpInput.windowToken, 0)
    }

    private fun applyManual() {
        when (val r = ManualCut.apply(cuts, manualInput.text.toString(), durationMs)) {
            is ManualCut.Result.Error -> toast(r.message)
            is ManualCut.Result.Ok -> {
                cuts.clear()
                cuts.addAll(r.cuts)
                selected = r.index
                stopAt = 0L
                player.seekTo(cuts[selected].startMs)
                manualInput.clearFocus()
                getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(manualInput.windowToken, 0)
                manualShown = ""
                refresh()
                toast(if (r.added) "Ditambahkan sebagai clip ${selected + 1}." else "Clip ${selected + 1} diubah.")
            }
        }
    }

    /** Kolom manual mengikuti clip terpilih, kecuali sedang diketik. */
    private fun showManual() {
        val c = cuts.getOrNull(selected)
        val text = if (c == null) "" else "clip ${selected + 1} ${CutList.time(c.startMs)}-${CutList.time(c.endMs)}"
        // Fokus tanpa mengubah apa pun bukan berarti sedang mengetik.
        val typing = manualInput.hasFocus() && manualInput.text.toString() != manualShown
        if (text != manualShown && !typing) {
            manualShown = text
            manualInput.setText(text)
        }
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

    private fun usedShare(c: Cut) =
        UsedAreas.fraction(c.startMs, c.endMs, rendered.map { it.startMs..it.endMs })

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
            t.used = rendered.map { it.startMs..it.endMs }
            t.selected = selected
            t.invalidate()
        }
        showList()
        showInfo()
        // Judul klip ikut tampil di video; gambar ulang hanya bila berganti.
        val title = cuts.getOrNull(selected)?.title.orEmpty()
        if (title != drawnKey) {
            drawnKey = title
            drawLayer()
        }
    }

    private fun showList() {
        count.text = "Hasil potongan: ${cuts.size} clip"
        rows.setNotifyOnChange(false)
        rows.clear()
        cuts.forEachIndexed { i, c ->
            val mark = if (usedShare(c) > 0.5) "  \u2713 sudah dirender" else ""
            val title = if (c.title.isEmpty()) "" else "  ${c.title}"
            rows.add("Clip ${i + 1}   ${CutList.time(c.startMs)}-${CutList.time(c.endMs)}$mark$title")
        }
        rows.notifyDataSetChanged()
        // Daftar hanya digulir bila pilihan berganti, supaya tidak melawan jari.
        if (selected != listed && selected >= 0) list.smoothScrollToPosition(selected)
        listed = selected
        showManual()
    }

    private fun showInfo() {
        val now = CutList.time(player.currentPosition)
        val c = cuts.getOrNull(selected)
        val rate = if (speed == 1f) "" else if (speed > 1f) " (5x cepat)" else " (5x lambat)"
        info.text = if (c == null) "Posisi $now$rate. Belum ada clip dipilih." else {
            val long = if (c.endMs - c.startMs > TranscriptMerge.MAX_CLIP_MS) " (lebih dari 3 menit: tidak bisa ditranskrip)" else ""
            "Posisi $now$rate. Clip ${selected + 1}: ${CutList.time(c.startMs)}-${CutList.time(c.endMs)} " +
                "(${(c.endMs - c.startMs) / 1000} dtk)$long"
        }
    }

    private fun showRender() {
        val running = ExportState.running
        if (running != wasRendering) {
            wasRendering = running
            // Render baru selesai: tandai areanya kuning.
            if (!running) {
                rendered = ClipStore.forVideo(this)
                refresh(keepWindow = true)
            }
        }
        val percent = if (ExportState.percent >= 0) " ${ExportState.percent}%" else ""
        renderButton.text = when {
            running && ExportState.cutting >= 0 -> "Batalkan render$percent"
            running -> "Render final sedang berjalan$percent"
            else -> "Render clip ${if (selected >= 0) (selected + 1).toString() else ""}"
        }
        renderButton.isEnabled = running && ExportState.cutting >= 0 || !running && selected >= 0
        Ui.style(renderButton, main = true)
        if (status.text.toString() != ExportState.text) status.text = ExportState.text
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun renderTapped() {
        if (ExportState.running) {
            ExportState.cancelRequested = true
            return
        }
        val cut = cuts.getOrNull(selected) ?: return
        // Disamakan dengan teks potongan, yang hanya sampai detik.
        val start = cut.startMs / 1000 * 1000
        val end = cut.endMs / 1000 * 1000
        if (end - start < 1000) return toast("Clip terlalu pendek.")
        // Satu pekerjaan berat saja dalam satu waktu (RAM 4 GB).
        if (TranscribeState.running) return toast("Tunggu transkrip selesai dulu.")
        checkUsed(cut.copy(startMs = start, endMs = end))
    }

    /** Area yang sebagian besar sudah jadi klip hanya boleh mengganti hasil lama, bukan menambah. */
    private fun checkUsed(cut: Cut) {
        rendered = ClipStore.forVideo(this)
        val old = UsedAreas.conflicts(cut.startMs, cut.endMs, rendered)
        if (old.isEmpty()) return startRender(cut, emptyList())
        val names = old.joinToString { "${CutList.time(it.startMs)}-${CutList.time(it.endMs)}" }
        AlertDialog.Builder(this)
            .setTitle(if (ProjectType.editor(this)) "Sudah pernah dibuat" else "Area ini sudah dipakai")
            .setMessage(
                if (ProjectType.editor(this)) "Sebagian besar bagian ini sudah jadi klip ($names). Ganti hasil lama?"
                else "Sebagian besar bagian ini sudah jadi klip ($names). Membuat klip baru sama dengan " +
                    "upload ulang.\n\nKalau hasil lama belum diupload, kamu bisa menggantinya.",
            )
            .setPositiveButton("Ganti hasil lama") { _, _ -> startRender(cut, old.map { it.file }) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun startRender(cut: Cut, replaced: List<String>) {
        if (ExportState.running) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1003)
        }
        // Pemutar dijeda supaya codec dan RAM dipakai render.
        player.pause()
        stopAt = 0L
        save()
        ExportState.begin(cut.startMs)
        startForegroundService(
            Intent(this, ExportService::class.java)
                .putExtra(ExportService.EXTRA_CUT_START, cut.startMs)
                .putExtra(ExportService.EXTRA_CUT_END, cut.endMs)
                .putExtra(ExportService.EXTRA_CUT_TITLE, cut.title.take(PlanValidator.MAX_CONTEXT_CHARS))
                .putExtra(ExportService.EXTRA_REPLACED, replaced.toTypedArray()),
        )
        wasRendering = true
        showRender()
    }

    private fun saveThen(go: () -> Unit) {
        // Simpan dulu: langkah tujuan membaca potongan dari simpanan.
        save()
        go()
    }

    /** Potongan tersimpan otomatis setiap kali layar ditinggalkan. */
    private fun save() {
        ProjectFiles.prefs(this).edit().putString(RenderPlan.KEY_RANGES, CutList.format(cuts)).apply()
    }

    override fun onResume() {
        super.onResume()
        if (::screen.isInitialized) {
            screen.reload()
            drawLayer()
            rendered = ClipStore.forVideo(this)
            refresh(keepWindow = true)
        }
        ui.post(tick)
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onBackPressed() = StepLock.confirm(this, Nav.PROJECT) { finish() }

    override fun onPause() {
        ui.removeCallbacks(tick)
        player.pause()
        save()
        ProjectFiles.sync(this)
        super.onPause()
    }

    // Pemutar dilepas sementara saat layar lain (mis. tata letak) memakai codec video.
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
        textSize = 13f
        minWidth = 0
        minimumWidth = 0
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        setPadding(0, Ui.dp(this@CutActivity, 6), 0, 0)
        for (v in views) addView(v, LinearLayout.LayoutParams(0, -2, 1f))
    }

    companion object {
        const val EXTRA_RANGES = "ranges"
        const val EXTRA_DURATION = "duration"
        private const val LIST_ROWS = 3
    }
}
