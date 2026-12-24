package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.AssetLayout
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.Framing
import dev.cukurmantep.plan.HeaderLayout

/** Editor video satu layar: menu di kiri, pratinjau di tengah, simpan dan undo di kanan. */
class EditorActivity : Activity() {

    private lateinit var player: ExoPlayer
    private lateinit var screen: VideoPreview
    private lateinit var timeline: EditTimelineView
    private lateinit var tools: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var transport: LinearLayout
    private lateinit var side: LinearLayout
    private lateinit var bottom: LinearLayout
    private val speeds = floatArrayOf(0.2f, 0.5f, 1f, 2f, 5f)
    private var speed = 2
    private lateinit var panel: LinearLayout
    private lateinit var panelScroll: ScrollView
    private lateinit var status: TextView
    private lateinit var playButton: Button
    private lateinit var undoButton: Button
    private lateinit var redoButton: Button
    private lateinit var exportButton: Button
    private var history = EditParts.History(emptyList())
    private var video: Uri? = null
    private var selected = 0
    private var tool = 0
    private var wasRunning = false
    private val toolButtons = ArrayList<Button>()
    private val ui = Handler(Looper.getMainLooper())

    private var tickCount = 0
    private val tracks by lazy { TrackPreview(this) }
    private var menuHidden = false

    /** Gambar dibaca dari penyimpanan, jadi cukup tiap 2 detik saja. */
    private fun updateLanes() {
        timeline.hasText = HeaderLayout.lines(HeaderText.load(this), "").isNotEmpty()
        timeline.hasAsset = Ornaments.list(this).isNotEmpty()
    }

    private val tick = object : Runnable {
        override fun run() {
            timeline.playhead = position()
            if (tickCount++ % 10 == 0) updateLanes()
            timeline.invalidate()
            val playing = player.playWhenReady
            playButton.text = if (playing) "Jeda" else "Putar"
            icon(playButton, if (playing) R.drawable.ed_pause else R.drawable.ed_play)
            showExport()
            player.volume = if (Layers.on(this@EditorActivity, Layers.VIDEO)) {
                Layers.volume(this@EditorActivity, Layers.VIDEO) / 100f
            } else 0f
            tracks.sync(player.isPlaying && speeds[speed] == 1f, position())
            ui.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = VideoPreview(this)
        screen.sampleHeader = false
        screen.onMoved = {}
        player = ExoPlayer.Builder(this).build()
        player.setVideoTextureView(screen.texture)
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0) return
                screen.videoRatio = size.width * size.pixelWidthHeightRatio / size.height
                screen.show("")
            }

