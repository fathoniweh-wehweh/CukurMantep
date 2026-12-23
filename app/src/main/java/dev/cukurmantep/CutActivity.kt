package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.AssetLayout
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.PlanValidator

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
    private lateinit var screen: FrameLayout
    private lateinit var texture: TextureView
    private lateinit var layer: ImageView
    private lateinit var assetList: LinearLayout
    private lateinit var checkList: LinearLayout
    private lateinit var headerInput: EditText
    private var logo: Bitmap? = null
    private var videoRatio = 0f
    private var drawnKey = ""
    private lateinit var body: LinearLayout
    private lateinit var topPane: LinearLayout
    private lateinit var sidePane: LinearLayout
    private lateinit var timelines: LinearLayout
    private var fullHeight = 0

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

        texture = TextureView(this)
        layer = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
        screen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(texture, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(layer, FrameLayout.LayoutParams(0, 0, Gravity.CENTER))
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) post { fitVideo() }
            }
        }
        logo = Logo.load(this)
        player = ExoPlayer.Builder(this).build()
        player.setVideoTextureView(texture)
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0) return
                videoRatio = size.width * size.pixelWidthHeightRatio / size.height
                fitVideo()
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

        val prefs = ProjectFiles.prefs(this)
        minInput = number(prefs.getInt(KEY_MIN, 0))
        maxInput = number(prefs.getInt(KEY_MAX, 0))
        val limits = row(label("Min dtk (0 = bebas)"), minInput, label("Maks dtk (0 = bebas)"), maxInput)

        textInput = EditText(this).apply {
            hint = "Tempel momen dari AI atau ketik: Clip 1 02:10-03:05 | judul"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
        }
        val apply = button("Terapkan teks") { applyText() }

        val cutPanel = column(speeds, edges, manage, limits, textInput, apply)
        val assetPanel = buildAssetPanel()
        checkList = column()
        val panels = listOf("Potong" to cutPanel, "Aset" to assetPanel, "Syarat" to checkList)
        val tabs = ArrayList<Button>()
        fun show(index: Int) {
            panels.forEachIndexed { i, p -> p.second.visibility = if (i == index) View.VISIBLE else View.GONE }
            tabs.forEachIndexed { i, b -> Ui.style(b, main = i == index) }
            if (index == 2) showChecklist()
        }
        panels.forEachIndexed { i, p -> tabs.add(button(p.first) { show(i) }) }

        val done = button("Potong video") { finishWithCuts(cutNow = true) }
        Ui.style(done, main = true)
        val later = button("Simpan dulu") { finishWithCuts(cutNow = false) }

        // Bagian atas tidak ikut digulir, jadi video selalu terlihat.
        val timelines = column(info, overview, detail, transport)
        overview.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 32))
        detail.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 48)).apply { topMargin = Ui.dp(this@CutActivity, 6) }
        this.timelines = timelines
        topPane = column(screen, timelines)
        sidePane = column(
            row(*tabs.toTypedArray()),
            ScrollView(this).apply { addView(column(cutPanel, assetPanel, checkList)) },
            row(later, done),
        )
        sidePane.getChildAt(1).layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        body = LinearLayout(this).apply {
            fitsSystemWindows = true
            val pad = Ui.dp(this@CutActivity, 10)
            setPadding(pad, pad, pad, pad)
            addView(topPane)
            addView(sidePane)
        }
        // Saat keyboard terbuka, garis waktu disembunyikan supaya kolom isian dan video muat.
        body.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            fullHeight = maxOf(fullHeight, v.height)
            val wanted = if (v.height < fullHeight * 3 / 4) View.GONE else View.VISIBLE
            if (timelines.visibility != wanted) v.post { timelines.visibility = wanted }
        }
        arrange(resources.configuration)
        setContentView(body)
        show(0)
        if (cuts.isNotEmpty()) {
            selected = 0
            player.seekTo(cuts[0].startMs)
        }
        refresh()
        showAssets()
    }

    /** Tegak: video di atas, tombol di bawah. Mendatar: video di kiri, tombol di kanan. */
    private fun arrange(config: Configuration) {
        val wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val gap = Ui.dp(this, 10)
        body.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (wide) {
            topPane.layoutParams = LinearLayout.LayoutParams(0, -1, 1.2f)
            sidePane.layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = gap }
            screen.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        } else {
            // Tablet punya ruang lebih, jadi videonya dibuat lebih besar daripada di HP.
            val height = Ui.dp(this, config.screenHeightDp)
            val videoHeight = if (config.smallestScreenWidthDp >= 600) height * 2 / 5
            else minOf(Ui.dp(this, 210), height * 3 / 10)
            topPane.layoutParams = LinearLayout.LayoutParams(-1, -2)
            sidePane.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            screen.layoutParams = LinearLayout.LayoutParams(-1, videoHeight)
        }
        fullHeight = 0
        timelines.visibility = View.VISIBLE
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::body.isInitialized) arrange(newConfig)
    }

    private fun buildAssetPanel(): LinearLayout {
        val prefs = ProjectFiles.prefs(this)
        headerInput = EditText(this).apply {
            hint = "Teks wajib di atas video (boleh kosong)"
            filters = arrayOf(InputFilter.LengthFilter(HeaderLayout.MAX_PERSISTENT_CHARS))
            setText(HeaderText.load(this@CutActivity))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    HeaderText.save(this@CutActivity, s.toString())
                    // Diisi sendiri, jadi tidak boleh terhapus sebagai teks kampanye lama.
                    prefs.edit().putBoolean(PlannerActivity.KEY_TEXT_FROM_CAMPAIGN, false).apply()
                    drawLayer()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
        }
        assetList = column()
        return column(
            heading("Ditempel ke video"),
            row(
                button("Pilih logo") { pick("image/*", REQUEST_LOGO) },
                button("Hapus logo") {
                    Logo.remove(this)
                    logo = null
                    drawLayer()
                },
            ),
            choice(AssetLayout.CORNERS.map { "Posisi logo: $it" }, Logo.KEY_CORNER, 0),
            choice(AssetLayout.SIZES.map { "Ukuran logo: ${it.first}" }, Logo.KEY_SIZE, 1),
            headerInput,
            heading("Bahan proyek"),
            button("Tambah bahan") { pick("*/*", REQUEST_ASSET) },
            assetList,
        )
    }

    private fun choice(items: List<String>, key: String, fallback: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@CutActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(ProjectFiles.prefs(this@CutActivity).getInt(key, fallback))
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                ProjectFiles.prefs(this@CutActivity).edit().putInt(key, position).apply()
                drawLayer()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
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
        if (resultCode != RESULT_OK) return
        if (requestCode == REQUEST_LOGO) {
            if (!Logo.save(this, uri)) return toast("File itu bukan gambar yang bisa dibaca.")
            logo = Logo.load(this)
            drawLayer()
        }
        // Logo juga bahan proyek, jadi ikut disimpan ke folder.
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val all = (ProjectFiles.uris(this, ProjectFiles.KEY_ASSETS) + uri).distinct()
        ProjectFiles.prefs(this).edit().putString(ProjectFiles.KEY_ASSETS, all.joinToString("\n")).apply()
        showAssets()
        saveFiles()
    }

    private fun saveFiles() = ProjectFiles.sync(this) { n ->
        ui.post { toast("$n bahan gagal disimpan ke folder proyek.") }
    }

    private fun projectUris() =
        (ProjectFiles.uris(this, ProjectFiles.KEY_REQUIREMENT_FILES) +
            ProjectFiles.uris(this, ProjectFiles.KEY_ASSETS)).distinct()

    /** Daftar bahan; ketuk untuk melihat isinya. */
    private fun showAssets() {
        assetList.removeAllViews()
        assetList.addView(label("Folder: ${ProjectFiles.folder(this)}"))
        for (uri in projectUris()) {
            val name = ProjectFiles.displayName(this, uri) ?: "(file tidak bisa dibuka)"
            assetList.addView(button(name) { open(uri) })
        }
    }

    private fun open(uri: Uri) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, contentResolver.getType(uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(view) }.onFailure { toast("Tidak ada aplikasi untuk membuka file ini.") }
    }

    /** Syarat kampanye per baris, bisa dicentang sambil videonya tetap terlihat. */
    private fun showChecklist() {
        val prefs = ProjectFiles.prefs(this)
        checkList.removeAllViews()
        checkList.addView(heading("Status video"))
        checkList.addView(label(if (logo != null) "Logo: terpasang" else "Logo: belum dipasang"))
        checkList.addView(label(if (headerInput.text.isBlank()) "Teks wajib: kosong" else "Teks wajib: terisi"))
        checkList.addView(heading("Syarat kampanye"))
        val lines = prefs.getString(ProjectFiles.KEY_REQUIREMENT, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (lines.isEmpty()) checkList.addView(label("Belum ada syarat berupa teks. Cek file syarat di tab Aset."))
        val checked = HashSet(prefs.getStringSet(KEY_CHECKED, emptySet()).orEmpty())
        for (line in lines) {
            checkList.addView(CheckBox(this).apply {
                text = line
                isChecked = line in checked
                setOnCheckedChangeListener { _, on ->
                    if (on) checked.add(line) else checked.remove(line)
                    prefs.edit().putStringSet(KEY_CHECKED, HashSet(checked)).apply()
                }
            })
        }
    }

    private fun fitVideo() {
        if (videoRatio <= 0 || screen.width == 0) return
        val w = minOf(screen.width, (screen.height * videoRatio).toInt())
        val h = (w / videoRatio).toInt()
        texture.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        layer.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        drawnKey = ""
        drawLayer(w, h)
    }

    /** Pratinjau teks atas dan logo di atas video, dengan ukuran dan letak seperti hasil potong. */
    private fun drawLayer(w: Int = layer.width, h: Int = layer.height) {
        if (w <= 0 || h <= 0 || !::headerInput.isInitialized) return
        val title = cuts.getOrNull(selected)?.title.orEmpty().take(PlanValidator.MAX_CONTEXT_CHARS)
        val lines = HeaderLayout.lines(headerInput.text.toString(), title)
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        if (lines.isNotEmpty()) {
            val text = HeaderOverlay.render(this, lines, w, h)
            canvas.drawBitmap(text, (w - text.width) / 2f, h * HeaderOverlay.TOP, null)
        }
        logo?.let {
            val box = Logo.box(this, it, w, h)
            canvas.drawBitmap(it, null, Rect(box.left, box.top, box.left + box.width, box.top + box.height), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        layer.setImageBitmap(result)
    }

    private fun heading(value: String) = TextView(this).apply {
        text = value
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, Ui.dp(this@CutActivity, 10), 0, 0)
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        for (v in views) addView(v)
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
        // Judul klip ikut tampil di video; gambar ulang hanya bila berganti.
        val title = cuts.getOrNull(selected)?.title.orEmpty()
        if (title != drawnKey) {
            drawnKey = title
            drawLayer()
        }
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
        saveFiles()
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
        const val KEY_CHECKED = "requirement_checked"
        private const val REQUEST_LOGO = 2001
        private const val REQUEST_ASSET = 2002
        private const val KEY_MIN = "cut_min_sec"
        private const val KEY_MAX = "cut_max_sec"
    }
}
