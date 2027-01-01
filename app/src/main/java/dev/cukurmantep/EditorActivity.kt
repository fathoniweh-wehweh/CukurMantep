package dev.cukurmantep

import kotlin.math.roundToInt
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.ProjectFolder
import dev.cukurmantep.plan.AssetLayout
import dev.cukurmantep.plan.AudioCut
import dev.cukurmantep.plan.ClipRoom
import dev.cukurmantep.plan.CameraMotion
import dev.cukurmantep.plan.EditCanvas
import dev.cukurmantep.plan.EditDeck
import dev.cukurmantep.plan.AutoCut
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.FlowPlan
import dev.cukurmantep.plan.SplitLayout
import dev.cukurmantep.plan.TrackLength
import dev.cukurmantep.plan.TrackMove
import dev.cukurmantep.plan.Span
import dev.cukurmantep.plan.HeaderLayout

/** Editor video satu layar: bilah atas, menu, pratinjau, dan garis waktu. */
class EditorActivity : Activity() {

    private lateinit var player: ExoPlayer
    private lateinit var screen: VideoPreview
    private lateinit var timeline: EditTimelineView
    private lateinit var actions: LinearLayout
    private lateinit var transport: LinearLayout
    private lateinit var side: LinearLayout
    private lateinit var bottom: LinearLayout
    private var deckState = EditDeck()
    /** true = gagang tarik ukuran sedang ditampilkan. */
    private var resizing = false
    /** Mode "Atur posisi": hanya video dan tombol putar, supaya benda di layar leluasa disentuh. */
    private var placing = false
    private lateinit var placeButton: Button
    /** Teks yang sedang diedit di panel Teks. */
    private var activeText = 0

    private fun textKey(id: Int) = if (id == 0) TEXT_KEY else "$TEXT_KEY#$id"

    /** Nomor teks dari kunci klip; null bila bukan klip teks. */
    private fun textId(key: String): Int? =
        if (key == TEXT_KEY) 0 else if (key.startsWith("$TEXT_KEY#")) key.substringAfter('#').toIntOrNull() else null
    private val speeds = floatArrayOf(0.2f, 0.5f, 1f, 2f, 5f)
    private var speed = 2
    private lateinit var panel: LinearLayout
    private lateinit var panelScroll: ScrollView
    private lateinit var status: TextView
    private lateinit var playButton: Button
    /** Tombol Video di samping trek; dicoret bila multi trek mati. */
    private lateinit var videoShortcut: Button
    private var revealMenu: () -> Unit = {}
    /** Potongan yang transisinya sedang diatur. */
    private var joint = 1
    private val animator = object : Runnable {
        override fun run() {
            follow()
            transitionPreview()
            previewEnd?.let {
                // Pratinjau blok berhenti di ujung blok, atau dibatalkan bila dijeda.
                val reached = position() >= it - 40
                if (reached || !clock.playing) {
                    if (reached) pause()
                    previewEnd = null
                }
            }
            screen.animate(position(), gif = false)
            ui.postDelayed(this, 40)
        }
    }
    private var previewEnd: Long? = null
    private lateinit var monitor: TextView
    private val fileSizes = HashMap<Uri, Long>()
    private val videoSizes = HashMap<Uri, Pair<Int, Int>>()

    private fun bytesOf(uri: Uri): Long = fileSizes.getOrPut(uri) {
        runCatching { contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }
            .getOrNull()?.coerceAtLeast(0) ?: 0L
    }

