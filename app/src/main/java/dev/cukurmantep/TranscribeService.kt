package dev.cukurmantep

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Debug
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import dev.cukurmantep.audio.AudioExtractor
import dev.cukurmantep.audio.RangeMap
import dev.cukurmantep.audio.WavInfo
import dev.cukurmantep.plan.ClipRanges
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SavedSession
import dev.cukurmantep.plan.TranscriptMerge
import dev.cukurmantep.plan.ValidationResult
import dev.cukurmantep.transcribe.ModelManager
import dev.cukurmantep.transcribe.NativeWhisperEngine
import dev.cukurmantep.transcribe.Transcriber
import dev.cukurmantep.transcribe.TranscriptNormalizer
import dev.cukurmantep.transcribe.TranscriptValidator
import dev.cukurmantep.transcribe.WhisperNative
import dev.cukurmantep.transcribe.WhisperModels
import dev.cukurmantep.transcribe.WhisperPrompts
import dev.cukurmantep.transcribe.WhisperTranscriber
import java.io.File

/**
 * Menjalankan alur ekstrak audio -> unduh model -> transkripsi sebagai foreground service.
 * Dengan begitu Android tidak membekukan proses saat pengguna pindah ke aplikasi lain.
 * Progres dibaca layar transkrip lewat [TranscribeState] dan juga tampil di notifikasi.
 */
