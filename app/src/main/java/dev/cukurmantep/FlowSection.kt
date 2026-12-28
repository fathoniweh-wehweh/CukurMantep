package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.ClipFlow
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.FlowPlan

/** Pengaturan "Alur klip" di Tata letak beserta treknya. */
class FlowSection(
    private val activity: Activity,
    private val preview: VideoPreview,
    /** Lama klip pertama; null = belum ada klip, contohnya mengikuti target. */
    private val clipLength: Long?,
    private val pickImage: () -> Unit,
    private val closeReview: () -> Unit,
) {
    val timeline = FlowTimelineView(activity)
    val settings = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private var flow = stored()

    /** Mode review: penanda alur tampil di trek. */
    var review = false
        set(value) {
            field = value
            build()
        }

    private fun stored() = if (ClipFlowStore.saved(activity)) ClipFlowStore.load(activity)
    // Proyek yang tata letaknya sudah dikunci sebelum ada fitur ini tidak diubah diam-diam.
    else if (StepLock.locked(activity, Nav.LAYOUT)) ClipFlow.NONE else ClipFlow()

    private fun length() = clipLength ?: ClipFlowStore.target(activity).takeIf { it >= 1000 } ?: 30_000L

    init {
        timeline.onSelect = { show(it) }
        timeline.onChange = {
            apply(it)
            show(timeline.selected)
        }
        timeline.onMarks = { saveMarks(it) }
        timeline.onToggle = { toggle(it) }
        build()
    }

    private var lastHook = ClipFlow.HOOK_TEXT

    /** Titik hijau di trek: hook dan penutup nyala-mati; gambar awal dipilih kalau belum ada. */
    private fun toggle(kind: Int) {
        when (kind) {
            ClipFlow.THUMB -> if (ClipFlowStore.images(activity).isEmpty()) pickImage() else show(kind)
            ClipFlow.HOOK -> if (flow.hook == ClipFlow.HOOK_OFF) apply(flow.copy(hook = lastHook)) else {
                lastHook = flow.hook
                preview.cover = null
                apply(flow.copy(hook = ClipFlow.HOOK_OFF))
            }
            ClipFlow.CLOSING -> {
                preview.cover = null
                apply(flow.copy(closing = !flow.closing))
            }
        }
    }

    /** Waktu di dalam isi klip dipindah ke waktu hasil render (sesudah gambar sisipan dan cuplikan). */
    private fun offset() = flow.insertMs(ClipFlowStore.images(activity).isNotEmpty()) + flow.teaserMs(length())

    fun sampleLength() = length()

    /** Gerakkan garis putar; [inside] waktu di dalam klip. Mengembalikan tulisan waktunya. */
    fun showPosition(inside: Long): String {
        val total = offset() + length()
        val at = if (inside in 0..length()) inside + offset() else -1L
        timeline.playhead = at
        return CutList.time(maxOf(0L, at)) + " / " + CutList.time(total)
    }

    fun insideAt(result: Long) = (result - offset()).coerceIn(0L, length())

    /** Baca ulang sesudah urungkan atau ulangi. */
    fun reload() {
        flow = stored()
        timeline.selectedMark = -1
        build()
    }

    /** Buang penanda atau bagian yang dipilih di trek; false = tidak ada yang dipilih. */
    fun discard(): Boolean {
        val at = timeline.selectedMark
        if (timeline.marks != null && at >= 0) {
            timeline.selectedMark = -1
            saveMarks(ClipFlowStore.marks(activity).filterIndexed { i, _ -> i != at })
            return true
        }
        val image = ClipFlowStore.images(activity).firstOrNull()
        when (timeline.selected) {
            ClipFlow.THUMB -> {
                if (image == null) return false
                ClipFlowStore.removeImage(activity, image)
                keep()
                build()
            }
            ClipFlow.HOOK -> if (flow.hook == ClipFlow.HOOK_OFF) return false else apply(flow.copy(hook = ClipFlow.HOOK_OFF))
            ClipFlow.CLOSING -> if (!flow.closing) return false else apply(flow.copy(closing = false))
            else -> return false
        }
        preview.cover = null
        timeline.selected = ClipFlow.VIDEO
        return true
    }

    private fun saveMarks(marks: List<FlowPlan.Mark>) {
        ClipFlowStore.saveMarks(activity, marks)
        build()
    }

    /** Dipanggil saat tata letak dikunci, supaya pilihan bawaan yang terlihat ikut tersimpan. */
    fun keep() = ClipFlowStore.save(activity, flow)

    fun imagePicked() {
        keep()
        build()
        show(ClipFlow.THUMB)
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
        timeline.length = length()
        timeline.target = ClipFlowStore.target(activity)
        timeline.marks = if (review) ClipFlowStore.marks(activity) else null
        settings.removeAllViews()
        buildGuide()
        settings.addView(label("Isi klip (ikut dirender)", bold = true))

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
            settings.addView(label("Potongan klip ditaruh di depan. Momennya dipilih per klip di Render clip."))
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

    /** Sama dengan "Alur video" di editor: target lama dan bagian-bagiannya, hanya panduan. */
    private fun buildGuide() {
        settings.addView(label("Alur klip (panduan, tidak ikut dirender)", bold = true))
        settings.addView(label("Target klip dalam:"))
        val unit = ClipFlowStore.unit(activity)
        settings.addView(row(
            *listOf("Detik", "Menit", "Jam").mapIndexed { i, name ->
                chip(name, i == unit) {
                    ClipFlowStore.saveUnit(activity, i)
                    build()
                }
            }.toTypedArray(),
        ))
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val target = ClipFlowStore.target(activity)
        val readTarget = timeFields(box, target)
        settings.addView(box)
        settings.addView(button("Simpan target") {
            val next = readTarget()
            if (next <= 0) return@button toast("Isi target klipnya dulu.")
            ClipFlowStore.saveTarget(activity, next)
            build()
        })

        val marks = ClipFlowStore.marks(activity)
        val now = flow.total(length(), ClipFlowStore.images(activity).isNotEmpty())
        settings.addView(label("Klip contoh ${CutList.time(now)}" +
            if (target > 0) ", target ${CutList.time(target)}." else "."))
        settings.addView(label("Bagian alur (ketuk untuk ubah atau hapus):"))
        marks.forEachIndexed { i, m ->
            val over = if (target > 0 && m.end > target) " (lewat target)" else ""
            settings.addView(button("${m.name}\n${CutList.time(m.start)} - ${CutList.time(m.end)}$over") { markDialog(i) })
        }
        settings.addView(button("+ Bagian baru") { markDialog(-1) })
        if (marks.isEmpty()) settings.addView(button("Isi contoh alur") {
            // Tanpa target, contohnya 30 detik.
            val total = readTarget().takeIf { it > 0 } ?: 30_000L
            if (total < 10_000) return@button toast("Isi target minimal 10 detik.")
            ClipFlowStore.saveTarget(activity, total)
            val part = minOf(3000, total / 10)
            review = true
            saveMarks(FlowPlan.make(total, part, 0, part).map {
                when (it.name) {
                    "Opening" -> it.copy(name = "Hook")
                    "Isi video" -> it.copy(name = "Isi klip")
                    else -> it
                }
            })
        }) else settings.addView(button("Kosongkan alur") {
            AlertDialog.Builder(activity)
                .setMessage("Hapus semua bagian alur?")
                .setPositiveButton("Hapus") { _, _ -> saveMarks(emptyList()) }
                .setNegativeButton("Batal", null)
                .show()
        })
        settings.addView(label("Posisi bisa juga digeser lewat kepala penanda di trek."))
        settings.addView(button("Matikan mode review") { closeReview() })
    }

    /**
     * Isian waktu sesuai satuan: detik; menit + detik; atau jam + menit + detik.
     * Kolom paling besar menampung kelebihannya. Mengembalikan pembaca nilainya (milidetik).
     */
    private fun timeFields(parent: LinearLayout, ms: Long): () -> Long {
        val unit = ClipFlowStore.unit(activity)
        val line = LinearLayout(activity)
        var rest = ms / 1000
        val fields = listOf("Jam" to 3600L, "Menit" to 60L, "Detik" to 1L).takeLast(unit + 1).map { (name, size) ->
            val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            column.addView(label(name))
            val input = EditText(activity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                isSingleLine = true
                filters = arrayOf(android.text.InputFilter.LengthFilter(5))
                setText((rest / size).toString())
            }
            rest %= size
            column.addView(input)
            line.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
            input to size
        }
        parent.addView(line, LinearLayout.LayoutParams(-1, -2))
        return { fields.sumOf { (input, size) -> (input.text.toString().toLongOrNull() ?: 0L) * size } * 1000 }
    }

    /** Ubah satu bagian alur; [index] -1 = bagian baru, diisi mulai dari akhir bagian terakhir. */
    private fun markDialog(index: Int) {
        val current = ClipFlowStore.marks(activity).getOrNull(index)
        val at = ClipFlowStore.marks(activity).maxOfOrNull { it.end } ?: 0L
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(activity, 16)
            setPadding(pad, pad, pad, 0)
        }
        val name = EditText(activity).apply {
            hint = "Nama bagian, misal Hook atau Isi klip"
            isSingleLine = true
            setText(current?.name.orEmpty())
        }
        box.addView(name)
        box.addView(label("Dari"))
        val from = timeFields(box, current?.start ?: at)
        box.addView(label("Sampai"))
        val to = timeFields(box, current?.end ?: (at + 3000))
        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (current == null) "Bagian baru" else "Ubah bagian")
            .setView(ScrollView(activity).apply { addView(box) })
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
        if (current != null) dialog.setNeutralButton("Hapus") { _, _ ->
            saveMarks(ClipFlowStore.marks(activity).filterIndexed { i, _ -> i != index })
        }
        val shown = dialog.show()
        // Dipasang sesudah tampil supaya isian yang salah tidak menutup kotaknya.
        shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val start = from()
            val end = to()
            if (end - start < FlowPlan.MIN_MS) return@setOnClickListener toast("\"Sampai\" harus sesudah \"Dari\".")
            val next = FlowPlan.Mark(name.text.toString().trim().ifEmpty { "Bagian" }, start, end)
            val all = ClipFlowStore.marks(activity)
            review = true
            saveMarks(if (index in all.indices) all.mapIndexed { i, m -> if (i == index) next else m } else all + next)
            shown.dismiss()
        }
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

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
