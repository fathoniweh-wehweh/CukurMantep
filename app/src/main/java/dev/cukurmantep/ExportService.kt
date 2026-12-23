package dev.cukurmantep

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import dev.cukurmantep.plan.CaptionText
import dev.cukurmantep.plan.Clip
import dev.cukurmantep.plan.DecodeResult
import dev.cukurmantep.plan.Framing
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.Placement
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlanValidator
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.ProjectFolder
import dev.cukurmantep.plan.ValidationResult
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Eksekutor M5: memotong klip sesuai Plan, satu per satu, ke Download/CukurMantep.
 * Transformer wajib dipakai dari satu thread (di sini main thread); kerja beratnya
 * dilakukan di thread internal Media3. Hanya penyalinan ke galeri yang dipindah
 * ke thread sendiri.
 */
class ExportService : Service() {

    private val ui = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var transformer: Transformer? = null
    private var clips: List<Clip> = emptyList()
    private var captionText = ""
    private var folder = ""
    private var index = 0
    private var keepRaw = true
    private var rawSaved = false
    private var done = 0
    private var active = false
    private lateinit var source: Uri
    private var stamp = ""
    private var startedAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            if (ExportState.cancelRequested && transformer != null) {
                transformer?.cancel()
                return finish("Dibatalkan.")
            }
            transformer?.let {
                val holder = ProgressHolder()
                val state = it.getProgress(holder)
                val percent = if (state == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress else -1
                report(percent)
            }
            ui.postDelayed(this, 700)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        manager().createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Proses video", NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, progressNotification("Menyiapkan...", -1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (active) return START_NOT_STICKY
        active = true
        index = 0
        done = 0
        rawSaved = false
        keepRaw = ProjectFiles.prefs(this).getBoolean(CutActivity.KEY_KEEP_RAW, true)

        // Baca ulang dan validasi lagi: eksekutor tidak menebak.
        val session = PlannerInputStore.loadInput(File(filesDir, PlannerInputStore.INPUT_FILE))
        val planFile = File(filesDir, PlannerInputStore.PLAN_FILE)
        val plan = if (planFile.isFile) (PlanJson.decode(planFile.readText()) as? DecodeResult.Ok)?.plan else null
        if (session == null || session.videoUri.isEmpty() || plan == null ||
            PlanValidator.validate(plan, session.videoDurationMs) != ValidationResult.Ok
        ) {
            finish("Gagal: Plan atau video sumber tidak ditemukan.")
            return START_NOT_STICKY
        }

        source = Uri.parse(session.videoUri)
        clips = plan.clips.sortedBy { it.startMs }
        captionText = CaptionText.file(plan)
        folder = ProjectFiles.folder(this)
        ProjectFiles.sync(this)
        stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        startedAt = SystemClock.elapsedRealtime()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cukurmantep:export")
            .apply { acquire(MAX_WAKE_MS) }

        exportNext()
        ui.post(tick)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        active = false
        ui.removeCallbacks(tick)
        transformer?.cancel()
        transformer = null
        releaseWakeLock()
        ExportState.running = false
        super.onDestroy()
    }

