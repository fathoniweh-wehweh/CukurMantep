package dev.cukurmantep

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.*
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Size
import androidx.media3.effect.*
import androidx.media3.transformer.*
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

/** Rekam dengan aplikasi kamera HP lalu beri filter, atau buat video avatar dari rekaman suara. */
class WebcamActivity : Activity() {
    private val filters = listOf("Asli", "Hitam putih", "Retro", "Hangat", "Sejuk", "Cerah", "Negatif")
    private val motions = listOf("Diam", "Zoom pelan", "Denyut", "Goyang")
    private lateinit var filter: Spinner
    private lateinit var motion: Spinner
    private lateinit var mirror: CheckBox
    private lateinit var status: TextView
    private lateinit var preview: VideoView
    private val heavy = ArrayList<Button>()
    private var source: Uri? = null
    private var closedFace: Uri? = null
    private var openFace: Uri? = null
    private var transformer: Transformer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Kamera dan avatar"
        fun spinner(items: List<String>) = Spinner(this).apply {
            adapter = ArrayAdapter(this@WebcamActivity, android.R.layout.simple_spinner_dropdown_item, items)
        }
        filter = spinner(filters)
        motion = spinner(motions)
        mirror = CheckBox(this).apply { text = "Cermin (balik kiri-kanan)" }
        status = TextView(this).apply { text = "Belum ada video." }
        preview = VideoView(this)
        val record = button("Rekam dengan kamera", 1) {
            // Karena aplikasi mendaftarkan izin kamera, izin itu wajib diberikan dulu.
            if (checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Intent(MediaStore.ACTION_VIDEO_CAPTURE)
            } else {
                requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 9)
                null
            }
        }
        val live = button("Wajah melayang dan rekam layar", 5) { Intent(this, LiveActivity::class.java) }
        val pick = button("Pilih video yang ada", 1) { open("video/*") }
        val apply = button("Terapkan dan simpan", 0) { null }
        apply.setOnClickListener { source?.let { render(it) } ?: run { status.text = "Rekam atau pilih video dulu." } }
        val shut = button("Gambar mulut tertutup", 2) { open("image/*") }
        val gape = button("Gambar mulut terbuka", 3) { open("image/*") }
        val talk = button("Pilih suara, lalu buat avatar", 4) { open("audio/*") }
        heavy.addAll(listOf(apply, talk))
        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(live)
            addView(Ui.card(this@WebcamActivity, "Efek", filter, motion, mirror))
            addView(Ui.card(this@WebcamActivity, "Video kamera", record, pick, apply))
            addView(Ui.card(this@WebcamActivity, "Avatar (kosongkan gambar untuk wajah contoh)", shut, gape, talk))
            addView(status)
            addView(preview, LinearLayout.LayoutParams(-1, Ui.dp(this@WebcamActivity, 320)))
        }
        setContentView(ScrollView(this).apply { addView(box) })
    }

    private fun open(type: String) = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)

    private fun button(label: String, code: Int, intent: () -> Intent?) = Button(this).apply {
        text = label
        Ui.style(this, false)
        setOnClickListener {
            intent()?.let {
                runCatching { startActivityForResult(it, code) }.onFailure { status.text = "Tidak ada aplikasi untuk ini." }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            1 -> { source = uri; status.text = "Video siap. Tekan Terapkan." }
            2 -> closedFace = uri
            3 -> openFace = uri
            4 -> avatar(uri)
        }
    }

    private fun effects(): MutableList<Effect> {
        val list = ArrayList<Effect>()
        if (mirror.isChecked) list += ScaleAndRotateTransformation.Builder().setScale(-1f, 1f).build()
        list += Presentation.createForHeight(720)
        fun tint(r: Float, b: Float) = RgbAdjustment.Builder().setRedScale(r).setBlueScale(b).build()
        when (filter.selectedItemPosition) {
            1 -> list += RgbFilter.createGrayscaleFilter()
            2 -> {
                list += HslAdjustment.Builder().adjustSaturation(-40f).build()
                list += tint(1.15f, 0.75f)
                list += Contrast(0.1f)
                list += OverlayEffect(listOf(Vignette()))
            }
            3 -> list += tint(1.12f, 0.88f)
            4 -> list += tint(0.9f, 1.12f)
            5 -> { list += Brightness(0.08f); list += Contrast(0.1f) }
            6 -> list += RgbFilter.createInvertedFilter()
        }
        val kind = motion.selectedItemPosition
        if (kind > 0) list += MatrixTransformation { time ->
            val t = time / 1_000_000f
            Matrix().apply {
                when (kind) {
                    1 -> { val s = 1f + minOf(t * 0.01f, 0.25f); postScale(s, s) }
                    2 -> { val s = 1.03f + 0.03f * sin(t * 4f); postScale(s, s) }
                    else -> { postScale(1.08f, 1.08f); postTranslate(0.02f * sin(t * 23f), 0.02f * sin(t * 31f)) }
                }
            }
        }
        return list
    }

    /** Pinggiran gelap ala film lama. */
    private class Vignette : BitmapOverlay() {
        private lateinit var bitmap: Bitmap
        override fun configure(videoSize: Size) {
            super.configure(videoSize)
            val w = videoSize.width
            val h = videoSize.height
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val paint = Paint()
            paint.shader = RadialGradient(
                w / 2f, h / 2f, maxOf(w, h) * 0.65f,
                intArrayOf(0, 0, 0xB0000000.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
            )
            Canvas(bitmap).drawPaint(paint)
        }
        override fun getBitmap(presentationTimeUs: Long) = bitmap
    }

    private fun render(video: Uri) {
        val item = EditedMediaItem.Builder(MediaItem.fromUri(video)).setEffects(Effects(emptyList(), effects())).build()
        export(Composition.Builder(listOf(EditedMediaItemSequence(listOf(item)))).build())
    }

    /** Keras suara tiap 1/15 detik; hanya WAV 16-bit seperti hasil Rekam audio. */
    private fun loudness(audio: Uri): List<Boolean> = contentResolver.openInputStream(audio)!!.buffered().use { input ->
        val head = ByteArray(44)
        java.io.DataInputStream(input).readFully(head)
        check(String(head, 0, 4) == "RIFF")
        val info = java.nio.ByteBuffer.wrap(head).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val block = ByteArray(info.getInt(24) / 15 * info.getShort(22) * 2)
        val result = ArrayList<Boolean>()
        while (true) {
            var n = 0
            while (n < block.size) {
                val got = input.read(block, n, block.size - n)
                if (got < 0) break
                n += got
            }
            if (n < 2) break
            var sum = 0L
            for (i in 0 until n - 1 step 2) sum += abs((block[i + 1].toInt() shl 8) or (block[i].toInt() and 255))
            result.add(sum / (n / 2) > 900)
        }
        result
    }

    private fun face(uri: Uri?, open: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(Color.parseColor("#263238"))
        if (uri != null) {
            val picture = contentResolver.openInputStream(uri)!!.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })
            }!!
            canvas.drawBitmap(picture, null, Rect(0, 0, 720, 720), paint)
            return bitmap
        }
        paint.color = Color.parseColor("#FFD54F")
        canvas.drawCircle(360f, 360f, 260f, paint)
        paint.color = Color.BLACK
        canvas.drawCircle(270f, 290f, 30f, paint)
        canvas.drawCircle(450f, 290f, 30f, paint)
        canvas.drawOval(270f, 440f, 450f, if (open) 540f else 460f, paint)
        return bitmap
    }

    private fun avatar(audio: Uri) {
        try {
            val talking = loudness(audio)
            check(talking.isNotEmpty())
            val shut = face(closedFace, false)
            val gape = face(openFace, true)
            val background = File(cacheDir, "latar.png")
            background.outputStream().use { shut.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val mouth = object : BitmapOverlay() {
                override fun getBitmap(presentationTimeUs: Long) =
                    if (talking.getOrElse((presentationTimeUs * 15 / 1_000_000).toInt()) { false }) gape else shut
            }
            val ms = talking.size * 1000L / 15
            val look = effects()
            look.add(0, OverlayEffect(listOf(mouth)))
            val picture = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(Uri.fromFile(background)).setImageDurationMs(ms).build(),
            ).setDurationUs(ms * 1000).setFrameRate(15).setEffects(Effects(emptyList(), look)).build()
            val sound = EditedMediaItem.Builder(MediaItem.fromUri(audio)).build()
            export(
                Composition.Builder(
                    listOf(EditedMediaItemSequence(listOf(picture)), EditedMediaItemSequence(listOf(sound))),
                ).build(),
            )
        } catch (e: Exception) {
            status.text = "Gagal. Pakai file WAV dari Rekam audio."
        }
    }

    private fun busy(value: Boolean) {
        heavy.forEach { it.isEnabled = !value }
        if (value) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun export(composition: Composition) {
        if (TranscribeState.running || ExportState.running) {
            status.text = "Tunggu transkripsi atau render selesai dulu."
            return
        }
        val name = "webcam-${System.currentTimeMillis() / 1000}.mp4"
        val temp = File(cacheDir, name)
        preview.stopPlayback()
        busy(true)
        status.text = "Memproses, jangan tinggalkan layar ini..."
        transformer = Transformer.Builder(this).addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                busy(false)
                // Pratinjau dari salinan sementara; salinan tetap disimpan di Download.
                val copy = temp.copyTo(File(cacheDir, "pratinjau.mp4"), overwrite = true)
                val ok = saveToDownloads(this@WebcamActivity, temp, "Download/CukurMantep/webcam/", name, "video/mp4")
                status.text = if (ok) "Tersimpan di Download/CukurMantep/webcam/" else "Gagal menyimpan."
                preview.setVideoPath(copy.path)
                preview.start()
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                busy(false)
                temp.delete()
                status.text = "Gagal: ${exportException.errorCodeName}"
            }
        }).build()
        transformer?.start(composition, temp.absolutePath)
    }

    override fun onDestroy() {
        if (heavy.firstOrNull()?.isEnabled == false) transformer?.cancel()
        super.onDestroy()
    }
}
