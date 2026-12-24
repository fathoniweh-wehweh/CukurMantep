package dev.cukurmantep

import android.app.*
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast

fun liveNotification(service: Service, text: String): Notification {
    service.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel("live", "Rekam layar", NotificationManager.IMPORTANCE_LOW))
    val stop = PendingIntent.getService(
        service, 0, Intent(service, service.javaClass).setAction("stop"), PendingIntent.FLAG_IMMUTABLE,
    )
    return Notification.Builder(service, "live")
        .setSmallIcon(android.R.drawable.presence_video_online)
        .setContentTitle(text)
        .addAction(Notification.Action.Builder(null, "Berhenti", stop).build())
        .build()
}

val LIVE_TYPES = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE

/** Tahap 1: rekam layar beserta jendela wajah. */
class LiveService : Service() {
    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var screen: VirtualDisplay? = null
    private var file: ParcelFileDescriptor? = null
    private var item: Uri? = null
    private var face: FaceWindow? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop" || intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection != null) return START_NOT_STICKY
        try {
            startForeground(7, liveNotification(this, "Sedang merekam layar"), LIVE_TYPES)
            @Suppress("DEPRECATION")
            val data = intent.getParcelableExtra<Intent>("data")!!
            val p = getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(intent.getIntExtra("code", 0), data)!!
            projection = p
            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() = stopSelf()
            }, Handler(Looper.getMainLooper()))
            val m = resources.displayMetrics
            val width = if (m.widthPixels >= m.heightPixels) 1280 else 720
            val height = width * m.heightPixels / m.widthPixels / 16 * 16
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "layar-${System.currentTimeMillis() / 1000}.mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/CukurMantep/layar/")
            }
            item = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            file = contentResolver.openFileDescriptor(item!!, "rw")
            @Suppress("DEPRECATION")
            val r = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128_000)
                setAudioSamplingRate(44_100)
                setVideoSize(width, height)
                setVideoFrameRate(30)
                setVideoEncodingBitRate(4_000_000)
                setOutputFile(file!!.fileDescriptor)
                prepare()
            }
            recorder = r
            screen = p.createVirtualDisplay(
                "layar", width, height, m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null,
            )
            face = FaceWindow(this) { stopSelf() }.also { it.show() }
            r.start()
            started = true
            note("sedang merekam")
        } catch (e: Exception) {
            note("gagal merekam: ${e.javaClass.simpleName} ${e.message}")
            Toast.makeText(this, "Gagal merekam: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun note(step: String) =
        getSharedPreferences("live", MODE_PRIVATE).edit().putString("status", step).apply()

    override fun onDestroy() {
        face?.close()
        val ok = started && runCatching { recorder?.stop() }.isSuccess
        recorder?.release()
        screen?.release()
        projection?.stop()
        file?.close()
        if (!ok) item?.let { contentResolver.delete(it, null, null) }
        else Toast.makeText(this, "Tersimpan di Download/CukurMantep/layar/", Toast.LENGTH_LONG).show()
        super.onDestroy()
    }
}
