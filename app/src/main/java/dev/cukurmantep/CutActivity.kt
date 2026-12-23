package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Html
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.Reader
import java.util.zip.ZipInputStream
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.AssetKind
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.DocText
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
    private lateinit var screen: VideoPreview
    private lateinit var checkList: LinearLayout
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

        val keepRaw = CheckBox(this).apply {
            text = "Saat render, simpan juga potongan mentah (lebih lama)"
            isChecked = prefs.getBoolean(KEY_KEEP_RAW, true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(KEY_KEEP_RAW, on).apply() }
        }
        val cutPanel = column(speeds, edges, manage, limits, keepRaw, textInput, apply)
        checkList = column()
        val panels = listOf("Potong" to cutPanel, "Persyaratan" to checkList)
        val tabs = ArrayList<Button>()
        fun show(index: Int) {
            panels.forEachIndexed { i, p -> p.second.visibility = if (i == index) View.VISIBLE else View.GONE }
            tabs.forEachIndexed { i, b ->
                Ui.style(b, main = i == index)
                b.textSize = 14f
            }
            if (index == 1) showChecklist()
        }
        panels.forEachIndexed { i, p -> tabs.add(button(p.first) { show(i) }) }

        val layoutButton = button("Tata letak") {
            startActivity(
                Intent(this, LayoutActivity::class.java).setData(uri)
                    .putExtra(EXTRA_RANGES, CutList.format(cuts))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        }

        val done = button("Lanjut: transkrip") { finishWithCuts(cutNow = true) }
        Ui.style(done, main = true)
        val later = button("Simpan dulu") { finishWithCuts(cutNow = false) }

        // Bagian atas tidak ikut digulir, jadi video selalu terlihat.
        val timelines = column(info, overview, detail, transport)
        overview.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 32))
        detail.layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(this, 48)).apply { topMargin = Ui.dp(this@CutActivity, 6) }
        this.timelines = timelines
        topPane = column(screen, timelines)
        sidePane = column(
            row(*tabs.toTypedArray(), layoutButton),
            ScrollView(this).apply { addView(column(cutPanel, checkList)) },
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
        if (!::body.isInitialized) return
        arrange(newConfig)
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
        val toRequirement = requestCode == REQUEST_REQUIREMENT
        for (uri in picked) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            ProjectFiles.move(this, uri, toRequirement)
        }
        val all = (ProjectFiles.uris(this, ProjectFiles.KEY_ASSETS) + picked).distinct()
        ProjectFiles.prefs(this).edit().putString(ProjectFiles.KEY_ASSETS, all.joinToString("\n")).apply()
        showChecklist()
        saveFiles()
    }

    private fun saveFiles() = ProjectFiles.sync(this) { n ->
        ui.post { toast("$n bahan gagal disimpan ke folder proyek.") }
    }

    private fun nameOf(uri: Uri) = ProjectFiles.displayName(this, uri) ?: "(file tidak bisa dibuka)"

    private fun kindOf(uri: Uri) =
        AssetKind.kind(nameOf(uri), runCatching { contentResolver.getType(uri) }.getOrNull())

    private fun mark(kind: AssetKind.Kind) = when (kind) {
        AssetKind.Kind.IMAGE -> "IMG"
        AssetKind.Kind.AUDIO -> "\u266B"
        AssetKind.Kind.VIDEO -> "\u25B6"
        AssetKind.Kind.TEXT -> "Aa"
        AssetKind.Kind.FONT -> "Ff"
        AssetKind.Kind.DOCUMENT -> "DOC"
        AssetKind.Kind.OTHER -> "?"
    }

    private fun open(uri: Uri) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, contentResolver.getType(uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(view) }.onFailure { toast("Tidak ada aplikasi untuk membuka file ini.") }
    }

    /** File prosedur dari pemilik kampanye dan daftar centang, sambil videonya tetap terlihat. */
    private fun showChecklist() {
        val prefs = ProjectFiles.prefs(this)
        checkList.removeAllViews()
        checkList.addView(label("Gambar terpasang: ${Ornaments.list(this).size}"))
        checkList.addView(label(if (HeaderText.load(this).isBlank()) "Teks wajib: kosong" else "Teks wajib: terisi"))

        val typed = prefs.getString(ProjectFiles.KEY_REQUIREMENT, "").orEmpty()
        if (typed.isNotBlank()) {
            checkList.addView(heading("Catatan persyaratan"))
            addChecks(checkList, typed)
        }
        checkList.addView(heading("File prosedur"))
        checkList.addView(button("Tambah file") { pick(REQUEST_REQUIREMENT) })
        val files = ProjectFiles.files(this, requirement = true)
        if (files.isEmpty()) checkList.addView(label("Belum ada file prosedur."))
        for (uri in files) {
            val content = column()
            val tile = AssetViews.tile(this, nameOf(uri), mark(kindOf(uri)), uri, null, null, false) { open(uri) }
            checkList.addView(tile, LinearLayout.LayoutParams(Ui.dp(this, 120), -2))
            checkList.addView(row(
                button("Isi") {
                    if (content.childCount > 0) content.removeAllViews() else showContent(uri, content)
                },
                button("Buka") { open(uri) },
                button("Ke aset") {
                    ProjectFiles.move(this, uri, false)
                    showChecklist()
                },
            ))
            checkList.addView(content)
        }
    }

    private fun addChecks(target: LinearLayout, text: String) {
        val prefs = ProjectFiles.prefs(this)
        for (line in text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_LINES)) {
            target.addView(CheckBox(this).apply {
                this.text = line
                isChecked = line in prefs.getStringSet(KEY_CHECKED, emptySet()).orEmpty()
                setOnCheckedChangeListener { _, on ->
                    val old = prefs.getStringSet(KEY_CHECKED, emptySet()).orEmpty()
                    prefs.edit().putStringSet(KEY_CHECKED, if (on) old + line else old - line).apply()
                }
            })
        }
    }

    /** Teks jadi daftar centang; PDF dan gambar ditampilkan. Dibaca hanya saat diminta. */
    private fun showContent(uri: Uri, target: LinearLayout) {
        target.addView(label("Membuka..."))
        val kind = kindOf(uri)
        val pdf = nameOf(uri).endsWith(".pdf", true) || contentResolver.getType(uri) == "application/pdf"
        val width = target.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        Thread {
            val pages = when {
                pdf -> renderPdf(uri, width)
                kind == AssetKind.Kind.IMAGE -> listOfNotNull(readImage(uri, width))
                else -> emptyList()
            }
            val text = if (pdf || kind == AssetKind.Kind.IMAGE) null else readText(uri)
            ui.post {
                if (isDestroyed) return@post
                target.removeAllViews()
                for (page in pages) {
                    target.addView(ImageView(this).apply {
                        adjustViewBounds = true
                        setImageBitmap(page)
                    }, LinearLayout.LayoutParams(-1, -2))
                }
                if (!text.isNullOrBlank()) addChecks(target, text)
                if (target.childCount == 0) target.addView(label("Isinya tidak bisa ditampilkan di sini. Tekan Buka."))
            }
        }.start()
    }

    private fun renderPdf(uri: Uri, width: Int): List<Bitmap> = runCatching {
        contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
            PdfRenderer(fd).use { pdf ->
                (0 until minOf(pdf.pageCount, MAX_PAGES)).map { i ->
                    pdf.openPage(i).use { page ->
                        val height = width * page.height / page.width
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(Color.WHITE)
                            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun readImage(uri: Uri, width: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > width * 2 || bounds.outHeight / sample > 4096) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()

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

    /** Teks konteks klip terpilih ikut tampil di pratinjau. */
    private fun drawLayer() {
        screen.show(cuts.getOrNull(selected)?.title.orEmpty().take(PlanValidator.MAX_CONTEXT_CHARS))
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
        if (::screen.isInitialized) {
            screen.reload()
            drawLayer()
        }
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        player.pause()
        saveFiles()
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
        const val KEY_KEEP_RAW = "keep_raw"
        const val KEY_CHECKED = "requirement_checked"
        private const val REQUEST_REQUIREMENT = 2001
        private const val MAX_PAGES = 8
        private const val MAX_LINES = 200
        private const val MAX_CHARS = 60_000
        private const val KEY_MIN = "cut_min_sec"
        private const val KEY_MAX = "cut_max_sec"
    }
}