            override fun onPlayerError(error: PlaybackException) {
                toast("Video tidak bisa diputar: ${error.errorCodeName}")
            }
        })
        timeline = EditTimelineView(this)
        timeline.onSeek = { ms ->
            seek(ms)
            val i = EditParts.indexAt(history.parts, ms)
            if (i >= 0) select(i)
        }

        playButton = button("Putar") {
            if (player.playWhenReady) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) seek(0)
                player.play()
            }
        }
        undoButton = button("Undo") { history.undo(); refresh() }
        redoButton = button("Redo") { history.redo(); refresh() }
        exportButton = button("Ekspor") { export() }
        actions = LinearLayout(this)
        transport = LinearLayout(this)
        side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bottom = LinearLayout(this)
        fun fill(bar: LinearLayout, vararg items: Pair<Button, Int>) {
            for ((b, res) in items) {
                icon(b, res)
                bar.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(2, 2, 2, 2) })
            }
        }
        actions.addView(TextView(this).apply {
            text = "Editor Video"
            textSize = 18f
        }, LinearLayout.LayoutParams(0, -2, 2f))
        fill(
            actions,
            button("Keluar") { finish() } to R.drawable.ed_close,
            button("Simpan") { save(); toast("Proyek tersimpan.") } to R.drawable.ed_save,
            exportButton to R.drawable.ed_export,
        )
        fill(
            transport,
            button("Lambat") { changeSpeed(-1) } to R.drawable.ed_speed,
            button("-5 dtk") { seek(maxOf(position() - 5000, 0)) } to R.drawable.ed_previous,
            playButton to R.drawable.ed_play,
            button("Stop") { player.pause(); seek(0) } to R.drawable.ed_stop,
            button("+5 dtk") { seek(minOf(position() + 5000, EditParts.total(history.parts))) } to R.drawable.ed_next,
            button("Cepat") { changeSpeed(1) } to R.drawable.ed_speed,
        )
        for ((b, res) in listOf(
            undoButton to R.drawable.ed_undo,
            redoButton to R.drawable.ed_redo,
            button("Track") { addLayer() } to R.drawable.ed_add,
        )) {
            icon(b, res)
            side.addView(b, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(2, 2, 2, 2) })
        }
        fill(
            bottom,
            button("Belah") {
                val next = EditParts.split(history.parts, position())
                if (next == null) toast("Terlalu dekat dengan ujung bagian.") else change(next)
            } to R.drawable.ed_split,
            button("Hapus") {
                val next = EditParts.delete(history.parts, selected)
                if (next == null) toast("Minimal harus ada satu bagian.") else change(next)
            } to R.drawable.ed_delete,
            button("Gabung") {
                val next = EditParts.merge(history.parts, selected)
                if (next == null) toast("Bagian itu tidak bisa digabung.") else change(next)
            } to R.drawable.ed_link,
            button("Gambar") { pick("image/*", REQUEST_IMAGE) } to R.drawable.ed_image,
            button("Musik") { addLayer() } to R.drawable.ed_audio,
        )
        timeline.onRemove = { id -> removeLayer(id) }

        tools = LinearLayout(this)
        listOf(
            "Potong" to R.drawable.ed_scissors, "Teks" to R.drawable.ed_text,
            "Aset" to R.drawable.ed_layers, "Bingkai" to R.drawable.ed_frame,
        ).forEachIndexed { i, (name, res) ->
            val b = button(name) { showPanel(i) }
            icon(b, res)
            toolButtons.add(b)
            tools.addView(b)
        }
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panelScroll = ScrollView(this).apply { addView(panel) }
        status = TextView(this).apply {
            textSize = 12f
            maxLines = 3
        }

        arrange(resources.configuration)
        load()
        showPanel(0)
    }

    /** Mendatar: aksi; menu+panel | video; lapisan. Tegak: aksi, video, lapisan, panel, menu. */
    private fun arrange(config: Configuration) {
        for (v in listOf(screen, timeline, tools, actions, transport, side, bottom, panelScroll, status)) {
            (v.parent as? ViewGroup)?.removeView(v)
        }
        val wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        tools.orientation = if (wide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        for (i in 0 until tools.childCount) {
            tools.getChildAt(i).layoutParams =
                if (wide) LinearLayout.LayoutParams(-1, 0, 1f) else LinearLayout.LayoutParams(0, -2, 1f)
        }
        tools.visibility = View.VISIBLE
        panelScroll.visibility = View.VISIBLE
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            isFocusableInTouchMode = true
            val pad = Ui.dp(this@EditorActivity, 6)
            setPadding(pad, pad, pad, pad)
        }
        // Garis waktu berlapis; lebih pendek bila layarnya rendah (HP mendatar).
        val track = Ui.dp(this, if (config.screenHeightDp < 500) 130 else 190)
        root.addView(actions)
        val handle = menuHandle()
        val menu = LinearLayout(this)
        val lanes = LinearLayout(this)
        lanes.addView(side, LinearLayout.LayoutParams(Ui.dp(this, 64), -1))
        lanes.addView(timeline, LinearLayout.LayoutParams(0, -1, 1f))
        fun apply() {
            panelScroll.visibility = if (menuHidden) View.GONE else View.VISIBLE
            handle.text = if (menuHidden) "⇒" else "⇐"
        }
        handle.setOnClickListener { menuHidden = !menuHidden; apply() }
        apply()
        if (wide) {
            val row = LinearLayout(this)
            row.addView(tools, LinearLayout.LayoutParams(Ui.dp(this, 72), -1))
            row.addView(panelScroll, LinearLayout.LayoutParams(0, -1, 2f))
            row.addView(handle, LinearLayout.LayoutParams(Ui.dp(this, 28), -1))
            menu.orientation = LinearLayout.VERTICAL
            menu.addView(screen, LinearLayout.LayoutParams(-1, 0, 1f))
            menu.addView(transport)
            row.addView(menu, LinearLayout.LayoutParams(0, -1, 3f))
            root.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(status)
            root.addView(lanes, LinearLayout.LayoutParams(-1, track))
            root.addView(bottom)
        } else {
            root.addView(screen, LinearLayout.LayoutParams(-1, 0, 3f))
            root.addView(transport)
            root.addView(status)
            root.addView(lanes, LinearLayout.LayoutParams(-1, track))
            root.addView(bottom)
            root.addView(handle, LinearLayout.LayoutParams(-1, Ui.dp(this, 32)))
            root.addView(panelScroll, LinearLayout.LayoutParams(-1, 0, 2f))
            root.addView(tools)
        }
        setContentView(root)
    }

    private fun dark(button: Button, active: Boolean) {
        val text = if (active) 0xFF10CBB8.toInt() else 0xFFDCE7F2.toInt()
        button.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = Ui.dp(this@EditorActivity, 10).toFloat()
            setColor(if (active) 0xFF0F4F4A.toInt() else 0xFF1C2733.toInt())
        }
        button.setTextColor(
            android.content.res.ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(0xFF66737F.toInt(), text),
            ),
        )
        button.compoundDrawables[1]?.setTint(text)
        button.isAllCaps = false
        button.stateListAnimator = null
        button.minWidth = 0
        button.minimumWidth = 0
        button.setPadding(2, Ui.dp(this, 4), 2, Ui.dp(this, 4))
    }

    private fun icon(button: Button, res: Int) {
        if (button.tag == res) return
        button.tag = res
        val picture = getDrawable(res)!!.mutate()
        picture.setTint(button.currentTextColor)
        picture.setBounds(0, 0, Ui.dp(this, 22), Ui.dp(this, 22))
        button.setCompoundDrawables(null, picture, null, null)
        button.textSize = 12f
    }

    private fun menuHandle() = Button(this).apply {
        dark(this, false)
        setPadding(0, 0, 0, 0)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        arrange(newConfig)
    }

    /** Buka video proyek; potongan lama dipakai hanya bila videonya masih sama. */
    private fun load() {
        val prefs = ProjectFiles.prefs(this)
        val uri = prefs.getString(ProjectFiles.KEY_VIDEO, null)?.let { Uri.parse(it) }
        val duration = uri?.let { durationOf(it) } ?: 0L
        video = uri?.takeIf { duration > 0 }
        var parts = emptyList<EditParts.Part>()
        if (video != null) {
            if (prefs.getString(KEY_EDIT_VIDEO, null) == uri.toString()) {
                parts = EditParts.parse(prefs.getString(KEY_PARTS, "").orEmpty())
            }
            if (parts.isEmpty()) parts = listOf(EditParts.Part(0, duration))
        }
        history = EditParts.History(parts)
        selected = 0
        refresh()
    }

    private fun durationOf(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            retriever.release()
        }
    }

    /** Pasang ulang pemutar setelah potongan berubah, lalu simpan otomatis. */
    private fun refresh() {
        val uri = video
        val at = if (player.mediaItemCount > 0) position() else 0L
        player.pause()
        if (uri == null) {
            player.clearMediaItems()
        } else {
            player.setMediaItems(history.parts.map {
                MediaItem.Builder().setUri(uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(it.startMs)
                        .setEndPositionMs(it.endMs)
                        .build(),
                ).build()
            })
            player.prepare()
            seek(at.coerceAtMost(EditParts.total(history.parts)))
        }
        timeline.parts = history.parts
        select(selected.coerceIn(0, maxOf(0, history.parts.lastIndex)))
        undoButton.isEnabled = history.canUndo
        redoButton.isEnabled = history.canRedo
        save()
    }

    private fun position(): Long =
        EditParts.offset(history.parts, player.currentMediaItemIndex) + player.currentPosition

    private fun seek(ms: Long) {
        val i = EditParts.indexAt(history.parts, ms)
        if (i < 0 || i >= player.mediaItemCount) return
        player.seekTo(i, ms - EditParts.offset(history.parts, i))
        timeline.playhead = ms
        timeline.invalidate()
    }

    private fun select(index: Int) {
        selected = index
        timeline.selected = index
        timeline.invalidate()
    }

    private fun save() {
        val uri = video ?: return
        ProjectFiles.prefs(this).edit()
            .putString(KEY_PARTS, EditParts.format(history.parts))
            .putString(KEY_EDIT_VIDEO, uri.toString())
            .apply()
    }

    private fun showPanel(index: Int) {
        tool = index
        toolButtons.forEachIndexed { i, b -> dark(b, i == index) }
        for (b in toolButtons) b.textSize = 12f
        panel.removeAllViews()
        if (ExportState.running) {
            panel.addView(label("Pengaturan dikunci selama video diproses."))
            return
        }
        when (index) {
            0 -> cutPanel()
            1 -> textPanel()
            2 -> assetPanel()
            else -> framePanel()
        }
    }

    private fun cutPanel() {
        add(button(if (video == null) "Pilih video" else "Ganti video") { pick("video/*", REQUEST_VIDEO) })
        add(button("Belah di sini") {
            val next = EditParts.split(history.parts, position())
            if (next == null) toast("Terlalu dekat dengan ujung bagian.") else change(next)
        })
        add(button("Hapus bagian") {
            val next = EditParts.delete(history.parts, selected)
            if (next == null) toast("Minimal harus ada satu bagian.") else change(next)
        })
        add(button("Gabung ke kanan") {
            val next = EditParts.merge(history.parts, selected)
            if (next == null) toast("Hanya bagian yang bersambungan di video asli yang bisa digabung.")
            else change(next)
        })
        add(label("Semua bagian disambung jadi satu video saat Ekspor."))
        add(button("Subtitle (layar lama)") { startActivity(Intent(this, MainActivity::class.java)) })
    }

    private fun change(next: List<EditParts.Part>) {
        history.change(next)
        refresh()
    }

    private fun textPanel() {
        add(label("Teks di atas video. Geser dengan jari di pratinjau."))
        add(EditText(this).apply {
            setText(HeaderText.load(context))
            hint = "Tulis teks"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            filters = arrayOf(android.text.InputFilter.LengthFilter(HeaderLayout.MAX_PERSISTENT_CHARS))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    HeaderText.save(context, s?.toString().orEmpty())
                    screen.show("")
                }

                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
        })
    }

    private fun changeSpeed(step: Int) {
        speed = (speed + step).coerceIn(0, speeds.lastIndex)
        player.setPlaybackSpeed(speeds[speed])
        toast("Kecepatan pratinjau ${speeds[speed]}x")
    }

    private fun addLayer() {
        if (ExportState.running) return
        AlertDialog.Builder(this)
            .setTitle("Tambah lapisan")
            .setItems(arrayOf("Musik (diulang)", "Sound (sekali)", "Gambar")) { _, which ->
                when {
                    which == 2 ->
                        if (Ornaments.list(this).size >= Ornaments.MAX) toast("Gambar sudah penuh.")
                        else pick("image/*", REQUEST_IMAGE)
                    Layers.audio(this).size >= Layers.MAX_AUDIO -> toast("Maksimal ${Layers.MAX_AUDIO} lapisan suara.")
                    else -> pick("audio/*", if (which == 0) REQUEST_MUSIC else REQUEST_SOUND)
                }
            }
            .show()
    }

    private fun removeLayer(id: Int) {
        AlertDialog.Builder(this)
            .setMessage(if (id == Layers.IMAGE) "Hapus semua gambar?" else "Hapus lapisan ini?")
            .setPositiveButton("Hapus") { _, _ ->
                if (id == Layers.IMAGE) {
                    Ornaments.list(this).forEach { Ornaments.remove(this, it.uri) }
                    redraw()
                } else Layers.remove(this, id)
                updateLanes()
                timeline.invalidate()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun assetPanel() {
        add(button("Tambah gambar") {
            if (Ornaments.list(this).size >= Ornaments.MAX) toast("Maksimal ${Ornaments.MAX} gambar di video.")
            else pick("image/*", REQUEST_IMAGE)
        })
        Ornaments.list(this).forEachIndexed { i, e ->
            val size = e.size.coerceIn(0, AssetLayout.SIZES.lastIndex)
            add(label("Gambar ${i + 1}"))
            add(button("Ukuran: ${AssetLayout.SIZES[size].first}") {
                Ornaments.update(this, e.uri, e.corner, (size + 1) % AssetLayout.SIZES.size)
                redraw()
            })
            add(button("Hapus gambar ${i + 1}") {
                Ornaments.remove(this, e.uri)
                redraw()
            })
        }
        add(label("Geser gambar dengan jari di pratinjau."))
    }

    private fun framePanel() {
        val mode = FrameSettings.mode(this)
        Framing.NAMES.forEachIndexed { i, name ->
            add(button(if (i == mode) "\u2713 $name" else name) {
                FrameSettings.save(this, i, FrameSettings.position(this))
                redraw()
            })
        }
        if (mode != Framing.CROP) return
        fun shift(by: Int) {
            FrameSettings.save(this, mode, (FrameSettings.position(this) + by).coerceIn(0, 100))
            screen.reload()
        }
        add(button("Geser potongan ke kiri") { shift(-10) })
        add(button("Geser potongan ke kanan") { shift(10) })
    }

    private fun redraw() {
        screen.reload()
        screen.show("")
        showPanel(tool)
    }

    private fun add(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
        panel.addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(this@EditorActivity, 6) })
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
    }

    private fun button(name: String, action: () -> Unit) = Button(this).apply {
        text = name
        setOnClickListener { action() }
        dark(this, false)
        textSize = 13f
    }

    private fun pick(type: String, request: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            this.type = type
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, request)
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK || ExportState.running) return
        if (requestCode == REQUEST_SOUND || requestCode == REQUEST_MUSIC) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            Layers.add(this, requestCode == REQUEST_MUSIC, uri)
            timeline.invalidate()
        } else if (requestCode == REQUEST_IMAGE) {
            if (!Ornaments.add(this, uri)) toast("File itu bukan gambar yang bisa dibaca.")
            redraw()
        } else if (requestCode == REQUEST_VIDEO) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            ProjectFiles.prefs(this).edit().putString(ProjectFiles.KEY_VIDEO, uri.toString()).apply()
            player.clearMediaItems()
            load()
            showPanel(tool)
        }
    }

    private fun export() {
        if (ExportState.running) {
            ExportState.cancelRequested = true
            return
        }
        if (video == null) return toast("Pilih video dulu.")
        // Satu pekerjaan berat saja dalam satu waktu (RAM 4 GB).
        if (TranscribeState.running) return toast("Tunggu transkrip selesai dulu.")
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1003)
        }
        player.pause()
        save()
        ExportState.begin()
        startForegroundService(
            Intent(this, ExportService::class.java)
                .putExtra(ExportService.EXTRA_EDIT, EditParts.format(history.parts)),
        )
        showExport()
    }

    private fun showExport() {
        val running = ExportState.running
        if (running != wasRunning) {
            wasRunning = running
            showPanel(tool)
        }
        exportButton.text = if (running) "Batal" else "Ekspor"
        if (status.text.toString() != ExportState.text) status.text = ExportState.text
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onResume() {
        super.onResume()
        // Layar lama bisa mengganti video atau teks.
        val current = ProjectFiles.prefs(this).getString(ProjectFiles.KEY_VIDEO, null)
        if (current != video?.toString()) load()
        screen.reload()
        screen.show("")
        showPanel(tool)
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        player.pause()
        save()
        ProjectFiles.sync(this)
        tracks.release()
        super.onPause()
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }

    private companion object {
        const val KEY_PARTS = "edit_parts"
        const val KEY_EDIT_VIDEO = "edit_video"
        const val REQUEST_VIDEO = 2001
        const val REQUEST_IMAGE = 2002
        const val REQUEST_SOUND = 2003
        const val REQUEST_MUSIC = 2004
    }
}
