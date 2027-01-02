package dev.cukurmantep

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.text.style.RelativeSizeSpan
import android.text.style.ImageSpan
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.UnderlineSpan
import android.text.style.StyleSpan
import android.text.style.StrikethroughSpan
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.widget.ArrayAdapter
import android.view.ViewGroup
import android.app.AlertDialog
import android.graphics.Typeface
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** Kertas A5 memanjang: ukuran huruf dan tepi mengikuti lebar layar, jadi isi halaman tetap. */
private class Paper(context: Context) : EditText(context) {
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG)
    var onPages: () -> Unit = {}
    var onWidth: () -> Unit = {}

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == oldw || w == 0) return
        post { fit() }
    }

    fun fit() {
        if (width == 0) return
        // Satuan A5 dalam poin: 420 x 595, tepi 48, huruf 11.
        val unit = width / 420f
        val margin = (48 * unit).toInt()
        setPadding(margin, margin, margin, margin)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 11 * unit)
        minHeight = (595 * unit).toInt()
        onWidth()
        onPages()
    }

    /** Nomor baris pertama tiap halaman. */
    fun breaks(): List<Int> {
        val lines = layout ?: return listOf(0)
        val height = (595 - 96) * width / 420f
        val result = mutableListOf(0)
        for (n in 1 until lines.lineCount) {
            if (lines.getLineBottom(n) - lines.getLineTop(result.last()) > height) result.add(n)
        }
        return result
    }

    fun pageOf(offset: Int): Int {
        val line = layout?.getLineForOffset(maxOf(0, offset)) ?: 0
        return breaks().indexOfLast { it <= line }
    }

    val pages get() = breaks().size

    val page get() = pageOf(selectionStart) + 1

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val lines = layout ?: return
        val unit = width / 420f
        mark.color = Color.parseColor("#A1887F")
        mark.strokeWidth = unit
        mark.textSize = 8 * unit
        mark.textAlign = Paint.Align.RIGHT
        breaks().drop(1).forEachIndexed { i, line ->
            val y = totalPaddingTop + lines.getLineTop(line).toFloat()
            canvas.drawLine(0f, y, width.toFloat(), y, mark)
            canvas.drawText("hal. ${i + 1}", width - 6 * unit, y - 3 * unit, mark)
        }
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        // Bisa terpanggil sebelum kelas ini selesai dibuat.
        @Suppress("UNNECESSARY_SAFE_CALL")
        onPages?.invoke()
    }
}

private const val COKLAT = "#4E342E"
private const val PUTIH = "#FFFBF3"
private const val KREM = "#F5ECD7"
private const val TINTA = "#3E2723"

private val FONTS = listOf(
    "Serif" to "serif",
    "Polos" to "sans-serif",
    "Ramping" to "sans-serif-condensed",
    "Tipis" to "sans-serif-light",
    "Kapital kecil" to "sans-serif-smallcaps",
    "Poppins" to "poppins",
    "Tulisan tangan" to "cursive",
    "Santai" to "casual",
    "Mesin ketik" to "serif-monospace",
    "Ketik polos" to "monospace",
    "Sedang" to "sans-serif-medium",
    "Sangat tipis" to "sans-serif-thin",
    "Hitam tebal" to "sans-serif-black",
    "Anton" to "anton",
    "Bebas Neue" to "bebas",
    "Bangers" to "bangers",
    "Luckiest Guy" to "luckiest",
    "Archivo Black" to "archivo",
)

