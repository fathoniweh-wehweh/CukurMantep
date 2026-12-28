package dev.cukurmantep

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.Html
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.EditDeck
import dev.cukurmantep.plan.Span
import dev.cukurmantep.plan.TemplateSpan
import dev.cukurmantep.plan.AssetKind
import dev.cukurmantep.plan.AssetLayout
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.DocText
import dev.cukurmantep.plan.Framing
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.PlanValidator
import java.io.Reader
import java.util.zip.ZipInputStream

/** Layar tata letak: bingkai, logo, teks, posisi subtitle. Hanya pratinjau, tidak merender. */
class LayoutActivity : Activity() {

    private lateinit var player: ExoPlayer
    private lateinit var preview: VideoPreview
    private lateinit var assetList: LinearLayout
    private lateinit var headerInput: EditText
    private lateinit var body: LinearLayout
    private lateinit var videoPane: LinearLayout
    private lateinit var transport: LinearLayout
    private lateinit var leftPane: ScrollView
    private lateinit var rightPane: ScrollView
    private lateinit var leftHandle: Button
    private lateinit var rightHandle: Button
    private var flowButton: Button? = null
    private lateinit var strip: DeckStrip
    /** Klip pertama dari langkah Potong; null = belum ada. */
    private var sample: Pair<Long, Long>? = null
    private var narrow = false
    private lateinit var dock: LinearLayout
    private lateinit var middle: LinearLayout
    private lateinit var leftGrid: LinearLayout
    private lateinit var rightGrid: LinearLayout
    /** Bagian yang tampil di bilah kiri, atau terakhir ditampilkan. */
    private var leftSection = "Gambar"
    private var opened: String? = null
    private var clipTitle = ""
    /** null di proyek editor video. */
    private var flowSection: FlowSection? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Bingkai"
        Nav.attach(this, Nav.LAYOUT)
        val uri = intent.data ?: return finish()
        clipTitle = CutList.parse(intent.getStringExtra(CutActivity.EXTRA_RANGES).orEmpty())
            ?.firstOrNull()?.title.orEmpty().take(PlanValidator.MAX_CONTEXT_CHARS)

