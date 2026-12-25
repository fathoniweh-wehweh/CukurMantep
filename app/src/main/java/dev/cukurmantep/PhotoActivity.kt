package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

/** Editor foto sederhana: potong, spidol, cahaya. File asli tidak pernah ditimpa. */
class PhotoActivity : Activity() {

    private lateinit var canvas: PhotoCanvas
    private lateinit var root: LinearLayout
    private lateinit var panel: ScrollView
    private lateinit var pickButton: Button
    private lateinit var undoButton: Button
    private lateinit var saveButton: Button
    private lateinit var applyButton: Button
    private val toolButtons = HashMap<PhotoCanvas.Tool, Button>()
    private val toolBoxes = HashMap<PhotoCanvas.Tool, LinearLayout>()

    private var unsaved = false
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Edit foto"
        canvas = PhotoCanvas(this).apply {
            setBackgroundColor(Color.parseColor("#101820"))
            onChange = {
                if (canUndo) unsaved = true
                refresh()
            }
        }

        pickButton = button("Pilih gambar") { confirmDiscard { pick() } }
        undoButton = button("Urungkan") { canvas.undo() }
        saveButton = button("Simpan") { save() }

        toolBoxes[PhotoCanvas.Tool.CROP] = column(
            choices(
                listOf("Bebas" to null, "1:1" to 1f, "4:5" to 0.8f, "9:16" to 9f / 16, "16:9" to 16f / 9),
            ) { canvas.setRatio(it) },
            button("Terapkan potongan") { canvas.applyCrop() }.also { applyButton = it },
        )
        toolBoxes[PhotoCanvas.Tool.MARKER] = column(
            swatches(listOf("#E53935", "#FDD835", "#43A047", "#1E88E5", "#000000", "#FFFFFF")) {
                canvas.markerColor = it
            },
            slider("Tebal", 1, 10, 3) { canvas.markerSize = it / 2f },
        )
        toolBoxes[PhotoCanvas.Tool.LIGHT] = column(
            TextView(this).apply { text = "Ketuk atau geser di foto untuk menaruh cahaya." },
            swatches(listOf("#FFFFFF", "#FFD180", "#80D8FF", "#FF80AB", "#B388FF")) { canvas.lightColor = it },
            slider("Ukuran", 5, 80, canvas.lightSize) { canvas.lightSize = it },
            slider("Kekuatan", 10, 100, canvas.lightStrength) { canvas.lightStrength = it },
        )

