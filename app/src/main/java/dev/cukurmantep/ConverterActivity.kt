package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.ConvertPlan

/** Konverter: ubah video atau audio ke format yang lancar di editor. */
class ConverterActivity : Activity() {
    private var input: Uri? = null
    private var name = ""
    private var hasVideo = false
    private var width = 0
    private var height = 0
    private var duration = 0L
    private var limit = 720
    private var fileBytes = 0L
    private var codec = ""
    private var summary = "Belum ada file."

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var info: TextView
    private lateinit var status: TextView
    private lateinit var size: Button
    private lateinit var cancel: Button
    private val actions = ArrayList<Button>()

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 700)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(context, 16)
            setPadding(pad, pad, pad, pad)
        }
        fun button(label: String, main: Boolean = false, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
            Ui.style(this, main)
            box.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(context, 8) })
        }
        button("Pilih video atau audio") { pick() }
        info = TextView(this).apply { text = "Belum ada file." }
        box.addView(info)
        size = button("") {
            limit = if (limit == 720) 1080 else 720
            refresh()
        }
        actions += button("Siap Edit", main = true) {
            convert(if (hasVideo) ConvertPlan.READY else ConvertPlan.AUDIO, limit)
        }
        actions += button("Kecilkan ukuran (480p)") { convert(ConvertPlan.SMALL, 480) }
        actions += button("Ambil audio (M4A)") { convert(ConvertPlan.AUDIO, limit) }
        actions += button("Video tanpa suara") { convert(ConvertPlan.MUTE, limit) }
        cancel = button("Batal") {
            startForegroundService(Intent(this, ConvertService::class.java).setAction(ConvertService.ACTION_CANCEL))
        }
        status = TextView(this)
        box.addView(status)
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(box)
        })
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        tick.run()
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
    }

    private fun refresh() {
        val busy = ConvertState.running
        info.text = if (input == null || !hasVideo) summary else {
            val ready = megabytes(ConvertPlan.READY, limit)
            val small = megabytes(ConvertPlan.SMALL, 480)
            val note = if (codec == "video/avc" && minOf(width, height) <= limit) {
                "\nSudah H.264: kalau lancar di editor, tidak perlu dikonversi."
            } else ""
            "$summary\nAsli ${fileBytes / 1_000_000} MB. Perkiraan: Siap Edit $ready MB, Kecilkan $small MB.$note"
        }
        size.text = "Resolusi Siap Edit: ${limit}p (ketuk untuk ganti)"
        actions.forEachIndexed { i, b ->
            // Selain "Siap Edit", pilihan lain hanya untuk video.
            b.isEnabled = !busy && input != null && (i == 0 || hasVideo)
        }
        cancel.isEnabled = busy
        status.text = if (busy && ConvertState.percent >= 0) "${ConvertState.text} ${ConvertState.percent}%" else ConvertState.text
    }

    private fun rate(mode: Int, target: Int) = ConvertPlan.bitrate(
        mode, target, ConvertPlan.sourceBitrate(fileBytes, duration),
        codec.isNotEmpty() && codec != "video/avc" && codec != "video/mp4v-es",
    )

    private fun megabytes(mode: Int, target: Int) = ConvertPlan.bytes(duration, rate(mode, target)) / 1_000_000

    private fun pick() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "audio/*"))
        }
        startActivityForResult(intent, 1)
    }

    @Deprecated("Cukup untuk satu pemilih file")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        input = uri
        inspect(uri)
        refresh()
    }

    /** Tampilkan nama, ukuran gambar, lama, dan codec di dalam file. */
    private fun inspect(uri: Uri) {
        name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
        width = 0
        height = 0
        duration = 0
        hasVideo = false
        codec = ""
        fileBytes = runCatching {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull() ?: 0L
        val reader = MediaMetadataRetriever()
        runCatching {
            reader.setDataSource(this, uri)
            fun read(key: Int) = reader.extractMetadata(key)?.toLongOrNull() ?: 0L
            duration = read(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val w = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            val h = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            val turned = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L
            width = if (turned) h else w
            height = if (turned) w else h
        }
        reader.release()
        val codecs = ArrayList<String>()
        val extractor = MediaExtractor()
        runCatching {
            extractor.setDataSource(this, uri, null)
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    hasVideo = true
                    codec = mime
                }
                codecs.add(mime)
            }
        }
        extractor.release()
        val detail = if (codecs.isEmpty()) "Format ini tidak terbaca HP; kemungkinan gagal." else codecs.joinToString(", ")
        val picture = if (hasVideo) "${width}x$height, " else ""
        summary = "$name\n$picture${duration / 60000} menit ${duration / 1000 % 60} detik\n$detail"
        ConvertState.text = ""
    }

    private fun convert(mode: Int, target: Int) {
        val uri = input ?: return
        if (ExportState.running || TranscribeState.running) return toast("Tunggu render atau transkrip selesai dulu.")
        val rate = if (mode == ConvertPlan.AUDIO) 0 else rate(mode, target)
        // Butuh tempat dua kali: file sementara lalu salinan di galeri.
        if (cacheDir.usableSpace < ConvertPlan.bytes(duration, rate) * 2 + 100_000_000L) {
            return toast("Penyimpanan tidak cukup untuk konversi ini.")
        }
        ConvertState.running = true
        ConvertState.text = "Menyiapkan..."
        startForegroundService(
            Intent(this, ConvertService::class.java).setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(ConvertService.EXTRA_MODE, mode)
                .putExtra(ConvertService.EXTRA_LIMIT, target)
                .putExtra(ConvertService.EXTRA_BITRATE, rate)
                .putExtra(ConvertService.EXTRA_WIDTH, width)
                .putExtra(ConvertService.EXTRA_HEIGHT, height)
                .putExtra(ConvertService.EXTRA_NAME, name),
        )
        refresh()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