    private fun exportNext() {
        if (!active) return
        if (ExportState.cancelRequested) return finish("Dibatalkan.")
        if (index >= clips.size) {
            val seconds = (SystemClock.elapsedRealtime() - startedAt) / 1000
            val note = if (captionText.isNotEmpty() && !saveCaption()) " caption.txt gagal disimpan." else ""
            return finish("Selesai dalam $seconds dtk.$note")
        }
        val clip = clips[index]
        val temp = tempFile()
        temp.delete()
        report(-1)

        // Putaran pertama: potongan mentah, tanpa tempelan apa pun.
        val raw = keepRaw && !rawSaved
        try {
            val item = MediaItem.Builder()
                .setUri(source)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build(),
                )
                .build()
            val t = Transformer.Builder(this)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        transformer = null
                        save(temp, clip, raw)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        transformer = null
                        finish("Gagal pada klip ${clip.id}: ${exportException.errorCodeName}")
                    }
                })
                .build()
            transformer = t
            val edited = EditedMediaItem.Builder(item)
            val header = HeaderLayout.lines(HeaderText.load(this), clip.contextText)
            val overlays = ArrayList<TextureOverlay>()
            // Gambar paling bawah, supaya teks dan subtitle tidak tertutup.
            Ornaments.load(this).forEach { overlays += OrnamentOverlay(it) }
            if (clip.subtitles.isNotEmpty()) {
                val style = SubtitleStyle.load(this)
                val position = HeaderLayout.subtitlePosition(
                    style.position,
                    header.isNotEmpty() && SubtitleStyle.load(this, SubtitleStyle.HEADER).position == Placement.TOP,
                )
                overlays += SubtitleOverlay(this, clip, style.copy(position = position))
            }
            if (header.isNotEmpty()) overlays += HeaderOverlay(this, header)
            if (!raw) {
                // Bingkai dulu, baru tempelan, supaya letak tempelan dihitung dari video hasil.
                val effects = ArrayList<Effect>(frameEffects())
                if (overlays.isNotEmpty()) effects += OverlayEffect(overlays)
                if (effects.isNotEmpty()) edited.setEffects(Effects(emptyList(), effects))
            }
            t.start(edited.build(), temp.absolutePath)
        } catch (e: Exception) {
            transformer = null
            finish("Gagal pada klip ${clip.id}: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun frameEffects(): List<Effect> {
        val mode = FrameSettings.mode(this)
        if (mode == Framing.ORIGINAL) return emptyList()
        val fit = Presentation.createForWidthAndHeight(Framing.WIDTH, Framing.HEIGHT, Presentation.LAYOUT_SCALE_TO_FIT)
        if (mode == Framing.FIT) return listOf(fit)
        val ratio = videoRatio()
        if (ratio <= 0f) return listOf(fit)
        val area = Framing.cropArea(ratio, FrameSettings.position(this) / 100f)
        return listOf(Crop(area.left, area.right, area.bottom, area.top), fit)
    }

    /** Lebar/tinggi video sumber setelah rotasi; 0 bila tidak terbaca. */
    private fun videoRatio(): Float {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, source)
            fun read(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
            val w = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val turned = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            if (w <= 0 || h <= 0) 0f else if (turned) h.toFloat() / w else w.toFloat() / h
        } catch (_: Exception) {
            0f
        } finally {
            retriever.release()
        }
    }

    /** Salin hasil ke galeri di thread terpisah, lalu lanjut ke klip berikutnya. */
    private fun save(temp: File, clip: Clip, raw: Boolean) {
        Thread {
            val ok = if (raw) copyToGallery(temp, "potongan_${stamp}_${clip.id}.mp4", ProjectFolder.RAW)
            else copyToGallery(temp, "klip_${stamp}_${clip.id}.mp4", ProjectFolder.FINAL)
            temp.delete()
            ui.post {
                if (!active) return@post
                if (!ok) return@post finish("Gagal menyimpan klip ${clip.id}. Cek ruang penyimpanan.")
                if (raw) {
                    rawSaved = true
                } else {
                    rawSaved = false
                    done++
                    index++
                }
                exportNext()
            }
        }.start()
    }

    private fun copyToGallery(file: File, name: String, sub: String): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/$sub")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        var target: Uri? = null
        return try {
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = contentResolver.insert(collection, values) ?: return false
            target = uri
            val output = contentResolver.openOutputStream(uri) ?: error("tidak bisa menulis")
            output.use { out -> file.inputStream().use { it.copyTo(out) } }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } catch (e: Exception) {
            target?.let { runCatching { contentResolver.delete(it, null, null) } }
            false
        }
    }

    /** caption_<waktu>.txt di folder yang sama dengan klip. */
    private fun saveCaption(): Boolean = try {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "caption_$stamp.txt")
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/${ProjectFolder.FINAL}")
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = contentResolver.insert(collection, values) ?: error("tidak bisa membuat berkas")
        val output = contentResolver.openOutputStream(uri) ?: error("tidak bisa menulis")
        output.use { it.write(captionText.toByteArray()) }
        true
    } catch (e: Exception) {
        false
    }

    private fun report(percent: Int) {
        if (index >= clips.size) return
        val suffix = if (percent >= 0) " $percent%" else ""
        val text = "Memotong klip ${index + 1}/${clips.size}...$suffix"
        ExportState.text = text
        ExportState.percent = (index * 100 + percent.coerceAtLeast(0)) / clips.size
        manager().notify(NOTIF_ID, progressNotification(text, percent))
    }

    private fun finish(message: String) {
        if (!active) return
        active = false
        ui.removeCallbacks(tick)
        transformer = null
        tempFile().delete()
        val text = if (done > 0) "$message $done klip tersimpan di $folder/${ProjectFolder.FINAL}." else message
        ExportState.text = text
        ExportState.running = false
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        manager().notify(DONE_ID, doneNotification(text))
        stopSelf()
    }

    private fun tempFile() = File(cacheDir, "klip_sementara.mp4")

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun manager() = getSystemService(NotificationManager::class.java)

    private fun openScreen(): PendingIntent = PendingIntent.getActivity(
        this,
        1,
        Intent(this, PlannerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(text: String, percent: Int): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("CukurMantep sedang memotong")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openScreen())
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .build()

    private fun doneNotification(text: String): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("CukurMantep")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openScreen())
            .build()

    private companion object {
        const val CHANNEL_ID = "proses"
        const val NOTIF_ID = 3
        const val DONE_ID = 4
        const val MAX_WAKE_MS = 2L * 60 * 60 * 1000
    }
}
