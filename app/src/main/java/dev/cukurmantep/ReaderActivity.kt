package dev.cukurmantep

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Pembaca PDF dan EPUB bernuansa coklat, dengan notepad di sisi kanan. */
class ReaderActivity : Activity() {
    private lateinit var area: FrameLayout
    private lateinit var note: EditText
    private lateinit var panel: LinearLayout
    private var name: String? = null
    private var pdf: PdfRenderer? = null
    private var zip: ZipFile? = null
    private var web: WebView? = null
    private var chapters = listOf<String>()
    private var chapter = 0
    private val book get() = File(filesDir, "bacaan")
    private val prefs by lazy { getSharedPreferences("baca", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        window.statusBarColor = Color.parseColor("#4E342E")
        area = FrameLayout(this)
        note = EditText(this).apply {
            setBackgroundColor(Color.parseColor("#F5ECD7"))
            setTextColor(Color.parseColor("#3E2723"))
            hint = "Catatan bacaan"
            gravity = android.view.Gravity.TOP
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(LinearLayout(context).apply {
                addView(button("Buka") { pick(2, "*/*") })
                addView(button(".txt") { saveAs("catatan.txt") })
                addView(button(".md") { saveAs("catatan.md") })
            })
            addView(note, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val top = LinearLayout(this).apply {
            addView(button("Kembali") { finish() })
            addView(button("Buka buku") { pick(1, "*/*") })
            addView(button("‹ Bab") { go(chapter - 1) })
            addView(button("Bab ›") { go(chapter + 1) })
            addView(button("Catatan") { panel.visibility = if (panel.visibility == View.GONE) View.VISIBLE else View.GONE })
        }
        val work = LinearLayout(this).apply {
            addView(area, LinearLayout.LayoutParams(0, -1, 1f))
            addView(panel, LinearLayout.LayoutParams(Ui.dp(context, 210), -1))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Color.parseColor("#6D4C41"))
            addView(top)
            addView(work, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        val last = savedInstanceState?.getString("nama")
        if (last != null) show(last) else if (savedInstanceState == null) pick(1, "*/*")
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("nama", name)
    }

    private fun button(label: String, action: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        text = label
        isAllCaps = false
        minWidth = 0
        minimumWidth = Ui.dp(context, 56)
        setTextColor(Color.parseColor("#F5ECD7"))
        setOnClickListener { action() }
    }

    private fun pick(code: Int, type: String) = startActivityForResult(
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type), code,
    )

    private fun saveAs(file: String) = startActivityForResult(
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, file), 3,
    )

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        runCatching {
            when (code) {
                1 -> load(uri)
                2 -> contentResolver.openInputStream(uri)!!.use { note.append("\n" + it.reader().readText()) }
                else -> contentResolver.openOutputStream(uri, "wt")!!.use { it.write(note.text.toString().toByteArray()) }
            }
        }.onFailure { toast("File tidak bisa dibuka atau disimpan.") }
    }

    private fun load(uri: Uri) {
        saveNote()
        close()
        name = null
        contentResolver.openInputStream(uri)!!.use { input -> book.outputStream().use { input.copyTo(it) } }
        val title = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "buku"
        show(title)
    }

    private fun noteFile(title: String) =
        File(File(filesDir, "catatan").apply { mkdirs() }, "baca-${title.replace('/', '_')}.txt")

    private fun show(title: String) {
        runCatching {
            val saved = noteFile(title)
            note.setText(if (saved.exists()) saved.readText() else "")
            name = title
            val isPdf = book.inputStream().use { it.read() == '%'.code }
            if (isPdf) showPdf() else showEpub()
        }.onFailure { toast("Buku ini tidak bisa dibaca. Pakai PDF atau EPUB tanpa kunci.") }
    }

    private fun showPdf() {
        val reader = PdfRenderer(ParcelFileDescriptor.open(book, ParcelFileDescriptor.MODE_READ_ONLY))
        pdf = reader
        area.addView(ListView(this).apply {
            dividerHeight = Ui.dp(context, 8)
            adapter = object : BaseAdapter() {
                override fun getCount() = reader.pageCount
                override fun getItem(position: Int) = position
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, old: View?, parent: ViewGroup): View {
                    val image = old as? ImageView ?: ImageView(parent.context).apply { adjustViewBounds = true }
                    reader.openPage(position).use { page ->
                        val width = parent.width.coerceIn(1, 1600)
                        val bitmap = Bitmap.createBitmap(width, maxOf(1, width * page.height / page.width), Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.parseColor("#FBF1DC"))
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        image.setImageBitmap(bitmap)
                    }
                    return image
                }
            }
        })
    }

    private fun showEpub() {
        val file = ZipFile(book)
        zip = file
        fun xml(path: String) = file.getInputStream(file.getEntry(path)).use {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it)
        }
        fun tags(path: String, tag: String) = xml(path).getElementsByTagName(tag).let { list ->
            (0 until list.length).map { list.item(it) as Element }
        }
        val opf = tags("META-INF/container.xml", "rootfile").first().getAttribute("full-path")
        val folder = if ('/' in opf) Uri.encode(opf.substringBeforeLast('/'), "/") + "/" else ""
        val items = tags(opf, "item").associate { it.getAttribute("id") to it.getAttribute("href") }
        chapters = tags(opf, "itemref").mapNotNull { items[it.getAttribute("idref")] }.map { "https://buku/$folder$it" }
        val view = WebView(this)
        view.settings.builtInZoomControls = true
        view.settings.displayZoomControls = false
        view.webViewClient = object : WebViewClient() {
            // Semua diambil dari dalam file EPUB, tidak ada yang dari internet.
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse {
                val path = request.url.path.orEmpty().removePrefix("/")
                var bytes = runCatching {
                    file.getInputStream(file.getEntry(path)).use { it.readBytes() }
                }.getOrDefault(ByteArray(0))
                val type = when (path.substringAfterLast('.').lowercase()) {
                    "xhtml", "xht" -> "application/xhtml+xml"
                    "html", "htm" -> "text/html"
                    "css" -> "text/css"
                    "svg" -> "image/svg+xml"
                    "png" -> "image/png"
                    else -> "image/jpeg"
                }
                if ("htm" in type) {
                    val style = "<style>body{background:#F5ECD7!important;color:#3E2723!important;" +
                        "padding:16px;line-height:1.6}img{max-width:100%}</style></head>"
                    bytes = String(bytes).replace("</head>", style).toByteArray()
                }
                return WebResourceResponse(type, "UTF-8", bytes.inputStream())
            }
        }
        web = view
        area.addView(view)
        chapter = -1
        go(prefs.getInt("$name.bab", 0).coerceIn(0, maxOf(0, chapters.size - 1)))
    }

    private fun go(next: Int) {
        val view = web ?: return
        if (next !in chapters.indices) return
        chapter = next
        prefs.edit().putInt("$name.bab", next).apply()
        view.loadUrl(chapters[next])
    }

    private fun saveNote() {
        val title = name ?: return
        val file = noteFile(title)
        if (note.length() == 0 && !file.exists()) return
        if (!Manuscripts.write(file, note.text.toString())) toast("Catatan gagal disimpan.")
    }

    private fun close() {
        area.removeAllViews()
        web?.destroy()
        web = null
        pdf?.close()
        pdf = null
        zip?.close()
        zip = null
        chapters = emptyList()
    }

    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

    override fun onPause() {
        saveNote()
        super.onPause()
    }

    override fun onDestroy() {
        close()
        super.onDestroy()
    }
}