        val tools = row(
            listOf(
                PhotoCanvas.Tool.CROP to "Potong",
                PhotoCanvas.Tool.MARKER to "Spidol",
                PhotoCanvas.Tool.LIGHT to "Cahaya",
            ).map { (tool, label) -> button(label) { select(tool) }.also { toolButtons[tool] = it } },
        )
        val pad = Ui.dp(this, 10)
        panel = ScrollView(this).apply {
            addView(
                column(row(listOf(pickButton, undoButton, saveButton)), tools, *toolBoxes.values.toTypedArray())
                    .apply { setPadding(pad, pad, pad, pad) },
            )
        }
        root = LinearLayout(this).apply {
            fitsSystemWindows = true
            addView(canvas)
            addView(panel)
        }
        setContentView(root)
        arrange(resources.configuration)
        select(PhotoCanvas.Tool.CROP)
    }

    /** HP tegak: alat di bawah gambar. Mendatar: alat di samping. */
    private fun arrange(config: Configuration) {
        val wide = config.screenWidthDp > config.screenHeightDp
        root.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        canvas.layoutParams = if (wide) LinearLayout.LayoutParams(0, -1, 3f) else LinearLayout.LayoutParams(-1, 0, 3f)
        panel.layoutParams = if (wide) LinearLayout.LayoutParams(0, -1, 2f) else LinearLayout.LayoutParams(-1, 0, 2f)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        arrange(newConfig)
    }

    private fun select(tool: PhotoCanvas.Tool) {
        canvas.tool = tool
        toolBoxes.forEach { (key, box) -> box.visibility = if (key == tool) View.VISIBLE else View.GONE }
        refresh()
    }

    private fun refresh() {
        val ready = canvas.hasImage && !busy
        pickButton.isEnabled = !busy
        undoButton.isEnabled = ready && canvas.canUndo
        saveButton.isEnabled = ready
        applyButton.isEnabled = ready && canvas.cropPending
        canvas.isEnabled = !busy
        toolButtons.forEach { (tool, button) ->
            button.isEnabled = ready
            Ui.style(button, main = tool == canvas.tool)
        }
    }

    private fun pick() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_PICK)
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK || resultCode != RESULT_OK) return
        load(data?.data ?: return)
    }

    private fun load(uri: Uri) {
        busy = true
        refresh()
        thread {
            val bitmap = runCatching {
                // ImageDecoder sudah memutar foto sesuai orientasi EXIF.
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > MAX_SIDE) {
                        val factor = MAX_SIDE.toFloat() / longest
                        decoder.setTargetSize(
                            maxOf(1, (info.size.width * factor).toInt()),
                            maxOf(1, (info.size.height * factor).toInt()),
                        )
                    }
                }
            }.getOrNull()
            runOnUiThread {
                busy = false
                if (bitmap == null) {
                    toast("Gambar tidak bisa dibuka.")
                } else {
                    canvas.setImage(bitmap)
                    unsaved = false
                }
                refresh()
            }
        }
    }

    private fun save() {
        val result = runCatching { canvas.render() }.getOrNull() ?: return toast("Gagal menyiapkan gambar.")
        busy = true
        refresh()
        // PNG untuk gambar transparan, JPG untuk foto.
        val png = result.hasAlpha()
        val name = "foto-${System.currentTimeMillis()}.${if (png) "png" else "jpg"}"
        thread {
            val ok = runCatching {
                val temp = File(cacheDir, name)
                val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                temp.outputStream().use { check(result.compress(format, 95, it)) }
                saveToDownloads(this, temp, FOLDER, name, if (png) "image/png" else "image/jpeg")
            }.getOrDefault(false)
            runOnUiThread {
                busy = false
                if (ok) unsaved = false
                refresh()
                toast(if (ok) "Tersimpan di $FOLDER/$name" else "Gagal menyimpan gambar.")
            }
        }
    }

    private fun confirmDiscard(then: () -> Unit) {
        if (!unsaved && !canvas.cropPending) return then()
        AlertDialog.Builder(this)
            .setMessage("Editan belum disimpan. Buang?")
            .setPositiveButton("Buang") { _, _ -> then() }
            .setNegativeButton("Batal", null)
            .show()
    }

    @Deprecated("Dipakai agar tetap ringan tanpa AndroidX")
    override fun onBackPressed() = confirmDiscard { finish() }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        Ui.style(this, main = false)
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        for (v in views) addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(context, 8) })
    }

    private fun row(buttons: List<Button>) = LinearLayout(this).apply {
        for (b in buttons) {
            b.minWidth = 0
            b.minimumWidth = 0
            addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(Ui.dp(context, 2), 0, Ui.dp(context, 2), 0) })
        }
    }

    private fun <T> choices(items: List<Pair<String, T>>, pick: (T) -> Unit): View {
        val box = LinearLayout(this)
        for ((label, value) in items) {
            box.addView(button(label) { if (canvas.hasImage && !busy) pick(value) })
        }
        return HorizontalScrollView(this).apply { addView(box) }
    }

    /** Deretan bulatan warna; yang terpilih bergaris tebal. */
    private fun swatches(colors: List<String>, pick: (Int) -> Unit): View {
        val box = LinearLayout(this)
        val views = ArrayList<View>()
        fun paint(selected: Int) = views.forEachIndexed { i, view ->
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(colors[i]))
                setStroke(
                    Ui.dp(this@PhotoActivity, if (i == selected) 4 else 1),
                    Color.parseColor(if (i == selected) "#00695C" else "#9AA5A3"),
                )
            }
        }
        colors.forEachIndexed { i, hex ->
            val view = View(this).apply {
                contentDescription = "Warna ${i + 1}"
                setOnClickListener {
                    pick(Color.parseColor(hex))
                    paint(i)
                }
            }
            views.add(view)
            val size = Ui.dp(this, 40)
            box.addView(view, LinearLayout.LayoutParams(size, size).apply { rightMargin = Ui.dp(this@PhotoActivity, 8) })
        }
        paint(0)
        return HorizontalScrollView(this).apply { addView(box) }
    }

    private fun slider(name: String, min: Int, max: Int, start: Int, change: (Int) -> Unit): View {
        val label = TextView(this).apply { text = "$name: $start" }
        val bar = SeekBar(this)
        bar.min = min
        bar.max = max
        bar.progress = start
        change(start)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                label.text = "$name: $value"
                change(value)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        return column(label, bar)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val REQUEST_PICK = 2001
        /** Batas sisi panjang supaya aman di HP RAM 4 GB. */
        const val MAX_SIDE = 2560
        const val FOLDER = "Download/CukurMantep/Foto"
    }
}