    private fun pixelsOf(uri: Uri): Pair<Int, Int> = videoSizes.getOrPut(uri) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(this, uri)
            fun read(key: Int) = reader.extractMetadata(key)?.toIntOrNull() ?: 0
            val w = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0) h to w else w to h
        } catch (_: Exception) {
            0 to 0
        } finally {
            reader.release()
        }
    }

    /** Lama garis waktu, ukuran semua file asetnya, dan perkiraan ukuran hasil full render. */
    private fun updateMonitor() {
        val total = fullLength
        val videos = history.parts.flatMap { listOf(it) + it.cells }.mapNotNull { sources.getOrNull(it.source) }
        val layers = if (VideoLayers.multi(this)) VideoLayers.list(this).map { it.uri } else emptyList()
        val images = Ornaments.list(this).filter { it.uri != Ornaments.LEGACY }.map { Uri.parse(Ornaments.source(it.uri)) }
        // File yang dipakai berkali-kali dihitung sekali.
        val bytes = (videos + layers + Layers.audio(this).map { it.uri } + images).distinct().sumOf { bytesOf(it) }

        var output = 0.0
        val first = history.parts.firstOrNull()?.let { sources.getOrNull(it.source) }
        if (first != null && total > 0) {
            val (w, h) = pixelsOf(first)
            val choice = EditSettings.load(this)
            val fixed = history.parts.any { it.look.rotation % 180 != 0 || it.cells.isNotEmpty() } || videos.distinct().size > 1
            val (outW, outH) = EditCanvas.size(choice, w, h, fixed) ?: (w to h)
            // Kualitas otomatis: encoder yang memilih, jadi dipakai perkiraan menengah.
            val bitrate = EditCanvas.bitrate(choice.quality, outW, outH).takeIf { it > 0 } ?: (outW * outH * 3)
            output = EditCanvas.megabytes(bitrate, total)
        }
        val seconds = total / 1000
        val time = "%d:%02d".format(seconds / 60, seconds % 60)
        monitor.text = "Durasi $time \u00b7 Aset ${(bytes / 1_000_000.0).toInt()} MB\nHasil full render \u00b1${output.toInt()} MB"
    }

    /** Rentang klip yang dipilih di Video 1. */
    private fun blockRange(): LongRange? {
        if (selected !in history.parts.indices) return null
        val block = EditParts.block(history.parts, selected)
        return EditParts.offset(history.parts, block.first)..
            EditParts.offset(history.parts, block.last) + history.parts[block.last].length
    }

    /** Jenis tombol samping yang sedang menunggu hasil impor. */
    private var pending: String? = null
    /** Jenis aset yang ditampilkan panel; null berarti semua. */
    private var filter: String? = null
    private val shortcutButtons = HashMap<String, Button>()
    private lateinit var exportButton: Button
    private lateinit var clipsButton: Button
    private lateinit var partButton: Button
    private lateinit var cutButton: Button
    private lateinit var flowButton: Button
    /** Trek yang sedang dipakai fitur Per bagian. */
    private var partRow = Layers.VIDEO
    /** Klip dasar selama mode tumpukan. */
    private var stackBase: String? = null
    /** Klip video tambahan yang sedang diatur transisinya; null = Video 1. */
    private var fadeKey: String? = null
    private var flowOn = false
    private var shownPiece: String? = null
    /** Klip video tambahan yang sedang diatur di bilah kanan; null = video utama. */
    private var shownLayer: Int? = null
    private lateinit var frame: FrameEditor
    private var frameClip: VideoLayers.Layer? = null
    private var history = EditParts.History(emptyList())
    private var video: Uri? = null
    private var selected = 0
    private var tool = 0
    private var wasRunning = false
    private val ui = Handler(Looper.getMainLooper())

    private var tickCount = 0
    private val tracks by lazy { TrackPreview(this) }
    private var menuHidden = false
    private var resultsHidden = true
    private var refreshResults: () -> Unit = {}

    /** Gambar dibaca dari penyimpanan, jadi cukup tiap 2 detik saja. */
    private fun updateLanes() {
        if (measure()) loadPlayer()
        // Trek teks muncul begitu fitur Teks dibuka, dan tetap ada selama teksnya terisi.
        timeline.hasText = tool == TEXT
        val clips = Ornaments.list(this).map {
            val name = if (it.uri == Ornaments.LEGACY) "Logo lama" else nameOf(Uri.parse(Ornaments.source(it.uri)))
            EditTimelineView.Clip(it.uri, Ornaments.track(this, it.uri), name, it.span)
        }
        timeline.clips = clips + HeaderText.ids(this).mapNotNull { id ->
            HeaderLayout.lines(HeaderText.load(this, id), "").firstOrNull()?.let {
                EditTimelineView.Clip(textKey(id), HeaderText.row(this, id), it, HeaderText.span(this, id))
            }
        } + audioClips() + layerClips()
    }

    private fun audioClips(): List<EditTimelineView.Clip> {
        val total = fullLength
        return Layers.audio(this).map { a ->
            val length = Layers.length(this, a.uri)
            EditTimelineView.Clip(
                "$AUDIO_KEY${a.id}", a.row, nameOf(a.uri), AudioCut.shown(a.piece, total, length, a.music),
                { mode, delta ->
                    val next = TrackLength.edit(a.piece, mode, delta, total, EditParts.total(history.parts), length, a.music)
                    AudioCut.shown(next, total + TrackLength.HEADROOM, length, a.music).let {
                        if (next.span.end < 0) AudioCut.shown(next, total, length, a.music) else it
                    }
                },
                if (a.music) "#80452F" else "#563B7A",
            )
        }
    }

    /** Klip video tambahan: digeser, ditarik tepinya, dan dipotong seperti klip lain. */
    private fun layerClips(): List<EditTimelineView.Clip> {
        if (!VideoLayers.multi(this)) return emptyList()
        val total = fullLength
        return VideoLayers.list(this).map { layer ->
            val length = VideoLayers.length(this, layer)
            EditTimelineView.Clip(
                "$LAYER_KEY${layer.id}", layer.row, nameOf(layer.uri), layer.shown(total, length),
                { mode, delta ->
                    val next = VideoLayers.fit(this, layer, mode, delta, total)
                    AudioCut.shown(next, total + TrackLength.HEADROOM, length, false)
                },
                "#0F5F58",
            )
        }
    }

    private fun layerId(key: String) = if (key.startsWith(LAYER_KEY)) key.removePrefix(LAYER_KEY).toIntOrNull() else null

    private fun layerOf(key: String) = layerId(key)?.let { id -> VideoLayers.list(this).firstOrNull { it.id == id } }

    private fun selectedLayer() = timeline.selectedClip?.let { layerOf(it) }

    /** Klip video tambahan baru di [ms]; langsung terpilih. [row] = trek tempat dijatuhkan. */
    private fun addLayer(uri: Uri, ms: Long, row: Int?) {
        keep(uri)
        val total = fullLength
        val empty = Layers.extras(this).filter { Layers.kind(it) == Layers.VIDEO }
        // Jatuh di trek video tambahan memakai trek itu; di tempat lain mengisi trek kosong atau membuat baru.
        val track = row?.takeIf { it in VideoLayers.rows(this) || it in empty } ?: empty.firstOrNull()
        if (track != null) Layers.removeTrack(this, track)
        val id = VideoLayers.add(this, uri, Span.at(ms, total).start, total, track)
        updateLanes()
        timeline.selectClip("$LAYER_KEY$id")
        timeline.reveal(VideoLayers.list(this).firstOrNull { it.id == id }?.row ?: id)
        redraw()
    }

    /** Ukuran bingkai dan video [uri], untuk menghitung posisi saat pindah trek. */
    private fun frameOf(uri: Uri): TrackMove.Frame {
        if (ratios[uri] == null) durationOf(uri)
        val video = ratios[uri] ?: 0f
        val choice = EditSettings.load(this)
        val first = sources.getOrNull(history.parts.firstOrNull()?.source ?: 0)
        val base = ratios[first]?.takeIf { it > 0 } ?: video
        val ratio = EditCanvas.frameRatio(choice, base).takeIf { it > 0 } ?: 16f / 9
        return TrackMove.Frame(ratio, video, choice.crop)
    }

    /** Klip Video 1 ke trek tambahan [row]. */
    private fun moveToExtra(index: Int, row: Int, delta: Long) {
        if (ExportState.running) return
        val part = history.parts.getOrNull(index) ?: return
        TrackMove.blocker(part)?.let { return toast(it) }
        val uri = sources.getOrNull(part.source) ?: return
        val rest = TrackMove.takeOut(history.parts, index) ?: return
        val empty = row in Layers.extras(this)
        val clip = TrackMove.toClip(part, frameOf(uri))
        val wanted = EditParts.offset(history.parts, index) + delta
        val id = VideoLayers.insert(this, uri, clip, row, wanted, fullLength)
            ?: return toast("Trek itu tidak punya tempat kosong sepanjang klip ini.")
        if (empty) Layers.removeTrack(this, row)
        change(rest)
        updateLanes()
        timeline.selectClip("$LAYER_KEY$id")
        redraw()
        val hidden = TrackMove.hidden(part)
        if (hidden.isNotEmpty()) {
            toast("Disimpan, tapi belum tampil di trek ini: ${hidden.joinToString()}. Muncul lagi di Video 1.")
        }
    }

    /** Klip trek tambahan kembali ke Video 1. */
    private fun moveToMain(layer: VideoLayers.Layer, delta: Long) {
        if (layer.fade) return toast("Matikan dulu transisi Pudar masuk di klip ini.")
        val total = fullLength
        val shown = layer.shown(total, VideoLayers.length(this, layer))
        val start = shown.startIn(total)
        val clip = TrackMove.Clip(
            layer.x, layer.y, layer.size, layer.volume, layer.rotation, layer.flip,
            layer.brightness, layer.contrast, layer.saturation, layer.speed,
            shown.endIn(total) - start, layer.piece.offset, layer.kept,
            layer.angle, layer.cropLeft, layer.cropTop, layer.cropRight, layer.cropBottom, layer.style,
        )
        val frame = frameOf(layer.uri)
        val source = EditSettings.addSource(this, layer.uri)
        sources = EditSettings.sources(this)
        val part = TrackMove.toPart(clip, frame, source, VideoLayers.duration(this, layer.uri))
            ?: return toast("Klip ini terlalu pendek untuk dipindah.")
        val (next, index) = TrackMove.putIn(history.parts, part, start + delta, total + TrackLength.HEADROOM)
            ?: return toast("Video 1 tidak punya tempat kosong sepanjang klip ini.")
        VideoLayers.remove(this, layer.id)
        timeline.selectClip(null)
        selected = index
        change(next)
        timeline.reveal(Layers.VIDEO)
        updateLanes()
        redraw()
    }

    private fun audioId(key: String) = if (key.startsWith(AUDIO_KEY)) key.removePrefix(AUDIO_KEY).toIntOrNull() else null

    /** Trek audio baru mulai di [ms], langsung terpilih supaya bisa digeser atau dipotong. */
    private fun addAudio(uri: Uri, music: Boolean, ms: Long, row: Int? = null) {
        val total = fullLength
        val at = Span.at(ms, total).start
        val id = Layers.add(this, music, uri, at, Layers.length(this, uri), row)
        updateLanes()
        timeline.selectClip("$AUDIO_KEY$id")
        timeline.reveal(row ?: id)
        redraw()
    }

    /** Potong tepat di garis merah: klip aset yang terpilih, atau video bila tidak ada. */
    private fun cutAtPlayhead() {
        if (ExportState.running || cutClip()) return
        edit(EditParts.split(history.parts, position()), "Terlalu dekat dengan ujung bagian.")
        timeline.reveal(Layers.VIDEO)
    }

    /** Tombol Potong untuk klip yang terpilih; false bila tidak ada, jadi video yang dipotong. */
    private fun cutClip(): Boolean {
        val key = timeline.selectedClip ?: return false
        if (ExportState.running) return true
        if (textId(key) != null) {
            toast("Teks belum bisa dipotong. Atur lamanya dengan menarik tepinya.")
            return true
        }
        val total = fullLength
        val audio = audioId(key)
        val layer = layerId(key)
        val done = if (audio != null) Layers.split(this, audio, position(), total)
        else if (layer != null) VideoLayers.split(this, layer, position(), total)
        else Ornaments.split(this, key, position(), total)
        if (!done) toast("Ketuk klip tepat di titik yang mau dipotong, lalu tekan Potong.")
        else {
            updateLanes()
            redraw()
        }
        return true
    }

    private val tick = object : Runnable {
        override fun run() {
            timeline.playhead = position()
            if (tickCount % 10 == 0) updateMonitor()
            if (tickCount++ % 10 == 0) updateLanes()
            timeline.invalidate()
            val playing = clock.playing
            playButton.text = if (playing) "Jeda" else "Putar"
            icon(playButton, if (playing) R.drawable.ed_pause else R.drawable.ed_play)
            slim(playButton)
            showExport()
            applyPart()
            screen.visible(
                Layers.on(this@EditorActivity, Layers.VIDEO),
                Layers.on(this@EditorActivity, Layers.IMAGE),
                Layers.on(this@EditorActivity, Layers.TEXT),
                Layers.on(this@EditorActivity, Layers.ANIM),
            )
            screen.animate(position())
            syncLayers()
            screen.refreshStyle()
            // Garis tepi di pratinjau menunjukkan video tambahan mana yang sedang diatur.
            val editing = !resultsHidden && (rightTool == ADJUST || rightTool == COLOR || rightTool == PART)
            screen.extras.focus = if (editing) selectedLayer()?.id else null
            screen.extras.grabAll = !resultsHidden && rightTool == ADJUST
            // Per bagian: potongan suara lain diketuk, panelnya ikut.
            if (!resultsHidden && rightTool == PART && partRow != Layers.VIDEO && timeline.selectedClip != shownPiece) refreshResults()
            // Reposisi dan Nuansa mengikuti klip video tambahan yang diketuk.
            if (!resultsHidden && (rightTool == ADJUST || rightTool == COLOR) && selectedLayer()?.id != shownLayer) refreshResults()
            syncCells()
            if (rightTool == ADJUST) syncFrame()
            // Posisi putar pindah ke layar bagi gambar lain: bingkai sentuhnya ikut.
            if (!resultsHidden && rightTool == SPLIT && imageGroup().map { it.uri } != shownImages) refreshResults()
            tracks.sync(clock.running && speeds[speed] == 1f, position(), fullLength)
            ui.postDelayed(this, 200)
        }
    }

    private var shown: EditParts.Look? = null
    private val ratios = HashMap<Uri?, Float>()
    private var loaded = emptyList<Triple<Int, Long, Long>>()
    /** Ruas yang sedang dimuat di pemutar; urutannya sama dengan daftar putarnya. */
    private var segments = emptyList<EditParts.Segment>()
    /** Panjang video: mengikuti klip paling akhir di trek mana pun. */
    private var fullLength = 0L
    private var sources = emptyList<Uri>()
    private val lengths = HashMap<Uri, Long>()

    private lateinit var splitTouch: SplitEditor
    private var editImages = false
    private var imageCell = 0
    private var shownImages = emptyList<String>()

    /** Klip gambar satu layar bagi yang sedang tampil di posisi putar. */
    private fun imageGroup(): List<Ornaments.Entry> {
        val total = fullLength
        val cells = Ornaments.list(this).filter { it.corner == Ornaments.CELL }
        val first = cells.firstOrNull { it.span.visible(position(), total) } ?: return emptyList()
        val track = Ornaments.track(this, first.uri)
        return cells.filter { it.span == first.span && Ornaments.track(this, it.uri) == track }
    }

    private fun saveImageLook(key: String, look: EditParts.Look) {
        Ornaments.setLook(this, key, look)
        screen.reload()
        screen.cellDraft = null
        screen.show("")
        refreshResults()
    }
    /** Pengaturan potongan yang sedang diseret, belum disimpan. */
    private var draft: EditParts.Part? = null

    /** Nomor bagian video yang sedang diputar; -1 di celah. */
    private fun playingIndex() = segments.getOrNull(player.currentMediaItemIndex)?.part ?: -1

    private fun playingPart(): EditParts.Part? {
        val at = playingIndex()
        return draft?.takeIf { at == selected } ?: history.parts.getOrNull(at)
    }

    private fun syncCells() = screen.cells.sync(
        playingPart(), sources, clock.running,
        position() - EditParts.offset(history.parts, maxOf(0, playingIndex())), speeds[speed],
        if (Layers.on(this, Layers.VIDEO)) Layers.volume(this, Layers.VIDEO) / 100f else 0f,
    )

    /** Samakan pratinjau dengan pengaturan bagian yang sedang diputar. */
    private fun applyPart() {
        val part = playingPart()
        screen.blank = part == null && segments.isNotEmpty()
        if (part == null) {
            screen.split = null
            if (player.playbackParameters.speed != speeds[speed]) player.setPlaybackSpeed(speeds[speed])
            return
        }
        val look = part.look
        val base = if (Layers.on(this, Layers.VIDEO)) Layers.volume(this, Layers.VIDEO) / 100f else 0f
        player.volume = base * look.volume / 100f
        val rate = speeds[speed] * look.speed / 100f
        if (player.playbackParameters.speed != rate) player.setPlaybackSpeed(rate)
        if (look != shown) {
            shown = look
            screen.look(look.rotation, look.flip, StyleFx.fallback(look.style, lookColors(look)), look.style)
            screen.shape(look)
        }
        screen.split = if (part.cells.isEmpty()) null
        else SplitLayout.boxes(part.cells.size + 1, part.layout)[0]
        val at = position()
        val start = EditParts.offset(history.parts, EditParts.indexAt(history.parts, at).coerceAtLeast(0))
        screen.motion(CameraMotion.at(look.motion, (at - start) * look.speed / 100, part.endMs - part.startMs))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = VideoPreview(this)
        screen.onMoved = {}
        screen.extras.onPick = { id ->
            timeline.selectClip("$LAYER_KEY$id")
            timeline.invalidate()
            refreshResults()
        }
        screen.extras.onDropped = { refreshResults() }
        Ornaments.purge(this)
        ProjectFiles.prefs(this).registerOnSharedPreferenceChangeListener(watcher)
        frame = FrameEditor(this, screen) { next -> adjust { next } }
        frame.visibility = View.GONE
        frame.onBox = { frameLayer(it) }
        frame.other = { x, y -> screen.layerIdAt(x, y).let { it != null && it != frameClip?.id } }
        screen.addView(frame, ViewGroup.LayoutParams(-1, -1))
        splitTouch = SplitEditor(
            this, screen,
            { cell ->
                if (editImages) imageCell = cell else splitCell = cell
                refreshResults()
            },
            { cell, look ->
                if (editImages) {
                    imageGroup().getOrNull(cell)?.let { screen.cellDraft = it.uri to look }
                } else {
                    draft = EditParts.cellLook(history.parts, selected, cell) { look }.getOrNull(selected)
                    applyPart()
                    syncCells()
                }
            },
            { cell, look ->
                if (editImages) {
                    imageGroup().getOrNull(cell)?.let { saveImageLook(it.uri, look) }
                } else {
                    draft = null
                    change(EditParts.cellLook(history.parts, selected, cell) { look })
                }
            },
        )
        splitTouch.visibility = View.GONE
        screen.addView(splitTouch, ViewGroup.LayoutParams(-1, -1))
        screen.zoomable = true
        screen.onViewChanged = {
            frame.invalidate()
            splitTouch.invalidate()
        }
        addZoomButtons()
        player = ExoPlayer.Builder(this).build()
        player.setVideoTextureView(screen.texture)
        player.addListener(object : Player.Listener {
            // Masuk atau keluar celah langsung terlihat, tidak menunggu putaran berikutnya.
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                applyPart()
            }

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
            previewEnd = null
            seek(ms)
            val i = EditParts.indexAt(history.parts, ms)
            if (i >= 0) select(i)
        }

        playButton = button("Putar") {
            previewEnd = null
            if (clock.playing) {
                pause()
            } else {
                play()
            }
        }
        timeline.onLayerTransition = { key ->
            fadeKey = key
            timeline.selectClip(key)
            revealMenu()
            showPanel(TRANSITION)
        }
        timeline.onTransition = { i ->
            fadeKey = null
            joint = i
            revealMenu()
            showPanel(TRANSITION)
        }
        timeline.onUndo = { travel(true) }
        timeline.onRedo = { travel(false) }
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
        // Bilah atas: Home dan Pengaturan di kiri, Simpan di kanan.
        actions.setBackgroundColor(0xFF16202A.toInt())
        // Seukuran tombol fitur di dek bawah.
        val square = Ui.dp(this, 44)
        val tall = Ui.dp(this, 38)
        fun iconButton(res: Int, name: String, action: () -> Unit) = ImageButton(this).apply {
            setImageResource(res)
            setColorFilter(0xFFDCE7F2.toInt())
            contentDescription = name
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dp(context, 10).toFloat()
                setColor(0xFF1C2733.toInt())
            }
            setOnClickListener { action() }
            // Ikon 18 dp.
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            val edge = Ui.dp(context, 10)
            setPadding(edge, edge, edge, edge)
            actions.addView(this, LinearLayout.LayoutParams(square, tall).apply { setMargins(2, 2, 2, 2) })
        }
        iconButton(R.drawable.ic_rumah, "Home") { home() }
        iconButton(R.drawable.ed_settings, "Pengaturan") { settings() }
        // Monitor garis waktu di samping Pengaturan.
        // Tanpa ini teks dua baris didorong turun mengikuti garis dasar tombol, lalu terpotong.
        actions.isBaselineAligned = false
        actions.gravity = android.view.Gravity.CENTER_VERTICAL
        monitor = TextView(this).apply {
            textSize = 14f
            maxLines = 2
            includeFontPadding = false
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFFDCE7F2.toInt())
        }
        actions.addView(monitor, LinearLayout.LayoutParams(0, -2, 1f))
        val saveButton = button("Simpan") { save(); toast("Proyek tersimpan.") }
        icon(saveButton, R.drawable.ed_save)
        slim(saveButton)
        actions.addView(saveButton, LinearLayout.LayoutParams(Ui.dp(this, 64), tall).apply { setMargins(2, 2, 2, 2) })
        placeButton = button("Posisi") { place(!placing) }
        fill(
            transport,
            button("Lambat") { changeSpeed(-1) } to R.drawable.ed_speed,
            button("-5 dtk") { seek(maxOf(position() - 5000, 0)) } to R.drawable.ed_previous,
            playButton to R.drawable.ed_play,
            button("Stop") { pause(); seek(0) } to R.drawable.ed_stop,
            button("+5 dtk") { seek(minOf(position() + 5000, fullLength)) } to R.drawable.ed_next,
            button("Cepat") { changeSpeed(1) } to R.drawable.ed_speed,
            placeButton to R.drawable.ik_position,
        )
        for (i in 0 until transport.childCount) {
            val b = transport.getChildAt(i) as Button
            slim(b)
            b.layoutParams.height = tall
        }
        // Pintasan aset di samping trek: dua kolom, tiga baris.
        listOf(
            Triple("Gambar", R.drawable.ed_image) { shortcut("Gambar") },
            Triple("Audio", R.drawable.ed_audio) { shortcut("Audio") },
            Triple("Teks", R.drawable.ed_text) {
                resultsHidden = true
                revealMenu()
                showPanel(TEXT)
                timeline.reveal(Layers.TEXT)
            },
            Triple("Video", R.drawable.ed_video) { shortcut("Video") },
            Triple("Animasi", R.drawable.ed_layers) { shortcut("Animasi") },
            Triple("Kanvas", R.drawable.ed_frame) {
                resultsHidden = true
                revealMenu()
                showPanel(CANVAS)
            },
        ).chunked(2).forEach { pair ->
            val line = LinearLayout(this).apply { isBaselineAligned = false }
            for ((name, res, action) in pair) {
                val b = object : Button(this) {
                    override fun onDraw(canvas: android.graphics.Canvas) {
                        super.onDraw(canvas)
                        if (text.toString() != "Video" || VideoLayers.multi(context)) return
                        val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                        stroke.color = 0xFFFF6B8A.toInt()
                        stroke.strokeWidth = Ui.dp(context, 2).toFloat()
                        canvas.drawLine(width * 0.2f, height * 0.8f, width * 0.8f, height * 0.2f, stroke)
                    }
                }
                b.text = name
                b.setOnClickListener { action() }
                dark(b, false)
                icon(b, res)
                b.compoundDrawables[1]?.setBounds(0, 0, Ui.dp(this, 18), Ui.dp(this, 18))
                b.setCompoundDrawables(null, b.compoundDrawables[1], null, null)
                b.textSize = 9f
                b.maxLines = 1
                b.minHeight = 0
                b.minimumHeight = 0
                if (name == "Video") videoShortcut = b
                shortcutButtons[name] = b
                line.addView(b, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(2, 2, 2, 2) })
            }
            side.addView(line, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        flowButton = button("Alur video") { toggleFlow() }
        dark(flowButton, false)
        icon(flowButton, R.drawable.ed_flow)
        flowButton.compoundDrawables[1]?.setBounds(0, 0, Ui.dp(this, 18), Ui.dp(this, 18))
        flowButton.setCompoundDrawables(null, flowButton.compoundDrawables[1], null, null)
        flowButton.textSize = 9f
        flowButton.maxLines = 1
        flowButton.minHeight = 0
        flowButton.minimumHeight = 0
        // Dibungkus baris supaya ikut membesar di mode jempol.
        val flowLine = LinearLayout(this)
        flowLine.addView(flowButton, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(2, 2, 2, 2) })
        side.addView(flowLine, LinearLayout.LayoutParams(-1, 0, 1f))
        timeline.onFlow = { index, mark ->
            saveFlow(flowMarks().mapIndexed { i, m -> if (i == index) mark else m })
        }
        // Di kanan garis waktu; pengaturannya tampil di bilah kanan.
        acts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun act(name: String, res: Int, action: () -> Unit) = button(name, action).also {
            icon(it, res)
            it.compoundDrawables[1]?.setBounds(0, 0, Ui.dp(this, 18), Ui.dp(this, 18))
            it.setCompoundDrawables(null, it.compoundDrawables[1], null, null)
            it.textSize = 9f
            it.maxLines = 1
            it.minHeight = 0
            it.minimumHeight = 0
        }
        // Ketuk langsung memotong; tahan untuk potong otomatis.
        cutButton = act("Potong", R.drawable.ed_scissors) { cutAtPlayhead() }
        cutButton.setOnLongClickListener { openRight(CUT_PANEL); true }
        timeline.onCutHead = { cutAtPlayhead() }
        splitButton = act("Split", R.drawable.ed_split) { toggleSplit() }
        colorButton = act("Nuansa", R.drawable.ed_color) { openRight(COLOR) }
        clipsButton = act("Clip render", R.drawable.ed_render_clip) { openRight(CLIP_RENDER) }
        adjustButton = act("Reposisi", R.drawable.ed_speed) { openRight(ADJUST) }
        exportButton = act("Full render", R.drawable.ed_render) {
            if (ExportState.running) export() else openRight(FULL_RENDER)
        }
        partButton = act("Per bagian", R.drawable.ed_part) { togglePartPanel() }
        for (pair in listOf(cutButton, splitButton, colorButton, clipsButton, adjustButton, exportButton, partButton).chunked(2)) {
            val line = LinearLayout(this).apply { isBaselineAligned = false }
            for (b in pair) line.addView(b, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(2, 2, 2, 2) })
            acts.addView(line, LinearLayout.LayoutParams(-1, 0, 1f))
        }

        timeline.onDelete = { row, part ->
            if (row == Layers.VIDEO && part < 0) {
                removeMainTrack()
            } else if (row == Layers.VIDEO) {
                if (history.parts.size == 1 && timelineLength(this, emptyList()) > 0) edit(emptyList(), "")
                else edit(EditParts.delete(history.parts, part), "Minimal harus ada satu bagian.")
            } else {
                removeLayer(row)
            }
        }
        timeline.onReorder = { from, slot ->
            val next = EditParts.reorder(history.parts, from, slot)
            if (next != null && !ExportState.running) {
                selected = if (slot > from) slot - 1 else slot
                change(next)
            }
        }
        timeline.onShift = { index, delta ->
            if (!ExportState.running && index in history.parts.indices) {
                val start = EditParts.offset(history.parts, EditParts.block(history.parts, index).first)
                selected = index
                change(EditParts.moveTo(history.parts, index, start + delta))
            }
        }
        timeline.onSwap = { first, second -> swapClips(first, second) }
        timeline.onMoveRow = { key, row, delta ->
            val layer = layerOf(key)
            if (layer != null && !ExportState.running && row == Layers.VIDEO) {
                moveToMain(layer, delta)
            } else if (layer != null && !ExportState.running) {
                // Trek kosong buatan "Trek baru" dipakai sebagai trek klip ini.
                val empty = row in Layers.extras(this)
                if (VideoLayers.moveRow(this, layer.id, row, delta, fullLength)) {
                    if (empty) Layers.removeTrack(this, row)
                    updateLanes()
                    timeline.selectClip(key)
                    redraw()
                } else toast("Trek itu tidak punya tempat kosong sepanjang klip ini.")
            }
        }
        timeline.onPartMove = { index, row, delta -> moveToExtra(index, row, delta) }
        timeline.onRename = { id, title -> renameTrack(id, title) }
        timeline.onDropAsset = { item, slot, ms, row -> drop(item, slot, ms, row) }
        timeline.onSpan = { key, span ->
            val id = textId(key)
            if (id != null) HeaderText.setSpan(this, span, id) else Ornaments.setSpan(this, key, span)
            updateLanes()
            screen.reload()
            screen.show("")
        }
        timeline.onDeleteClip = { key -> removeClip(key) }
        timeline.onAdjust = { key, mode, delta ->
            val layer = layerOf(key)
            if (layer != null) {
                val total = fullLength
                VideoLayers.update(this, layer.copy(piece = VideoLayers.fit(this, layer, mode, delta, total)))
                updateLanes()
                timeline.invalidate()
            }
            val a = Layers.audio(this).firstOrNull { it.id == audioId(key) }
            if (a != null) {
                val total = fullLength
                val next = TrackLength.edit(
                    a.piece, mode, delta, total, EditParts.total(history.parts), Layers.length(this, a.uri), a.music,
                )
                Layers.edit(this, a.id, next)
                updateLanes()
                timeline.invalidate()
            }
        }
        timeline.onTracksMoved = { screen.show("") }
        timeline.onDropLayer = { item, ms, row ->
            // Multi trek mati: video masuk ke trek utama.
            if (!VideoLayers.multi(this)) addVideos(listOf(item.uri)) else addLayer(item.uri, ms, row)
        }
        timeline.onVolume = { id -> volumeDialog(id) }
        timeline.onTrim = { i, start, end ->
            EditParts.resize(history.parts, i, start, end, timeline.sourceEnds.getOrElse(i) { 0L })?.let { edit(it, "") }
        }

        timeline.onStackPick = { key ->
            val now = timeline.stackKeys.orEmpty()
            if (key != stackBase) timeline.stackKeys = if (key in now) now - key else now + key
            refreshResults()
        }
        timeline.onPickClip = { row, key ->
            // Satu layar bagi hanya dari satu trek.
            if (row != pickRow) timeline.clipPicks = emptyList()
            pickRow = row
            timeline.clipPicks = if (key in timeline.clipPicks) timeline.clipPicks - key else timeline.clipPicks + key
            picks = emptyList()
            showPicks()
        }
        timeline.onPick = { i ->
            timeline.clipPicks = emptyList()
            picks = if (i in picks) picks - i else picks + i
            showPicks()
        }
        timeline.onStack = { from, to ->
            timeline.clipPicks = emptyList()
            picks = (picks + to + from).distinct()
            showPicks()
        }

        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        target = panel
        panelScroll = ScrollView(this).apply { addView(panel) }
        status = TextView(this).apply {
            textSize = 12f
            maxLines = 3
        }

        arrange(resources.configuration)
        load()
        ProjectFiles.makeFolders(this)
        showPanel(ASSETS)
    }

    /** Mendatar: aksi; menu+panel | video; lapisan. Tegak: aksi, video, lapisan, panel, menu. */
    private fun arrange(config: Configuration) {
        for (v in listOf(screen, timeline, acts, actions, transport, side, bottom, panelScroll, status)) {
            (v.parent as? ViewGroup)?.removeView(v)
        }
        val wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        panelScroll.visibility = View.VISIBLE
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            isFocusableInTouchMode = true
            val pad = Ui.dp(this@EditorActivity, 6)
            setPadding(pad, pad, pad, pad)
        }
        // Garis waktu berlapis; lebih pendek bila layarnya rendah (HP mendatar).
        // Cukup untuk mistar, dua trek, dan baris bawah.
        deckState = EditSettings.deck(this)
        // Mode jempol: tombol jadi patokan, tinggi trek = tinggi tombol.
        val thumb = if (deckState.free) thumbDp(config) else 0
        val track = Ui.dp(
            this,
            if (thumb > 0) EditDeck.TOP + EditDeck.BOTTOM + thumb * (if (config.screenWidthDp < 600) 6 else 3)
            else if (config.screenWidthDp < 600) 314 else 164,
        )
        sizeButtons(thumb)
        if (placing) {
            root.addView(screen, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(transport)
            setContentView(root)
            return
        }
        root.addView(actions)
        val handle = menuHandle()
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rightScroll = ScrollView(this).apply { addView(results) }
        val rightHandle = menuHandle()
        fun showResults() {
            rightScroll.visibility = if (resultsHidden) View.GONE else View.VISIBLE
            rightHandle.text = if (resultsHidden) "⇐" else "⇒"
            if (!resultsHidden) fillResults(results)
            updateRight()
        }
        rightHandle.setOnClickListener { resultsHidden = !resultsHidden; showResults() }
        refreshResults = { showResults() }
        showResults()
        val menu = LinearLayout(this)
        val lanes = LinearLayout(this)
        // Layar sempit (HP tegak): tombol turun ke bawah garis waktu supaya garis waktunya tetap lebar.
        val narrow = config.screenWidthDp < 600
        if (narrow) {
            lanes.orientation = LinearLayout.VERTICAL
            lanes.addView(timeline, LinearLayout.LayoutParams(-1, 0, 1f))
            val grids = LinearLayout(this)
            grids.addView(side, LinearLayout.LayoutParams(0, -1, 1f))
            grids.addView(acts, LinearLayout.LayoutParams(0, -1, 1f))
            lanes.addView(grids, LinearLayout.LayoutParams(-1, Ui.dp(this, if (thumb > 0) thumb * 3 else 150)))
        } else {
            // Lebar kedua kolom sama, supaya semua kotak seukuran kotak Potong.
            val column = Ui.dp(this, if (thumb > 0) thumbWidth(config) * 2 else 128)
            lanes.addView(side, LinearLayout.LayoutParams(column, -1))
            lanes.addView(timeline, LinearLayout.LayoutParams(0, -1, 1f))
            lanes.addView(acts, LinearLayout.LayoutParams(column, -1))
        }
        // Mode atur ukuran: gagang tinggi di atas dek, gagang lebar di samping tombol.
        var tallBar: View? = null
        if (resizing && thumb > 0) {
            val rows = if (narrow) 6 else 3
            val screenDp = (resources.displayMetrics.heightPixels / resources.displayMetrics.density).toInt()
            fun live() {
                val h = thumbDp(config)
                lanes.layoutParams?.let {
                    it.height = Ui.dp(this, EditDeck.TOP + EditDeck.BOTTOM + h * rows)
                    lanes.layoutParams = it
                }
                if (narrow) {
                    val grids = side.parent as View
                    grids.layoutParams.height = Ui.dp(this, h * 3)
                    grids.requestLayout()
                } else {
                    for (grid in listOf(side, acts)) {
                        grid.layoutParams.width = Ui.dp(this, thumbWidth(config) * 2)
                        grid.requestLayout()
                    }
                }
                sizeButtons(h)
            }
            var from = 0
            val tall = LinearLayout(this)
            tall.addView(
                handleBar("\u21d5 Tarik: tinggi", { _, dy ->
                    val max = EditDeck.fit(EditDeck.MAX, screenDp, rows)
                    deckState = deckState.copy(height = (from - dy / rows).toInt().coerceIn(EditDeck.MIN, max))
                    live()
                }) { from = thumbDp(config) },
                LinearLayout.LayoutParams(0, -1, 3f),
            )
            val done = button("\u2713 Selesai") { resizing = false; arrange(resources.configuration) }
            tall.addView(done, LinearLayout.LayoutParams(0, -1, 1f))
            tallBar = tall
            if (!narrow) {
                // direction: tombol kiri membesar bila ditarik ke kanan, tombol kanan sebaliknya.
                fun wideBar(direction: Int) = handleBar("\u21d4", { dx, _ ->
                    val width = (from + direction * dx / 2).toInt()
                    deckState = deckState.copy(width = width.coerceIn(EditDeck.MIN, EditDeck.maxWidth(config.screenWidthDp)))
                    live()
                }) { from = thumbWidth(config) }
                lanes.addView(wideBar(1), 1, LinearLayout.LayoutParams(Ui.dp(this, 32), -1))
                lanes.addView(wideBar(-1), 3, LinearLayout.LayoutParams(Ui.dp(this, 32), -1))
            }
        }
        fun apply() {
            panelScroll.visibility = if (menuHidden) View.GONE else View.VISIBLE
            handle.text = if (menuHidden) "⇒" else "⇐"
        }
        handle.setOnClickListener { menuHidden = !menuHidden; apply() }
        revealMenu = { menuHidden = false; apply() }
        apply()
        if (wide) {
            val row = LinearLayout(this)
            row.addView(panelScroll, LinearLayout.LayoutParams(0, -1, 2f))
            row.addView(handle, LinearLayout.LayoutParams(Ui.dp(this, 28), -1))
            menu.orientation = LinearLayout.VERTICAL
            menu.addView(screen, LinearLayout.LayoutParams(-1, 0, 1f))
            menu.addView(transport)
            row.addView(menu, LinearLayout.LayoutParams(0, -1, 3f))
            row.addView(rightHandle, LinearLayout.LayoutParams(Ui.dp(this, 28), -1))
            row.addView(rightScroll, LinearLayout.LayoutParams(0, -1, 2f))
            root.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(status)
            tallBar?.let { root.addView(it, LinearLayout.LayoutParams(-1, Ui.dp(this, 40))) }
            root.addView(lanes, LinearLayout.LayoutParams(-1, track))
            root.addView(bottom)
        } else {
            root.addView(screen, LinearLayout.LayoutParams(-1, 0, 3f))
            root.addView(transport)
            root.addView(status)
            tallBar?.let { root.addView(it, LinearLayout.LayoutParams(-1, Ui.dp(this, 40))) }
            root.addView(lanes, LinearLayout.LayoutParams(-1, track))
            root.addView(bottom)
            root.addView(handle, LinearLayout.LayoutParams(-1, Ui.dp(this, 32)))
            root.addView(panelScroll, LinearLayout.LayoutParams(-1, 0, 2f))
            root.addView(rightHandle, LinearLayout.LayoutParams(-1, Ui.dp(this, 32)))
            root.addView(rightScroll, LinearLayout.LayoutParams(-1, 0, 2f))
        }
        setContentView(root)
    }

    /** Tombol ukuran tampilan di tepi kanan pratinjau, paling atas supaya selalu bisa ditekan. */
    private fun addZoomButtons() {
        val bar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for ((name, hint, action) in listOf(
            Triple("+", "Perbesar tampilan") { screen.zoomView(1.25f) },
            Triple("\u2212", "Kecilkan tampilan") { screen.zoomView(0.8f) },
            Triple("Awal", "Tampilan awal") { screen.resetView() },
        )) {
            val b = button(name) { action() }
            b.contentDescription = hint
            slim(b)
            b.textSize = if (name == "Awal") 11f else 18f
            b.minWidth = 0
            b.minimumWidth = 0
            bar.addView(b, LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 40)).apply { setMargins(2, 2, 2, 2) })
        }
        screen.addView(bar, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL))
    }

    private fun place(on: Boolean) {
        placing = on
        resizing = false
        placeButton.text = if (on) "Selesai" else "Posisi"
        dark(placeButton, on)
        slim(placeButton)
        if (on) {
            toast("Ketuk benda lalu geser atau cubit. +/\u2212 untuk ukuran tampilan.")
        }
        arrange(resources.configuration)
        updateRight()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        if (placing) place(false) else super.onBackPressed()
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

    /** Tinggi satu tombol di mode jempol, disesuaikan dengan layar. */
    private fun thumbDp(config: Configuration): Int {
        val metrics = resources.displayMetrics
        val screenDp = (metrics.heightPixels / metrics.density).toInt()
        return EditDeck.fit(deckState.height, screenDp, if (config.screenWidthDp < 600) 6 else 3)
    }

    private fun thumbWidth(config: Configuration): Int =
        deckState.width.coerceIn(EditDeck.MIN, EditDeck.maxWidth(config.screenWidthDp))

    /** Gagang besar seperti saat memotong gambar: tarik untuk mengubah ukuran tombol. */
    private fun handleBar(text: String, drag: (Float, Float) -> Unit, start: () -> Unit) = Button(this).apply {
        this.text = text
        dark(this, true)
        textSize = 16f
        var downX = 0f
        var downY = 0f
        setOnTouchListener { v, event ->
            val density = resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    downX = event.rawX
                    downY = event.rawY
                    start()
                }
                MotionEvent.ACTION_MOVE -> drag((event.rawX - downX) / density, (event.rawY - downY) / density)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> EditSettings.saveDeck(this@EditorActivity, deckState)
            }
            true
        }
    }

    /** Ikon dan tulisan tombol ikut membesar; [thumb] 0 = ukuran bawaan. */
    private fun sizeButtons(thumb: Int) {
        for (grid in listOf(side, acts)) {
            // Kolom tombol mengisi penuh tinggi dek, tanpa ruang kosong.
            grid.setPadding(0, 0, 0, 0)
            for (i in 0 until grid.childCount) {
                val line = grid.getChildAt(i) as? ViewGroup ?: continue
                for (j in 0 until line.childCount) {
                    val b = line.getChildAt(j) as? Button ?: continue
                    val picture = b.compoundDrawables[1] ?: continue
                    val icon = Ui.dp(this, if (thumb > 0) thumb * 2 / 5 else 18)
                    picture.setBounds(0, 0, icon, icon)
                    b.setCompoundDrawables(null, picture, null, null)
                    b.textSize = if (thumb > 0) thumb / 6f else 9f
                }
            }
        }
    }

    /** Ukuran sama dengan tombol fitur: ikon 18 dp, tulisan 9 sp. */
    private fun slim(button: Button) {
        button.textSize = 9f
        button.maxLines = 1
        button.minHeight = 0
        button.minimumHeight = 0
        button.setPadding(2, Ui.dp(this, 2), 2, Ui.dp(this, 2))
        button.compoundDrawables[1]?.let {
            it.setBounds(0, 0, Ui.dp(this, 18), Ui.dp(this, 18))
            button.setCompoundDrawables(null, it, null, null)
        }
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
        // Daftar bingkai versi lama dipindah ke pustaka aset (PNG = gambar, GIF = animasi).
        prefs.getString(KEY_FRAMES, null)?.let { old ->
            old.lines().filter { it.isNotEmpty() }.map { Uri.parse(it) }
                .forEach { MediaLibrary.add(this, MediaLibrary.Item(MediaLibrary.imageKind(this, it), it)) }
            prefs.edit().remove(KEY_FRAMES).apply()
        }
        sources = EditSettings.sources(this)
        var parts = emptyList<EditParts.Part>()
        if (video != null) {
            if (prefs.getString(KEY_EDIT_VIDEO, null) == uri.toString()) {
                // Gabungan klip sudah tidak ada; gabungan lama di proyek dilepas.
                parts = TrackStore.main(this).orEmpty().map { it.copy(group = 0) }
                // Bagian dari video yang sudah tidak bisa dibaca dibuang.
                val readable = sources.indices.filter { durationOf(sources[it]) > 0 }.toSet()
                parts = parts.filter { it.source in readable }
                    .map { p -> p.copy(cells = p.cells.filter { it.source in readable }) }
            } else {
                // Video proyek berganti: Video 1 mulai baru, trek lain tetap.
                TrackStore.clearMain(this)
                if (VideoLayers.list(this).isEmpty()) EditSettings.clearSources(this)
            }
            // Tersimpan kosong berarti Video 1 memang dikosongkan; trek lain tetap jalan.
            val emptied = prefs.getString(KEY_EDIT_VIDEO, null) == uri.toString() && TrackStore.main(this)?.isEmpty() == true
            if (parts.isEmpty() && !emptied) {
                parts = listOf(EditParts.Part(0, duration, source = EditSettings.addSource(this, uri!!)))
            }
            sources = EditSettings.sources(this)
            if (emptied) durationOf(sources.first())
        }
        history = EditParts.History(parts)
        selected = 0
        loaded = emptyList()
        shown = null
        screen.canvasChoice = EditSettings.load(this)
        refresh()
    }

    private fun durationOf(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            fun read(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
            val w = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val turned = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            if (w > 0 && h > 0) ratios[uri] = if (turned) h.toFloat() / w else w.toFloat() / h
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            retriever.release()
        }
    }

    /** true bila panjang video berubah. */
    private fun measure(): Boolean {
        val now = if (video == null) 0L else timelineLength(this, history.parts)
        if (now == fullLength) return false
        fullLength = now
        timeline.length = now
        screen.total = now
        return true
    }

    /** Samakan daftar putar dengan ruas garis waktu. */
    private fun loadPlayer() {
        val uri = video
        val next = if (uri == null) emptyList() else EditParts.segments(history.parts, fullLength)
        // Celah ditandai sumber -1, supaya perubahan panjangnya juga memuat ulang pemutar.
        val ranges = next.map { s ->
            if (s.part < 0) Triple(-1, 0L, s.length)
            else history.parts[s.part].let { Triple(it.source, it.startMs, it.endMs) }
        }
        if (uri == null) {
            player.clearMediaItems()
            segments = next
        } else if (ranges != loaded || player.mediaItemCount != ranges.size) {
            // Posisi dibaca dengan daftar lama, sebelum diganti.
            val at = position()
            pause()
            segments = next
            player.setMediaItems(next.map { s ->
                // Celah diputar sebagai file hening kecil; layarnya dihitamkan di applyPart.
                if (s.part < 0) MediaItem.fromUri(Uri.fromFile(silenceFile(cacheDir, s.length, 8_000, 1)))
                else history.parts[s.part].let {
                    MediaItem.Builder().setUri(sources[it.source]).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(it.startMs)
                            .setEndPositionMs(it.endMs)
                            .build(),
                    ).build()
                }
            })
            player.prepare()
            seek(at.coerceAtMost(fullLength))
        } else {
            segments = next
        }
        loaded = ranges
    }

    /** Pasang ulang pemutar bila potongan berubah, lalu simpan otomatis. */
    private fun refresh() {
        measure()
        loadPlayer()
        // Video 1 kosong: bingkai tetap memakai ukuran video utama.
        screen.baseRatio = ratios[sources.getOrNull(history.parts.firstOrNull()?.source ?: 0)] ?: 0f
        if (history.parts.isEmpty() && screen.videoRatio <= 0) screen.videoRatio = screen.baseRatio
        applyPart()
        screen.total = fullLength
        timeline.parts = history.parts
        timeline.names = history.parts.map { part -> sources.getOrNull(part.source)?.let { nameOf(it) }.orEmpty() }
        // Nomor klip bisa berubah, jadi pilihan di mode split diulang dari awal.
        picks = emptyList()
        timeline.picks = picks
        timeline.clipPicks = emptyList()
        timeline.sourceEnds = history.parts.map { part ->
            sources.getOrNull(part.source)?.let { source -> lengths.getOrPut(source) { durationOf(source) } } ?: 0L
        }
        select(selected.coerceIn(0, maxOf(0, history.parts.lastIndex)))
        timeline.canUndo = undoLog.canUndo
        timeline.canRedo = undoLog.canRedo
        timeline.invalidate()
        save()
        showPanel(tool)
    }

    /** Jam editor. Video mengikuti jam ini, bukan sebaliknya. */
    private val clock = dev.cukurmantep.plan.PlayClock { android.os.SystemClock.elapsedRealtime() }

    private fun position(): Long = clock.position().coerceAtMost(fullLength)

    private fun play() {
        if (position() >= fullLength) seek(0)
        clock.play()
        player.play()
        syncLayers()
    }

    private fun pause() {
        val wasPlaying = clock.playing
        clock.pause()
        player.pause()
        // Gambar disamakan dengan jam, supaya titik potong tepat.
        if (wasPlaying) seekVideo(position())
        syncLayers()
    }

    /** Samakan video trek lain dengan jam editor. */
    private fun syncLayers() = screen.extras.sync(clock.running, position(), fullLength, speeds[speed])

    /** Dipanggil terus-menerus: jaga video tetap seirama dengan jam. */
    private fun follow() {
        // Jam menunggu video di trek mana pun yang masih memuat.
        val layersWaiting = screen.extras.waiting
        val wasRunning = clock.running
        clock.hold(player.playbackState == Player.STATE_BUFFERING || layersWaiting)
        if (!clock.playing) return
        if (position() >= fullLength) return pause()
        // Selama trek lain memuat, Video 1 ikut berhenti supaya tidak mendahului.
        player.playWhenReady = !layersWaiting
        if (clock.running != wasRunning) syncLayers()
        if (player.playbackState != Player.STATE_READY) return
        val at = videoPosition() ?: return
        val limit = (400 * maxOf(1f, clock.rate * (playingPart()?.look?.speed ?: 100) / 100f)).toLong()
        if (kotlin.math.abs(at - position()) > limit) seekVideo(position())
    }

    /** Posisi pemutar video menurut garis waktu; null bila tidak ada yang dimuat. */
    private fun videoPosition(): Long? {
        val segment = segments.getOrNull(player.currentMediaItemIndex) ?: return null
        if (segment.part < 0) return segment.start + player.currentPosition
        val part = history.parts.getOrNull(segment.part) ?: return null
        return segment.start + part.toTimeline(player.currentPosition)
    }

    private fun seek(ms: Long) {
        clock.seek(ms)
        seekVideo(ms)
        syncLayers()
        timeline.playhead = ms
        timeline.invalidate()
    }

    private fun seekVideo(ms: Long) {
        if (segments.isEmpty()) return
        val i = segments.indexOfFirst { ms < it.start + it.length }.let { if (it < 0) segments.lastIndex else it }
        if (i >= player.mediaItemCount) return
        val segment = segments[i]
        val inside = maxOf(0L, ms - segment.start)
        val part = history.parts.getOrNull(segment.part)
        player.seekTo(i, part?.toSource(inside) ?: inside)
    }

    private fun select(index: Int) {
        val moved = selected != index
        selected = index
        timeline.selected = index
        timeline.invalidate()
        if (moved) {
            splitCell = 0
            refreshResults()
        }
    }

    private fun save() {
        val uri = video ?: return
        TrackStore.setMain(this, history.parts)
        ProjectFiles.prefs(this).edit()
            .putString(KEY_EDIT_VIDEO, uri.toString())
            .apply()
    }

    private fun showPanel(index: Int) {
        showLeft(index)
        refreshResults()
    }

    private fun showLeft(index: Int) {
        tool = index
        updateLanes()
        panel.removeAllViews()
        // Mode review: semua pintasan aset berhenti.
        for (b in shortcutButtons.values) {
            b.isEnabled = !flowOn
            b.alpha = if (flowOn) 0.35f else 1f
        }
        for ((name, b) in shortcutButtons) {
            dark(
                b,
                when (name) {
                    "Teks" -> index == TEXT
                    "Kanvas" -> index == CANVAS
                    else -> index == ASSETS && filter != null && filter == kindOf(name)
                },
            )
        }
        if (ExportState.running) {
            add(label("Pengaturan dikunci selama video diproses."))
            return
        }
        if (flowOn) {
            add(label("Mode review alur video. Fitur aset berhenti sampai Alur video dimatikan."))
            return
        }
        when (index) {
            ASSETS -> assetPanel()
            CUT -> Unit
            TRANSITION -> transitionPanel()
            TEXT -> textPanel()
            else -> canvasPanel()
        }
    }

    private fun transitionPanel() {
        fadeKey?.let { layerOf(it) }?.let { layer ->
            add(label("Transisi awal klip ${VideoLayers.name(this, layer.row)}"))
            for ((name, fade) in listOf("Tanpa transisi" to false, "Pudar masuk" to true)) {
                add(button(if (fade == layer.fade) "\u2713 $name" else name) {
                    if (!ExportState.running) VideoLayers.update(this, layer.copy(fade = fade))
                    timeline.invalidate()
                    showPanel(TRANSITION)
                    seek(maxOf(0L, layer.piece.span.start - 1000))
                    play()
                })
            }
            return
        }
        val part = history.parts.getOrNull(joint) ?: return add(label("Potong video dulu."))
        add(label("Transisi klip $joint ke ${joint + 1}"))
        Transitions.NAMES.forEachIndexed { type, name ->
            add(button(if (type == part.transition) "\u2713 $name" else name) {
                change(history.parts.mapIndexed { i, p -> if (i == joint) p.copy(transition = type) else p })
                showPanel(TRANSITION)
                seek(maxOf(0L, EditParts.offset(history.parts, joint) - 1000))
                play()
            })
        }
    }

    /** Perkiraan transisi di pratinjau, hanya saat diputar. */
    private fun transitionPreview() {
        val i = playingIndex()
        val part = history.parts.getOrNull(i)
        var type = 0
        var a = 0f
        if (part != null && clock.running) {
            val ms = position() - EditParts.offset(history.parts, i)
            val enter = if (i > 0) part.transition else 0
            val leave = history.parts.getOrNull(i + 1)?.transition ?: 0
            type = if (ms < part.length / 2) enter else leave
            if (type != 0) a = Transitions.amount(ms, part.length, type == enter, type == leave)
        }
        screen.alpha = if (type == 1) 1f - a else 1f
        screen.foreground = if (type == 2 && a > 0f) {
            android.graphics.drawable.ColorDrawable(((a * 255).toInt() shl 24) or 0xFFFFFF)
        } else null
        val zoom = if (type == 3) 1f + a else 1f
        screen.scaleX = zoom
        screen.scaleY = zoom
        screen.translationX = if (type == 4) screen.width * a else 0f
    }

    private val undoLog = dev.cukurmantep.plan.SnapshotHistory<Map<String, Any?>>()
    private var undoProject: String? = null
    private val commit = Runnable { record() }

    /** Semua perubahan pengaturan lewat sini, dari layar mana pun; digabung bila beruntun. */
    private val watcher = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        ui.removeCallbacks(commit)
        ui.postDelayed(commit, 500)
    }

    /** Yang bisa diurungkan. Pengaturan render dan hasil transkripsi sengaja tidak ikut. */
    private fun undoable(key: String) = key in setOf(
        TrackStore.KEY, KEY_EDIT_VIDEO, ProjectFiles.KEY_VIDEO, "ornaments", "text_library",
        "edit_sources", "edit_ratio", "edit_crop", "edit_position", "edit_manual_w", "edit_manual_h",
    ) || key.startsWith("lyr_") || key.startsWith("persistent_text") || key.startsWith(SubtitleStyle.HEADER + "_")

    private fun snapshot(): Map<String, Any?> = ProjectFiles.prefs(this).all.filterKeys { undoable(it) }.toMap()

    private fun record() {
        ui.removeCallbacks(commit)
        undoLog.record(snapshot())
        timeline.canUndo = undoLog.canUndo
        timeline.canRedo = undoLog.canRedo
        timeline.invalidate()
    }

    private fun travel(back: Boolean) {
        if (ExportState.running) return
        record()
        val state = (if (back) undoLog.undo() else undoLog.redo()) ?: return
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
        val keep = selected
        val at = position()
        if (prefs.getString(ProjectFiles.KEY_VIDEO, null) != video?.toString()) player.clearMediaItems()
        load()
        select(keep.coerceIn(0, maxOf(0, history.parts.lastIndex)))
        seek(at.coerceAtMost(fullLength))
        ui.removeCallbacks(commit)
        undoLog.settle(snapshot())
        record()
        redraw()
    }

    private fun change(next: List<EditParts.Part>) {
        if (next.size > history.parts.size) timeline.reveal(Layers.VIDEO)
        history.change(next)
        refresh()
    }

    private fun edit(next: List<EditParts.Part>?, problem: String) {
        if (ExportState.running) return
        if (next == null) toast(problem) else change(next)
    }

    private fun adjust(edit: (EditParts.Look) -> EditParts.Look) =
        change(EditParts.look(history.parts, selected, edit))

    /** Baris "nama: nilai" dengan tombol kurang dan tambah. */
    private fun stepper(name: String, value: String, down: () -> Unit, up: () -> Unit) {
        add(label("$name: $value"))
        val row = LinearLayout(this)
        row.addView(button("\u2212", down), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(button("+", up), LinearLayout.LayoutParams(0, -2, 1f))
        add(row)
    }

    private fun updateLayer(id: Int, edit: (VideoLayers.Layer) -> VideoLayers.Layer) {
        if (ExportState.running) return
        VideoLayers.list(this).firstOrNull { it.id == id }?.let { VideoLayers.update(this, edit(it)) }
    }

    /** Judul panel klip video tambahan, supaya jelas yang diatur bukan Video 1. */
    private fun layerTitle(layer: VideoLayers.Layer) {
        add(label("Mengatur ${Layers.custom(this, layer.row) ?: VideoLayers.name(this, layer.row)}: ${nameOf(layer.uri)}"))
        add(label("Untuk mengatur video utama, ketuk klip di Video 1."))
    }

    /** Pengaturan klip trek tambahan dengan satuan yang sama dengan Video 1. */
    private fun layerLook(layer: VideoLayers.Layer): EditParts.Look {
        val area = frameOf(layer.uri)
        val scale = TrackMove.scaleOf(area, layer.rotation, layer.size)
        val midY = layer.y + TrackMove.tall(area, layer.rotation, layer.size) / 2
        return layer.look.copy(
            speed = layer.speed, volume = layer.volume, rotation = layer.rotation, flip = layer.flip,
            scaleX = scale, scaleY = scale,
            moveX = ((layer.x + layer.size / 200f - 0.5f) * 100).roundToInt(),
            moveY = ((midY - 0.5f) * 100).roundToInt(),
        )
    }

    /** Ubah klip trek tambahan lewat satuan Video 1. Kecepatan diatur lewat VideoLayers.setSpeed. */
    private fun layerAdjust(id: Int, edit: (EditParts.Look) -> EditParts.Look) = updateLayer(id) { old ->
        val area = frameOf(old.uri)
        val before = layerLook(old)
        val after = edit(before)
        // Yang tidak diubah tetap persis, supaya tidak bergeser karena pembulatan.
        val size = if (after.scaleX == before.scaleX && after.rotation == before.rotation) old.size
            else TrackMove.sizeFor(area, after.rotation, after.scaleX)
        val midX = if (after.moveX == before.moveX) old.x + old.size / 200f else 0.5f + after.moveX / 100f
        val midY = if (after.moveY != before.moveY) 0.5f + after.moveY / 100f
            else old.y + TrackMove.tall(area, old.rotation, old.size) / 2
        old.copy(
            size = size, x = midX - size / 200f, y = midY - TrackMove.tall(area, after.rotation, size) / 2,
            volume = after.volume, rotation = after.rotation, flip = after.flip,
            brightness = after.brightness, contrast = after.contrast, saturation = after.saturation,
            angle = after.angle, cropLeft = after.cropLeft, cropTop = after.cropTop,
            cropRight = after.cropRight, cropBottom = after.cropBottom, style = after.style,
        )
    }

    private fun clipPanel() {
        val layer = selectedLayer()
        shownLayer = layer?.id
        if (layer != null) {
            layerTitle(layer)
            val total = fullLength
            val span = layer.shown(total, VideoLayers.length(this, layer))
            if (!span.visible(position(), total)) add(button("Tampilkan klip ini") { seek(span.startIn(total)) })
            fun set(edit: (EditParts.Look) -> EditParts.Look) {
                layerAdjust(layer.id, edit)
                refreshResults()
            }
            positionControls(layerLook(layer), false, ::set) { speed ->
                if (!ExportState.running) VideoLayers.setSpeed(this, layer, speed, total)
                updateLanes()
                timeline.invalidate()
                refreshResults()
            }
            return
        }
        val look = history.parts.getOrNull(selected)?.look ?: return add(label("Pilih video dulu."))
        add(label("Bagian ${selected + 1}"))
        add(label("Animasi kamera (tekan Putar untuk melihat):"))
        CameraMotion.NAMES.forEachIndexed { kind, name ->
            val choice = button(name) {
                adjust { it.copy(motion = kind) }
                refreshResults()
            }
            dark(choice, look.motion == kind)
            add(choice)
        }
        positionControls(look, true, ::adjust) { speed -> adjust { it.copy(speed = speed) } }
    }

    /** Reposisi semua trek video. [stretch] = lebar dan tinggi boleh diskala sendiri-sendiri. */
    private fun positionControls(
        look: EditParts.Look, stretch: Boolean,
        edit: ((EditParts.Look) -> EditParts.Look) -> Unit, speed: (Int) -> Unit,
    ) {
        fun speedStep(step: Int) {
            val i = EditParts.SPEEDS.indexOf(look.speed)
            speed(EditParts.SPEEDS[(i + step).coerceIn(0, EditParts.SPEEDS.lastIndex)])
        }
        stepper("Kecepatan", "${look.speed / 100f}x", { speedStep(-1) }, { speedStep(1) })
        add(label("Di pratinjau: geser video, tarik sudut untuk ukuran, batang sisi untuk potong, bulatan untuk putar."))
        add(button("Putar 90\u00b0 (${look.rotation}\u00b0)") { edit { it.copy(rotation = (it.rotation + 90) % 360) } })
        add(button("Balik arah") { edit { it.copy(flip = !it.flip) } })
        fun field(value: Int) = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setText(value.toString())
        }
        val x = field(look.scaleX)
        val y = field(look.scaleY)
        add(label(if (stretch) "Skala X dan Y (20 sampai 400 %)" else "Skala (20 sampai 400 %)"))
        val row = LinearLayout(this)
        row.addView(x, LinearLayout.LayoutParams(0, -2, 1f))
        if (stretch) row.addView(y, LinearLayout.LayoutParams(0, -2, 1f))
        add(row)
        add(button("Pakai skala") {
            val sx = x.text.toString().toIntOrNull()?.coerceIn(20, 400) ?: 100
            val sy = if (stretch) y.text.toString().toIntOrNull()?.coerceIn(20, 400) ?: 100 else sx
            edit { it.copy(scaleX = sx, scaleY = sy) }
        })
        add(button("Kembalikan posisi") {
            edit {
                EditParts.Look(
                    it.speed, it.volume, 0, false, it.brightness, it.contrast, it.saturation,
                    motion = if (stretch) 0 else it.motion, style = it.style,
                )
            }
        })
    }

    private fun colorPanel() {
        val layer = selectedLayer()
        shownLayer = layer?.id
        if (layer != null) {
            layerTitle(layer)
            colorControls(layerLook(layer), { edit ->
                layerAdjust(layer.id, edit)
                refreshResults()
            }) {
                // Semua klip di trek yang sama.
                val from = layerLook(layer)
                if (!ExportState.running) VideoLayers.list(this).filter { it.row == layer.row }.forEach {
                    VideoLayers.update(this, it.copy(
                        brightness = from.brightness, contrast = from.contrast,
                        saturation = from.saturation, style = from.style,
                    ))
                }
            }
            return
        }
        val look = history.parts.getOrNull(selected)?.look ?: return add(label("Pilih video dulu."))
        colorControls(look, { edit ->
            adjust(edit)
            showPanel(tool)
        }) {
            change(history.parts.map {
                it.copy(look = it.look.copy(
                    brightness = look.brightness, contrast = look.contrast, saturation = look.saturation, style = look.style,
                ))
            })
        }
    }

    /** Warna semua trek video. */
    private fun colorControls(
        look: EditParts.Look, edit: ((EditParts.Look) -> EditParts.Look) -> Unit, all: () -> Unit,
    ) {
        fun strip(vararg colors: Int) = View(this).also {
            it.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, colors,
            )
            target.addView(it, LinearLayout.LayoutParams(-1, Ui.dp(this, 10)))
        }
        add(label("Nuansa video (berlaku untuk bagian yang dipilih)"))
        styleButtons(look.style) { i -> edit { it.copy(style = i) } }
        add(slider("Terang", -50, 50, look.brightness) { v -> edit { it.copy(brightness = v) } })
        strip(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        add(slider("Kontras", -50, 50, look.contrast) { v -> edit { it.copy(contrast = v) } })
        strip(0xFF777777.toInt(), 0xFF999999.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        add(slider("Saturasi warna", -100, 100, look.saturation) { v -> edit { it.copy(saturation = v) } })
        strip(0xFF808080.toInt(), 0xFFB06060.toInt(), 0xFFFF0000.toInt())
        add(label("Permainan warna"))
        for ((name, v) in COLOR_PLAYS) {
            add(button(name) { edit { it.copy(brightness = v.first, contrast = v.second, saturation = v.third) } })
        }
        add(button("Pakai untuk semua bagian", all))
    }

    /** Tulisan yang sedang dibuat, belum disimpan. */
    private var textDraft = ""
    private var textPreset = 0
    /** Gaya pilihan teks yang sedang dibuat; kosong = gaya bersama. */
    private var textLook = ""
    /** Nomor teks tersimpan yang sedang diubah; -1 = teks baru. */
    private var editing = -1

    private fun field(value: String, hintText: String, changed: (String) -> Unit) = EditText(this).apply {
        setText(value)
        hint = hintText
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        filters = arrayOf(android.text.InputFilter.LengthFilter(HeaderLayout.MAX_PERSISTENT_CHARS))
        addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = changed(s?.toString().orEmpty())
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
    }

    private var draftForm: TextStyleUi.Form? = null
    private var placedForm: TextStyleUi.Form? = null

    /** Modul gaya teks bersama ([TextStyleUi]) dengan tampilan tombol editor. */
    private val textUi by lazy {
        TextStyleUi(this, { name, action -> button(name, action) }, ::dark, ::add, { !ExportState.running })
    }

    private fun fxDialog(current: Fx.Pair2, enterNames: List<String>, apply: (Fx.Pair2) -> Unit) =
        textUi.fx(current, enterNames, apply)

    private fun textFxDialog(fx: Fx.Pair2, anim: Int, apply: (Fx.Pair2, Int) -> Unit) = textUi.textFx(fx, anim, apply)

    private fun setTextFx(id: Int, fx: Fx.Pair2, anim: Int) = textUi.save(id, fx, anim)

    /** Teks tersimpan dijatuhkan di garis waktu: jadi klip 3 detik. */
    private fun dropText(item: TextLibrary.Item, rawX: Float, rawY: Float) {
        val (ms, row) = timeline.spot(rawX, rawY) ?: return
        if (ExportState.running) return
        val id = if (HeaderText.load(this, 0).isBlank()) 0 else HeaderText.add(this)
        HeaderText.save(this, item.text, id)
        HeaderText.setPreset(this, id, item.preset)
        HeaderText.setLook(this, id, item.look)
        // Satu trek teks tidak ditumpuk: teks baru menyambung, bukan membuat baris baru.
        // Headline tampil sampai teks berikutnya atau akhir video; teks biasa 1 detik.
        val target = row?.takeIf { Layers.kind(it) == Layers.TEXT } ?: Layers.TEXT
        val total = fullLength
        val others = HeaderText.ids(this).filter {
            it != id && HeaderText.row(this, it) == target && HeaderText.load(this, it).isNotBlank()
        }
        val spans = others.map { HeaderText.span(this, it) }
        val (span, trim) = Span.fit(ms, if (item.preset > 0) Span.OPEN else Span.DEFAULT_MS, spans, total)
        if (trim != null) HeaderText.setSpan(this, Span(spans[trim].startIn(total), span.start), others[trim])
        HeaderText.setSpan(this, span, id)
        HeaderText.setPosition(this, id, 0.5f, if (item.preset > 0) 0.28f else 0.5f)
        HeaderText.setRow(this, id, target)
        setTextFx(id, item.fx, item.anim)
        activeText = id
        updateLanes()
        screen.reload()
        showPanel(TEXT)
        screen.show("")
    }

    private fun savedTextDialog(index: Int) {
        AlertDialog.Builder(this)
            .setItems(arrayOf("Ubah", "Hapus dari daftar")) { _, choice ->
                val list = TextLibrary.list(this)
                val item = list.getOrNull(index) ?: return@setItems
                if (choice == 0) {
                    editing = index
                    textDraft = item.text
                    textPreset = item.preset
                    textLook = item.look
                } else {
                    TextLibrary.store(this, list.filterIndexed { i, _ -> i != index })
                    editing = -1
                }
                showPanel(TEXT)
            }
            .show()
    }

    /** Ketuk nama trek untuk menggantinya. */
    private fun renameTrack(id: Int, title: String) {
        if (ExportState.running) return
        val field = EditText(this).apply {
            setText(title)
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(24))
            selectAll()
        }
        fun apply(name: String) {
            Layers.rename(this, id, name)
            timeline.invalidate()
            refreshResults()
        }
        AlertDialog.Builder(this)
            .setTitle("Ganti nama trek")
            .setView(field)
            .setPositiveButton("Simpan") { _, _ -> apply(field.text.toString()) }
            .setNeutralButton("Nama bawaan") { _, _ -> apply("") }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun textPanel() {
        add(button("+ Impor teks (.txt)") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/*"
            }
            startActivityForResult(intent, REQUEST_TEXT)
        })
        add(button("+ Trek baru") { newTrack(Layers.TEXT) })
        add(field(textDraft, "Tulis teks") {
            textDraft = it
            draftForm?.refresh?.invoke()
        })
        val ink = 0xFFDCE7F2.toInt()
        val draft = textUi.form(
            ink = ink,
            style = { SubtitleStyle.load(this, SubtitleStyle.HEADER).with(textLook) },
            keep = { textLook = it.code() },
            sample = { textUi.headerSample(textDraft, textPreset, textLook) },
            preset = { textPreset },
            pickPreset = { textPreset = it },
        )
        draftForm = draft
        add(draft.view)
        add(button(if (editing >= 0) "Simpan perubahan" else "Simpan teks") {
            if (textDraft.isBlank()) return@button toast("Tulis teksnya dulu.")
            val list = TextLibrary.list(this)
            TextLibrary.store(
                this,
                if (editing in list.indices) list.mapIndexed { i, it ->
                    if (i != editing) it
                    else it.copy(
                        text = textDraft, preset = textPreset, look = textLook,
                        anim = if (it.preset != textPreset) Headline.anim(textPreset) else it.anim,
                    )
                }
                else list + TextLibrary.Item(textDraft, anim = Headline.anim(textPreset), preset = textPreset, look = textLook),
            )
            textDraft = ""
            editing = -1
            showPanel(TEXT)
        })
        val saved = TextLibrary.list(this)
        if (saved.isNotEmpty()) add(label("Tersimpan. Tarik teksnya ke timeline; ketuk untuk ubah atau hapus."))
        saved.forEachIndexed { index, item ->
            val words = TextView(this).apply {
                text = if (item.preset > 0) "${item.text}\n[${Headline.NAMES[item.preset]}]" else item.text
                maxLines = 3
                textSize = 14f
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(0xFF1C2733.toInt())
                val pad = Ui.dp(context, 10)
                setPadding(pad, pad, pad, pad)
            }
            add(words)
            dragByTouch(
                words,
                makeGhost = {
                    TextView(this).apply {
                        text = item.text
                        maxLines = 2
                        setTextColor(0xFFFFFFFF.toInt())
                    }
                },
                onTap = { savedTextDialog(index) },
                onOver = { x, y -> timeline.dragOver(MediaLibrary.Item(MediaLibrary.IMAGE, Uri.EMPTY), x, y) },
                onDrop = { x, y ->
                    timeline.dragCancel()
                    dropText(item, x, y)
                },
            )
            add(button("Animasi") {
                textFxDialog(item.fx, item.anim) { fx, anim ->
                    TextLibrary.store(this, TextLibrary.list(this).mapIndexed { i, it ->
                        if (i == index) it.copy(fx = fx, anim = anim) else it
                    })
                    // Teks yang sama di timeline ikut berganti.
                    HeaderText.ids(this).filter { HeaderText.load(this, it) == item.text }.forEach { setTextFx(it, fx, anim) }
                    screen.reload()
                    screen.show("")
                }
            })
        }

        val placed = HeaderText.ids(this).filter { HeaderText.load(this, it).isNotBlank() }
        if (placed.isEmpty()) return
        if (activeText !in placed) activeText = placed.first()
        val textNo = activeText
        add(label("Di timeline (geser posisinya di pratinjau):"))
        for (other in placed) {
            val pick = button(HeaderText.load(this, other).lineSequence().first().take(24)) {
                activeText = other
                showPanel(TEXT)
            }
            dark(pick, other == textNo)
            add(pick)
        }
        add(field(HeaderText.load(this, textNo), "Ubah teks ini") {
            HeaderText.save(this, it, textNo)
            updateLanes()
            timeline.invalidate()
            screen.show("")
            placedForm?.refresh?.invoke()
        })
        add(label("Gaya teks ini:"))
        fun redrawText() {
            screen.reload()
            screen.show("")
        }
        val form = textUi.form(
            ink = ink,
            style = { SubtitleStyle.load(this, SubtitleStyle.HEADER).with(HeaderText.look(this, textNo)) },
            keep = {
                HeaderText.setLook(this, textNo, it.code())
                redrawText()
            },
            sample = {
                textUi.headerSample(HeaderText.load(this, textNo), HeaderText.preset(this, textNo), HeaderText.look(this, textNo))
            },
            preset = { HeaderText.preset(this, textNo) },
            pickPreset = { preset ->
                HeaderText.setPreset(this, textNo, preset)
                setTextFx(textNo, Fx.all(this)[Fx.textKey(textNo)] ?: Fx.Pair2(), Headline.anim(preset))
                if (preset > 0) {
                    val from = HeaderText.span(this, textNo).start
                    HeaderText.setSpan(this, Span(from, Span.OPEN), textNo)
                    HeaderText.setPosition(this, textNo, 0.5f, 0.28f)
                }
                updateLanes()
                redrawText()
                timeline.invalidate()
            },
            animation = {
                textFxDialog(Fx.all(this)[Fx.textKey(textNo)] ?: Fx.Pair2(), HeaderText.anim(this, textNo)) { fx, anim ->
                    setTextFx(textNo, fx, anim)
                    redrawText()
                }
            },
        )
        placedForm = form
        add(form.view)
    }

    private fun changeSpeed(step: Int) {
        speed = (speed + step).coerceIn(0, speeds.lastIndex)
        clock.rate = speeds[speed]
        player.setPlaybackSpeed(speeds[speed])
        toast("Kecepatan pratinjau ${speeds[speed]}x")
    }

    private fun removeLayer(id: Int) {
        if (ExportState.running) return
        val question = when (id) {
            Layers.IMAGE -> "Buang semua gambar dari trek?"
            Layers.ANIM -> "Buang semua animasi dari trek?"
            Layers.TEXT -> "Hapus semua teks di trek ini?"
            else -> "Buang trek ini?"
        }
        AlertDialog.Builder(this)
            .setMessage(question)
            .setPositiveButton("Buang") { _, _ ->
                // Asetnya tetap ada di pustaka.
                when (Layers.kind(id)) {
                    Layers.IMAGE, Layers.ANIM -> Ornaments.list(this).filter { Ornaments.track(this, it.uri) == id }.forEach {
                        if (it.uri != Ornaments.LEGACY) {
                            val from = Uri.parse(Ornaments.source(it.uri))
                            MediaLibrary.add(this, MediaLibrary.Item(MediaLibrary.imageKind(this, from), from))
                        }
                        Ornaments.remove(this, it.uri)
                    }
                    Layers.TEXT -> HeaderText.ids(this).filter { HeaderText.row(this, it) == id }.forEach { HeaderText.remove(this, it) }
                    else -> {
                        VideoLayers.list(this).filter { it.row == id }.forEach {
                            MediaLibrary.add(this, MediaLibrary.Item(MediaLibrary.VIDEO, it.uri))
                        }
                        VideoLayers.removeRow(this, id)
                        Layers.audio(this).filter { it.row == id }.forEach {
                            MediaLibrary.add(this, MediaLibrary.Item(MediaLibrary.AUDIO, it.uri))
                        }
                        Layers.removeRow(this, id)
                    }
                }
                Layers.removeTrack(this, id)
                Layers.rename(this, id, "")
                updateLanes()
                timeline.invalidate()
                redraw()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Buang seluruh Video 1; trek lain tetap, dan bisa diurungkan. */
    private fun removeMainTrack() {
        if (ExportState.running || (video != null && history.parts.isEmpty())) return
        AlertDialog.Builder(this)
            .setMessage("Buang semua video di Video 1?")
            .setPositiveButton("Buang") { _, _ ->
                // Asetnya tetap ada di pustaka.
                history.parts.flatMap { listOf(it) + it.cells }.mapNotNull { sources.getOrNull(it.source) }.distinct()
                    .forEach { MediaLibrary.add(this, MediaLibrary.Item(MediaLibrary.VIDEO, it)) }
                // Trek lain masih berisi: hanya Video 1 yang dikosongkan.
                if (timelineLength(this, emptyList()) > 0) return@setPositiveButton change(emptyList())
                ProjectFiles.prefs(this).edit().remove(ProjectFiles.KEY_VIDEO).remove(KEY_EDIT_VIDEO).apply()
                TrackStore.clearMain(this)
                EditSettings.clearSources(this)
                player.clearMediaItems()
                load()
                redraw()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Buang satu klip gambar, animasi, atau teks. */
    private fun removeClip(key: String) {
        if (ExportState.running) return
        AlertDialog.Builder(this)
            .setMessage(if (textId(key) != null) "Hapus teks?" else "Buang klip ini dari trek?")
            .setPositiveButton("Buang") { _, _ ->
                val id = textId(key)
                val audio = audioId(key)
                val layer = layerOf(key)
                if (layer != null) {
                    MediaLibrary.add(this, MediaLibrary.Item(MediaLibrary.VIDEO, layer.uri))
                    VideoLayers.remove(this, layer.id)
                } else if (audio != null) {
                    Layers.audio(this).firstOrNull { it.id == audio }?.let {
                        MediaLibrary.add(this, MediaLibrary.Item(MediaLibrary.AUDIO, it.uri))
                    }
                    Layers.remove(this, audio)
                } else if (id != null) {
                    HeaderText.remove(this, id)
                    activeText = 0
                    if (tool == TEXT) showPanel(TEXT)
                } else {
                    // Asetnya tetap ada di pustaka.
                    if (key != Ornaments.LEGACY) {
                        val uri = Uri.parse(Ornaments.source(key))
                        MediaLibrary.add(this, MediaLibrary.Item(MediaLibrary.imageKind(this, uri), uri))
                    }
                    Ornaments.remove(this, key)
                }
                updateLanes()
                timeline.invalidate()
                redraw()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Gambar atau GIF tampil 1 detik mulai [ms]. Tiap penambahan jadi klip sendiri, tanpa batas. */
    private fun placeImage(uri: Uri, ms: Long, row: Int? = null) {
        val key = Ornaments.add(this, uri) ?: return toast("File itu bukan gambar yang bisa dibaca.")
        // Trek tambahan hanya menerima jenis yang sama.
        if (row != null && row >= 1000 && Layers.kind(row) == Ornaments.fileTrack(this, key)) Ornaments.setRow(this, key, row)
        Ornaments.setSpan(this, key, Span.at(ms, fullLength))
        updateLanes()
        timeline.reveal(Ornaments.track(this, key))
        redraw()
    }

    private val thumbs = HashMap<Uri, Bitmap?>()
    private val fileNames = HashMap<Uri, String>()

    private fun nameOf(uri: Uri) = fileNames.getOrPut(uri) { MediaLibrary.name(this, uri) }

    private fun inside(view: View, rawX: Float, rawY: Float): Boolean {
        val at = IntArray(2)
        view.getLocationOnScreen(at)
        return rawX >= at[0] && rawX < at[0] + view.width && rawY >= at[1] && rawY < at[1] + view.height
    }

    private fun kindOf(target: String) = when (target) {
        "Gambar" -> MediaLibrary.IMAGE
        "Video" -> MediaLibrary.VIDEO
        "Animasi" -> MediaLibrary.ANIM
        else -> MediaLibrary.AUDIO
    }

    /** Tampilkan aset sejenis di panel; dari sana diseret ke garis waktu. */
    private fun shortcut(target: String) {
        // Ketuk tombol yang sama sekali lagi untuk menampilkan semua aset.
        filter = kindOf(target).takeIf { it != filter }
        resultsHidden = true
        revealMenu()
        showPanel(ASSETS)
    }

    /** Aset yang diseret lalu dijatuhkan di garis waktu; [row] = trek di bawah jari. */
    private fun drop(item: MediaLibrary.Item, slot: Int, ms: Long, row: Int?) {
        when (item.kind) {
            MediaLibrary.VIDEO -> addVideos(listOf(item.uri), slot - 1)
            MediaLibrary.IMAGE, MediaLibrary.ANIM -> placeImage(item.uri, ms, row)
            else -> addAudio(
                item.uri, ProjectFiles.prefs(this).getBoolean("audio_loop", false), ms,
                row?.takeIf { it in Layers.rows(this) },
            )
        }
    }

    /** Gambar kecil dibaca di thread lain supaya layar tidak macet. */
    private fun showThumb(view: ImageView, item: MediaLibrary.Item, fit: ImageView.ScaleType = ImageView.ScaleType.CENTER_CROP) {
        view.tag = item.uri
        val icon = when (item.kind) {
            MediaLibrary.VIDEO -> R.drawable.ed_video
            MediaLibrary.IMAGE, MediaLibrary.ANIM -> R.drawable.ed_image
            else -> R.drawable.ed_music
        }
        view.scaleType = ImageView.ScaleType.CENTER
        view.setImageResource(icon)
        fun put(bitmap: Bitmap?) {
            if (bitmap == null || view.tag != item.uri) return
            view.scaleType = fit
            view.setImageBitmap(bitmap)
        }
        if (thumbs.containsKey(item.uri)) return put(thumbs[item.uri])
        Thread {
            val bitmap = MediaLibrary.thumbnail(applicationContext, item)
            ui.post {
                thumbs[item.uri] = bitmap
                put(bitmap)
            }
        }.start()
    }

    private fun newTrack(kind: Int) {
        val id = Layers.addTrack(this, kind)
        updateLanes()
        timeline.reveal(id)
        timeline.invalidate()
        screen.show("")
    }

    private fun assetPanel() {
        val only = when (filter) {
            MediaLibrary.VIDEO -> "Video"
            MediaLibrary.IMAGE -> "Gambar"
            MediaLibrary.AUDIO -> "Audio"
            MediaLibrary.ANIM -> "Animasi"
            else -> null
        }
        add(button(if (only == null) "+ Impor video, gambar, atau suara" else "+ Impor $only") { importAssets(only) })
        val track = when (filter) {
            MediaLibrary.VIDEO -> Layers.VIDEO.takeIf { VideoLayers.multi(this) }
            MediaLibrary.IMAGE -> Layers.IMAGE
            MediaLibrary.ANIM -> Layers.ANIM
            MediaLibrary.AUDIO -> Layers.SOUND
            else -> null
        }
        if (track != null) add(button("+ Trek baru") { newTrack(track) })
        if (filter == MediaLibrary.AUDIO) {
            val loop = ProjectFiles.prefs(this).getBoolean("audio_loop", false)
            add(button(if (loop) "Audio ditarik: diulang" else "Audio ditarik: sekali putar") {
                ProjectFiles.prefs(this).edit().putBoolean("audio_loop", !loop).apply()
                showPanel(ASSETS)
            })
        }
        val items = MediaLibrary.list(this).filter { filter == null || it.kind == filter }
        if (items.isEmpty()) return add(label("Pustaka masih kosong. Impor dulu, lalu tarik ke timeline."))
        add(label("Tarik gambar kecilnya ke timeline."))
        val used = MediaLibrary.used(this)
        val columns = if (resources.configuration.screenWidthDp >= 600) 3 else 2
        for ((kind, title) in listOf(
            MediaLibrary.VIDEO to "Video", MediaLibrary.IMAGE to "Gambar",
            MediaLibrary.AUDIO to "Audio", MediaLibrary.ANIM to "Animasi",
        )) {
            if (filter != null && filter != kind) continue
            val group = items.filter { it.kind == kind }
            if (group.isEmpty()) continue
            add(label(title))
            for (chunk in group.chunked(columns)) {
                val row = LinearLayout(this)
                for (item in chunk) {
                    row.addView(tile(item, item in used), LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(3, 0, 3, 0) })
                }
                repeat(columns - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
                add(row)
            }
        }
    }

    private fun tile(item: MediaLibrary.Item, used: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val picture = ImageView(context)
        picture.setBackgroundColor(0xFF1C2733.toInt())
        showThumb(picture, item)
        addView(picture, LinearLayout.LayoutParams(-1, Ui.dp(context, 84)))
        addView(label((if (used) "\u2713 " else "") + MediaLibrary.name(context, item.uri)).apply {
            textSize = 11f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })
        setOnClickListener { assetDialog(item) }
        if (item.kind == MediaLibrary.IMAGE || item.kind == MediaLibrary.ANIM) {
            val key = item.uri.toString()
            addView(button("Animasi") {
                fxDialog(Fx.all(context)[key] ?: Fx.Pair2(), Fx.NAMES) { next ->
                    Fx.set(this@EditorActivity, key, next)
                    screen.reload()
                    screen.show("")
                }
            })
        }
        // Gambar kecilnya bisa langsung ditarik dengan jari ke timeline.
        dragByTouch(
            picture,
            makeGhost = {
                ImageView(context).apply {
                    scaleType = picture.scaleType
                    setImageDrawable(picture.drawable?.constantState?.newDrawable() ?: picture.drawable)
                }
            },
            onTap = { assetDialog(item) },
            onOver = { x, y -> timeline.dragOver(item, x, y) }, onDrop = { x, y -> timeline.dropAt(item, x, y) },
        )
    }

    /** Geser gambar kecil = tarik aset; ketuk = buka pilihan. Panel digulir lewat nama file atau sela. */
    private fun dragByTouch(
        source: View, makeGhost: () -> View,
        onTap: () -> Unit, onOver: (Float, Float) -> Unit, onDrop: (Float, Float) -> Unit,
    ) = AssetDrag.attach(
        this, source, makeGhost, { !ExportState.running }, onTap, onOver, onDrop, { timeline.dragCancel() },
    )

    /** Aset baru masuk ke trek setelah dipilih di sini. */
    private fun assetDialog(item: MediaLibrary.Item) {
        if (ExportState.running) return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(context, 12)
            setPadding(pad, pad, pad, pad)
        }
        val picture = ImageView(this)
        showThumb(picture, item)
        box.addView(picture, LinearLayout.LayoutParams(-1, Ui.dp(this, 140)))
        val dialog = AlertDialog.Builder(this)
            .setTitle(MediaLibrary.name(this, item.uri))
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Batal", null)
            .create()
        fun choice(name: String, action: () -> Unit) {
            box.addView(
                button(name) {
                    dialog.dismiss()
                    action()
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@EditorActivity, 6) },
            )
        }
        val used = item in MediaLibrary.used(this)
        when (item.kind) {
            MediaLibrary.VIDEO -> {
                if (VideoLayers.list(this).any { it.uri == item.uri }) {
                    choice("Lepas layer video ini") {
                        MediaLibrary.add(this, item)
                        VideoLayers.list(this).filter { it.uri == item.uri }.forEach { VideoLayers.remove(this, it.id) }
                        redraw()
                    }
                }
            }
            MediaLibrary.IMAGE, MediaLibrary.ANIM -> {
                val copies = Ornaments.list(this).filter { Ornaments.source(it.uri) == item.uri.toString() }
                copies.firstOrNull()?.let { entry ->
                    val size = entry.size.coerceIn(0, AssetLayout.SIZES.lastIndex)
                    choice("Ukuran: ${AssetLayout.SIZES[size].first} (ketuk untuk ganti)") {
                        copies.forEach { Ornaments.update(this, it.uri, it.corner, (size + 1) % AssetLayout.SIZES.size) }
                        redraw()
                    }
                    // 5 = "Bingkai penuh" di AssetLayout.CORNERS.
                    choice(if (entry.corner == 5) "Batal penuhi layar" else "Penuhi layar") {
                        copies.forEach { Ornaments.update(this, it.uri, if (entry.corner == 5) 0 else 5, it.size) }
                        redraw()
                    }
                    choice("Lepas semua dari trek") {
                        // Tetap ada di pustaka.
                        MediaLibrary.add(this, item)
                        copies.forEach { Ornaments.remove(this, it.uri) }
                        redraw()
                    }
                }
            }
            else -> {
                if (used) choice("Lepas dari trek") {
                    MediaLibrary.add(this, item)
                    Layers.audio(this).filter { it.uri == item.uri }.forEach { Layers.remove(this, it.id) }
                    redraw()
                }
            }
        }
        if (!used) choice("Hapus dari pustaka") {
            MediaLibrary.remove(this, item)
            showPanel(tool)
        }
        dialog.show()
    }

    private fun importAssets(target: String? = null) {
        if (ExportState.running) return
        pending = target
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            val mimes = when (target?.let { kindOf(it) }) {
                MediaLibrary.VIDEO -> arrayOf("video/*")
                MediaLibrary.IMAGE -> arrayOf("image/*")
                MediaLibrary.ANIM -> arrayOf("image/gif")
                MediaLibrary.AUDIO -> arrayOf("audio/*")
                else -> arrayOf("video/*", "image/*", "audio/*")
            }
            putExtra(Intent.EXTRA_MIME_TYPES, mimes)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_ADD)
    }

    private fun importPicked(uris: List<Uri>) {
        var failed = 0
        for (uri in uris) {
            val type = contentResolver.getType(uri).orEmpty()
            val kind = when {
                type.startsWith("video/") -> MediaLibrary.VIDEO
                type.startsWith("image/") -> MediaLibrary.IMAGE
                type.startsWith("audio/") -> MediaLibrary.AUDIO
                else -> null
            }
            if (kind == null) {
                failed++
                continue
            }
            keep(uri)
            val item = MediaLibrary.Item(if (kind == MediaLibrary.IMAGE) MediaLibrary.imageKind(this, uri) else kind, uri)
            val sub = when (item.kind) {
                MediaLibrary.VIDEO -> ProjectFolder.ASSET_VIDEO
                MediaLibrary.IMAGE -> ProjectFolder.ASSET_IMAGE
                MediaLibrary.ANIM -> ProjectFolder.ASSET_ANIM
                else -> ProjectFolder.ASSET_AUDIO
            }
            ProjectFiles.keepAsset(this, uri, sub) { ui.post { toast("Aset gagal disalin ke folder proyek.") } }
            MediaLibrary.add(this, item)
        }
        pending = null
        showPanel(ASSETS)
        if (failed > 0) toast("$failed file tidak didukung.")
    }

    /** Geser untuk memilih nilai; disimpan saat jari diangkat. */
    private fun slider(name: String, min: Int, max: Int, value: Int, done: (Int) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = label("$name: $value")
        val bar = SeekBar(this).apply {
            this.max = max - min
            progress = value - min
            minimumHeight = Ui.dp(context, 48)
            val pad = Ui.dp(context, 16)
            setPadding(pad, pad, pad, pad)
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                title.text = "$name: ${progress + min}"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = done(seekBar.progress + min)
        })
        box.addView(title)
        box.addView(bar, LinearLayout.LayoutParams(-1, -2))
        return box
    }

    private fun volumeDialog(id: Int) {
        val name = Layers.custom(this, id)
            ?: if (id in Layers.rows(this)) Layers.name(this, id) else if (id == Layers.VIDEO) "Video 1" else VideoLayers.name(this, id)
        val control = slider("Volume (%)", 0, 100, Layers.volume(this, id)) {
            Layers.setVolume(this, id, it)
            timeline.invalidate()
        }
        val pad = Ui.dp(this, 12)
        control.setPadding(pad, pad, pad, pad)
        AlertDialog.Builder(this)
            .setTitle(name)
            .setView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(control)
                VideoLayers.list(context).firstOrNull { it.row == id }?.let { found ->
                    addView(slider("Ukuran (% lebar)", 10, 100, found.size) { size ->
                        VideoLayers.list(context).filter { it.row == id }.forEach {
                            VideoLayers.update(context, it.copy(size = size))
                        }
                    })
                }
            })
            .setPositiveButton("Selesai", null)
            .show()
    }

    private fun pickBackdrop() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_BACKDROP)
    }

    private fun setCanvas(choice: EditCanvas.Choice) {
        EditSettings.save(this, choice)
        screen.canvasChoice = choice
        showPanel(tool)
    }

    private fun canvasPanel() {
        val now = EditSettings.load(this)
        add(label("Rasio"))
        EditCanvas.RATIO_NAMES.forEachIndexed { i, name ->
            add(button(if (i == now.ratio) "\u2713 $name" else name) { setCanvas(now.copy(ratio = i)) })
        }
        if (now.ratio == EditCanvas.MANUAL) {
            fun field(value: Int) = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                isSingleLine = true
                setText(value.toString())
            }
            val wide = field(now.manualWidth)
            val tall = field(now.manualHeight)
            add(label("Lebar : Tinggi (contoh 4 : 5)"))
            val row = LinearLayout(this)
            row.addView(wide, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(" : "))
            row.addView(tall, LinearLayout.LayoutParams(0, -2, 1f))
            add(row)
            add(button("Pakai ukuran ini") {
                val w = wide.text.toString().toIntOrNull() ?: 0
                val h = tall.text.toString().toIntOrNull() ?: 0
                if (w !in 1..10000 || h !in 1..10000) toast("Isi angka lebar dan tinggi.")
                else setCanvas(now.copy(manualWidth = w, manualHeight = h))
            })
        }
        if (now.ratio != 0) {
            add(button(if (now.crop) "Isi: penuhi (terpotong)" else "Isi: video utuh") {
                setCanvas(now.copy(crop = !now.crop))
            })
            if (now.crop) {
                add(slider("Posisi potong", 0, 100, now.position) { setCanvas(now.copy(position = it)) })
            } else {
                add(label("Latar di ruang kosong"))
                Backdrop.NAMES.forEachIndexed { i, name ->
                    add(button(if (i == Backdrop.kind(this)) "\u2713 $name" else name) {
                        Backdrop.setKind(this, i)
                        if (i == Backdrop.PHOTO && Backdrop.photo(this) == null) pickBackdrop()
                        showPanel(tool)
                    })
                }
                if (Backdrop.kind(this) == Backdrop.PHOTO) add(button("Ganti foto latar") { pickBackdrop() })
            }
        }
    }

    /** Buka pengaturan di bilah kanan; ketuk tombol yang sama sekali lagi untuk menutupnya. */
    private fun openRight(which: Int) {
        resultsHidden = !resultsHidden && rightTool == which
        rightTool = which
        // Satu fitur aktif: matikan sorotan fitur di sisi kiri.
        if (!resultsHidden) {
            filter = null
            showLeft(ASSETS)
        }
        refreshResults()
    }

    private fun togglePartPanel() {
        if (ExportState.running) return
        if (!resultsHidden && rightTool == PART) return openRight(PART)
        val tracks = timeline.tracks()
        if (tracks.isEmpty()) return toast("Belum ada trek yang bisa disusun.")
        val rows = tracks.map { it.first }
        val names = tracks.map { it.second }
        AlertDialog.Builder(this)
            .setTitle("Per bagian: pilih trek")
            .setItems(names.toTypedArray()) { _, i ->
                partRow = rows[i]
                timeline.selectClip(null)
                timeline.reveal(partRow)
                if (!resultsHidden && rightTool == PART) refreshResults() else openRight(PART)
            }
            .show()
    }

    private fun partPanel() {
        if (partRow == Layers.VIDEO) {
            shownPiece = null
            val index = selected
            val part = history.parts.getOrNull(index) ?: return add(label("Belum ada video di Video 1."))
            add(label("Bagian potong: Video 1 no ${index + 1}"))
            fun look(edit: (EditParts.Look) -> EditParts.Look) =
                change(history.parts.mapIndexed { i, p -> if (i == index) p.copy(look = edit(p.look)) else p })
            partControls(part.look, ::look) { speed ->
                look { it.copy(speed = speed) }
                refreshResults()
            }
            val block = EditParts.block(history.parts, index)
            fun move(slot: Int) {
                timeline.onReorder(index, slot)
                seek(EditParts.offset(history.parts, selected))
                refreshResults()
            }
            swapButtons(
                if (block.first > 0) ({ move(EditParts.block(history.parts, block.first - 1).first) }) else null,
                if (block.last < history.parts.lastIndex) ({ move(EditParts.block(history.parts, block.last + 1).last + 1) }) else null,
            )
            mainStackPanel(index)
            add(label("Ketuk nomor lain untuk ganti bagian. Tahan lalu seret untuk pindah posisi."))
            return
        }
        shownPiece = timeline.selectedClip
        val total = fullLength
        val list = timeline.clips.filter { it.row == partRow }.sortedBy { it.span.startIn(total) }
        val number = list.indexOfFirst { it.key == shownPiece }
        val name = timeline.tracks().firstOrNull { it.first == partRow }?.second ?: "Trek"
        if (number < 0) return add(label("$name: ketuk salah satu nomor di garis waktu."))
        val clip = list[number]
        add(label("Bagian potong: $name no ${number + 1}"))
        fun swaps() = swapButtons(
            list.getOrNull(number - 1)?.let { other -> { swapClips(clip.key, other.key) } },
            list.getOrNull(number + 1)?.let { other -> { swapClips(clip.key, other.key) } },
        )
        val layer = layerOf(clip.key)
        if (layer == null) swaps()
        val audio = audioId(clip.key)?.let { id -> Layers.audio(this).firstOrNull { it.id == id } }
        if (audio != null) {
            add(slider("Volume bagian (%)", 0, 100, audio.volume) { v -> Layers.setPieceVolume(this, audio.id, v) })
        }
        layer?.let { found ->
            val total = fullLength
            partControls(layerLook(found), { edit -> layerAdjust(found.id, edit) }) { speed ->
                if (!ExportState.running) VideoLayers.setSpeed(this, found, speed, total)
                updateLanes()
                timeline.invalidate()
                refreshResults()
            }
            swaps()
            stackPanel(found, list.map { c -> c.key })
        }
        add(label("Tahan lalu seret ke klip lain di trek ini untuk bertukar posisi."))
    }

    /** Volume, kecepatan, ukuran, dan posisi di Per bagian semua trek video. */
    private fun partControls(
        look: EditParts.Look, edit: ((EditParts.Look) -> EditParts.Look) -> Unit, speed: (Int) -> Unit,
    ) {
        add(slider("Volume bagian (%)", 0, 100, look.volume) { v -> edit { it.copy(volume = v) } })
        speedButtons(look.speed, speed)
        add(slider("Ukuran (%)", 20, 400, look.scaleX) { v ->
            edit { it.copy(scaleX = v, scaleY = (it.scaleY * v / it.scaleX.coerceAtLeast(1)).coerceIn(20, 400)) }
            refreshResults()
        })
        add(slider("Posisi mendatar", -100, 100, look.moveX) { v -> edit { it.copy(moveX = v) } })
        add(slider("Posisi tegak", -100, 100, look.moveY) { v -> edit { it.copy(moveY = v) } })
    }

    /** Per bagian untuk video tambahan: satu-satunya tempat menumpuk, dengan properti tiap klipnya. */
    private fun stackPanel(layer: VideoLayers.Layer, keys: List<String>) {
        val total = fullLength
        val length = VideoLayers.length(this, layer)
        val own = layer.shown(total, length)
        val now = ClipRoom.Range(own.startIn(total), own.endIn(total))
        fun number(id: Int) = keys.indexOf("$LAYER_KEY$id") + 1
        add(label("Waktu ${flowTime(now.start)} - ${flowTime(now.end)}"))
        val others = VideoLayers.others(this, layer, total)
        val stacked = others.filter { it.second.overlaps(now) }
        fun done() {
            updateLanes()
            timeline.invalidate()
            refreshResults()
        }
        val key = "$LAYER_KEY${layer.id}"
        stackButton(key, keys.indexOf(key) + 1, keys.size > 1) { picked ->
            stackOn(layer, now.start, picked)
            done()
        }
        if (stacked.isEmpty()) {
            add(label("Tidak bertumpuk."))
        } else {
            add(label("Bertumpuk dengan (ketuk untuk mengaturnya):"))
            for ((other, range) in stacked) {
                add(button("no ${number(other.id)}  ${flowTime(range.start)} - ${flowTime(range.end)}") {
                    timeline.selectClip("$LAYER_KEY${other.id}")
                    seek(maxOf(now.start, range.start))
                    done()
                })
            }
            val line = LinearLayout(this)
            for ((title, front) in listOf("Ke depan" to true, "Ke belakang" to false)) {
                val b = button(title) {
                    if (!ExportState.running) VideoLayers.raise(this, layer.id, front)
                    done()
                }
                b.textSize = 11f
                line.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
            }
            add(line)
            add(button("Lepas tumpukan") {
                if (ExportState.running) return@button
                val at = ClipRoom.slot(now.start, now.end - now.start, others.map { it.second }, total)
                    ?: return@button toast("Tidak ada tempat kosong sepanjang klip ini. Pendekkan dulu.")
                val span = Span(at, at + (now.end - now.start))
                VideoLayers.update(this, layer.copy(piece = layer.piece.copy(span = span)))
                seek(at)
                done()
            })
        }
    }

    /** Pilihan kecepatan, dipakai Per bagian semua trek video. */
    private fun speedButtons(current: Int, pick: (Int) -> Unit) {
        add(label("Kecepatan: ${current / 100f}x"))
        EditParts.SPEEDS.toList().chunked(3).forEach { group ->
            val line = LinearLayout(this)
            for (speed in group) {
                val b = button("${speed / 100f}x") { pick(speed) }
                dark(b, speed == current)
                b.textSize = 11f
                line.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
            }
            add(line)
        }
    }

    /** Pilihan nuansa, dipakai semua trek video. */
    private fun styleButtons(current: Int, pick: (Int) -> Unit) {
        StyleFx.NAMES.withIndex().chunked(2).forEach { pair ->
            val row = LinearLayout(this)
            for ((i, name) in pair) {
                val b = button(name) { pick(i) }
                dark(b, i == current)
                b.textSize = 11f
                row.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
            }
            add(row)
        }
    }

    /** Tombol "Tumpukan" lalu "Tumpukan OK", dipakai Per bagian semua trek video. */
    private fun stackButton(key: String, number: Int, show: Boolean, apply: (Set<String>) -> Unit) {
        if (stackBase != key) timeline.stackKeys = null
        val picked = timeline.stackKeys
        if (show) add(button(if (picked == null) "Tumpukan" else "Tumpukan OK") {
            if (ExportState.running) return@button
            if (picked == null) {
                stackBase = key
                timeline.stackKeys = emptySet()
                refreshResults()
            } else {
                timeline.stackKeys = null
                apply(picked)
            }
        })
        if (picked != null) add(label("Ketuk nomor lain untuk ditumpuk di atas no $number."))
    }

    /** Klip terpilih pindah ke waktu klip dasar; yang dipilih terakhir paling depan. */
    private fun stackOn(base: VideoLayers.Layer, start: Long, picked: Set<String>) {
        val total = fullLength
        picked.forEachIndexed { i, key ->
            val layer = layerOf(key) ?: return@forEachIndexed
            val own = layer.shown(total, VideoLayers.length(this, layer))
            val length = own.endIn(total) - own.startIn(total)
            val at = start.coerceAtMost(maxOf(0L, total - length))
            // Sisi seberang klip dasar, turun bertahap supaya tidak saling menutupi.
            val x = if (base.x + base.size / 200f < 0.5f) maxOf(0f, 0.95f - layer.size / 100f) else 0.05f
            val y = minOf(0.7f, 0.05f + 0.2f * i)
            VideoLayers.update(this, layer.copy(piece = layer.piece.copy(span = Span(at, at + length)), x = x, y = y))
            VideoLayers.raise(this, layer.id, true)
        }
        if (picked.isNotEmpty()) seek(start)
    }

    /** Tumpukan untuk Video 1: nomor yang dipilih naik ke trek video tambahan, di atas klip dasar. */
    private fun mainStackPanel(index: Int) {
        val start = EditParts.offset(history.parts, index)
        val end = start + history.parts[index].length
        if (!VideoLayers.multi(this)) {
            add(label("Nyalakan Multi trek video untuk memakai Tumpukan."))
            return
        }
        stackButton("$PART_KEY$index", index + 1, history.parts.size > 1) { picked ->
            stackOnMain(index, picked.mapNotNull { it.removePrefix(PART_KEY).toIntOrNull() })
            timeline.invalidate()
            refreshResults()
        }
        val total = fullLength
        val above = VideoLayers.stack(this).mapNotNull { layer ->
            val shown = layer.shown(total, VideoLayers.length(this, layer))
            val from = shown.startIn(total)
            val to = shown.endIn(total)
            if (from < end && to > start) Triple(layer, from, to) else null
        }
        if (above.isEmpty()) return add(label("Tidak bertumpuk."))
        add(label("Bertumpuk dengan (ketuk untuk mengaturnya):"))
        for ((layer, from, to) in above) {
            add(button("${VideoLayers.name(this, layer.row)}  ${flowTime(from)} - ${flowTime(to)}") {
                partRow = layer.row
                timeline.selectClip("$LAYER_KEY${layer.id}")
                timeline.reveal(layer.row)
                seek(maxOf(start, from))
                refreshResults()
            })
        }
    }

    /** Yang dipilih terakhir paling depan. Tempat asalnya di Video 1 menjadi celah. */
    private fun stackOnMain(base: Int, picked: List<Int>) {
        val parts = history.parts
        val chosen = picked.filter { it != base && it in parts.indices }
        if (base !in parts.indices || chosen.isEmpty()) return
        // Periksa semua dulu supaya tidak ada yang pindah setengah jalan.
        for (i in chosen) {
            TrackMove.blocker(parts[i])?.let { return toast("No ${i + 1}: $it") }
            if (parts[i].source !in sources.indices) return toast("No ${i + 1}: file videonya tidak ditemukan.")
        }
        val total = fullLength
        val start = EditParts.offset(parts, base)
        val longest = chosen.maxOf { parts[it].length }
        // Pakai trek video yang kosong di waktu itu; bila tidak ada, buat trek baru.
        val layers = VideoLayers.list(this)
        var row = VideoLayers.rows(this).firstOrNull { r ->
            Layers.on(this, r) && layers.filter { it.row == r }.none {
                val shown = it.shown(total, VideoLayers.length(this, it))
                shown.startIn(total) < start + longest && shown.endIn(total) > start
            }
        } ?: ProjectFiles.prefs(this).getInt("lyr_next", 10)
        var hidden = emptyList<String>()
        val moved = ArrayList<Int>()
        chosen.forEachIndexed { n, i ->
            val part = parts[i]
            val uri = sources[part.source]
            val full = TrackMove.toClip(part, frameOf(uri))
            val size = minOf(full.size, 40)
            val clip = full.copy(size = size, x = 0.95f - size / 100f, y = minOf(0.7f, 0.05f + 0.2f * n))
            val id = VideoLayers.insert(this, uri, clip, row, start, total) ?: return@forEachIndexed
            val at = start.coerceAtMost(maxOf(0L, total - part.length))
            VideoLayers.list(this).firstOrNull { it.id == id }?.let {
                VideoLayers.update(this, it.copy(piece = it.piece.copy(span = Span(at, at + part.length))))
                VideoLayers.raise(this, id, true)
            }
            moved.add(i)
            hidden = (hidden + TrackMove.hidden(part)).distinct()
        }
        if (moved.isEmpty()) return toast("Tidak ada tempat untuk menumpuk klip itu.")
        var rest = parts
        for (i in moved.sortedDescending()) rest = TrackMove.takeOut(rest, i) ?: rest
        selected = base - moved.count { it < base }
        change(rest)
        updateLanes()
        seek(start)
        redraw()
        if (hidden.isNotEmpty()) toast("Disimpan, tapi belum tampil di trek atas: ${hidden.joinToString()}.")
    }

    private fun swapButtons(left: (() -> Unit)?, right: (() -> Unit)?) {
        val line = LinearLayout(this)
        for ((title, action) in listOf("\u25c0 Tukar kiri" to left, "Tukar kanan \u25b6" to right)) {
            val b = button(title) { if (!ExportState.running) action?.invoke() }
            b.isEnabled = action != null
            b.textSize = 11f
            line.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        add(line)
    }

    /** Dua klip satu trek bertukar urutan; awal yang depan dan akhir yang belakang tetap. */
    private fun swapClips(first: String, second: String) {
        if (ExportState.running) return
        val total = fullLength
        val (a, b) = listOf(first, second)
            .mapNotNull { key -> timeline.clips.firstOrNull { it.key == key } }
            .sortedBy { it.span.startIn(total) }
            .takeIf { it.size == 2 } ?: return
        val start = a.span.startIn(total)
        val end = maxOf(a.span.endIn(total), b.span.endIn(total))
        val lengthA = a.span.endIn(total) - a.span.startIn(total)
        val lengthB = b.span.endIn(total) - b.span.startIn(total)
        placeClip(b.key, Span(start, start + lengthB))
        placeClip(a.key, Span(maxOf(0, end - lengthA), end))
        updateLanes()
        screen.reload()
        screen.show("")
        timeline.selectClip(first)
        refreshResults()
    }

    private fun placeClip(key: String, span: Span) {
        val text = textId(key)
        val sound = audioId(key)
        val layer = layerOf(key)
        if (layer != null) {
            VideoLayers.update(this, layer.copy(piece = layer.piece.copy(span = span)))
        } else if (sound != null) {
            Layers.audio(this).firstOrNull { it.id == sound }?.let { Layers.edit(this, sound, it.piece.copy(span = span)) }
        } else if (text != null) {
            HeaderText.setSpan(this, span, text)
        } else {
            Ornaments.setSpan(this, key, span)
        }
    }

    private fun flowMarks(): List<FlowPlan.Mark> =
        FlowPlan.decode(ProjectFiles.prefs(this).getString("lyr_flow", "").orEmpty())

    private fun saveFlow(marks: List<FlowPlan.Mark>) {
        ProjectFiles.prefs(this).edit().putString("lyr_flow", FlowPlan.encode(marks.sortedBy { it.start })).apply()
        refreshResults()
    }

    private fun toggleFlow() {
        if (ExportState.running) return
        // Sudah aktif dan panelnya terbuka: ketukan berikutnya mematikan.
        val off = flowOn && !resultsHidden && rightTool == FLOW
        flowOn = !off
        if (flowOn && timeline.picking) setPicking(false)
        resultsHidden = off
        rightTool = FLOW
        filter = null
        showLeft(ASSETS)
        refreshResults()
    }

    /** Satuan alur: 0 = detik, 1 = menit, 2 = jam. */
    private fun flowUnit() = ProjectFiles.prefs(this).getInt("flow_unit", 1)

    private fun flowTarget(): Long {
        val prefs = ProjectFiles.prefs(this)
        // Simpanan versi sebelumnya hanya menit bulat.
        return prefs.getLong("flow_target", prefs.getInt("flow_minutes", 0) * 60_000L)
    }

    private fun flowTime(ms: Long) = dev.cukurmantep.plan.CutList.time(ms)

    /**
     * Isian waktu sesuai satuan: detik; menit + detik; atau jam + menit + detik.
     * Kolom paling besar menampung kelebihannya. Mengembalikan pembaca nilainya (milidetik).
     */
    private fun timeFields(parent: LinearLayout, ms: Long): () -> Long {
        val unit = flowUnit()
        val line = LinearLayout(this)
        var rest = ms / 1000
        val fields = listOf("Jam" to 3600L, "Menit" to 60L, "Detik" to 1L).takeLast(unit + 1).map { (name, size) ->
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            column.addView(label(name))
            val field = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                isSingleLine = true
                filters = arrayOf(android.text.InputFilter.LengthFilter(5))
                setText((rest / size).toString())
            }
            rest %= size
            column.addView(field)
            line.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
            field to size
        }
        parent.addView(line, LinearLayout.LayoutParams(-1, -2))
        return { fields.sumOf { (field, size) -> (field.text.toString().toLongOrNull() ?: 0L) * size } * 1000 }
    }

    private fun flowPanel() {
        val prefs = ProjectFiles.prefs(this)
        add(label("Alur video (hanya panduan, tidak ikut dirender)"))
        add(label("Target video dalam:"))
        val units = LinearLayout(this)
        listOf("Detik", "Menit", "Jam").forEachIndexed { i, name ->
            val b = button(name) {
                prefs.edit().putInt("flow_unit", i).apply()
                refreshResults()
            }
            dark(b, i == flowUnit())
            b.textSize = 11f
            units.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        add(units)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val target = flowTarget()
        val readTarget = timeFields(box, target)
        add(box)
        add(button("Simpan target") {
            val next = readTarget()
            if (next <= 0) return@button toast("Isi target videonya dulu.")
            prefs.edit().putLong("flow_target", next).apply()
            refreshResults()
        })

        val marks = flowMarks()
        add(label("Video sekarang ${flowTime(fullLength)}" +
            if (target > 0) ", target ${flowTime(target)}." else "."))
        add(label("Bagian alur (ketuk untuk ubah atau hapus):"))
        marks.forEachIndexed { i, m ->
            val over = if (target > 0 && m.end > target) " (lewat target)" else ""
            add(button("${m.name}\n${flowTime(m.start)} - ${flowTime(m.end)}$over") { markDialog(i) })
        }
        add(button("+ Bagian baru") { markDialog(-1) })
        if (marks.isEmpty()) add(button("Isi contoh alur") {
            val total = readTarget()
            if (total < 10_000) return@button toast("Isi target minimal 10 detik.")
            prefs.edit().putLong("flow_target", total).apply()
            // Panjang bagian mengikuti target, supaya video pendek tetap kebagian isi.
            saveFlow(FlowPlan.make(total, minOf(5000, total / 10), minOf(15_000, total * 15 / 100), minOf(10_000, total / 10)))
        }) else add(button("Kosongkan alur") {
            AlertDialog.Builder(this)
                .setMessage("Hapus semua bagian alur?")
                .setPositiveButton("Hapus") { _, _ -> saveFlow(emptyList()) }
                .setNegativeButton("Batal", null)
                .show()
        })
        add(label("Posisi bisa juga digeser lewat kepala penanda di garis waktu."))
        add(button("Matikan mode review") { toggleFlow() })
    }

    /** Ubah satu bagian alur; [index] -1 = bagian baru. */
    private fun markDialog(index: Int) {
        val current = flowMarks().getOrNull(index)
        // Bagian baru diisi mulai dari posisi putar.
        val at = position() / 1000 * 1000
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(context, 16)
            setPadding(pad, pad, pad, 0)
        }
        val name = EditText(this).apply {
            hint = "Nama bagian, misal Pembukaan atau Hook"
            isSingleLine = true
            setText(current?.name.orEmpty())
        }
        box.addView(name)
        box.addView(label("Dari"))
        val from = timeFields(box, current?.start ?: at)
        box.addView(label("Sampai"))
        val to = timeFields(box, current?.end ?: (at + 10_000))
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (current == null) "Bagian baru" else "Ubah bagian")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
        if (current != null) dialog.setNeutralButton("Hapus") { _, _ ->
            saveFlow(flowMarks().filterIndexed { i, _ -> i != index })
        }
        val shown = dialog.show()
        // Dipasang sesudah tampil supaya isian yang salah tidak menutup kotaknya.
        shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val start = from()
            val end = to()
            if (end - start < FlowPlan.MIN_MS) return@setOnClickListener toast("\"Sampai\" harus sesudah \"Dari\".")
            val title = name.text.toString().trim().ifEmpty { "Bagian" }
            val next = FlowPlan.Mark(title, start, end)
            val all = flowMarks()
            saveFlow(if (index in all.indices) all.mapIndexed { i, m -> if (i == index) next else m } else all + next)
            shown.dismiss()
        }
    }

    /** Bingkai sentuh Reposisi: untuk klip trek tambahan yang terpilih, atau bagian Video 1. */
    private fun syncFrame() {
        if (frame.dragging) return
        val open = !resultsHidden && rightTool == ADJUST && !ExportState.running && !placing
        val layer = selectedLayer()
        if (layer != null) {
            val area = if (open) screen.extras.boxOf(layer.id) else null
            frameClip = layer
            frame.box = area
            val range = frameOf(layer.uri)
            val small = TrackMove.sizeFor(range, layer.rotation, 20) * 100 / layer.size.coerceAtLeast(1)
            val big = TrackMove.sizeFor(range, layer.rotation, 400) * 100 / layer.size.coerceAtLeast(1)
            frame.limits = minOf(100, small)..maxOf(100, big)
            frame.look = layer.look
            frame.visibility = if (area != null) View.VISIBLE else View.GONE
            return
        }
        frameClip = null
        frame.box = null
        // Di layar bagi, posisi diatur lewat pengaturan Split.
        val part = history.parts.getOrNull(selected)
        frame.visibility = if (open && part != null && part.cells.isEmpty()) View.VISIBLE else View.GONE
        part?.let { frame.look = it.look }
    }

    /** Hasil bingkai sentuh diterapkan ke keadaan klip saat jari mulai menyentuh. */
    private fun frameLayer(look: EditParts.Look) {
        val old = frameClip ?: return
        val area = frame.box ?: return
        if (ExportState.running) return
        // Tinggi klip sebagai bagian dari tinggi bingkai.
        val tall = area.height() / screen.extras.height.coerceAtLeast(1)
        val size = (old.size * look.scaleX / 100f).roundToInt().coerceAtLeast(1)
        val midX = old.x + old.size / 200f + look.moveX / 100f
        val midY = old.y + tall / 2 + look.moveY / 100f
        val next = old.copy(
            size = size,
            x = midX.coerceIn(-0.5f, 1.5f) - size / 200f,
            y = midY.coerceIn(-0.5f, 1.5f) - tall * size / old.size / 2,
            angle = look.angle, cropLeft = look.cropLeft, cropTop = look.cropTop,
            cropRight = look.cropRight, cropBottom = look.cropBottom,
        )
        VideoLayers.update(this, next)
        screen.extras.show(next)
        if (!frame.dragging) {
            syncFrame()
            refreshResults()
        }
    }

    /** Warnai tombol yang pengaturannya terbuka, dan tampilkan bingkai sentuh saat Reposisi. */
    private fun updateRight() {
        timeline.numberRow = if (!resultsHidden && rightTool == PART) partRow else null
        if (timeline.numberRow == null) timeline.stackKeys = null
        timeline.flow = if (flowOn) flowMarks() else null
        dark(flowButton, flowOn)
        timeline.renderRange = if (!resultsHidden && rightTool == CLIP_RENDER) blockRange() else null
        timeline.invalidate()
        for ((b, which) in listOf(
            colorButton to COLOR, adjustButton to ADJUST, clipsButton to CLIP_RENDER, exportButton to FULL_RENDER,
            partButton to PART, cutButton to CUT_PANEL,
        )) {
            dark(b, !resultsHidden && rightTool == which)
            b.textSize = if (deckState.free) thumbDp(resources.configuration) / 6f else 9f
        }
        syncFrame()
        val part = history.parts.getOrNull(selected)
        val open = !resultsHidden && rightTool == SPLIT && !timeline.picking && !ExportState.running && !placing
        val images = imageGroup()
        shownImages = images.map { it.uri }
        val video = part != null && part.cells.isNotEmpty()
        if (!video) editImages = images.isNotEmpty()
        else if (images.isEmpty()) editImages = false
        splitTouch.visibility = if (open && (video || editImages)) View.VISIBLE else View.GONE
        if (!open) return
        if (editImages) {
            splitTouch.show(
                images.map { SplitLayout.Box(it.x, it.y, it.boxW, it.boxH) }, images.map { it.look },
                images.map { screen.imageRatio(it.uri) }, imageCell,
            )
        } else if (part != null && video) {
            splitTouch.show(
                SplitLayout.boxes(part.cells.size + 1, part.layout),
                listOf(part.look) + part.cells.map { it.look },
                listOf(screen.videoRatio) + part.cells.indices.map { screen.cells.ratio(it) },
                splitCell,
            )
        }
    }

    /** Bilah kanan hanya menampilkan satu pengaturan pada satu waktu. */
    private fun fillResults(box: LinearLayout) {
        box.removeAllViews()
        target = box
        val rendering = rightTool == FULL_RENDER || rightTool == CLIP_RENDER
        when {
            rendering -> renderSettings(box, rightTool == CLIP_RENDER)
            ExportState.running -> add(label("Pengaturan dikunci selama video diproses."))
            rightTool == ADJUST -> clipPanel()
            rightTool == PART -> partPanel()
            rightTool == FLOW -> flowPanel()
            rightTool == CUT_PANEL -> cutPanel.fill(box)
            rightTool == COLOR -> colorPanel()
            else -> splitSettings(box)
        }
        target = panel
    }

    private fun renderSettings(box: LinearLayout, perClip: Boolean) {
        add(label(if (perClip) "Clip render: hanya blok yang dipilih" else "Full render: satu video utuh"))
        if (perClip) {
            val range = blockRange()
            if (range == null) add(label("Pilih klip di Video 1 dulu."))
            else {
                val block = EditParts.block(history.parts, selected)
                val name = if (block.first == block.last) "Klip ${block.first + 1}" else "Klip ${block.first + 1}-${block.last + 1}"
                fun time(ms: Long) = dev.cukurmantep.plan.CutList.time(ms)
                add(label("$name: ${time(range.first)} - ${time(range.last)}. Ketuk klip lain di garis waktu untuk ganti blok."))
                add(button("Pratinjau blok") {
                    if (ExportState.running) return@button
                    seek(range.first)
                    previewEnd = range.last
                    play()
                })
            }
        }
        val now = EditSettings.load(this)
        val res = if (now.resolution == 0) "Asli" else "${now.resolution}p"
        add(button("Resolusi: $res") {
            val i = EditCanvas.RESOLUTIONS.indexOf(now.resolution)
            EditSettings.save(this, now.copy(resolution = EditCanvas.RESOLUTIONS[(i + 1) % EditCanvas.RESOLUTIONS.size]))
            refreshResults()
        })
        add(button("Kualitas: ${EditCanvas.QUALITY_NAMES[now.quality]}") {
            EditSettings.save(this, now.copy(quality = (now.quality + 1) % EditCanvas.QUALITY_NAMES.size))
            refreshResults()
        })
        add(button(if (ExportState.running) "Batal" else "Mulai render") { export(perClip) })
        add(label("Daftar render"))
        val clips = ClipStore.available(this)
        if (clips.isEmpty()) add(label("Belum ada."))
        clips.forEachIndexed { i, clip ->
            val state = if (clip.done.isNotEmpty()) " (final)" else if (clip.approved) " (teks siap)" else ""
            add(button("${i + 1}. ${clip.title}$state") {
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(clip.file), "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching { startActivity(view) }.onFailure { toast("Tidak ada pemutar video.") }
            })
        }
        add(button("Buka Transkripsi") {
            if (ExportState.running) toast("Tunggu render selesai.")
            else startActivity(Intent(this, TranscribeActivity::class.java))
        })
        add(button("Perbarui daftar") { fillResults(box) })
    }

    private fun toggleSplit() {
        if (ExportState.running) return
        if (!timeline.picking) {
            // Klip yang sudah dibagi: tekan sekali untuk membuka pengaturannya lagi.
            val open = !resultsHidden && rightTool == SPLIT
            if (!open && (history.parts.getOrNull(selected)?.cells?.isNotEmpty() == true || imageGroup().isNotEmpty())) {
                rightTool = SPLIT
                resultsHidden = false
                refreshResults()
                return
            }
            val stackable = timeline.clips.filter { Layers.kind(it.row) != Layers.TEXT }.groupBy { it.row }.any { it.value.size >= 2 }
            if (history.parts.size < 2 && !stackable) return toast("Butuh minimal dua klip di satu trek.")
            pause()
            setPicking(true)
            return
        }
        val images = timeline.clipPicks
        if (images.size >= 2) {
            AlertDialog.Builder(this)
                .setTitle("Split ${images.size} gambar")
                .setItems(SplitLayout.names(images.size).toTypedArray()) { _, layout ->
                    Ornaments.arrange(this, images, layout)
                    editImages = true
                    imageCell = 0
                    Ornaments.list(this).firstOrNull { it.uri == images.first() }
                        ?.let { seek(it.span.startIn(fullLength)) }
                    setPicking(false)
                    updateLanes()
                    redraw()
                }
                .setNegativeButton("Batal") { _, _ -> setPicking(false) }
                .show()
            return
        }
        if (picks.size < 2) return setPicking(false)
        AlertDialog.Builder(this)
            .setTitle("${picks.size} klip dipilih")
            .setPositiveButton("Split (layar bagi)") { _, _ ->
                finishSplit(
                    EditParts.splitScreen(history.parts, picks),
                    "Pilih minimal dua klip.",
                )
            }
            .setNegativeButton("Batal") { _, _ -> setPicking(false) }
            .show()
    }

    private fun finishSplit(next: List<EditParts.Part>?, problem: String) {
        if (next == null) return toast(problem)
        val at = picks.minOrNull() ?: 0
        setPicking(false)
        splitCell = 0
        change(next)
        select(at)
        seek(EditParts.offset(history.parts, at))
    }

    /** Sambungan panel Potong dengan editor ini. */
    private val cutPanel: CutPanel by lazy {
        CutPanel(this, object : CutPanel.Host {
            override fun cutEvery(seconds: Int) {
                if (seconds < 1) return toast("Isi detiknya, minimal 1.")
                autoCut(AutoCut.even(fullLength, seconds * 1000L))
            }

            override fun cutByList(text: String) {
                val points = AutoCut.fromList(text, fullLength)
                    ?: return toast("Tulis seperti: 00:00-01:00 | judul")
                autoCut(points)
            }
        }, ::label, ::button)
    }

    private fun autoCut(points: List<Long>) {
        if (ExportState.running) return
        if (points.size > AutoCut.MAX_POINTS) return toast("Terlalu banyak potongan. Perbesar jaraknya.")
        val (next, made) = AutoCut.apply(history.parts, points)
        if (made == 0) return toast("Tidak ada titik yang bisa dibelah di video ini.")
        change(next)
        timeline.reveal(Layers.VIDEO)
        refreshResults()
        toast("$made titik dibelah. Bisa diurungkan.")
    }

    private fun setPicking(on: Boolean) {
        picks = emptyList()
        timeline.clipPicks = emptyList()
        timeline.picking = on
        timeline.picks = picks
        timeline.invalidate()
        dark(splitButton, on)
        splitButton.textSize = if (deckState.free) thumbDp(resources.configuration) / 6f else 9f
        if (on) {
            rightTool = SPLIT
            resultsHidden = false
            timeline.reveal(Layers.VIDEO)
        }
        refreshResults()
    }

    private fun showPicks() {
        timeline.picks = picks
        timeline.invalidate()
        refreshResults()
    }

    private fun splitSettings(box: LinearLayout) {
        if (timeline.picking) {
            box.addView(label("Ketuk klip di garis waktu, atau tahan lalu seret ke klip lain. Ketuk lagi untuk batal pilih."))
            box.addView(label("Terpilih: ${picks.size + timeline.clipPicks.size}"))
            box.addView(button("Selesai") { toggleSplit() })
            return
        }
        val at = selected
        val part = history.parts.getOrNull(at)
        val images = imageGroup()
        val video = part != null && part.cells.isNotEmpty()
        if (video && images.isNotEmpty()) {
            box.addView(button(if (editImages) "Atur: gambar (ketuk untuk video)" else "Atur: video (ketuk untuk gambar)") {
                editImages = !editImages
                refreshResults()
                updateRight()
            })
        }
        if (images.isNotEmpty() && (editImages || !video)) {
            imageCell = imageCell.coerceIn(0, images.lastIndex)
            box.addView(label("Layar bagi gambar"))
            cellPicker(box, images.size, imageCell) { imageCell = it }
            val entry = images[imageCell]
            cellControls(box, entry.look) { saveImageLook(entry.uri, it) }
            if (history.parts.size > 1 || images.size > 1) box.addView(button("Pilih klip lain") { setPicking(true) })
            return
        }
        if (part == null || part.cells.isEmpty()) {
            box.addView(label("Tekan Split, pilih klip, lalu tekan Split lagi."))
            return
        }
        val count = part.cells.size + 1
        box.addView(label("Layar bagi, klip ${at + 1}"))
        SplitLayout.names(count).forEachIndexed { i, name ->
            val b = button(name) {
                change(history.parts.mapIndexed { n, p -> if (n == at) p.copy(layout = i) else p })
            }
            dark(b, i == part.layout)
            box.addView(b)
        }
        splitCell = splitCell.coerceIn(0, count - 1)
        cellPicker(box, count, splitCell) { splitCell = it }
        val look = if (splitCell == 0) part.look else part.cells[splitCell - 1].look
        fun set(edit: (EditParts.Look) -> EditParts.Look) = change(EditParts.cellLook(history.parts, at, splitCell, edit))
        cellControls(box, look) { next -> set { next } }
        if (history.parts.size > 1) box.addView(button("Pilih klip lain") { setPicking(true) })
        box.addView(slider("Terang", -50, 50, look.brightness) { v -> set { it.copy(brightness = v) } })
        box.addView(slider("Kontras", -50, 50, look.contrast) { v -> set { it.copy(contrast = v) } })
        box.addView(slider("Saturasi warna", -100, 100, look.saturation) { v -> set { it.copy(saturation = v) } })
        box.addView(button("Suara potongan ${splitCell + 1}: ${if (look.volume > 0) "Nyala" else "Mati"}") {
            set { it.copy(volume = if (it.volume > 0) 0 else 100) }
        })
        box.addView(label("Lama mengikuti klip terpendek. Semua suara yang nyala dicampur."))
        box.addView(button("Pisahkan lagi") { edit(EditParts.unsplit(history.parts, at), "") })
    }

    /** Tombol pilih petak, empat per baris. */
    private fun cellPicker(box: LinearLayout, count: Int, current: Int, pick: (Int) -> Unit) {
        var row = LinearLayout(this)
        for (i in 0 until count) {
            if (i % 4 == 0) {
                row = LinearLayout(this)
                box.addView(row)
            }
            val b = button(if (count > 3) "${i + 1}" else "Potongan ${i + 1}") {
                pick(i)
                refreshResults()
            }
            dark(b, i == current)
            b.textSize = 11f
            row.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    /** Pengaturan isi satu petak, sama untuk video dan gambar. */
    private fun cellControls(box: LinearLayout, look: EditParts.Look, set: (EditParts.Look) -> Unit) {
        box.addView(label("Di pratinjau: geser isi, sudut atau cubit untuk skala, titik sisi untuk potong, bulatan atas untuk putar."))
        box.addView(slider("Skala (%)", 20, 400, look.scaleX) { v ->
            set(look.copy(scaleX = v, scaleY = (look.scaleY * v / look.scaleX.coerceAtLeast(1)).coerceIn(20, 400)))
        })
        box.addView(slider("Rotasi (derajat)", -180, 180, look.angle) { v -> set(look.copy(angle = v)) })
        box.addView(button("Putar 90\u00b0") { set(look.copy(rotation = (look.rotation + 90) % 360)) })
        box.addView(button("Balik arah") { set(look.copy(flip = !look.flip)) })
        fun field(value: Int) = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            isSingleLine = true
            setText(value.toString())
        }
        val fields = listOf(field(look.scaleX), field(look.moveX), field(look.moveY))
        box.addView(label("Skala (20 s/d 400), X dan Y (-200 s/d 200)"))
        val inputs = LinearLayout(this)
        fields.forEach { inputs.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        box.addView(inputs)
        box.addView(button("Pakai angka") {
            fun read(i: Int, fallback: Int) = fields[i].text.toString().toIntOrNull() ?: fallback
            val s = read(0, look.scaleX).coerceIn(20, 400)
            set(look.copy(scaleX = s, scaleY = s, moveX = read(1, look.moveX).coerceIn(-200, 200), moveY = read(2, look.moveY).coerceIn(-200, 200)))
        })
        box.addView(button("Reset potongan ini") {
            set(EditParts.Look(speed = look.speed, volume = look.volume, brightness = look.brightness, contrast = look.contrast, saturation = look.saturation, style = look.style))
        })
    }

    private fun redraw() {
        screen.reload()
        screen.show("")
        showPanel(tool)
    }

    private fun add(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
        target.addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(this@EditorActivity, 6) })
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

    /** Video baru disisipkan berurutan sesudah bagian yang dipilih. */
    private fun addVideos(uris: List<Uri>, at: Int? = null) {
        var rest = uris
        if (video == null) {
            val first = uris.firstOrNull { durationOf(it) > 0 } ?: return toast("Video itu tidak bisa dibaca.")
            keep(first)
            ProjectFiles.prefs(this).edit().putString(ProjectFiles.KEY_VIDEO, first.toString()).apply()
            TrackStore.clearMain(this)
            load()
            rest = uris - first
        }
        if (rest.isEmpty()) return showPanel(tool)
        var parts = history.parts
        var after = at ?: selected
        var failed = 0
        for (uri in rest) {
            val duration = durationOf(uri)
            if (duration <= 0) {
                failed++
                continue
            }
            keep(uri)
            val part = EditParts.Part(0, duration, source = EditSettings.addSource(this, uri))
            parts = EditParts.insert(parts, after, part)
            after++
        }
        sources = EditSettings.sources(this)
        change(parts)
        if (failed > 0) toast("$failed video tidak bisa dibaca.")
    }

    private fun keep(uri: Uri) {
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || ExportState.running) return
        if (requestCode == REQUEST_ADD) {
            val clip = data?.clipData
            val picked = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri }
            else listOfNotNull(data?.data)
            return importPicked(picked)
        }
        val uri = data?.data ?: return
        if (requestCode == REQUEST_BACKDROP) {
            toast(if (Backdrop.savePhoto(this, uri)) "Foto latar tersimpan." else "Foto tidak bisa dibaca.")
            return showPanel(tool)
        }
        if (requestCode == REQUEST_TEXT) {
            val words = runCatching {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull().orEmpty().replace("\u001D", "").replace("\u001E", "").trim()
            if (words.isEmpty()) return toast("File teksnya kosong atau tidak terbaca.")
            TextLibrary.store(this, TextLibrary.list(this) + TextLibrary.Item(words.take(HeaderLayout.MAX_PERSISTENT_CHARS)))
            showPanel(TEXT)
        } else if (requestCode == REQUEST_VIDEO) {
            keep(uri)
            ProjectFiles.prefs(this).edit().putString(ProjectFiles.KEY_VIDEO, uri.toString()).apply()
            player.clearMediaItems()
            load()
            showPanel(tool)
        }
    }

    private fun home() {
        startActivity(
            Intent(this, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    /** Pengaturan editor; ketuk baris untuk menyalakan atau mematikan. */
    private fun settings() {
        if (ExportState.running) return toast("Pengaturan dikunci selama video diproses.")
        var dialog: AlertDialog? = null
        deckState = EditSettings.deck(this)
        // Mode jempol: cukup pilih ukuran tombol, trek menyesuaikan sendiri.
        fun setDeck(next: EditDeck) {
            deckState = next
            resizing = false
            EditSettings.saveDeck(this, next)
            arrange(resources.configuration)
            dialog?.dismiss()
            settings()
        }
        val fixRow = button("Fix Trek dan timeline: " + if (deckState.free) "Aktif (fleksibel)" else "Mati (susunan bawaan)") {
            setDeck(deckState.adjustable(!deckState.free))
        }
        val dot = getDrawable(if (deckState.free) R.drawable.ed_track_on else R.drawable.ed_track_off)!!
        dot.setBounds(0, 0, Ui.dp(this, 24), Ui.dp(this, 24))
        fixRow.setCompoundDrawables(dot, null, null, null)
        fixRow.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 16)
        box.setPadding(pad, pad, pad, pad)
        box.addView(fixRow, LinearLayout.LayoutParams(-1, -2))
        if (deckState.free) {
            box.addView(label("Ukuran tombol (trek mengikuti):"))
            val sizes = LinearLayout(this)
            for ((name, size) in listOf("Kecil" to EditDeck.SMALL, "Sedang" to EditDeck.MEDIUM, "Besar" to EditDeck.BIG)) {
                val choice = button(name) { setDeck(deckState.copy(width = size, height = size)) }
                dark(choice, deckState.width == size && deckState.height == size)
                sizes.addView(choice, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(4, 4, 4, 4) })
            }
            box.addView(sizes)
            box.addView(
                button("Atur sendiri (tarik tepinya)") {
                    resizing = true
                    dialog?.dismiss()
                    arrange(resources.configuration)
                },
            )
        }
        box.addView(TrackSettings.panel(this) {
            timeline.invalidate()
            videoShortcut.invalidate()
            redraw()
        })
        if (video != null) box.addView(button("Ganti video utama (potongan diulang)") { pick("video/*", REQUEST_VIDEO) })
        dialog = AlertDialog.Builder(this)
            .setTitle("Pengaturan")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Selesai", null)
            .show()
    }

    private fun export(perClip: Boolean = false) {
        if (ExportState.running) {
            ExportState.cancelRequested = true
            return
        }
        if (video == null) return toast("Pilih video dulu.")
        // Satu pekerjaan berat saja dalam satu waktu (RAM 4 GB).
        if (TranscribeState.running) return toast("Tunggu transkrip selesai dulu.")
        if (ConvertState.running) return toast("Tunggu konversi selesai dulu.")
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1003)
        }
        pause()
        save()
        ExportState.begin()
        startForegroundService(
            Intent(this, ExportService::class.java)
                .putExtra(ExportService.EXTRA_EDIT, EditParts.format(history.parts))
                .putExtra(ExportService.EXTRA_PER_CLIP, perClip && history.parts.isNotEmpty())
                .putExtra(ExportService.EXTRA_BLOCK, if (perClip) selected else -1),
        )
        showExport()
    }

    private fun showExport() {
        val running = ExportState.running
        if (running != wasRunning) {
            wasRunning = running
            showPanel(tool)
        }
        exportButton.text = if (running) "Batal" else "Full render"
        clipsButton.isEnabled = !running
        if (status.text.toString() != ExportState.text) status.text = ExportState.text
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onResume() {
        ui.post(animator)
        super.onResume()
        // Layar lama bisa mengganti video atau teks.
        val current = ProjectFiles.prefs(this).getString(ProjectFiles.KEY_VIDEO, null)
        if (current != video?.toString()) load()
        val project = ProjectFiles.prefs(this).getString(ProjectFiles.KEY_PROJECT, null)
        if (project != undoProject || undoLog.current == null) {
            undoProject = project
            ui.removeCallbacks(commit)
            undoLog.reset(snapshot())
        }
        record()
        screen.reload()
        screen.show("")
        showPanel(tool)
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(animator)
        ui.removeCallbacks(tick)
        pause()
        save()
        record()
        ProjectFiles.sync(this)
        tracks.release()
        screen.extras.release()
        screen.cells.release()
        super.onPause()
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }

    private lateinit var splitButton: Button
    private var picks = emptyList<Int>()
    private var pickRow = 0
    private var rightTool = SPLIT
    private lateinit var acts: LinearLayout
    private lateinit var colorButton: Button
    private lateinit var adjustButton: Button
    /** Bidang yang sedang diisi [add]: bilah kiri atau bilah kanan. */
    private lateinit var target: LinearLayout
    /** Potongan layar bagi yang sedang diatur. */
    private var splitCell = 0

    private companion object {
        /** Awalan kunci klip audio di garis waktu. */
        const val AUDIO_KEY = "audio:"
        const val LAYER_KEY = "layer:"
        const val PART_KEY = "part:"
        val COLOR_PLAYS = listOf(
            "Asli" to Triple(0, 0, 0), "Hitam putih" to Triple(0, 10, -100), "Cerah" to Triple(8, 10, 25),
            "Pudar" to Triple(8, -15, -35), "Tegas" to Triple(-3, 25, 15),
        )
        const val SPLIT = 10
        const val FULL_RENDER = 11
        const val CLIP_RENDER = 12
        const val PART = 13
        const val FLOW = 14
        const val CUT_PANEL = 15
        const val KEY_EDIT_VIDEO = "edit_video"
        const val REQUEST_VIDEO = 2001
        const val REQUEST_ADD = 2005
        const val KEY_FRAMES = "edit_frames"
        /** Kunci klip teks di garis waktu; kunci gambar adalah alamat filenya. */
        const val TEXT_KEY = "teks"
        const val REQUEST_TEXT = 2010
        const val REQUEST_BACKDROP = 2011
        const val ASSETS = 0
        const val CUT = 1
        const val CANVAS = 5
        const val ADJUST = 2
        const val COLOR = 3
        const val TEXT = 4
        const val TRANSITION = 6
    }
}
