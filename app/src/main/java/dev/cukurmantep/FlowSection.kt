package dev.cukurmantep

import android.app.Activity
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import dev.cukurmantep.plan.ClipFlow

/** Pengaturan "Alur klip" di Tata letak beserta treknya. */
class FlowSection(
    private val activity: Activity,
    private val preview: VideoPreview,
    private val pickImage: () -> Unit,
) {
    val timeline = FlowTimelineView(activity)
    /** Trek dan tombol perbesar, ditaruh di bawah pratinjau. */
    val track: LinearLayout
    val settings = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private var flow = if (ClipFlowStore.saved(activity)) ClipFlowStore.load(activity)
    // Proyek yang tata letaknya sudah dikunci sebelum ada fitur ini tidak diubah diam-diam.
    else if (StepLock.locked(activity, Nav.LAYOUT)) ClipFlow.NONE else ClipFlow()

    init {
        timeline.onSelect = { show(it) }
        timeline.onChange = {
            apply(it)
            show(timeline.selected)
        }
        val zoom = button("Perbesar 5 detik pertama") {}
        zoom.setOnClickListener {
            timeline.zoomed = !timeline.zoomed
            zoom.text = if (timeline.zoomed) "Tampilkan seluruh klip" else "Perbesar 5 detik pertama"
        }
        track = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(timeline, LinearLayout.LayoutParams(-1, -2))
            addView(zoom, LinearLayout.LayoutParams(-1, -2))
        }
        build()
    }

    /** Dipanggil saat tata letak dikunci, supaya pilihan bawaan yang terlihat ikut tersimpan. */
    fun keep() = ClipFlowStore.save(activity, flow)

    fun imagePicked() {
        keep()
        build()
        show(ClipFlow.THUMB)
    }

    /** Pilih satu bagian alur dari luar: tandai di garis waktu dan tampilkan di pratinjau. */
    fun open(kind: Int) {
        timeline.selected = kind
        timeline.invalidate()
        show(kind)
    }

    private fun apply(next: ClipFlow) {
        flow = next
        keep()
        build()
    }

    /** Tampilkan bagian [kind] di pratinjau. */
    private fun show(kind: Int) {
        timeline.selected = kind
        val image = ClipFlowStore.images(activity).firstOrNull()
        val words = when (kind) {
            ClipFlow.HOOK -> if (flow.hook == ClipFlow.HOOK_TEXT) flow.hookText.ifBlank { "Judul klip" } else ""
            ClipFlow.CLOSING -> if (flow.closing) flow.closingText else ""
            else -> ""
        }
        preview.cover = when {
            kind == ClipFlow.THUMB && image != null -> { canvas, w, h ->
                ClipFlowStore.cover(activity, image, w, h)?.let { canvas.drawBitmap(it, 0f, 0f, null) }
            }
            words.isNotBlank() -> { canvas, w, h ->
                val text = ClipFlowStore.text(activity, words, w, h)
                canvas.drawBitmap(text, (w - text.width) / 2f, ClipFlowStore.textTop(kind, h, text.height).toFloat(), null)
            }
            else -> null
        }
    }

    private fun build() {
        val images = ClipFlowStore.images(activity)
        timeline.hasImage = images.isNotEmpty()
        timeline.flow = flow
        settings.removeAllViews()

        settings.addView(label("Gambar awal (thumbnail)", bold = true))
        images.forEachIndexed { i, name ->
            settings.addView(row(
                label(if (i == 0) "Gambar ${i + 1} (bawaan)" else "Gambar ${i + 1}"),
                button("Lihat") {
                    preview.cover = { canvas, w, h ->
                        ClipFlowStore.cover(activity, name, w, h)?.let { canvas.drawBitmap(it, 0f, 0f, null) }
                    }
                },
                button("Buang") {
                    ClipFlowStore.removeImage(activity, name)
                    preview.cover = null
                    build()
                },
            ))
        }
        settings.addView(button("+ Tambah gambar awal") { pickImage() })
        if (images.isNotEmpty()) {
            settings.addView(stepper("Lama", flow.thumbMs, 100, ClipFlow.MIN_THUMB, ClipFlow.MAX_THUMB) {
                apply(flow.copy(thumbMs = it))
            })
            settings.addView(row(
                chip("Menimpa awal video", !flow.thumbInsert) { apply(flow.copy(thumbInsert = false)) },
                chip("Menambah durasi", flow.thumbInsert) { apply(flow.copy(thumbInsert = true)) },
            ))
            settings.addView(label(
                if (flow.thumbInsert) "Gambar tampil dulu tanpa suara, lalu video mulai."
                else "Durasi tetap; suara sudah jalan saat gambar tampil.",
            ))
        }

        settings.addView(label("Opening hook", bold = true))
        settings.addView(row(
            *listOf("Mati", "Teks", "Cuplikan").mapIndexed { i, name ->
                chip(name, flow.hook == i) {
                    apply(flow.copy(hook = i))
                    show(ClipFlow.HOOK)
                }
            }.toTypedArray(),
        ))
        if (flow.hook != ClipFlow.HOOK_OFF) {
            settings.addView(stepper("Lama", flow.hookMs, 500, ClipFlow.MIN_PART, ClipFlow.MAX_PART) {
                apply(flow.copy(hookMs = it))
            })
        }
        if (flow.hook == ClipFlow.HOOK_TEXT) {
            settings.addView(field(flow.hookText, "Kosong = judul tiap klip") {
                flow = flow.copy(hookText = it)
                keep()
                show(ClipFlow.HOOK)
            })
        }
        if (flow.hook == ClipFlow.HOOK_TEASER) {
            settings.addView(label("Potongan klip ditaruh di depan. Momennya dipilih per klip di 5 Render."))
        }

        settings.addView(label("Penutup (dihitung dari akhir klip)", bold = true))
        settings.addView(row(
            chip("Mati", !flow.closing) { apply(flow.copy(closing = false)) },
            chip("Aktif", flow.closing) {
                apply(flow.copy(closing = true))
                show(ClipFlow.CLOSING)
            },
        ))
        if (flow.closing) {
            settings.addView(stepper("Lama", flow.closingMs, 500, ClipFlow.MIN_PART, ClipFlow.MAX_PART) {
                apply(flow.copy(closingMs = it))
            })
            settings.addView(field(flow.closingText, "Tulisan penutup (kosong = tanpa tulisan)") {
                flow = flow.copy(closingText = it)
                keep()
                show(ClipFlow.CLOSING)
            })
        }
    }

    private fun stepper(name: String, value: Long, step: Long, min: Long, max: Long, done: (Long) -> Unit) = row(
        label("$name: ${String.format(java.util.Locale("id"), "%.2f", value / 1000f)} dtk"),
        button("-") { done((value - step).coerceIn(min, max)) },
        button("+") { done((value + step).coerceIn(min, max)) },
    )

    private fun field(value: String, hintText: String, changed: (String) -> Unit) = EditText(activity).apply {
        setText(value)
        hint = hintText
        isSingleLine = true
        filters = arrayOf(android.text.InputFilter.LengthFilter(80))
        addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = changed(s?.toString().orEmpty())
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
    }

    private fun label(value: String, bold: Boolean = false) = TextView(activity).apply {
        text = value
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, Ui.dp(activity, 6), 0, 0)
    }

    private fun button(name: String, action: () -> Unit) = Button(activity).apply {
        text = name
        setOnClickListener { action() }
        Ui.style(this, main = false)
        textSize = 13f
        minWidth = 0
        minimumWidth = 0
    }

    private fun chip(name: String, on: Boolean, action: () -> Unit) = button(name, action).also {
        Ui.style(it, main = on)
        it.textSize = 13f
    }

    private fun row(vararg views: View) = LinearLayout(activity).apply {
        gravity = android.view.Gravity.CENTER_VERTICAL
        for (v in views) {
            val fixed = v is TextView && v !is Button && v !is EditText
            addView(v, LinearLayout.LayoutParams(0, -2, if (fixed) 1.4f else 1f))
        }
    }
}
