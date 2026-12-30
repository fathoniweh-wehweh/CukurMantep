package dev.cukurmantep

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import dev.cukurmantep.plan.ConvertPlan
import java.io.File
import kotlin.concurrent.thread

/** Konversi satu file dengan codec bawaan HP, tetap jalan saat layar mati. */
class ConvertService : Service() {
    private val ui = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var temp: File? = null

    private val poll = object : Runnable {
        override fun run() {
            val holder = ProgressHolder()
            val state = transformer?.getProgress(holder) ?: return
            if (state == Transformer.PROGRESS_STATE_AVAILABLE) ConvertState.percent = holder.progress
            ui.postDelayed(this, 700)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Konversi", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Mengonversi file")
            .setOngoing(true)
            .build()
        startForeground(NOTE_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        val input = intent?.data
        if (intent?.action == ACTION_CANCEL || input == null) {
            transformer?.cancel()
            finish("Konversi dibatalkan.")
            return START_NOT_STICKY
        }
        if (transformer != null) return START_NOT_STICKY

        val mode = intent.getIntExtra(EXTRA_MODE, ConvertPlan.READY)
        val limit = intent.getIntExtra(EXTRA_LIMIT, 720)
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cukurmantep:convert")
            .also { it.acquire(3 * 60 * 60 * 1000L) }
        ConvertState.running = true
        ConvertState.percent = -1
        ConvertState.text = "Mengonversi..."
        val bitrate = intent.getIntExtra(EXTRA_BITRATE, 1_500_000)
        runCatching {
            start(input, mode, limit, bitrate, intent.getIntExtra(EXTRA_WIDTH, 0), intent.getIntExtra(EXTRA_HEIGHT, 0), name)
        }.onFailure { finish("Gagal: ${it.message}") }
        return START_NOT_STICKY
    }

    private fun start(input: Uri, mode: Int, limit: Int, bitrate: Int, width: Int, height: Int, name: String) {
        val audioOnly = mode == ConvertPlan.AUDIO
        val extension = if (audioOnly) "m4a" else "mp4"
        val output = File(cacheDir, "konversi.$extension").also { it.delete() }
        temp = output

        val video = ArrayList<androidx.media3.common.Effect>()
        if (!audioOnly && mode != ConvertPlan.MUTE) {
            video += FrameDropEffect.createDefaultFrameDropEffect(30f)
            ConvertPlan.height(width, height, limit)?.let { video += Presentation.createForHeight(it) }
        }
        val item = EditedMediaItem.Builder(MediaItem.fromUri(input))
            .setRemoveVideo(audioOnly)
            .setRemoveAudio(mode == ConvertPlan.MUTE)
            .setEffects(Effects(emptyList(), video))
            .build()

        val builder = Transformer.Builder(this)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) = publish(output, name, audioOnly)

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) =
                    finish("Gagal: format ini tidak bisa diolah HP (${exportException.errorCodeName}).")
            })
        if (!audioOnly) {
            builder.setVideoMimeType(MimeTypes.VIDEO_H264)
            if (mode != ConvertPlan.MUTE) {
                builder.setEncoderFactory(
                    DefaultEncoderFactory.Builder(this).setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(bitrate).build(),
                    ).build(),
                )
            }
        }
        transformer = builder.build().also { it.start(item, output.path) }
        ui.post(poll)
    }

    /** Salin hasil ke galeri. File asli tidak disentuh. */
    private fun publish(file: File, name: String, audioOnly: Boolean) {
        ui.removeCallbacks(poll)
        ConvertState.percent = -1
        ConvertState.text = "Menyimpan..."
        thread {
            val folder = if (audioOnly) "Music/CukurMantep/Konversi" else "Movies/CukurMantep/Konversi"
            val saved = runCatching {
                val collection = if (audioOnly) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, ConvertPlan.name(name, if (audioOnly) "m4a" else "mp4"))
                    put(MediaStore.MediaColumns.MIME_TYPE, if (audioOnly) "audio/mp4" else "video/mp4")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(collection, values) ?: error("tidak bisa membuat file")
                try {
                    (contentResolver.openOutputStream(uri) ?: error("tidak bisa menulis")).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    }
                } catch (e: Exception) {
                    contentResolver.delete(uri, null, null)
                    throw e
                }
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
            ui.post {
                finish(if (saved.isSuccess) "Selesai. Tersimpan di $folder." else "Gagal menyimpan: ${saved.exceptionOrNull()?.message}")
            }
        }
    }

    private fun finish(message: String) {
        ui.removeCallbacks(poll)
        transformer = null
        temp?.delete()
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        ConvertState.text = message
        ConvertState.running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val ACTION_CANCEL = "dev.cukurmantep.CONVERT_CANCEL"
        const val EXTRA_MODE = "mode"
        const val EXTRA_LIMIT = "limit"
        const val EXTRA_BITRATE = "bitrate"
        const val EXTRA_WIDTH = "width"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_NAME = "name"
        private const val CHANNEL = "konversi"
        private const val NOTE_ID = 71
    }
}