class TranscribeService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var worker: Thread? = null
    @Volatile private var lastNotifyAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL_ID, "Proses video", NotificationManager.IMPORTANCE_LOW)
        manager().createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Wajib segera memanggil startForeground setelah startForegroundService.
        startForeground(
            NOTIF_ID,
            buildProgress("Menyiapkan...", -1),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )

        val uri: Uri? = intent?.data
        if (uri == null || worker?.isAlive == true) {
            if (worker?.isAlive != true) {
                TranscribeState.running = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        val glossaryRaw = intent?.getStringExtra(EXTRA_GLOSSARY) ?: ""
        val language = intent?.getStringExtra(EXTRA_LANGUAGE) ?: "id"
        val rangesRaw = intent?.getStringExtra(EXTRA_RANGES) ?: ""

        val clipUri = intent?.getStringExtra(EXTRA_CLIP_FILE)?.let { Uri.parse(it) }
        val offset = intent?.getLongExtra(EXTRA_OFFSET, 0L) ?: 0L

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cukurmantep:transcribe")
            .apply { acquire(MAX_WAKE_MS) }

        worker = Thread({
            try {
                process(uri, clipUri, offset, glossaryRaw, language, rangesRaw)
            } catch (t: Throwable) {
                TranscribeState.ready = false
                TranscribeState.text = "Gagal: ${t.message ?: t.javaClass.simpleName}"
            } finally {
                conclude()
            }
        }, "cukur-transcribe").also { it.start() }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    /** Alur yang sama dengan uji M3 sebelumnya, hanya dipindah ke service. */
    private fun process(
        uri: Uri, clipUri: Uri?, offset: Long, glossaryRaw: String, language: String, rangesRaw: String,
    ) {
        val glossary = WhisperPrompts.parseGlossary(glossaryRaw)
        val cancelled = { TranscribeState.cancelRequested }
        val wav = File(cacheDir, "audio16k.wav")
        val timeStart = SystemClock.elapsedRealtime()

        // Rentang dihitung dulu, supaya hanya suara di potongan yang dibaca.
        val durationMs = videoDurationMs(uri)
        if (durationMs <= 0) return finish("Durasi video tidak terbaca.")
        val rawRanges = ClipRanges.parse(rangesRaw)
            ?: return finish("Rentang klip tidak terbaca. Contoh: 02:10-03:40")
        // Seluruh video tidak pernah ditranskrip: hanya klip yang pendek.
        if (rawRanges.isEmpty() || rawRanges.any { it.last - it.first > TranscriptMerge.MAX_CLIP_MS }) {
            return finish("Transkrip hanya untuk klip, paling panjang 3 menit.")
        }
        // Suara dibaca dari file klip (ringan), waktunya tetap memakai hitungan video asli.
        val audioUri = clipUri ?: uri
        val shift = if (clipUri != null) offset else 0L
        val audioMs = if (clipUri != null) videoDurationMs(clipUri) else durationMs
        if (audioMs <= 0) return finish("File klip tidak bisa dibaca. Render ulang di 3 Potong.")
        val local = rawRanges.map { maxOf(0L, it.first - shift)..(it.last - shift) }
        val ranges = ClipRanges.prepare(local, audioMs)
        if (ranges.isEmpty()) {
            return finish("Semua rentang klip berada di luar durasi video.")
        }
        val map = RangeMap(ranges)

        // 1) Audio
        report("Langkah 1 dari 3: mengambil suara... 0%", 0)
        val extracted = AudioExtractor().extract(
            context = this,
            source = audioUri,
            output = wav,
            ranges = ranges,
            onProgress = { p -> report("Langkah 1 dari 3: mengambil suara... $p%", p) },
            isCancelled = cancelled,
        )
        when (extracted) {
            is AudioExtractor.Result.Failure -> return finish("Suara video tidak bisa diambil: ${extracted.reason}")
            AudioExtractor.Result.Cancelled -> return finish("Dibatalkan")
            is AudioExtractor.Result.Success -> Unit
        }
        val audioSec = WavInfo.durationMs(wav) / 1000.0

        // 2) Model
        val spec = WhisperModels.DEFAULT
        report("Langkah 2 dari 3: menyiapkan pengenal suara...", -1)
        var lastUpdate = 0L
        val model = ModelManager(File(filesDir, "models")).ensure(
            spec,
            onProgress = { done, total ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate > 300) {
                    lastUpdate = now
                    val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else -1
                    val totalText = if (total > 0) "${total / 1_000_000}" else "?"
                    report("Langkah 2 dari 3: mengunduh pengenal suara (sekali saja)... ${done / 1_000_000} / $totalText MB", pct)
                }
            },
            isCancelled = cancelled,
        )
        val modelFile = when (model) {
            is ModelManager.Result.Ready -> model.file
            is ModelManager.Result.Failure -> return finish("Pengenal suara tidak bisa disiapkan: ${model.reason}")
            ModelManager.Result.Cancelled -> return finish("Dibatalkan")
        }
        val afterModel = SystemClock.elapsedRealtime()

        // 3) Transkripsi. Greedy + potongan 120 dtk: lebih sedikit jendela 30 dtk yang terbuang di ujung potongan.
        report("Langkah 3 dari 3: menulis ucapan jadi teks... 0%", 0)
        val result = WhisperTranscriber(
            modelId = spec.id,
            engineFactory = { NativeWhisperEngine(modelFile, applicationInfo.nativeLibraryDir, beamSize = BEAM_SIZE, glossary = glossary) },
            language = language,
            chunkSeconds = CHUNK_SECONDS,
            ranges = map.windows,
        ).transcribe(
            wav,
            onProgress = { p -> report("Langkah 3 dari 3: menulis ucapan jadi teks... $p%", p) },
            isCancelled = cancelled,
        )
        val transcript = when (result) {
            is Transcriber.Result.Success -> result.transcript
            is Transcriber.Result.Failure -> return finish("Ucapan tidak bisa ditulis: ${result.reason}")
            Transcriber.Result.Cancelled -> return finish("Dibatalkan")
        }
        val afterTranscribe = SystemClock.elapsedRealtime()

        val timed = transcript.copy(
            segments = transcript.segments.map {
                val t = map.toVideo(it.startMs, it.endMs)
                it.copy(startMs = t.first + shift, endMs = t.last + shift)
            },
        )
        val clean = TranscriptNormalizer.normalize(timed, durationMs)
        val validation = TranscriptValidator.validate(clean, durationMs)

        // Gabungkan dengan klip lain dari video yang sama yang sudah ditranskrip.
        val inputFile = File(filesDir, PlannerInputStore.INPUT_FILE)
        val old = PlannerInputStore.loadInput(inputFile)?.takeIf { it.videoUri == uri.toString() }
        val oldText = old?.transcript?.segments.orEmpty()
        val merged = TranscriptNormalizer.normalize(
            clean.copy(segments = TranscriptMerge.segments(oldText, clean.segments, rawRanges)), durationMs,
        )
        val done = TranscriptMerge.ranges(if (oldText.isEmpty()) emptyList() else old?.ranges.orEmpty(), rawRanges, durationMs)
        val saved = validation == ValidationResult.Ok && PlannerInputStore.saveInput(
            inputFile, SavedSession(durationMs, glossary, merged, uri.toString(), done),
        )
        // Plan milik video lain jangan sampai dipakai. Plan video ini dibiarkan, supaya
        // penggantiannya ditanyakan dulu.
        if (saved && old == null) File(filesDir, PlannerInputStore.PLAN_FILE).delete()
        else if (saved) rawRanges.forEach { RenderPlan.forget(this, it) }

        val mem = Debug.MemoryInfo()
        Debug.getMemoryInfo(mem)
        val transcribeSec = (afterTranscribe - afterModel) / 1000.0

        val sb = StringBuilder()
        sb.append(if (saved) "Selesai. Teks video siap dipakai.\n" else "Selesai, tetapi teksnya belum bisa dipakai.\n")
        if (validation is ValidationResult.Rejected) {
            sb.append(validation.errors.joinToString("\n")).append("\n")
        }
        sb.append("\nCuplikan:\n")
        for (s in clean.segments.take(MAX_SHOWN_SEGMENTS)) {
            val sec = s.startMs / 1000
            sb.append("[%02d:%02d] %s\n".format(sec / 60, sec % 60, s.text))
        }
        if (clean.segments.size > MAX_SHOWN_SEGMENTS) sb.append("...\n")
        // Info teknis tetap ada, untuk mengukur kinerja di HP (M8).
        sb.append("\nInfo teknis: suara diproses ${"%.0f".format(audioSec)} dtk, proses ")
        sb.append("${"%.0f".format((afterTranscribe - timeStart) / 1000.0)} dtk (teks ${"%.0f".format(transcribeSec)} dtk), ")
        sb.append("memori ${mem.totalPss / 1024} MB")
        sb.append("\nCPU: ").append(WhisperNative.nativeSystemInfo())
        finish(sb.toString(), ready = saved)
    }

    private fun videoDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            retriever.release()
        }
    }

    private fun finish(text: String, ready: Boolean = false) {
        TranscribeState.text = text
        TranscribeState.ready = ready
    }

    private fun report(text: String, percent: Int) {
        TranscribeState.text = text
        TranscribeState.percent = percent
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotifyAt >= 1000) {
            lastNotifyAt = now
            manager().notify(NOTIF_ID, buildProgress(text, percent))
        }
    }

    private fun conclude() {
        TranscribeState.running = false
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        val firstLine = TranscribeState.text.lineSequence().firstOrNull().orEmpty()
        manager().notify(DONE_ID, buildDone(firstLine))
        stopSelf()
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun manager() = getSystemService(NotificationManager::class.java)

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, TranscribeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildProgress(text: String, percent: Int): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("CukurMantep sedang bekerja")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .apply { if (percent >= 0) setProgress(100, percent, false) else setProgress(0, 0, true) }
            .build()

    private fun buildDone(text: String): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("CukurMantep")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()

    companion object {
        const val EXTRA_GLOSSARY = "glossary"
        const val EXTRA_LANGUAGE = "language"
        const val EXTRA_RANGES = "ranges"
        const val EXTRA_CLIP_FILE = "clip_file"
        const val EXTRA_OFFSET = "clip_offset"
        private const val CHANNEL_ID = "proses"
        private const val NOTIF_ID = 1
        private const val DONE_ID = 2
        private const val MAX_WAKE_MS = 3L * 60 * 60 * 1000

        // 1 = greedy (tercepat). Naikkan ke 2..5 bila ingin lebih akurat tapi lebih lambat.
        private const val BEAM_SIZE = 1
        private const val CHUNK_SECONDS = 120
        private const val MAX_SHOWN_SEGMENTS = 8
    }
}