class PageActivity : Activity() {
    private lateinit var paper: Paper
    private lateinit var status: TextView
    private lateinit var note: EditText
    private lateinit var sub: LinearLayout
    private lateinit var desk: ScrollView
    private lateinit var spread: LinearLayout
    private lateinit var left: EditText
    private lateinit var right: EditText
    private val starts = IntArray(2)
    private val ends = IntArray(2)
    private var filling = false
    private lateinit var leftPanel: View
    private val pictures = HashMap<String, Bitmap?>()
    private var redraw = false
    private lateinit var rightPanel: View
    private var file: File? = null
    private var noteFile: File? = null
    private var menu = ""
    private var leaf = 0
    private var changed = false
    private var noteChanged = false
    private val ui = Handler(Looper.getMainLooper())
    private val autosave = Runnable { save() }
    private val prefs by lazy { getSharedPreferences("menulis", MODE_PRIVATE) }
    private var key = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        window.statusBarColor = Color.parseColor(COKLAT)
        key = intent.getStringExtra(EXTRA_NAME) ?: return finish()
        val target = File(Manuscripts.dir(this), key)
        val notes = File(File(filesDir, "catatan").apply { mkdirs() }, key)
        fun read(f: File) = if (!f.exists()) "" else runCatching { f.readText() }.getOrNull()
        val text = read(target)
        val noteText = read(notes)
        // Gagal dibaca: jangan dibuka, supaya tidak tertimpa file kosong.
        if (text == null || noteText == null) {
            toast("File tidak bisa dibaca.")
            return finish()
        }

