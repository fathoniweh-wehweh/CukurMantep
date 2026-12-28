package dev.cukurmantep

import android.app.ActionBar
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Lima langkah di kepala aplikasi. Setiap langkah bisa diketuk, tanpa tombol kembali atau lanjut. */
object Nav {
    private val LOCKED = Color.parseColor("#C2185B")

    const val HOME = 0
    const val PROJECT = 1
    const val LAYOUT = 2
    const val CUT = 3
    const val TRANSCRIBE = 4
    const val RENDER = 5

    private val NAMES = listOf("Sarat", "Bingkai", "Motong", "Transkrip", "Render clip")
    private val ICONS = listOf(
        R.drawable.ic_step_sarat, R.drawable.ic_step_bingkai, R.drawable.ic_step_motong,
        R.drawable.ic_step_transkrip, R.drawable.ic_step_render,
    )

    /**
     * [subPage]: layar anak (mis. editor subtitle), jadi langkahnya sendiri tetap bisa diketuk.
     * [leave]: kesempatan layar ini memeriksa atau menyimpan isian sebelum pindah.
     */
    fun attach(
        activity: Activity,
        current: Int,
        subPage: Boolean = false,
        leave: (target: Int, go: () -> Unit) -> Unit = { _, go -> go() },
    ) {
        val bar = activity.actionBar ?: return
        val wide = activity.resources.configuration.screenWidthDp >= 600
        val row = LinearLayout(activity)
        // Rumah: kembali ke layar pembuka. Isian layar ini diperiksa dulu lewat [leave].
        row.addView(
            ImageView(activity).apply {
                setImageResource(R.drawable.ic_rumah)
                // Ikon 18 dp, sama dengan ikon tombol fitur.
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(Ui.dp(activity, 9), Ui.dp(activity, 9), Ui.dp(activity, 9), Ui.dp(activity, 9))
                contentDescription = "Beranda"
                setOnClickListener { leave(HOME) { home(activity) } }
            },
            LinearLayout.LayoutParams(Ui.dp(activity, 36), -1),
        )
        // Tiap langkah: ikon dan nama; di layar sempit namanya di bawah ikon.
        val names = ArrayList<TextView>()
        val tabs = NAMES.indices.map { i ->
            val step = i + 1
            val name = TextView(activity).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                textSize = if (wide) 11f else 9f
                setTextColor(Color.WHITE)
                if (step == current) typeface = Typeface.DEFAULT_BOLD
                names.add(this)
            }
            LinearLayout(activity).apply {
                orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val size = Ui.dp(activity, if (wide) 18 else 16)
                addView(ImageView(activity).apply { setImageResource(ICONS[i]) }, LinearLayout.LayoutParams(size, size))
                addView(name, LinearLayout.LayoutParams(-2, -2).apply { if (wide) leftMargin = Ui.dp(activity, 6) })
                setOnClickListener {
                    if (step == current && !subPage) return@setOnClickListener
                    StepLock.confirm(activity, step) { leave(step) { go(activity, step) } }
                }
                row.addView(this, LinearLayout.LayoutParams(0, -1, 1f))
            }
        }

        // Persentase proses terlihat dari halaman mana pun.
        val update = object : Runnable {
            override fun run() {
                tabs.forEachIndexed { i, tab ->
                    val percent = when {
                        i + 1 == TRANSCRIBE && TranscribeState.running -> TranscribeState.percent
                        i + 1 == CUT && ExportState.running && ExportState.cutting >= 0 -> ExportState.percent
                        i + 1 == RENDER && ExportState.running && ExportState.cutting < 0 -> ExportState.percent
                        else -> null
                    }
                    val suffix = when {
                        percent == null -> ""
                        percent < 0 -> " \u2026"
                        else -> " $percent%"
                    }
                    val locked = StepLock.locked(activity, i + 1)
                    val mark = if (locked) " \u2713" else ""
                    val label = "${NAMES[i]}$suffix$mark"
                    mark(activity, tab, i + 1 == current, locked)
                    if (names[i].text.toString() != label) names[i].text = label
                }
                row.postDelayed(this, 1000)
            }
        }
        row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = update.run()
            override fun onViewDetachedFromWindow(v: View) {
                row.removeCallbacks(update)
            }
        })

        bar.setDisplayShowTitleEnabled(false)
        bar.setDisplayShowHomeEnabled(false)
        bar.setDisplayShowCustomEnabled(true)
        bar.setCustomView(row, ActionBar.LayoutParams(-1, -1))
    }

    /** Terkunci = blok warna di belakang tulisan; layar sekarang = garis bawah putih. */
    private fun mark(activity: Activity, tab: View, current: Boolean, locked: Boolean) {
        tab.alpha = if (current || locked) 1f else 0.7f
        val state = "$current$locked"
        if (tab.tag == state) return
        tab.tag = state
        val layers = ArrayList<Drawable>()
        if (locked) layers.add(ColorDrawable(LOCKED))
        if (current) layers.add(ColorDrawable(Color.WHITE))
        tab.background = if (layers.isEmpty()) null else LayerDrawable(layers.toTypedArray()).apply {
            if (current) {
                setLayerGravity(layers.lastIndex, Gravity.BOTTOM)
                setLayerHeight(layers.lastIndex, Ui.dp(activity, 3))
            }
        }
    }

    private fun home(activity: Activity) {
        activity.startActivity(
            Intent(activity, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        activity.finish()
    }

    /** Pindah langkah dari tombol di dalam layar. */
    fun open(activity: Activity, step: Int) = go(activity, step)

    fun duration(activity: Activity, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(activity, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            retriever.release()
        }
    }

    private fun go(activity: Activity, step: Int) {
        val prefs = ProjectFiles.prefs(activity)
        val video = prefs.getString(ProjectFiles.KEY_VIDEO, null)?.let { Uri.parse(it) }
        val ranges = prefs.getString(RenderPlan.KEY_RANGES, "").orEmpty()
        if (step != PROJECT && video == null) return toast(activity, "Pilih video dulu di Sarat.")
        if (step >= TRANSCRIBE && ClipStore.available(activity).isEmpty()) {
            return toast(activity, "Belum ada klip jadi. Render dulu di Motong.")
        }
        // Render membaca tata letak klip demi klip, jadi tidak boleh berubah di tengah jalan.
        if (step == LAYOUT && ExportState.running) {
            return toast(activity, "Bingkai dikunci selama render supaya hasil semua klip sama.")
        }
        val target = when (step) {
            PROJECT -> MainActivity::class.java
            LAYOUT -> LayoutActivity::class.java
            CUT -> CutActivity::class.java
            TRANSCRIBE -> TranscribeActivity::class.java
            else -> RenderActivity::class.java
        }
        // Hanya layar utama yang dipakai ulang; layar lain dibuat baru supaya datanya tidak basi.
        val intent = Intent(activity, target).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (step == PROJECT) intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (step == LAYOUT || step == CUT) {
            intent.setData(video)
                .putExtra(CutActivity.EXTRA_RANGES, ranges)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (step == CUT) intent.putExtra(CutActivity.EXTRA_DURATION, duration(activity, video!!))
        }
        activity.startActivity(intent)
        // Layar utama tetap di dasar; layar lain ditutup supaya pemutar tidak menumpuk di RAM.
        if (activity !is MainActivity) activity.finish()
    }

    private fun toast(activity: Activity, message: String) =
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}