        preview = VideoPreview(this)
        player = ExoPlayer.Builder(this).build()
        player.setVideoTextureView(preview.texture)
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0) return
                preview.videoRatio = size.width * size.pixelWidthHeightRatio / size.height
                redraw()
            }

            override fun onPlayerError(error: PlaybackException) {
                toast("Video tidak bisa diputar: ${error.errorCodeName}")
            }
        })
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()

        // Untuk memeriksa bingkai di beberapa bagian video. Kontrolnya menempel di video.
        val speeds = floatArrayOf(0.25f, 0.5f, 1f, 2f, 4f)
        var speed = 2
        fun change(step: Int) {
            speed = (speed + step).coerceIn(0, speeds.lastIndex)
            player.setPlaybackSpeed(speeds[speed])
            Toast.makeText(this, "Kecepatan pratinjau ${speeds[speed]}x", Toast.LENGTH_SHORT).show()
        }
        // Ukurannya sama dengan bilah putar editor video.
        fun control(name: String, icon: Int, action: () -> Unit) = tile(name, icon, action).apply {
            setIcon(this, icon, 18)
        }
        playButton = control("Putar", R.drawable.ik_play) { if (player.playWhenReady) player.pause() else player.play() }
        var volume = 100
        lateinit var sound: Button
        sound = control("Suara 100", R.drawable.ik_music) {
            volume = if (volume == 0) 100 else volume - 25
            player.volume = volume / 100f
            sound.text = "Suara $volume"
        }
        transport = LinearLayout(this).apply {
            setBackgroundColor(PANEL_DARK)
            val items = listOf(
                control("Lambat", R.drawable.ik_slow_down) { change(-1) },
                control("-5 dtk", R.drawable.ik_previous_frame) { player.seekTo(maxOf(0L, player.currentPosition - 5000)) },
                playButton,
                control("Stop", R.drawable.ik_stop) {
                    player.pause()
                    player.seekTo(0)
                },
                control("+5 dtk", R.drawable.ik_next_frame) { player.seekTo(player.currentPosition + 5000) },
                control("Cepat", R.drawable.ik_speed_up) { change(1) },
                sound,
            )
            val tall = Ui.dp(this@LayoutActivity, 38)
            for (b in items) addView(b, LinearLayout.LayoutParams(0, tall, 1f).apply { setMargins(2, 2, 2, 2) })
        }

        if (!ProjectType.editor(this)) {
            val clip = CutList.parse(intent.getStringExtra(CutActivity.EXTRA_RANGES).orEmpty())?.firstOrNull()
            sample = clip?.let { it.startMs to it.endMs }
            flowSection = FlowSection(
                this, preview, clip?.let { maxOf(1000L, it.endMs - it.startMs) },
                pickImage = { pick(REQUEST_FLOW_IMAGE) },
                closeReview = { toggleFlow() },
            )
        }
        preview.onMoved = {
            refreshPlaces.forEach { it() }
            showAssets()
        }

        leftPane = pane()
        rightPane = pane()
        flowSection?.let { rightPane.addView(it.settings) }
        buildSections()

        leftHandle = handle { if (leftPane.visibility == View.VISIBLE) closeLeft() else openLeft(leftSection) }
        rightHandle = handle { showRight(rightPane.visibility != View.VISIBLE) }
        videoPane = column(preview).apply { setBackgroundColor(PANEL_DARK) }
        preview.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        val top = LinearLayout(this).apply {
            val wide = Ui.dp(this@LayoutActivity, 28)
            addView(leftPane, LinearLayout.LayoutParams(0, -1, 1f))
            addView(leftHandle, LinearLayout.LayoutParams(wide, -1))
            addView(videoPane, LinearLayout.LayoutParams(0, -1, 1.6f))
            if (flowSection != null) {
                addView(rightHandle, LinearLayout.LayoutParams(wide, -1))
                addView(rightPane, LinearLayout.LayoutParams(0, -1, 1f))
            }
        }

        fun soon(name: String, icon: Int) = tile(name, icon) {
            Toast.makeText(this, "$name belum aktif di Bingkai.", Toast.LENGTH_SHORT).show()
        }.apply { alpha = 0.45f }
        /** Satu kolom tombol: tombol lebar di atas, lalu kotak dua kolom. */
        fun grid(first: Button?, vararg items: Button) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fun line(buttons: List<Button>) {
                val line = LinearLayout(this@LayoutActivity).apply { isBaselineAligned = false }
                for (b in buttons) {
                    line.addView(b, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(2, 2, 2, 2) })
                }
                addView(line, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            if (first != null) line(listOf(first))
            items.toList().chunked(2).forEach { line(it) }
        }
        flowButton = flowSection?.let { tile("Alur Clip", R.drawable.ik_flow_clip) { toggleFlow() } }
        // Bukan fitur, jadi warnanya beda sendiri.
        val next = tile("Lanjut", R.drawable.ik_next_step) {
            flowSection?.keep()
            StepLock.set(this, Nav.LAYOUT, true)
            Nav.open(this, Nav.CUT)
        }.apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFFF2BB6.toInt(), 0xFFE9169C.toInt()),
            ).apply { cornerRadius = Ui.dp(this@LayoutActivity, 10).toFloat() }
            setTextColor(0xFF0D1B2B.toInt())
            typeface = Typeface.DEFAULT_BOLD
        }
        leftGrid = grid(
            flowButton,
            tile("Gambar", R.drawable.ik_image) { openLeft("Gambar") }, soon("Audio", R.drawable.ik_music),
            tile("Teks wajib", R.drawable.ik_text_add) { openLeft("Teks wajib") },
            tile("Subtitle", R.drawable.ik_subtitle) { openLeft("Subtitle") },
            tile("Bingkai", R.drawable.ik_bingkai) { openLeft("Bingkai") }, soon("Animasi", R.drawable.ik_animate),
        )
        // Videonya dipotong di Motong; tombol ini untuk aset dan pesanan kampanye (belum aktif).
        rightGrid = grid(
            next,
            soon("Potong", R.drawable.ik_cut), soon("Split", R.drawable.ik_split),
            if (ProjectType.editor(this)) soon("Nuansa", R.drawable.ik_color_adjust)
            else tile("Kutipan wajib", R.drawable.ik_quote) { openLeft("Kutipan wajib") },
            soon("Reposisi", R.drawable.ik_position),
            soon("Per bagian", R.drawable.ik_storyboard), tile("Pengaturan", R.drawable.ik_project_settings) { trackSettings() },
        )

        // Trek, dengan tong sampah, urungkan, dan ulangi di bawahnya seperti editor video.
        tracks = KlipTracks(this) { player.seekTo((it * player.duration.coerceAtLeast(0)).toLong()) }
        strip = DeckStrip(this).apply {
            onTrash = {
                val chosen = flowSection?.timeline?.selectedAsset
                if (chosen != null) {
                    Ornaments.remove(this@LayoutActivity, chosen)
                    redrawImages()
                    showAssets()
                } else discard()
            }
            onUndo = { travel(true) }
            onRedo = { travel(false) }
            onSeek = {
                preview.cover = null
                player.seekTo(it)
            }
        }
        flowSection?.let { flow ->
            flow.timeline.onSeek = {
                preview.cover = null
                player.seekTo((sample?.first ?: 0L) + flow.insideAt(it))
            }
        }

        flowSection?.timeline?.let { timeline ->
            timeline.takesAssets = true
            timeline.overTrash = { x, y -> strip.overTrash(x, y) }
            timeline.onAssetTrash = { key ->
                if (key.startsWith(TEXT_ASSET)) {
                    val id = key.removePrefix(TEXT_ASSET).toInt()
                    if (id == 0) headerInput.setText("") else HeaderText.remove(this, id)
                    quoteRefresh()
                } else Ornaments.remove(this, key)
                redrawImages()
                showAssets()
            }
            timeline.onAsset = { key, from, to ->
                val span = TemplateSpan.of(from, to, timeline.length)
                if (key.startsWith(TEXT_ASSET)) HeaderText.setSpan(this, span, key.removePrefix(TEXT_ASSET).toInt())
                else Ornaments.setSpan(this, key, span)
                syncAssets()
                preview.reload()
                redraw()
            }
        }

        // Satu garis waktu saja: trek alur klip. Proyek tanpa alur memakai trek tampilan.
        flowSection?.timeline?.deck = true
        middle = column().apply {
            setBackgroundColor(PANEL_DARK)
            addView(flowSection?.timeline ?: tracks, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(strip, LinearLayout.LayoutParams(-1, Ui.dp(this@LayoutActivity, EditDeck.BOTTOM)))
        }
        dock = LinearLayout(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(0xFF101820.toInt())
            val pad = Ui.dp(this@LayoutActivity, 6)
            setPadding(pad, pad, pad, pad)
            addView(top, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(dock, LinearLayout.LayoutParams(-1, -2))
        }
        arrange(resources.configuration)
        setContentView(body)
        history.record(snapshot())
        showHistory()
        syncAssets()
        ProjectFiles.prefs(this).registerOnSharedPreferenceChangeListener(watcher)
        tick.run()
    }

    /** Tombol fitur, sama ukuran dan gayanya dengan tombol di editor video. */
    private fun tile(name: String, icon: Int, action: () -> Unit) = button(name, action).apply {
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = Ui.dp(this@LayoutActivity, 10).toFloat()
            setColor(0xFF1C2733.toInt())
        }
        setTextColor(0xFFDCE7F2.toInt())
        textSize = 9f
        maxLines = 1
        isAllCaps = false
        stateListAnimator = null
        minHeight = 0
        minimumHeight = 0
        minWidth = 0
        minimumWidth = 0
        setPadding(2, Ui.dp(this@LayoutActivity, 4), 2, Ui.dp(this@LayoutActivity, 4))
        setIcon(this, icon, 18)
    }

    /** Bilah pengaturan di samping video; tetap terang supaya tulisannya terbaca. */
    private fun pane() = ScrollView(this).apply {
        visibility = View.GONE
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = Ui.dp(this@LayoutActivity, 10).toFloat()
            setColor(0xFFFDF0F7.toInt())
        }
        val pad = Ui.dp(this@LayoutActivity, 8)
        setPadding(pad, 0, pad, 0)
    }

    /** Susunan dan ukuran dek bawah mengikuti editor video, termasuk pilihan ukuran di Pengaturan. */
    private fun layoutDeck(config: Configuration) {
        for (v in listOf(leftGrid, middle, rightGrid)) (v.parent as? ViewGroup)?.removeView(v)
        dock.removeAllViews()
        val deck = EditSettings.deck(this)
        val metrics = resources.displayMetrics
        val screenDp = (metrics.heightPixels / metrics.density).toInt()
        val thumb = if (deck.free) EditDeck.fit(deck.height, screenDp, if (narrow) 6 else 3) else 0
        val height = if (thumb > 0) EditDeck.TOP + EditDeck.BOTTOM + thumb * (if (narrow) 6 else 3)
        else if (narrow) 314 else 164
        for (grid in listOf(leftGrid, rightGrid)) {
            for (i in 0 until grid.childCount) {
                val line = grid.getChildAt(i) as ViewGroup
                for (j in 0 until line.childCount) {
                    val b = line.getChildAt(j) as Button
                    val icon = Ui.dp(this, if (thumb > 0) thumb * 2 / 5 else 18)
                    b.compoundDrawables[1]?.let {
                        it.setBounds(0, 0, icon, icon)
                        b.setCompoundDrawables(null, it, null, null)
                    }
                    b.textSize = if (thumb > 0) thumb / 6f else 9f
                }
            }
        }
        if (narrow) {
            dock.orientation = LinearLayout.VERTICAL
            dock.addView(middle, LinearLayout.LayoutParams(-1, 0, 1f))
            val grids = LinearLayout(this)
            grids.addView(leftGrid, LinearLayout.LayoutParams(0, -1, 1f))
            grids.addView(rightGrid, LinearLayout.LayoutParams(0, -1, 1f))
            dock.addView(grids, LinearLayout.LayoutParams(-1, Ui.dp(this, if (thumb > 0) thumb * 3 else 150)))
        } else {
            dock.orientation = LinearLayout.HORIZONTAL
            val width = if (thumb > 0) deck.width.coerceIn(EditDeck.MIN, EditDeck.maxWidth(config.screenWidthDp)) * 2 else 128
            val column = Ui.dp(this, width)
            dock.addView(leftGrid, LinearLayout.LayoutParams(column, -1))
            dock.addView(middle, LinearLayout.LayoutParams(0, -1, 1f))
            dock.addView(rightGrid, LinearLayout.LayoutParams(column, -1))
        }
        dock.layoutParams.height = Ui.dp(this, height)
        dock.requestLayout()
    }

    private fun setIcon(button: Button, res: Int, dp: Int) {
        val picture = getDrawable(res)!!.mutate()
        picture.setBounds(0, 0, Ui.dp(this, dp), Ui.dp(this, dp))
        button.setCompoundDrawables(null, picture, null, null)
    }

    /** Gagang buka-tutup bilah sisi, seperti di editor video. */
    private fun handle(action: () -> Unit) = button("", action).apply {
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = Ui.dp(this@LayoutActivity, 10).toFloat()
            setColor(0xFF1C2733.toInt())
        }
        setTextColor(0xFFDCE7F2.toInt())
        setPadding(0, 0, 0, 0)
        minHeight = 0
        minimumHeight = 0
    }

    private fun showHandles() {
        leftHandle.text = if (leftPane.visibility == View.VISIBLE) "⇐" else "⇒"
        rightHandle.text = if (rightPane.visibility == View.VISIBLE) "⇒" else "⇐"
    }

    private val sections = HashMap<String, View>()

    /** Isi bilah kiri. Dibuat ulang sesudah urungkan supaya pilihannya ikut kembali. */
    private fun buildSections() {
        refreshPlaces.clear()
        val position = SeekBar(this).apply {
            max = 100
            progress = FrameSettings.position(this@LayoutActivity)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    FrameSettings.save(this@LayoutActivity, FrameSettings.mode(this@LayoutActivity), value)
                    preview.reload()
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        val positionBox = column(label("Geser area potong (kiri - kanan)"), position)
        val modes = ArrayList<Button>()
        fun showMode() {
            val mode = FrameSettings.mode(this)
            modes.forEachIndexed { i, b -> Ui.style(b, main = i == mode); b.textSize = 13f }
            positionBox.visibility = if (mode == Framing.CROP) View.VISIBLE else View.GONE
        }
        Framing.NAMES.forEachIndexed { i, name ->
            modes.add(button(name) {
                FrameSettings.save(this, i, FrameSettings.position(this))
                showMode()
                preview.reload()
            })
        }
        showMode()
        val backs = ArrayList<Button>()
        fun showBack() = backs.forEachIndexed { i, b -> Ui.style(b, main = i == Backdrop.kind(this)); b.textSize = 13f }
        Backdrop.NAMES.forEachIndexed { i, name ->
            backs.add(button(name) {
                Backdrop.setKind(this, i)
                showBack()
                if (i == Backdrop.PHOTO) pick(REQUEST_BACKDROP)
            })
        }
        showBack()
        val backBox = column(
            label("Latar (hanya untuk 9:16 utuh). Terlihat di hasil render, belum di pratinjau."),
            *backs.toTypedArray(),
        )
        sections["Bingkai"] = column(
            heading("Bingkai"), column(*modes.toTypedArray()), positionBox, backBox,
            label("Geser teks atau gambar di video dengan jari untuk mengatur letaknya."),
        )
        sections["Subtitle"] = styleSection("Subtitle", SubtitleStyle.SUBTITLE)
        sections["Gambar"] = buildAssetPanel()
        if (leftPane.visibility == View.VISIBLE) fillLeft()
    }

    private fun fillLeft() {
        leftPane.removeAllViews()
        sections[leftSection]?.let { leftPane.addView(it) }
        // Daftar aset dihitung ulang setelah bagiannya benar-benar tampil.
        if (leftSection == "Gambar") leftPane.post { showAssets() }
    }

    /** Ketuk tombol yang sama sekali lagi untuk menutup. */
    private fun openLeft(name: String) {
        if (leftPane.visibility == View.VISIBLE && leftSection == name && leftPane.childCount > 0) return closeLeft()
        leftSection = name
        leftPane.visibility = View.VISIBLE
        if (narrow) rightPane.visibility = View.GONE
        fillLeft()
        showHandles()
    }

    private fun closeLeft() {
        leftPane.visibility = View.GONE
        leftPane.removeAllViews()
        showHandles()
    }

    private fun showRight(open: Boolean) {
        val flow = flowSection ?: return
        rightPane.visibility = if (open) View.VISIBLE else View.GONE
        if (open) {
            if (narrow) closeLeft()
            if (!flow.review) flow.review = true
            paintFlowButton()
        }
        showHandles()
    }

    private fun toggleFlow() {
        val flow = flowSection ?: return
        // Sudah aktif dan panelnya terbuka: ketukan berikutnya mematikan.
        val off = flow.review && rightPane.visibility == View.VISIBLE
        flow.review = !off
        showRight(!off)
        paintFlowButton()
    }

    private fun paintFlowButton() {
        val on = flowSection?.review == true
        (flowButton?.background as? android.graphics.drawable.GradientDrawable)?.apply {
            setColor(if (on) 0xFF0F4F4A.toInt() else 0xFF1C2733.toInt())
        }
        flowButton?.let {
            val ink = if (on) 0xFF10CBB8.toInt() else 0xFFDCE7F2.toInt()
            it.setTextColor(ink)
        }
    }

    /** Tong sampah: buang yang sedang dipilih di trek. */
    private fun discard() {
        val flow = flowSection ?: return toast("Belum ada yang bisa dibuang di trek ini.")
        if (flow.timeline.selected == FlowTimelineView.TEXT && flow.timeline.selectedMark < 0) {
            if (HeaderText.load(this).isBlank()) return toast("Teks wajib masih kosong.")
            headerInput.setText("")
        } else if (!flow.discard()) {
            toast("Ketuk dulu di trek: penanda alur, gambar, hook, teks wajib, atau penutup.")
        }
    }

    // Urungkan dan ulangi untuk semua pengaturan Tata letak.
    private val history = dev.cukurmantep.plan.SnapshotHistory<Map<String, Any?>>()
    private val commit = Runnable { record() }
    private val watcher = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        ui.removeCallbacks(commit)
        ui.postDelayed(commit, 500)
    }

    private fun undoable(key: String) = ClipFlowStore.undoable(key) || key == "ornaments" ||
        key.startsWith("frame_") || key.startsWith("persistent_text") ||
        key.startsWith(SubtitleStyle.SUBTITLE + "_") || key.startsWith(SubtitleStyle.HEADER + "_")

    private fun snapshot(): Map<String, Any?> = ProjectFiles.prefs(this).all.filterKeys { undoable(it) }.toMap()

    private fun record() {
        ui.removeCallbacks(commit)
        history.record(snapshot())
        showHistory()
    }

    private fun showHistory() {
        strip.canUndo = history.canUndo
        strip.canRedo = history.canRedo
    }

    /** Garis putar di trek dan bilah klip mengikuti pemutar. */
    private fun showPosition() {
        val at = player.currentPosition
        val duration = player.duration.coerceAtLeast(0)
        val clip = sample
        if (clip != null) strip.show(clip.first, clip.second, at)
        else strip.show(0L, duration, at)
        flowSection?.let { flow ->
            val text = flow.showPosition(at - (clip?.first ?: 0L))
            flow.timeline.clock = if (clip != null) text else CutList.time(at) + " / " + CutList.time(duration)
        }
    }

    private fun travel(back: Boolean) {
        record()
        val state = (if (back) history.undo() else history.redo()) ?: return
        val prefs = ProjectFiles.prefs(this)
        val edit = prefs.edit()
        prefs.all.keys.filter { undoable(it) && it !in state }.forEach { edit.remove(it) }
        for ((key, value) in state) {
            when (value) {
                is String -> edit.putString(key, value)
                is Int -> edit.putInt(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Float -> edit.putFloat(key, value)
                is Long -> edit.putLong(key, value)
            }
        }
        edit.apply()
        buildSections()
        flowSection?.reload()
        syncAssets()
        preview.cover = null
        preview.reload()
        redraw()
        history.settle(snapshot())
        showHistory()
    }

    private lateinit var playButton: Button
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var tracks: KlipTracks
    private var shownPlaying = false
    private var ticks = 0

    /** Menyamakan ikon putar/jeda dan penunjuk waktu dengan pemutar. */
    private val tick = object : Runnable {
        override fun run() {
            val playing = player.playWhenReady
            if (playing != shownPlaying) {
                shownPlaying = playing
                setIcon(playButton, if (playing) R.drawable.ik_pause else R.drawable.ik_play, 18)
                // Gambar awal atau tulisan contoh tidak menutupi video yang diputar.
                if (playing) preview.cover = null
            }
            showPosition()
            if (flowSection != null) {
                preview.clip = sample?.let { it.first..it.second } ?: (0L..(flowSection?.sampleLength() ?: 0L))
                preview.animate(player.currentPosition)
                if (ticks % 4 == 0) syncAssets()
            }
            tracks.fraction = if (player.duration > 0) player.currentPosition.toFloat() / player.duration else 0f
            if (ticks++ % 8 == 0) {
                tracks.hasText = HeaderText.load(this@LayoutActivity).isNotBlank()
                tracks.hasImage = Ornaments.list(this@LayoutActivity).isNotEmpty()
            }
            tracks.invalidate()
            ui.postDelayed(this, 250)
        }
    }

    /** Isinya sama dengan Pengaturan di editor video. */
    private fun trackSettings() {
        val box = column()
        val pad = Ui.dp(this, 16)
        box.setPadding(pad, pad, pad, pad)
        fun fixName() = "Fix Trek dan timeline: " +
            if (EditSettings.deck(this).free) "Aktif (fleksibel)" else "Mati (susunan bawaan)"
        lateinit var fix: Button
        fix = button(fixName()) {
            val deck = EditSettings.deck(this)
            EditSettings.saveDeck(this, deck.adjustable(!deck.free))
            fix.text = fixName()
        }
        box.addView(fix)
        box.addView(label("Ukuran tombol (berlaku bila Fix aktif):"))
        box.addView(row(*listOf("Kecil" to EditDeck.SMALL, "Sedang" to EditDeck.MEDIUM, "Besar" to EditDeck.BIG)
            .map { (name, size) ->
                button(name) {
                    val deck = EditSettings.deck(this)
                    EditSettings.saveDeck(this, deck.copy(free = true, width = size, height = size))
                    fix.text = fixName()
                }
            }.toTypedArray()))
        box.addView(TrackSettings.panel(this) {})
        box.addView(label("Catatan: di Bingkai, jumlah dan susunan trek ini belum mengubah hasil render."))
        android.app.AlertDialog.Builder(this)
            .setTitle("Pengaturan")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Selesai", null)
            // Layar disusun ulang supaya ukuran baru langsung terlihat.
            .setOnDismissListener { recreate() }
            .show()
    }

    /** Layar lebar: kontrol putar menempel di bawah video. Layar sempit: selebar layar di bawahnya. */
    private fun arrange(config: Configuration) {
        narrow = config.screenWidthDp < 600
        (transport.parent as? ViewGroup)?.removeView(transport)
        if (narrow) body.addView(transport, 1) else videoPane.addView(transport)
        if (narrow && leftPane.visibility == View.VISIBLE) rightPane.visibility = View.GONE
        layoutDeck(config)
        showHandles()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::body.isInitialized) return
        Nav.attach(this, Nav.LAYOUT)
        arrange(newConfig)
        body.post { if (::assetList.isInitialized) showAssets() }
    }

    private val refreshPlaces = ArrayList<() -> Unit>()

    /** Judul dan tombol; pilihan posisi dan gaya terbuka di bawahnya. */
    private fun styleSection(name: String, prefix: String): LinearLayout {
        fun current() = SubtitleStyle.load(this, prefix)
        fun keep(style: SubtitleStyle) {
            style.save(this, prefix)
            preview.reload()
        }
        val places = ArrayList<Button>()
        fun showPlace() = places.forEachIndexed { i, b ->
            Ui.style(b, main = i == current().position)
            b.textSize = 13f
        }
        SubtitleStyle.POSITIONS.forEachIndexed { i, label ->
            places.add(button(label) {
                keep(current().copy(position = i))
                showPlace()
            })
        }
        showPlace()
        refreshPlaces.add { showPlace() }

        fun choose(items: List<String>, selected: Int, change: SubtitleStyle.(Int) -> SubtitleStyle) =
            Spinner(this).apply {
                adapter = ArrayAdapter(this@LayoutActivity, android.R.layout.simple_spinner_dropdown_item, items)
                setSelection(selected)
                minimumHeight = Ui.dp(this@LayoutActivity, 40)
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        // Pilihan yang sama tidak disimpan, supaya tidak tercatat sebagai perubahan.
                        val next = current().change(position)
                        if (next != current()) keep(next)
                    }
                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                }
            }
        val style = current()
        val box = column(
            row(*places.toTypedArray()),
            row(
                choose(SubtitleStyle.FONTS.map { "Font: ${it.label}" }, style.font) { copy(font = it) },
                choose(SubtitleStyle.COLORS.map { "Warna: ${it.first}" }, style.color) { copy(color = it) },
            ),
            row(
                choose(SubtitleStyle.EFFECTS.map { "Gaya: $it" }, style.effect) { copy(effect = it) },
                choose(SubtitleStyle.SIZES.map { "Ukuran: ${it.first}" }, style.size) { copy(size = it) },
            ),
        )
        box.visibility = View.GONE
        val toggle = button("Pengaturan dan gaya") {
            box.visibility = if (box.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        return column(row(heading(name), toggle), box)
    }

    private fun redraw() = preview.show(clipTitle, "Contoh subtitle klip kamu")

    private fun buildAssetPanel(): LinearLayout {
        val prefs = ProjectFiles.prefs(this)
        headerInput = EditText(this).apply {
            hint = if (ProjectType.editor(this@LayoutActivity)) "Teks di atas video (boleh kosong)"
            else "Teks wajib di atas video (boleh kosong)"
            filters = arrayOf(InputFilter.LengthFilter(HeaderLayout.MAX_PERSISTENT_CHARS))
            setText(HeaderText.load(this@LayoutActivity))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    HeaderText.save(this@LayoutActivity, s.toString())
                    // Diisi sendiri, jadi tidak boleh terhapus sebagai teks kampanye lama.
                    prefs.edit().putBoolean(PlannerActivity.KEY_TEXT_FROM_CAMPAIGN, false).apply()
                    redraw()
                    syncAssets()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
        }
        assetList = column()
        // Teks punya panelnya sendiri: isian dulu, lalu gaya yang sama lengkapnya dengan Subtitle.
        val textName = if (ProjectType.editor(this)) "Teks atas" else "Teks wajib"
        sections["Teks wajib"] = column(
            heading(textName),
            headerInput,
            styleSection(textName, SubtitleStyle.HEADER),
        )
        if (!ProjectType.editor(this)) {
            val box = column()
            sections["Kutipan wajib"] = column(heading("Kutipan wajib"), box)
            val quotes = QuotePanel(
                this, box, { name, action -> button(name, action) },
                length = { flowSection?.sampleLength() ?: 30_000L },
            ) {
                preview.reload()
                redraw()
                syncAssets()
            }
            quoteRefresh = { quotes.fill() }
            quoteRefresh()
        }
        return column(heading("Gambar dan aset"), assetList)
    }

    private fun pick(request: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, request)
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        val many = data.clipData
        val picked = if (many != null) (0 until many.itemCount).map { many.getItemAt(it).uri }
        else listOfNotNull(data.data)
        if (requestCode == REQUEST_BACKDROP) {
            val uri = picked.firstOrNull() ?: return
            toast(if (Backdrop.savePhoto(this, uri)) "Foto latar tersimpan." else "Foto tidak bisa dibaca.")
            return
        }
        if (requestCode == REQUEST_FLOW_IMAGE) {
            val failed = picked.count { ClipFlowStore.addImage(this, it) == null }
            if (failed > 0) toast("$failed file bukan gambar yang bisa dibaca.")
            flowSection?.imagePicked()
            return
        }
        for (uri in picked) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            ProjectFiles.move(this, uri, false)
        }
        val all = (ProjectFiles.uris(this, ProjectFiles.KEY_ASSETS) + picked).distinct()
        ProjectFiles.prefs(this).edit().putString(ProjectFiles.KEY_ASSETS, all.joinToString("\n")).apply()
        showAssets()
        saveFiles()
    }

    private fun saveFiles() = ProjectFiles.sync(this) { n ->
        runOnUiThread { toast("$n bahan gagal disimpan ke folder proyek.") }
    }

    private fun nameOf(uri: Uri) = ProjectFiles.displayName(this, uri) ?: LOST

    private fun kindOf(uri: Uri) =
        AssetKind.kind(nameOf(uri), runCatching { contentResolver.getType(uri) }.getOrNull())

    private class Item(val id: String, val uri: Uri?, val name: String, val kind: AssetKind.Kind)

    /** Galeri aset: ketuk satu kotak, pengaturannya muncul di bawah barisnya. */
    private fun showAssets() {
        // Lebar baru diketahui setelah panel tampil.
        if (assetList.width == 0) {
            assetList.post { if (assetList.width > 0) showAssets() }
            return
        }
        assetList.removeAllViews()
        val items = ArrayList<Item>()
        if (Ornaments.list(this).any { it.uri == Ornaments.LEGACY }) {
            items.add(Item(Ornaments.LEGACY, null, "Logo lama", AssetKind.Kind.IMAGE))
        }
        for (uri in ProjectFiles.files(this, requirement = false)) {
            items.add(Item(uri.toString(), uri, nameOf(uri), kindOf(uri)))
        }
        val used = Ornaments.list(this).map { Ornaments.source(it.uri) }.toSet()
        val columns = (assetList.width / Ui.dp(this, 112)).coerceIn(2, 5)

        // Kotak pertama selalu tombol tambah.
        val tiles = ArrayList<Pair<Item?, View>>()
        tiles.add(null to AssetViews.tile(this, "Tambah aset", "+", null, null, null, false) { pick(REQUEST_ASSET) })
        for (item in items.sortedBy { it.kind }) {
            val lost = item.uri != null && item.name == LOST && item.id in used
            val bitmap = if (item.uri == null) Ornaments.load(this).firstOrNull()?.bitmap
            else if (lost) Ornaments.load(this) { Ornaments.source(it.uri) == item.id }.firstOrNull()?.bitmap else null
            val badge = if (item.id in used) "Dipakai" else null
            tiles.add(item to AssetViews.tile(
                this, if (lost) "File asli hilang" else item.name, mark(item.kind), item.uri.takeUnless { lost },
                bitmap, badge, item.id == opened,
            ) {
                opened = if (opened == item.id) null else item.id
                showAssets()
            }.also { if (!lost) drag(item, it) })
        }
        val gap = Ui.dp(this, 3)
        for (line in tiles.chunked(columns)) {
            val row = LinearLayout(this)
            for (i in 0 until columns) {
                val view = line.getOrNull(i)?.second ?: View(this)
                row.addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(gap, gap, gap, gap) })
            }
            assetList.addView(row)
            line.mapNotNull { it.first }.firstOrNull { it.id == opened }?.let { addDetail(it) }
        }
        if (items.isEmpty()) assetList.addView(label("Tambahkan logo, ornamen, musik, atau teks."))
    }

    private fun mark(kind: AssetKind.Kind) = when (kind) {
        AssetKind.Kind.IMAGE -> "IMG"
        AssetKind.Kind.AUDIO -> "\u266B"
        AssetKind.Kind.VIDEO -> "\u25B6"
        AssetKind.Kind.TEXT -> "Aa"
        AssetKind.Kind.FONT -> "Ff"
        AssetKind.Kind.DOCUMENT -> "DOC"
        AssetKind.Kind.OTHER -> "?"
    }

    private fun addDetail(item: Item) {
        val panel = Ui.panel(this)
        val entry = Ornaments.list(this).firstOrNull { Ornaments.source(it.uri) == item.id }
        panel.addView(label(item.name))
        if (entry != null) {
            panel.addView(label("Posisi"))
            for (line in AssetLayout.CORNERS.indices.chunked(3)) {
                panel.addView(row(*line.map { i ->
                    chip(AssetLayout.CORNERS[i], i == entry.corner) { change(item.id, i, entry.size) }
                }.toTypedArray()))
            }
            // Bingkai penuh tidak memakai ukuran.
            if (AssetLayout.CORNERS.getOrNull(entry.corner).let { it != null && it != "Bingkai penuh" }) {
                panel.addView(label("Ukuran"))
                panel.addView(row(*AssetLayout.SIZES.indices.map { i ->
                    chip(AssetLayout.SIZES[i].first, i == entry.size) { change(item.id, entry.corner, i) }
                }.toTypedArray()))
            }
        }
        val actions = ArrayList<View>()
        val uri = item.uri
        if (entry != null) {
            actions.add(button("Lepas") {
                Ornaments.list(this).filter { Ornaments.source(it.uri) == item.id }.forEach { Ornaments.remove(this, it.uri) }
                redrawImages()
                showAssets()
            })
        } else if (uri != null && item.kind == AssetKind.Kind.IMAGE) {
            actions.add(chip("Pasang ke video", true) { place(uri) })
        }
        if (uri != null) {
            if (item.kind == AssetKind.Kind.TEXT) actions.add(button("Jadi teks wajib") { useAsHeader(uri) })
            actions.add(button("Buka") { open(uri) })
            actions.add(button("Pindahkan") {
                Ornaments.list(this).filter { Ornaments.source(it.uri) == item.id }.forEach { Ornaments.remove(this, it.uri) }
                redrawImages()
                ProjectFiles.move(this, uri, true)
                opened = null
                showAssets()
                toast("Dipindahkan ke Persyaratan.")
            })
        }
        panel.addView(row(*actions.toTypedArray()))
        if (item.kind == AssetKind.Kind.AUDIO || item.kind == AssetKind.Kind.VIDEO || item.kind == AssetKind.Kind.FONT) {
            panel.addView(label("Disimpan di proyek, belum ikut dirender."))
        }
        assetList.addView(panel, LinearLayout.LayoutParams(-1, -2))
    }

    private fun chip(text: String, on: Boolean, action: () -> Unit) = button(text, action).also {
        Ui.style(it, main = on)
        it.textSize = 13f
    }

    private fun change(id: String, corner: Int, size: Int) {
        Ornaments.list(this).filter { Ornaments.source(it.uri) == id }.forEach { Ornaments.update(this, it.uri, corner, size) }
        redrawImages()
        showAssets()
    }

    private fun place(uri: Uri) {
        if (Ornaments.add(this, uri) == null) return toast("File itu bukan gambar yang bisa dibaca.")
        redrawImages()
        showAssets()
    }

    private fun redrawImages() {
        preview.reload()
        redraw()
        syncAssets()
    }

    /** Lajur aset di garis waktu mengikuti gambar yang terpasang. */
    private fun syncAssets() {
        val timeline = flowSection?.timeline ?: return
        timeline.assets = Ornaments.list(this).map { entry ->
            val source = Ornaments.source(entry.uri)
            val name = if (entry.uri == Ornaments.LEGACY) "Logo lama"
            else assetNames.getOrPut(source) { nameOf(Uri.parse(source)) }
            FlowTimelineView.Asset(entry.uri, name, TemplateSpan.resolve(entry.span, timeline.length))
        } + HeaderText.ids(this).drop(1).filter { HeaderText.load(this, it).isNotBlank() }.map { id ->
            FlowTimelineView.Asset(
                "$TEXT_ASSET$id", "Kutipan: " + HeaderText.load(this, id).take(14),
                TemplateSpan.resolve(HeaderText.span(this, id), timeline.length), "#B0568C",
            )
        }
    }

    private val assetNames = HashMap<String, String>()
    private var quoteRefresh: () -> Unit = {}

    /** Aset dari galeri dilepas di garis waktu: gambar tampil 1 detik di situ, teks jadi teks wajib. */
    private fun dropAsset(item: Item, at: Long) {
        val uri = item.uri
        val timeline = flowSection?.timeline ?: return
        when {
            uri == null -> Unit
            item.kind == AssetKind.Kind.TEXT -> useAsHeader(uri)
            item.kind != AssetKind.Kind.IMAGE -> toast("Jenis aset ini belum ikut dirender di proyek kliping.")
            else -> {
                val key = Ornaments.add(this, uri) ?: return toast("File itu bukan gambar yang bisa dibaca.")
                Ornaments.setSpan(this, key, TemplateSpan.of(at, at + Span.DEFAULT_MS, timeline.length))
                redrawImages()
                showAssets()
                timeline.selectedAsset = key
                timeline.invalidate()
                sample?.let { player.seekTo(it.first + at) }
            }
        }
    }

    private fun drag(item: Item, tile: View) {
        val timeline = flowSection?.timeline ?: return
        // Hanya gambarnya yang ditarik; nama di bawahnya tetap bisa dipakai menggulir panel.
        val picture = (tile as ViewGroup).getChildAt(0)
        AssetDrag.attach(
            this, picture,
            makeGhost = {
                TextView(this).apply {
                    text = mark(item.kind) + "\n" + item.name
                    maxLines = 3
                    textSize = 11f
                    setTextColor(0xFFFFFFFF.toInt())
                }
            },
            onTap = { tile.performClick() },
            onOver = { x, y -> timeline.dragOver(x, y) },
            onDrop = { x, y -> timeline.dropAt(x, y)?.let { dropAsset(item, it) } },
            onCancel = { timeline.dragCancel() },
        )
    }

    private fun useAsHeader(uri: Uri) {
        val text = readText(uri)?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.joinToString(" ")
        if (text.isNullOrEmpty()) return toast("Teks tidak terbaca.")
        headerInput.setText(text.take(HeaderLayout.MAX_PERSISTENT_CHARS))
        if (text.length > HeaderLayout.MAX_PERSISTENT_CHARS) {
            toast("Teks dipotong menjadi ${HeaderLayout.MAX_PERSISTENT_CHARS} huruf. Periksa lagi.")
        }
    }

    private fun open(uri: Uri) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, contentResolver.getType(uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(view) }.onFailure { toast("Tidak ada aplikasi untuk membuka file ini.") }
    }

    /** Teks dari file .txt, .html, atau .docx; null bila jenisnya tidak didukung. */
    private fun readText(uri: Uri): String? = runCatching {
        val name = nameOf(uri).lowercase()
        val kind = kindOf(uri)
        contentResolver.openInputStream(uri)!!.use { input ->
            when {
                name.endsWith(".docx") -> {
                    val zip = ZipInputStream(input)
                    generateSequence { zip.nextEntry }.firstOrNull { it.name == "word/document.xml" }
                        ?.let { DocText.fromXml(zip.reader().readLimited()) }
                }
                name.endsWith(".html") || name.endsWith(".htm") ->
                    Html.fromHtml(input.reader().readLimited(), Html.FROM_HTML_MODE_LEGACY).toString()
                kind == AssetKind.Kind.TEXT -> input.reader().readLimited()
                else -> null
            }
        }
    }.getOrNull()

    private fun Reader.readLimited(): String {
        val buffer = CharArray(MAX_CHARS)
        var total = 0
        while (total < buffer.size) {
            val n = read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return String(buffer, 0, total)
    }

    private fun heading(value: String) = TextView(this).apply {
        text = value
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, Ui.dp(this@LayoutActivity, 10), 0, 0)
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        for (v in views) addView(v)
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

    private fun row(vararg views: View) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, Ui.dp(this@LayoutActivity, 6), 0, 0)
        for (v in views) {
            val weight = if (v is TextView && v !is Button && v !is EditText) 0f else 1f
            addView(v, LinearLayout.LayoutParams(if (weight > 0) 0 else -2, -2, weight))
        }
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onBackPressed() = StepLock.confirm(this, Nav.PROJECT) { finish() }

    override fun onPause() {
        if (::player.isInitialized) {
            player.pause()
            saveFiles()
        }
        super.onPause()
    }

    override fun onDestroy() {
        ui.removeCallbacks(tick)
        ui.removeCallbacks(commit)
        ProjectFiles.prefs(this).unregisterOnSharedPreferenceChangeListener(watcher)
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    private companion object {
        const val REQUEST_ASSET = 2002
        const val TEXT_ASSET = "teks:"
        const val REQUEST_BACKDROP = 2010
        const val REQUEST_FLOW_IMAGE = 2003
        const val MAX_CHARS = 60_000
        const val LOST = "(file tidak bisa dibuka)"
        val PANEL_DARK = 0xFF16202A.toInt()
    }
}