        status = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(KREM))
            setBackgroundColor(Color.parseColor(COKLAT))
        }
        paper = Paper(this).apply {
            setTextColor(Color.parseColor(TINTA))
            setHintTextColor(Color.GRAY)
            gravity = Gravity.TOP
            hint = "Mulai menulis di sini."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(text)
        }
        note = EditText(this).apply {
            setBackgroundColor(Color.parseColor(KREM))
            setTextColor(Color.parseColor(TINTA))
            gravity = Gravity.TOP
            hint = "Catatan atau rencana tulisan"
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setText(noteText)
        }
        file = target
        noteFile = notes

        desk = ScrollView(this).apply {
            val pad = Ui.dp(context, 8)
            setPadding(pad, pad, pad, pad)
            clipToPadding = false
            addView(paper)
        }
        left = page(0)
        right = page(1)
        val leaves = row(left, right).apply { gravity = Gravity.TOP }
        for (v in listOf(left, right)) {
            v.layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(4, 4, 4, 4) }
        }
        spread = column(
            row(button("‹ Sebelum") { leaf -= 2; render() }, button("Sesudah ›") { leaf += 2; render() }),
            ScrollView(this).apply { addView(leaves) },
        ).apply { visibility = View.GONE }

        leftPanel = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor(PUTIH))
            visibility = View.GONE
            addView(column(
                framed(box(R.drawable.wr_huruf, "Huruf") { pickFont() }),
                framed(box(R.drawable.wr_ukuran, "Ukuran") { pickSize() }),
                framed(box(R.drawable.wr_gaya, "Gaya") { pickStyle() }),
                framed(box(R.drawable.wr_gambar, "Gambar") { pictureMenu() }),
            ))
        }
        rightPanel = column(
            label("Alur tulisan"),
            row(
                box(R.drawable.wr_folder, "Buka", false) { openNote() },
                box(R.drawable.wr_berkas, ".txt", false) { saveAs(1, "catatan.txt") },
                box(R.drawable.wr_kode, ".md", false) { saveAs(1, "catatan.md") },
            ),
            note,
        ).apply {
            setBackgroundColor(Color.parseColor(PUTIH))
            visibility = View.GONE
        }
        note.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)

        val top = row(
            box(R.drawable.wr_home, "Home", false) {
                startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            },
            box(R.drawable.wr_pensil, "Pengaturan", false) { show("atur") },
            box(R.drawable.wr_ekspor, "Ekspor", false) { show("ekspor") },
            box(R.drawable.wr_nuansa, "Nuansa", false) { show("nuansa") },
            box(R.drawable.wr_palet, "Alat", false) { toggle(leftPanel) },
            box(R.drawable.wr_alur, "Alur", false) { toggle(rightPanel) },
        )
        sub = row().apply {
            setBackgroundColor(Color.parseColor(PUTIH))
            visibility = View.GONE
        }
        val middle = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#EFE4D0"))
            addView(desk)
            addView(spread)
        }
        val work = row()
        work.addView(leftPanel, LinearLayout.LayoutParams(Ui.dp(this, 130), -1))
        work.addView(middle, LinearLayout.LayoutParams(0, -1, 1f))
        work.addView(rightPanel, LinearLayout.LayoutParams(Ui.dp(this, 190), -1))

        val root = column(HorizontalScrollView(this).apply { addView(top) }, sub, work, status)
        work.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        root.setBackgroundColor(Color.parseColor(PUTIH))
        root.fitsSystemWindows = true
        setContentView(root)

        paper.onPages = {
            status.post {
                status.text = "Halaman ${paper.page} dari ${paper.pages}"
                if (spread.visibility == View.VISIBLE) render()
            }
        }
        prefs.getString("$key.ukuran", "")!!.split(';').forEach {
            val n = it.split(',')
            if (n.size == 3 && n[1].toInt() <= paper.length()) mark(n[0].toInt(), n[1].toInt(), n[2])
        }
        paper.onWidth = { decorate(paper.text, paper) }
        watch(paper) { changed = true; paper.onPages() }
        watch(note) { noteChanged = true }
        nuance(prefs.getBoolean("$key.artistik", false))
        font(prefs.getString("$key.huruf", "serif")!!)
        if (savedInstanceState?.getBoolean("dua") == true) paper.post { paper.post { twoPages(true) } }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("dua", spread.visibility == View.VISIBLE)
    }

    private fun show(name: String) {
        menu = if (menu == name) "" else name
        sub.removeAllViews()
        sub.visibility = if (menu.isEmpty()) View.GONE else View.VISIBLE
        val items = when (menu) {
            "atur" -> listOf(box(R.drawable.wr_layout, "Layout") { show("layout") }, box(R.drawable.wr_pensil, "Persiapan") { show("siap") })
            "layout" -> listOf(box(R.drawable.wr_berkas, "Halaman") { twoPages(false) }, box(R.drawable.wr_buku, "Buku") { twoPages(true) })
            "siap" -> listOf(R.drawable.wr_kuas to "Webtoon", R.drawable.wr_buku to "Novel", R.drawable.wr_film to "Cerpen", R.drawable.wr_obrolan to "Komik")
                .map { (icon, name) ->
                    box(icon, name) {
                        if (name == "Webtoon") {
                            startActivity(Intent(this, WebtoonActivity::class.java).putExtra(EXTRA_NAME, key))
                        } else toast("$name belum berfungsi.")
                    }
                }
            "ekspor" -> listOf(box(R.drawable.wr_berkas, "Naskah .txt") { saveAs(2, "naskah.txt") })
            "nuansa" -> listOf(box(R.drawable.wr_nuansa, "Formal") { nuance(false) }, box(R.drawable.wr_palet, "Artistik") { nuance(true) })
            else -> emptyList()
        }
        items.forEach {
            sub.addView(it, LinearLayout.LayoutParams(Ui.dp(this, 92), Ui.dp(this, 76)).apply { setMargins(8, 8, 8, 8) })
        }
    }

    private fun framed(view: View) = view.apply {
        layoutParams = LinearLayout.LayoutParams(-1, Ui.dp(context, 76)).apply { setMargins(10, 10, 10, 0) }
    }

    /** Kotak berikon untuk bar dan sisi alat. */
    private fun box(icon: Int, name: String, frame: Boolean = true, action: () -> Unit) = TextView(this).apply {
        text = name
        setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0)
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor(TINTA))
        val pad = Ui.dp(context, 8)
        setPadding(pad, pad, pad, pad)
        if (frame) background = GradientDrawable().apply {
            setColor(Color.parseColor("#FCEFD8"))
            cornerRadius = Ui.dp(context, 10).toFloat()
            setStroke(Ui.dp(context, 1), Color.parseColor("#4A2A1C"))
        }
        setOnClickListener { action() }
    }

    private fun pictureMenu() {
        AlertDialog.Builder(this)
            .setTitle("Gambar")
            .setItems(arrayOf("Ambil gambar dari HP", "Buat prompt gambar AI")) { _, i ->
                if (i == 0) pick(4, "image/*") else makePrompt()
            }
            .show()
    }

    private class Part(val name: String, val from: Int, val to: Int)

    /** Daftar halaman: teks 18 px ke atas = bab, 14 sampai 16 px = sub bab. */
    private fun parts(): List<Part> {
        val text = paper.text
        val heads = text.getSpans(0, text.length, RelativeSizeSpan::class.java)
            .filter { it.sizeChange > 1.1f }
            .map { text.lastIndexOf('\n', text.getSpanStart(it) - 1) + 1 to (it.sizeChange > 1.5f) }
            .distinctBy { it.first }
            .sortedBy { it.first }
        val result = mutableListOf(Part("Sampul depan", 0, heads.firstOrNull()?.first ?: text.length))
        heads.forEachIndexed { i, (start, chapter) ->
            val rest = heads.drop(i + 1)
            val next = if (chapter) rest.firstOrNull { it.second } else rest.firstOrNull()
            val title = text.substring(start, text.length).substringBefore('\n').take(40)
            result.add(Part(if (chapter) title else "      $title", start, next?.first ?: text.length))
        }
        return result
    }

    private fun makePrompt() {
        val all = runCatching {
            org.json.JSONArray(getSharedPreferences("webtoon", MODE_PRIVATE).getString("$key.aset", "[]"))
        }.getOrDefault(org.json.JSONArray())
        val assets = (0 until all.length()).map { all.getJSONObject(it) }
        val chosen = mutableSetOf<org.json.JSONObject>()
        var part: Part? = null
        var time = ""

        fun input(example: String) = EditText(this).apply { hint = example }
        fun choice(name: String, action: (Button) -> Unit) = Button(this).apply {
            text = name
            isAllCaps = false
            setOnClickListener { action(this) }
        }
        val paste = input("Tempel paragraf (kosongkan jika tidak perlu)").apply { maxLines = 4 }
        val number = input("Halaman (angka)").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val direction = input("Arahan adegan (boleh kosong)")

        fun pickAssets(kind: String, button: Button) {
            val items = assets.filter { it.optString("jenis") == kind }
            if (items.isEmpty()) return toast("Isi dulu di Persiapan Webtoon.")
            val names = items.map { it.optString("nama") }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle(kind)
                .setMultiChoiceItems(names, items.map { it in chosen }.toBooleanArray()) { _, i, on ->
                    if (on) chosen.add(items[i]) else chosen.remove(items[i])
                }
                .setPositiveButton("Pakai") { _, _ ->
                    val picked = items.filter { it in chosen }.joinToString { it.optString("nama") }
                    button.text = "$kind: ${picked.ifEmpty { "semua" }}"
                }
                .show()
        }
        val list = choice("Daftar halaman") { button ->
            val found = parts()
            val rows = found.map {
                val tick = if ("[gambar:" in paper.text.substring(it.from, it.to)) "✓" else "○"
                "$tick ${it.name}  (hal. ${paper.pageOf(it.from) + 1})"
            }
            AlertDialog.Builder(this)
                .setTitle("Daftar halaman")
                .setItems(rows.toTypedArray()) { _, i ->
                    part = found[i]
                    button.text = found[i].name.trim()
                    number.setText("")
                }
                .show()
        }
        val box = column(
            paste,
            number,
            list,
            choice("Karakter: semua") { pickAssets("Tokoh", it) },
            choice("Latar: semua") { pickAssets("Tempat", it) },
            choice("Waktu: bebas") { button ->
                val times = arrayOf("bebas", "pagi", "siang", "sore", "malam")
                AlertDialog.Builder(this)
                    .setItems(times) { _, i ->
                        time = if (i == 0) "" else times[i]
                        button.text = "Waktu: ${times[i]}"
                    }
                    .show()
            },
            direction,
        )
        AlertDialog.Builder(this)
            .setTitle("Kirim ke AI")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Lanjut") { _, _ ->
                // Yang tidak dipilih jenisnya = semua ikut.
                val used = org.json.JSONArray()
                for (kind in listOf("Tokoh", "Tempat")) {
                    val items = assets.filter { it.optString("jenis") == kind }
                    items.filter { it in chosen }.ifEmpty { items }.forEach { used.put(it) }
                }
                preview(paste.text.toString(), number.text.toString(), part, used.toString(), time, direction.text.toString())
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Urutan sumber adegan: paragraf tempelan, nomor halaman, daftar halaman, lalu teks yang diblok / disalin. */
    private fun preview(paste: String, number: String, part: Part?, used: String, time: String, direction: String) {
        val raw = if (paste.isNotBlank()) {
            paste
        } else if (number.isNotEmpty()) {
            val lines = paper.layout ?: return
            val breaks = paper.breaks()
            val page = (number.toIntOrNull() ?: 0) - 1
            if (page !in breaks.indices) return toast("Halaman hanya 1 sampai ${breaks.size}.")
            val end = breaks.getOrNull(page + 1)?.let { lines.getLineStart(it) } ?: paper.length()
            paper.text.substring(lines.getLineStart(breaks[page]), end)
        } else if (part != null) {
            paper.text.substring(part.from, part.to)
        } else {
            val from = minOf(paper.selectionStart, paper.selectionEnd).coerceAtLeast(0)
            val to = maxOf(paper.selectionStart, paper.selectionEnd).coerceAtLeast(0)
            if (from < to) paper.text.substring(from, to) else {
                val clip = (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
                clip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            }
        }
        var scene = raw.replace(Regex("\\[gambar:\\w+]"), "").trim()
        if (scene.isEmpty()) return toast("Tempel paragraf, atau pilih halamannya dulu.")
        if (time.isNotEmpty()) scene += "\nWaktu: $time"
        if (direction.isNotBlank()) scene += "\nArahan adegan: ${direction.trim()}"
        val answers = getSharedPreferences("webtoon", MODE_PRIVATE)
        val prompt = Webtoon.prompt({ if (it == "aset") used else answers.getString("$key.$it", "")!! }, scene)
        AlertDialog.Builder(this)
            .setTitle("Prompt gambar")
            .setMessage(prompt)
            .setPositiveButton("Kirim ke AI") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, prompt)
                startActivity(Intent.createChooser(send, "Kirim ke AI"))
            }
            .setNeutralButton("Salin") { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Prompt", prompt))
                toast("Disalin.")
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun pickSize() {
        // 11 px adalah ukuran biasa di halaman.
        val sizes = intArrayOf(8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 32)
        AlertDialog.Builder(this)
            .setTitle("Ukuran huruf")
            .setItems(sizes.map { "$it px" }.toTypedArray()) { _, i -> resize(sizes[i] / 11f) }
            .show()
    }

    /** Kode penanda yang disimpan: angka = ukuran, b i u s = gaya. null = bukan penanda kita. */
    private fun codeOf(text: Spanned, span: Any): String? {
        // Garis bawah sementara dari keyboard tidak ikut.
        if (text.getSpanFlags(span) and Spanned.SPAN_COMPOSING != 0) return null
        return when (span) {
            is RelativeSizeSpan -> span.sizeChange.toString()
            is StyleSpan -> if (span.style == Typeface.BOLD) "b" else "i"
            is UnderlineSpan -> "u"
            is StrikethroughSpan -> "s"
            else -> null
        }
    }

    private fun spanOf(code: String): Any = when (code) {
        "b" -> StyleSpan(Typeface.BOLD)
        "i" -> StyleSpan(Typeface.ITALIC)
        "u" -> UnderlineSpan()
        "s" -> StrikethroughSpan()
        else -> RelativeSizeSpan(code.toFloat())
    }

    /** Teks yang diblok; kalau tidak ada, baris tempat kursor. */
    private fun selected(): Pair<Int, Int> {
        val page = if (spread.visibility != View.VISIBLE) -1 else if (right.hasFocus()) 1 else 0
        val view = if (page < 0) paper else if (page == 1) right else left
        val base = if (page < 0) 0 else starts[page]
        var from = base + minOf(view.selectionStart, view.selectionEnd).coerceAtLeast(0)
        var to = base + maxOf(view.selectionStart, view.selectionEnd).coerceAtLeast(0)
        val text = paper.text
        if (from == to) {
            from = text.lastIndexOf('\n', from - 1) + 1
            to = text.indexOf('\n', to).let { if (it < 0) text.length else it }
        }
        return from to to
    }

    /** Membuang penanda yang cocok di rentang ini; bagian di luarnya tetap. */
    private fun strip(from: Int, to: Int, match: (String) -> Boolean) {
        val text = paper.text
        for (old in text.getSpans(from, to, Any::class.java)) {
            val code = codeOf(text, old) ?: continue
            if (!match(code)) continue
            val start = text.getSpanStart(old)
            val end = text.getSpanEnd(old)
            if (end <= from || start >= to) continue
            text.removeSpan(old)
            if (start < from) mark(start, from, code)
            if (end > to) mark(to, end, code)
        }
    }

    private fun resize(scale: Float) {
        val (from, to) = selected()
        if (from >= to) return toast("Ketik teksnya dulu, lalu pilih ukuran.")
        strip(from, to) { it.toFloatOrNull() != null }
        if (scale != 1f) mark(from, to, scale.toString())
        styled()
    }

    private fun pickStyle() {
        val names = arrayOf("Tebal", "Miring", "Garis bawah", "Coret")
        val codes = arrayOf("b", "i", "u", "s")
        AlertDialog.Builder(this)
            .setTitle("Gaya huruf (pilih lagi untuk mencabut)")
            .setItems(names) { _, i -> toggleStyle(codes[i]) }
            .show()
    }

    private fun toggleStyle(code: String) {
        val (from, to) = selected()
        if (from >= to) return toast("Ketik teksnya dulu, lalu pilih gaya.")
        val text = paper.text
        val has = text.getSpans(from, to, Any::class.java).any {
            codeOf(text, it) == code && text.getSpanStart(it) <= from && text.getSpanEnd(it) >= to
        }
        strip(from, to) { it == code }
        if (!has) mark(from, to, code)
        styled()
    }

    private fun styled() {
        changed = true
        redraw = true
        ui.post(autosave)
        paper.onPages()
    }

    private fun mark(from: Int, to: Int, code: String) =
        paper.text.setSpan(spanOf(code), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

    /** Tulisan [gambar:nama] di naskah ditampilkan sebagai gambarnya. */
    private fun decorate(text: Editable, view: EditText) {
        text.getSpans(0, text.length, ImageSpan::class.java).forEach { text.removeSpan(it) }
        val width = view.width - view.paddingLeft - view.paddingRight
        if (width <= 0) return
        for (found in Regex("\\[gambar:(\\w+)]").findAll(text)) {
            val name = found.groupValues[1]
            val bitmap = pictures.getOrPut(name) { decode(File(File(filesDir, "gambar"), name)) } ?: continue
            // Dibuat muat di dalam satu halaman, bentuknya tetap.
            val scale = minOf(width.toFloat() / bitmap.width, view.width * 480f / 420f / bitmap.height)
            val image = BitmapDrawable(resources, bitmap)
            image.setBounds(0, 0, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt())
            text.setSpan(ImageSpan(image), found.range.first, found.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun decode(f: File): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, options)
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1600) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(f.path, options)
    }

    private fun twoPages(on: Boolean) {
        spread.visibility = if (on) View.VISIBLE else View.GONE
        desk.visibility = if (on) View.INVISIBLE else View.VISIBLE
        leaf = (paper.page - 1) / 2 * 2
        if (on) {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .hideSoftInputFromWindow(paper.windowToken, 0)
            spread.post { render() }
        }
    }

    /** Tiap halaman buku adalah potongan dari naskah di kertas utama. */
    private fun render() {
        val lines = paper.layout ?: return
        val breaks = paper.breaks()
        leaf = leaf.coerceIn(0, (paper.pages - 1) / 2 * 2)
        val pages = listOf(left, right)
        var moved = false
        filling = true
        pages.forEachIndexed { i, view ->
            val first = breaks.getOrElse(leaf + i) { lines.lineCount }
            val last = breaks.getOrElse(leaf + i + 1) { lines.lineCount } - 1
            val exists = first <= last
            starts[i] = if (exists) lines.getLineStart(first) else paper.length()
            ends[i] = if (exists) lines.getLineEnd(last) else paper.length()
            val unit = view.width / 420f
            val margin = (48 * unit).toInt()
            view.setPadding(margin, margin, margin, margin)
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, 11 * unit)
            view.minHeight = (595 * unit).toInt()
            view.typeface = paper.typeface
            view.background = paper.background.constantState?.newDrawable()
            // Halaman yang belum ada isinya belum bisa ditulisi.
            view.isEnabled = i == 0 || exists
            val part = clean(paper.text, starts[i], ends[i])
            if (redraw || view.text.toString() != part.toString()) {
                view.setText(part)
                moved = true
            }
            decorate(view.text, view)
        }
        // Kursor ikut pindah bila tulisan mengalir ke halaman sebelah.
        val cursor = paper.selectionStart.coerceAtLeast(0)
        val index = paper.pageOf(cursor) - leaf
        val focused = pages.firstOrNull { it.hasFocus() }
        val target = pages.getOrNull(index)
        if (focused != null && target != null && (moved || focused != target)) {
            target.requestFocus()
            target.setSelection((cursor - starts[index]).coerceIn(0, target.length()))
        }
        filling = false
        redraw = false
    }

    /**
     * Salinan berisi huruf dan ukurannya saja. Penanda bawaan Android (kursor, pemantau ketikan)
     * tidak boleh ikut tersalin: itu yang membuat aplikasi macet di mode Buku.
     */
    private fun clean(source: Spanned, from: Int, to: Int): SpannableStringBuilder {
        val out = SpannableStringBuilder(source.substring(from, to))
        for (span in source.getSpans(from, to, Any::class.java)) {
            val code = codeOf(source, span) ?: continue
            val start = (source.getSpanStart(span) - from).coerceAtLeast(0)
            val end = minOf(source.getSpanEnd(span) - from, out.length)
            if (start < end) out.setSpan(spanOf(code), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }

    /** Ketikan di halaman buku dimasukkan kembali ke naskah. */
    private fun typed(i: Int, view: EditText) {
        if (filling) return
        val part = clean(view.text, 0, view.length())
        val delta = part.length - (ends[i] - starts[i])
        val cursor = starts[i] + view.selectionStart.coerceAtLeast(0)
        // Dikunci selama menyalin, supaya ketikan tidak dikirim balik berulang-ulang.
        filling = true
        paper.text.replace(starts[i], ends[i], part)
        decorate(paper.text, paper)
        ends[i] += delta
        if (i == 0) {
            starts[1] += delta
            ends[1] += delta
        }
        paper.setSelection(cursor.coerceIn(0, paper.length()))
        leaf = (paper.page - 1) / 2 * 2
        filling = false
    }

    private fun font(name: String) {
        paper.typeface = typefaceOf(name)
        prefs.edit().putString("$key.huruf", name).apply()
        paper.post { paper.fit() }
    }

    /** Huruf dari HP (alamat file), huruf bawaan aplikasi, atau huruf bawaan Android. */
    private fun typefaceOf(name: String): Typeface = runCatching {
        when {
            name.startsWith("/") -> Typeface.createFromFile(name)
            name in listOf("poppins", "anton", "bebas", "bangers", "luckiest", "archivo") ->
                Typeface.createFromAsset(assets, "fonts/$name.ttf")
            else -> Typeface.create(name, Typeface.NORMAL)
        }
    }.getOrDefault(Typeface.SERIF)

    /** Daftar huruf: tiap baris ditulis dengan hurufnya sendiri sebagai contoh. */
    private fun pickFont() {
        val own = File(filesDir, "huruf").listFiles().orEmpty().map { it.nameWithoutExtension to it.path }
        val all = FONTS + own
        val list = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, all.map { it.first }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    text = "${all[position].first}\nPada suatu hari, 1234"
                    typeface = typefaceOf(all[position].second)
                }
        }
        AlertDialog.Builder(this)
            .setTitle("Pilih huruf buku")
            .setAdapter(list) { _, i -> font(all[i].second) }
            .setPositiveButton("+ Tambah dari HP") { _, _ -> pick(5, "*/*") }
            .show()
    }

    private fun addFont(uri: android.net.Uri) {
        val column = android.provider.OpenableColumns.DISPLAY_NAME
        val name = contentResolver.query(uri, arrayOf(column), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty().replace('/', '_')
        if (!name.endsWith(".ttf", true) && !name.endsWith(".otf", true)) return toast("Pilih file huruf .ttf atau .otf.")
        val target = File(File(filesDir, "huruf").apply { mkdirs() }, name)
        contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
        runCatching { Typeface.createFromFile(target) }.onFailure {
            target.delete()
            return toast("File huruf rusak.")
        }
        font(target.path)
    }

    private fun nuance(art: Boolean) {
        paper.setBackgroundColor(Color.parseColor(if (art) "#E8D3A7" else "#FBF6E9"))
        prefs.edit().putBoolean("$key.artistik", art).apply()
        paper.onPages()
    }

    private fun toggle(panel: View) {
        panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun pick(code: Int, type: String) = startActivityForResult(
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type), code,
    )

    private fun openNote() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        startActivityForResult(intent, 3)
    }

    private fun saveAs(code: Int, name: String) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name)
        startActivityForResult(intent, code)
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        runCatching {
            if (code == 5) {
                addFont(uri)
            } else if (code == 4) {
                val name = "g${System.currentTimeMillis()}"
                val target = File(File(filesDir, "gambar").apply { mkdirs() }, name)
                contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
                paper.text.insert(paper.selectionStart.coerceAtLeast(0), "\n[gambar:$name]\n")
                decorate(paper.text, paper)
                redraw = true
                paper.onPages()
            } else if (code == 3) {
                val added = contentResolver.openInputStream(uri)!!.use { it.reader().readText() }
                // Ditambahkan di bawah, supaya catatan lama tidak hilang.
                if (note.length() > 0) note.append("\n\n")
                note.append(added)
                rightPanel.visibility = View.VISIBLE
            } else {
                val value = (if (code == 1) note else paper).text.toString()
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(value.toByteArray()) }
                toast("Tersimpan.")
            }
        }.onFailure { toast("Gagal. Coba file lain.") }
    }

    private fun watch(view: EditText, action: () -> Unit) =
        view.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                action()
                ui.removeCallbacks(autosave)
                ui.postDelayed(autosave, 800)
            }
        })

    private fun row(vararg views: View) = LinearLayout(this).apply { views.forEach { addView(it) } }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        setTextColor(Color.parseColor(TINTA))
        val pad = Ui.dp(context, 8)
        setPadding(pad, pad, pad, pad)
    }

    private fun button(name: String, action: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        text = name
        isAllCaps = false
        minWidth = 0
        minimumWidth = Ui.dp(context, 56)
        setTextColor(Color.parseColor(TINTA))
        setOnClickListener { action() }
    }

    private fun page(i: Int): EditText {
        val view = EditText(this)
        view.setTextColor(Color.parseColor(TINTA))
        view.gravity = Gravity.TOP
        view.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        watch(view) { typed(i, view) }
        return view
    }

    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

    override fun onPause() {
        ui.removeCallbacks(autosave)
        save()
        super.onPause()
    }

    private fun save() {
        if (changed) {
            val text = paper.text
            val sizes = text.getSpans(0, text.length, Any::class.java).mapNotNull { span ->
                codeOf(text, span)?.let { "${text.getSpanStart(span)},${text.getSpanEnd(span)},$it" }
            }.joinToString(";")
            prefs.edit().putString("$key.ukuran", sizes).apply()
        }
        changed = store(file, paper, changed)
        noteChanged = store(noteFile, note, noteChanged)
    }

    /** Mengembalikan true bila masih ada perubahan yang belum tersimpan. */
    private fun store(target: File?, view: EditText, dirty: Boolean): Boolean {
        if (target == null || !dirty) return dirty
        val value = view.text.toString()
        // File baru yang masih kosong tidak dibuat.
        if (value.isEmpty() && !target.exists()) return false
        if (Manuscripts.write(target, value)) return false
        toast("Gagal menyimpan.")
        return true
    }

    companion object {
        const val EXTRA_NAME = "naskah"
    }
}
