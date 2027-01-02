package dev.cukurmantep

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** Kertas A5 memanjang: ukuran huruf dan tepi mengikuti lebar layar, jadi isi halaman tetap. */
private class Paper(context: Context) : EditText(context) {
    var perPage = 1
        private set
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG)
    var onPages: () -> Unit = {}

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == oldw || w == 0) return
        post {
            // Satuan A5 dalam poin: 420 x 595, tepi 48, huruf 11.
            val unit = width / 420f
            val margin = (48 * unit).toInt()
            setPadding(margin, margin, margin, margin)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 11 * unit)
            perPage = maxOf(1, ((595 - 96) * unit / lineHeight).toInt())
            minLines = perPage
            onPages()
        }
    }

    val pages get() = maxOf(1, (lineCount + perPage - 1) / perPage)

    val page get() = (layout?.getLineForOffset(maxOf(0, selectionStart)) ?: 0) / perPage + 1

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val lines = layout ?: return
        val unit = width / 420f
        mark.color = Color.parseColor("#90A4AE")
        mark.strokeWidth = unit
        mark.textSize = 8 * unit
        mark.textAlign = Paint.Align.RIGHT
        for (n in 1 until pages) {
            val y = totalPaddingTop + lines.getLineTop(n * perPage).toFloat()
            canvas.drawLine(0f, y, width.toFloat(), y, mark)
            canvas.drawText("hal. $n", width - 6 * unit, y - 3 * unit, mark)
        }
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        // Bisa terpanggil sebelum kelas ini selesai dibuat.
        @Suppress("UNNECESSARY_SAFE_CALL")
        onPages?.invoke()
    }
}

class PageActivity : Activity() {
    private lateinit var paper: Paper
    private lateinit var status: TextView
    private var file: File? = null
    private var changed = false
    private val ui = Handler(Looper.getMainLooper())
    private val autosave = Runnable { save() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra(EXTRA_NAME) ?: return finish()
        val target = File(Manuscripts.dir(this), name)
        val text = if (!target.exists()) "" else runCatching { target.readText() }.getOrElse {
            // Gagal dibaca: jangan dibuka, supaya tidak tertimpa naskah kosong.
            Toast.makeText(this, "Naskah tidak bisa dibaca.", Toast.LENGTH_LONG).show()
            return finish()
        }
        title = "Menulis"
        status = TextView(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 6))
            setTextColor(Color.DKGRAY)
        }
        paper = Paper(this).apply {
            setBackgroundColor(Color.WHITE)
            setTextColor(Color.BLACK)
            setHintTextColor(Color.GRAY)
            gravity = Gravity.TOP
            hint = "Baris pertama jadi judul naskah."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(text)
        }
        file = target
        paper.onPages = { status.post { status.text = "Halaman ${paper.page} dari ${paper.pages}" } }
        paper.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                changed = true
                ui.removeCallbacks(autosave)
                ui.postDelayed(autosave, 800)
                paper.onPages()
            }
        })
        val desk = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#CFD8DC"))
            val pad = Ui.dp(context, 8)
            setPadding(pad, pad, pad, pad)
            clipToPadding = false
            addView(paper)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(status, LinearLayout.LayoutParams(-1, -2))
            addView(desk, LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }

    override fun onPause() {
        ui.removeCallbacks(autosave)
        save()
        super.onPause()
    }

    private fun save() {
        val target = file ?: return
        if (!changed) return
        val text = paper.text.toString()
        // Naskah baru yang masih kosong tidak dibuatkan file.
        if (text.isEmpty() && !target.exists()) return
        if (Manuscripts.write(target, text)) changed = false
        else Toast.makeText(this, "Naskah gagal disimpan.", Toast.LENGTH_LONG).show()
    }

    companion object {
        const val EXTRA_NAME = "naskah"
    }
}
