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
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import dev.cukurmantep.plan.CaptionText
import dev.cukurmantep.plan.ClipFlow
import dev.cukurmantep.plan.Span
import dev.cukurmantep.plan.TemplateSpan
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.CameraMotion
import dev.cukurmantep.plan.EditCanvas
import dev.cukurmantep.plan.Clip
import dev.cukurmantep.plan.DecodeResult
import dev.cukurmantep.plan.AudioCut
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.Tracks
import dev.cukurmantep.plan.TrackMove
import dev.cukurmantep.plan.SplitLayout
import dev.cukurmantep.plan.Framing
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.Placement
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlanValidator
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.ProjectFolder
import dev.cukurmantep.plan.RenderedClip
import dev.cukurmantep.plan.ValidationResult
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Eksekutor, dua tahap. Potong: satu klip dari video sumber, dibingkai dan diberi gambar,
 * ke folder siap-transkrip. Final: teks dan subtitle ditempel ke file klip itu, ke siap-upload.
 * Transformer wajib dipakai dari satu thread (di sini main thread); kerja beratnya
 * dilakukan di thread internal Media3. Hanya penyalinan ke galeri yang dipindah
 * ke thread sendiri.
 */
class ExportService : Service() {

    /** Satu pekerjaan render. [cut] terisi pada tahap potong, [clip] pada tahap final. */
    private class Job(
        val input: Uri,
        val startMs: Long,
        /** null = seluruh file [input] dipakai. */
        val trim: LongRange?,
        val clip: Clip? = null,
        val cut: RenderedClip? = null,
        /** Terisi pada ekspor editor: bagian video yang disambung berurutan. */
        val parts: List<EditParts.Part>? = null,
        /** Tambahan nama file untuk render satu blok, mis. "klip3". */
        val label: String? = null,
    )

    private val ui = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var transformer: Transformer? = null
    private var jobs: List<Job> = emptyList()
    private var replaced: Set<String> = emptySet()
    private var captionText = ""
    private var folder = ""
    private var sub = ProjectFolder.FINAL
    private var index = 0
    private var done = 0
    private var cutting = false
    private var active = false
    private lateinit var source: Uri
    private var sources: List<Uri> = emptyList()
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
        captionText = ""
        replaced = emptySet()
        cutting = intent?.hasExtra(EXTRA_CUT_START) == true
        val edit = intent?.getStringExtra(EXTRA_EDIT)
        sub = when {
            cutting -> ProjectFolder.READY
            edit != null && ProjectType.editor(this) -> ProjectFolder.EDIT_RESULT
            else -> ProjectFolder.FINAL
        }
        folder = ProjectFiles.folder(this)

        val error = if (intent == null) "Gagal: perintah render kosong." else if (cutting) prepareCut(intent)
        else if (edit != null) prepareEdit(edit, intent.getBooleanExtra(EXTRA_PER_CLIP, false), intent.getIntExtra(EXTRA_BLOCK, -1))
        else prepareFinal(intent.getStringExtra(EXTRA_FILE).orEmpty())
        if (error != null) {
            finish(error)
            return START_NOT_STICKY
        }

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

    /** null bila siap; selain itu pesan gagalnya. */
    private fun prepareCut(intent: Intent): String? {
        val video = ProjectFiles.prefs(this).getString(ProjectFiles.KEY_VIDEO, null)
            ?: return "Gagal: video sumber tidak ditemukan."
        source = Uri.parse(video)
        val start = intent.getLongExtra(EXTRA_CUT_START, 0L)
        val end = intent.getLongExtra(EXTRA_CUT_END, 0L)
        if (end <= start) return "Gagal: waktu klip tidak benar."
        replaced = intent.getStringArrayExtra(EXTRA_REPLACED).orEmpty().toSet()
        val record = RenderedClip(
            ClipStore.videoKey(this, source), start, end, intent.getStringExtra(EXTRA_CUT_TITLE).orEmpty(),
            project = ProjectLibrary.activeId(this),
        )
        jobs = listOf(Job(source, start, start..end, cut = record))
        return null
    }

    /** Seluruh bagian di garis waktu editor. */
    private var timeline = emptyList<EditParts.Part>()
    /** Panjang seluruh video, termasuk trek lain yang melewati ujung Video 1. */
    private var fullLength = 0L

    private fun lengthOf(parts: List<EditParts.Part>) = if (parts === timeline) fullLength else EditParts.total(parts)

    /** Trek asal tiap gambar dasar pada ekspor penuh; kosong saat render per klip. */
    private var baseRows = emptyList<Int>()
    /** Sisa klip yang ditempel di atas gambar dasar; null = semua trek tambahan. */
    private var overlayLayers: List<VideoLayers.Layer>? = null

    /**
     * Susun semua trek dengan aturan yang sama: klip paling belakang jadi gambar dasar.
     * Klip yang diperkecil, digeser, diputar, dipotong tepi, atau pudar tetap ditempel,
     * supaya hasilnya sama dengan pratinjau.
     */
    private fun arrangeTracks(parts: List<EditParts.Part>, total: Long): List<EditParts.Part> {
        val layers = VideoLayers.stack(this)
        val levels = layers.map { it.row }.distinct()
        val spans = layers.map { it.shown(total, VideoLayers.length(this, it)) }
        val choice = EditSettings.load(this)
        val first = videoRatio(sources[parts.firstOrNull()?.source ?: 0])
        val ratio = EditCanvas.frameRatio(choice, first).takeIf { it > 0 } ?: (16f / 9)

        /** Klip trek tambahan di rentang [start]..[end] sebagai bagian biasa. */
        fun asPart(i: Int, start: Long, end: Long, source: Int): EditParts.Part? {
            val l = layers[i]
            val clip = TrackMove.Clip(
                l.x, l.y, l.size, l.volume, l.rotation, l.flip, l.brightness, l.contrast, l.saturation, l.speed,
                end - start, l.piece.offset + start - spans[i].startIn(total), "",
                l.angle, l.cropLeft, l.cropTop, l.cropRight, l.cropBottom, l.style,
            )
            val frame = TrackMove.Frame(ratio, videoRatio(l.uri), choice.crop)
            return TrackMove.toPart(clip, frame, source, VideoLayers.duration(this, l.uri))
        }

        val shown = parts.indices.map {
            val start = EditParts.offset(parts, it)
            Tracks.Shown(0, start, start + parts[it].length)
        } + layers.indices.map { i ->
            val l = layers[i]
            val start = spans[i].startIn(total)
            val end = spans[i].endIn(total)
            val look = asPart(i, start, end, 0)?.look
            val full = look != null && look.plain && !look.trimmed && look.rotation == 0 && !l.fade
            Tracks.Shown(1 + levels.indexOf(l.row), start, end, full)
        }

        val result = ArrayList<EditParts.Part>()
        val rows = ArrayList<Int>()
        val above = ArrayList<VideoLayers.Layer>()
        var end = 0L
        for (piece in Tracks.arrange(shown).sortedBy { it.start }) {
            val i = piece.clip - parts.size
            var part: EditParts.Part? = null
            var row = Layers.VIDEO
            if (i < 0) {
                // Klip di level 0 selalu utuh; yang ditambahkan di sini hanya sekali.
                if (piece.start == shown[piece.clip].start) part = parts[piece.clip]
            } else if (piece.base && piece.end - piece.start >= EditParts.MIN_GAP_MS) {
                var source = sources.indexOf(layers[i].uri)
                if (source < 0) {
                    sources = sources + layers[i].uri
                    source = sources.lastIndex
                }
                part = asPart(i, piece.start, piece.end, source)
                row = layers[i].row
            } else if (!piece.base) {
                val l = layers[i]
                val moved = piece.start - spans[i].startIn(total)
                above += l.copy(
                    piece = l.piece.copy(span = Span(piece.start, piece.end), offset = l.piece.offset + moved),
                    fade = l.fade && moved == 0L,
                )
            }
            if (part != null) {
                result += part.copy(at = if (piece.start > end) piece.start else -1)
                rows += row
                end = maxOf(end, piece.start) + part.length
            }
        }
        baseRows = rows
        overlayLayers = above.sortedBy { levels.indexOf(it.row) }
        return result
    }

    private fun prepareEdit(raw: String, perClip: Boolean, only: Int): String? {
        baseRows = emptyList()
        overlayLayers = null
        val video = ProjectFiles.prefs(this).getString(ProjectFiles.KEY_VIDEO, null)
            ?: return "Gagal: video sumber tidak ditemukan."
        source = Uri.parse(video)
        val parts = EditParts.parse(raw)
        // Teks kosong berarti Video 1 dikosongkan; yang lain berarti simpanannya rusak.
        fullLength = timelineLength(this, parts)
        if ((parts.isEmpty() && raw.isNotEmpty()) || fullLength <= 0) return "Gagal: tidak ada bagian video."
        sources = EditSettings.sources(this)
        timeline = parts
        if (parts.any { p -> p.source !in sources.indices || p.cells.any { it.source !in sources.indices } }) return "Gagal: salah satu video sumber tidak ditemukan."
        // Untuk editor, startMs = letak awal hasil ini di garis waktu.
        jobs = if (perClip && only in parts.indices) {
            // Hanya blok yang dipilih; klip gabungan tetap satu blok.
            val block = EditParts.block(parts, only)
            listOf(
                Job(
                    source, EditParts.offset(parts, block.first), null,
                    parts = EditParts.alone(parts, block), label = "klip${block.first + 1}",
                ),
            )
        } else if (perClip) {
            // Klip gabungan dirender sebagai satu file.
            parts.indices.filter { EditParts.block(parts, it).first == it }.map { i ->
                val block = EditParts.block(parts, i)
                Job(source, EditParts.offset(parts, i), null, parts = EditParts.alone(parts, block))
            }
        } else {
            // Ekspor penuh: semua trek disusun bersama, tidak berpatokan pada Video 1.
            timeline = arrangeTracks(parts, fullLength)
            listOf(Job(source, 0L, null, parts = timeline))
        }
        return null
    }

    private fun prepareFinal(path: String): String? {
        // Baca ulang dan validasi lagi: eksekutor tidak menebak.
        val session = PlannerInputStore.loadInput(File(filesDir, PlannerInputStore.INPUT_FILE))
        val planFile = File(filesDir, PlannerInputStore.PLAN_FILE)
        val plan = if (planFile.isFile) (PlanJson.decode(planFile.readText()) as? DecodeResult.Ok)?.plan else null
        if (session == null || session.videoUri.isEmpty() || plan == null ||
            PlanValidator.validate(plan, session.videoDurationMs) != ValidationResult.Ok
        ) {
            return "Gagal: rencana render tidak ditemukan."
        }
        source = Uri.parse(session.videoUri)
        captionText = CaptionText.file(plan)
        val file = ClipStore.available(this).firstOrNull { it.file == path }
            ?: return "Gagal: file klip tidak ditemukan. Render ulang di Motong."
        val clips = plan.clips.filter { it.startMs == file.startMs && it.endMs == file.endMs }.ifEmpty {
            plan.clips.filter { it.startMs >= file.startMs && it.endMs <= file.endMs }
        }
        jobs = clips.map { clip ->
            val whole = clip.startMs == file.startMs && clip.endMs == file.endMs
            Job(
                Uri.parse(file.file), clip.startMs,
                if (whole) null else (clip.startMs - file.startMs)..(clip.endMs - file.startMs),
                clip = clip,
            )
        }
        return if (jobs.isEmpty()) "Gagal: klip ini tidak ada di rencana." else null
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
        if (index >= jobs.size) {
            val seconds = (SystemClock.elapsedRealtime() - startedAt) / 1000
            val note = if (captionText.isNotEmpty() && !saveCaption()) " caption.txt gagal disimpan." else ""
            return finish("Selesai dalam $seconds dtk.$note")
        }
        val job = jobs[index]
        val temp = tempFile()
        temp.delete()
        report(-1)

        try {
            val builder = MediaItem.Builder().setUri(job.input)
            job.trim?.let {
                builder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(it.first)
                        .setEndPositionMs(it.last)
                        .build(),
                )
            }
            val maker = Transformer.Builder(this)
            if (job.parts != null) {
                maker.setVideoMimeType(MimeTypes.VIDEO_H264)
                val choice = EditSettings.load(this)
                val size = outputSize(job.parts) ?: sourceSize(sources[job.parts.firstOrNull()?.source ?: 0])
                val bitrate = EditCanvas.bitrate(choice.quality, size.first, size.second)
                if (bitrate > 0) {
                    maker.setEncoderFactory(
                        DefaultEncoderFactory.Builder(this)
                            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                            .build(),
                    )
                }
            }
            val t = maker
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        transformer = null
                        save(temp, job)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        transformer = null
                        finish("Gagal merender: ${exportException.errorCodeName}")
                    }
                })
                .build()
            transformer = t
            val parts = job.parts
            if (parts == null) {
                val flowed = flowComposition(builder.build(), job)
                if (flowed != null) t.start(flowed, temp.absolutePath)
                else t.start(editedItem(builder.build(), job), temp.absolutePath)
            } else {
                val output = outputSize(parts)
                // Lama seluruh garis waktu, juga saat hanya satu klip yang dirender.
                val timelineLength = fullLength
                val segments = EditParts.segments(parts, lengthOf(parts))
                val gapped = segments.any { it.part < 0 }
                // Ukuran gambar pengisi celah harus sama dengan ukuran video hasil.
                val frame = output ?: sourceSize(sources[parts.firstOrNull()?.source ?: 0]).let {
                    if (it.first > 0 && it.second > 0) it else 720 to 1280
                }
                val items = segments.map { segment ->
                    val index = segment.part
                    if (index < 0) {
                        val image = black(frame)
                        val item = MediaItem.Builder().setUri(image).setImageDurationMs(segment.length).build()
                        // Teks, gambar, dan trek lain tetap tampil di atas celah.
                        editedItem(
                            item, job, EditParts.Look(), frame, image, job.startMs + segment.start,
                            part = EditParts.Part(0, segment.length), total = timelineLength, gap = true,
                        )
                    } else {
                        val it = parts[index]
                        val item = MediaItem.Builder().setUri(sources[it.source]).setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(it.startMs)
                                .setEndPositionMs(it.endMs)
                                .build(),
                        ).build()
                        editedItem(item, job, it.look, output, sources[it.source], job.startMs + segment.start, Transitions.effects(parts, index), it, timelineLength, track = baseRows.getOrElse(index) { Layers.VIDEO })
                    }
                }
                val sequences = mutableListOf(EditedMediaItemSequence(items))
                val length = lengthOf(parts)
                // Tiap klip audio satu trek: hening sampai waktunya, lalu potongan file yang dipakai.
                for (layer in Layers.audio(this)) {
                    val volume = Layers.loudness(this, layer)
                    if (!Layers.on(this, layer.row) || volume == 0) continue
                    val (lead, pieces) = AudioCut.segments(
                        layer.piece, job.startMs, job.startMs + length, timelineLength,
                        Layers.length(this, layer.uri), layer.music,
                    ) ?: continue
                    val chain = ArrayList<EditedMediaItem>()
                    if (lead > 0) chain += EditedMediaItem.Builder(MediaItem.fromUri(silence(lead))).build()
                    for ((from, to) in pieces) {
                        val media = MediaItem.Builder().setUri(layer.uri).setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(to).build(),
                        ).build()
                        chain += EditedMediaItem.Builder(media)
                            .setRemoveVideo(true)
                            .setEffects(Effects(Layers.gain(volume), emptyList()))
                            .build()
                    }
                    sequences += EditedMediaItemSequence(chain)
                }
                // Suara video tambahan: hening sampai klipnya mulai, lalu bagian file yang dipakai.
                // Suara klip yang jadi gambar dasar sudah ikut di urutan utama.
                for (layer in overlayLayers ?: VideoLayers.stack(this)) {
                    val volume = Layers.volume(this, layer.row) * layer.volume / 100
                    if (volume == 0 || !hasAudio(layer.uri)) continue
                    val (lead, pieces) = AudioCut.segments(
                        layer.piece, job.startMs, job.startMs + length, timelineLength,
                        VideoLayers.length(this, layer), false,
                    ) ?: continue
                    val chain = ArrayList<EditedMediaItem>()
                    if (lead > 0) chain += EditedMediaItem.Builder(MediaItem.fromUri(silence(lead))).build()
                    for ((from, to) in pieces) {
                        val media = MediaItem.Builder().setUri(layer.uri).setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from * layer.speed / 100).setEndPositionMs(to * layer.speed / 100).build(),
                        ).build()
                        chain += EditedMediaItem.Builder(media).setRemoveVideo(true)
                            .setEffects(Effects(
                                buildList<AudioProcessor> {
                                    if (layer.speed != 100) add(SonicAudioProcessor().apply { setSpeed(layer.speed / 100f) })
                                    addAll(Layers.gain(volume))
                                },
                                emptyList(),
                            )).build()
                    }
                    sequences += EditedMediaItemSequence(chain)
                }
                // Suara potongan layar bagi: tiap potongan satu trek, didahului hening sampai bagiannya mulai.
                if (Layers.on(this, Layers.VIDEO)) parts.forEachIndexed { index, part ->
                    for (cell in part.cells) {
                        val volume = Layers.volume(this, Layers.VIDEO) * cell.look.volume / 100
                        val uri = sources[cell.source]
                        if (volume == 0 || !hasAudio(uri)) continue
                        val end = minOf(cell.endMs, cell.startMs + part.length * cell.look.speed / 100)
                        val media = MediaItem.Builder().setUri(uri).setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(cell.startMs).setEndPositionMs(end).build(),
                        ).build()
                        val processors = ArrayList<AudioProcessor>()
                        if (cell.look.speed != 100) processors += SonicAudioProcessor().apply { setSpeed(cell.look.speed / 100f) }
                        processors.addAll(Layers.gain(volume))
                        val chain = ArrayList<EditedMediaItem>()
                        val before = EditParts.offset(parts, index)
                        if (before > 0) chain += EditedMediaItem.Builder(MediaItem.fromUri(silence(before))).build()
                        chain += EditedMediaItem.Builder(media).setRemoveVideo(true)
                            .setEffects(Effects(processors, emptyList())).build()
                        sequences += EditedMediaItemSequence(chain)
                    }
                }
                val composition = Composition.Builder(sequences)
                // Video tambahan bisa saja tidak bersuara, jadi trek suara dipaksa ada.
                val mixed = parts.map { it.source }.distinct().size > 1
                if (gapped || mixed || baseRows.any { it != Layers.VIDEO } || sequences.size > 1 || !Layers.on(this, Layers.VIDEO)) composition.experimentalSetForceAudioTrack(true)
                t.start(composition.build(), temp.absolutePath)
            }
        } catch (e: Exception) {
            transformer = null
            finish("Gagal merender: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * Tahap final dengan alur klip: [gambar awal] [cuplikan] [isi klip], beserta tulisan hook dan penutup.
     * null = klip ini tidak memakai alur.
     */
    private fun flowComposition(media: MediaItem, job: Job): Composition? {
        val clip = job.clip ?: return null
        if (ProjectType.editor(this)) return null
        val flow = ClipFlowStore.load(this)
        val image = ClipFlowStore.imageFor(this, clip.startMs)
        val length = clip.endMs - clip.startMs
        val hook = if (flow.hook == ClipFlow.HOOK_TEXT) flow.hookText.ifBlank { clip.contextText } else ""
        val closing = if (flow.closing) flow.closingText else ""
        val teaser = flow.teaserMs(length)
        if (image == null && hook.isBlank() && closing.isBlank() && teaser == 0L) return null

        val items = ArrayList<EditedMediaItem>()
        var inserted = false
        if (image != null && flow.thumbInsert) {
            val (w, h) = sourceSize(job.input).let { if (it.first > 0 && it.second > 0) it else 720 to 1280 }
            val file = ClipFlowStore.coverFile(this, image, w, h) ?: error("gambar awal tidak terbaca")
            val still = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(flow.thumbMs).build()
            items += EditedMediaItem.Builder(still).setDurationUs(flow.thumbMs * 1000).setFrameRate(30).build()
            inserted = true
        }
        // Gambar yang menimpa dipasang di potongan video paling depan, di atas tulisan lain.
        val cover = if (image != null && !flow.thumbInsert) {
            FlowOverlay(this, 0, flow.thumbMs, ClipFlow.THUMB, image = image)
        } else null
        if (teaser > 0) {
            val at = flow.teaserStart(ClipFlowStore.teaser(this, clip.startMs) ?: 0L, length)
            val begin = (job.trim?.first ?: 0L) + at
            val part = MediaItem.Builder().setUri(job.input).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(begin).setEndPositionMs(begin + teaser).build(),
            ).build()
            items += editedItem(part, job, extra = listOfNotNull(cover), subtitleFrom = at)
        }
        val extra = ArrayList<TextureOverlay>()
        if (hook.isNotBlank()) extra += FlowOverlay(this, 0, minOf(flow.hookMs, length), ClipFlow.HOOK, hook)
        if (closing.isNotBlank()) {
            extra += FlowOverlay(this, length - minOf(flow.closingMs, length), Long.MAX_VALUE, ClipFlow.CLOSING, closing)
        }
        if (teaser == 0L && cover != null) extra += cover
        items += editedItem(media, job, extra = extra)

        val composition = Composition.Builder(listOf(EditedMediaItemSequence(items)))
        // Gambar tidak bersuara, jadi trek suara dipaksa ada sejak awal.
        if (inserted) composition.experimentalSetForceAudioTrack(true)
        return composition.build()
    }

    /** Gambar, animasi, dan teks pada waktunya masing-masing; trek paling atas digambar terakhir. */
    private fun timedOverlays(offset: Long, speed: Int, length: Long, total: Long): List<TextureOverlay> {
        val result = ArrayList<TextureOverlay>()
        // Hanya gambar yang tampil di bagian ini yang dibaca, supaya render per klip hemat RAM.
        val images = Ornaments.load(this) { TimeWindow(it.span, offset, speed, total).touches(length) }
        val fx = Fx.all(this)
        for (track in Layers.overlayOrder(this).reversed()) {
            if (!Layers.on(this, track)) continue
            if (Layers.kind(track) == Layers.TEXT) {
                for (id in HeaderText.ids(this).filter { HeaderText.row(this, it) == track }) {
                    val header = HeaderLayout.lines(HeaderText.load(this, id), "")
                    val span = HeaderText.span(this, id)
                    val window = TimeWindow(span, offset, speed, total)
                    if (header.isNotEmpty() && window.touches(length)) {
                        result += HeaderOverlay(
                            this, header, window, HeaderText.anim(this, id),
                            span.endIn(total) - span.startIn(total), id, fx[Fx.textKey(id)], HeaderText.preset(this, id),
                        )
                    }
                }
            } else {
                for (item in images.filter { it.track == track }) {
                    val window = TimeWindow(item.span, offset, speed, total)
                    if (window.touches(length)) result += OrnamentOverlay(
                        item, window, fx[Ornaments.source(item.uri)],
                        item.span.endIn(total) - item.span.startIn(total),
                    )
                }
            }
        }
        return result
    }

    /** Bagian file tambahan yang jatuh di [start, start + length]; null bila filenya sudah habis. */
    private fun window(uri: Uri, start: Long, length: Long): MediaItem.ClippingConfiguration? {
        val builder = MediaItem.ClippingConfiguration.Builder()
        if (start > 0) {
            val reader = android.media.MediaMetadataRetriever()
            val duration = try {
                reader.setDataSource(this, uri)
                reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } catch (_: Exception) {
                0L
            } finally {
                reader.release()
            }
            if (start >= duration) return null
            builder.setStartPositionMs(start).setEndPositionMs(minOf(duration, start + length))
        } else {
            builder.setEndPositionMs(length)
        }
        return builder.build()
    }

    /** File WAV hening (48 kHz stereo) sepanjang [ms]. */
    private fun silence(ms: Long): Uri = Uri.fromFile(silenceFile(cacheDir, ms))

    /** Gambar hitam seukuran hasil, pengisi celah di Video 1. */
    private fun black(size: Pair<Int, Int>): Uri {
        val file = File(cacheDir, "hitam_${size.first}x${size.second}.png")
        if (!file.exists()) {
            val bitmap = android.graphics.Bitmap.createBitmap(size.first, size.second, android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.BLACK)
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        return Uri.fromFile(file)
    }

    private fun hasAudio(uri: Uri): Boolean {
        val reader = android.media.MediaMetadataRetriever()
        return try {
            reader.setDataSource(this, uri)
            reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
        } catch (_: Exception) {
            false
        } finally {
            reader.release()
        }
    }

    private fun editedItem(
        media: MediaItem,
        job: Job,
        look: EditParts.Look = EditParts.Look(),
        output: Pair<Int, Int>? = null,
        from: Uri = source,
        offset: Long = 0,
        transition: List<Effect> = emptyList(),
        part: EditParts.Part? = null,
        total: Long = 0,
        extra: List<TextureOverlay> = emptyList(),
        subtitleFrom: Long = 0,
        /** Celah: [media] berupa gambar hitam tanpa suara. */
        gap: Boolean = false,
        /** Trek asal klip; volume dan nyala/mati mengikuti trek ini. */
        track: Int = Layers.VIDEO,
    ): EditedMediaItem {
        val edited = EditedMediaItem.Builder(media)
        if (gap) edited.setDurationUs((part?.length ?: 0L) * 1000).setFrameRate(30)
        val effects = ArrayList<Effect>()
        val overlays = ArrayList<TextureOverlay>()
        val clip = job.clip
        if (clip == null) {
            // Tahap potong dan editor: bingkai dulu, baru gambar, supaya letaknya dihitung dari video hasil.
            val editor = job.parts != null
            val split = part?.takeIf { it.cells.isNotEmpty() && output != null }
            // Di layar bagi, ukuran dan geser berlaku di dalam kotak, bukan untuk seluruh bingkai.
            val picture = if (split == null) look else look.copy(scaleX = 100, scaleY = 100, angle = 0, style = 0, moveX = 0, moveY = 0, cropLeft = 0, cropTop = 0, cropRight = 0, cropBottom = 0)
            effects.addAll(
                if (editor) pictureEffects(picture, output, from, part?.let { it.endMs - it.startMs } ?: 0L, split == null, track)
                else frameEffects(),
            )
            if (split != null && output != null) {
                val content = contentRatio(split.look, output, from)
                effects += OverlayEffect(listOf(SplitHostMask(split.look, content)))
                effects += splitHost(split, content)
                if (Layers.on(this, track)) {
                    val boxes = SplitLayout.boxes(split.cells.size + 1, split.layout)
                    split.cells.forEachIndexed { i, cell ->
                        overlays += SplitOverlay(this, sources[cell.source], cell, boxes[i + 1], split.look.speed)
                    }
                }
                // Layar bagi: nuansa dipasang sesudah semua potongan tersusun.
                if (split.look.style != 0 && Layers.on(this, track)) {
                    overlays.chunked(8).forEach { effects += OverlayEffect(it) }
                    overlays.clear()
                    effects += StyleFx.effect(split.look.style)
                }
            }
            if (!editor) {
                // Waktu gambar mengikuti panjang klip yang sedang dipotong.
                val clipLength = job.trim?.let { it.last - it.first } ?: 0L
                Ornaments.load(this).forEach { item ->
                    if (clipLength <= 0) overlays += OrnamentOverlay(item)
                    else TemplateSpan.resolve(item.span, clipLength)?.let {
                        val window = TimeWindow(Span(it.first, it.last), 0, 100, clipLength)
                        overlays += OrnamentOverlay(item, window)
                    }
                }
            } else {
                // Hanya klip yang kena bagian ini yang dibuka, supaya hemat RAM.
                val end = offset + (part?.length ?: 0L)
                (overlayLayers ?: VideoLayers.stack(this)).forEach {
                    val span = it.shown(total, VideoLayers.length(this, it))
                    if (span.start < end && span.end > offset) overlays += LayerOverlay(this, it, offset, look.speed, total)
                }
                overlays += timedOverlays(offset, look.speed, part?.length ?: 0L, total)
            }
        } else {
            // Tahap final: bingkai dan gambar sudah ada di file klip.
            val header = HeaderLayout.lines(HeaderText.load(this), clip.contextText)
            if (clip.subtitles.isNotEmpty()) {
                val style = SubtitleStyle.load(this)
                val position = HeaderLayout.subtitlePosition(
                    style.position,
                    header.isNotEmpty() && SubtitleStyle.load(this, SubtitleStyle.HEADER).position == Placement.TOP,
                )
                overlays += SubtitleOverlay(this, clip, style.copy(position = position), subtitleFrom)
            }
            val clipLength = clip.endMs - clip.startMs
            if (header.isNotEmpty()) overlays += HeaderOverlay(this, header)
            for (id in HeaderText.ids(this).drop(1)) {
                val more = HeaderLayout.lines(HeaderText.load(this, id), "")
                val range = TextTiming.range(this, id, clipLength)
                if (more.isNotEmpty() && range != null) {
                    overlays += HeaderOverlay(
                        this, more, TextTiming.window(clipLength, range, subtitleFrom), HeaderText.anim(this, id),
                        range.last - range.first, id, Fx.all(this)[Fx.textKey(id)], HeaderText.preset(this, id),
                    )
                }
            }
            overlays.addAll(extra)
        }
        // Satu OverlayEffect punya batas jumlah tempelan, jadi dipecah per 8.
        overlays.chunked(8).forEach { effects += OverlayEffect(it) }
        // Volume dan bisu suara asli hanya berlaku untuk ekspor editor.
        effects.addAll(transition)
        val editing = job.parts != null && !gap
        val audio = ArrayList<AudioProcessor>()
        if (editing) {
            if (look.speed != 100) {
                effects += SpeedChangeEffect(look.speed / 100f)
                audio += SonicAudioProcessor().apply { setSpeed(look.speed / 100f) }
            }
            audio.addAll(Layers.gain(Layers.volume(this, track) * look.volume / 100))
        }
        if (editing && !Layers.on(this, track)) edited.setRemoveAudio(true)
        if (effects.isNotEmpty() || audio.isNotEmpty()) edited.setEffects(Effects(audio, effects))
        return edited.build()
    }

    /** Editor: putar dan balik, potong ke kanvas, warna, lalu ukuran hasil. */
    /** Tepi yang dipotong ditutup hitam. */
    private class EdgeMask(private val look: EditParts.Look) : androidx.media3.effect.BitmapOverlay() {
        private lateinit var bitmap: android.graphics.Bitmap
        override fun configure(videoSize: androidx.media3.common.util.Size) {
            super.configure(videoSize)
            val w = videoSize.width
            val h = videoSize.height
            bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.BLACK)
            val keep = android.graphics.Paint().apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            }
            canvas.drawRect(
                w * look.cropLeft / 100f, h * look.cropTop / 100f,
                w - w * look.cropRight / 100f, h - h * look.cropBottom / 100f, keep,
            )
        }
        override fun getBitmap(presentationTimeUs: Long) = bitmap
    }

    private fun reposition(look: EditParts.Look) = object : androidx.media3.effect.MatrixTransformation {
        private var aspect = 1f
        override fun configure(inputWidth: Int, inputHeight: Int): androidx.media3.common.util.Size {
            aspect = inputWidth.toFloat() / inputHeight
            return androidx.media3.common.util.Size(inputWidth, inputHeight)
        }
        override fun getMatrix(presentationTimeUs: Long) = android.graphics.Matrix().apply {
            postScale(aspect * look.scaleX / 100f, look.scaleY / 100f)
            postRotate(-look.angle.toFloat())
            postScale(1f / aspect, 1f)
            postTranslate(look.moveX / 50f, -look.moveY / 50f)
        }
    }

    private fun cameraMotion(kind: Int, length: Long) = object : androidx.media3.effect.MatrixTransformation {
        private var first = -1L
        override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
            if (first < 0) first = presentationTimeUs
            val pose = CameraMotion.at(kind, (presentationTimeUs - first) / 1000, length)
            return android.graphics.Matrix().apply {
                postScale(pose.scale, pose.scale)
                postTranslate(pose.x * 2f, -pose.y * 2f)
            }
        }
    }

    private fun pictureEffects(
        look: EditParts.Look, output: Pair<Int, Int>?, from: Uri, length: Long, backdrop: Boolean, track: Int,
    ): List<Effect> {
        val effects = ArrayList<Effect>()
        if (look.rotation != 0 || look.flip) {
            effects += ScaleAndRotateTransformation.Builder()
                .setScale(if (look.flip) -1f else 1f, 1f)
                // Media3 memutar berlawanan jarum jam.
                .setRotationDegrees(((360 - look.rotation) % 360).toFloat())
                .build()
        }
        val choice = EditSettings.load(this)
        var ratio = videoRatio(from)
        if (look.rotation % 180 != 0 && ratio > 0f) ratio = 1f / ratio
        if (choice.crop && choice.ratio != 0 && ratio > 0f) {
            val target = EditCanvas.frameRatio(choice, ratio)
            val area = EditCanvas.cropArea(ratio, target, choice.position / 100f)
            effects += Crop(area.left, area.right, area.bottom, area.top)
        }
        // Trek video dimatikan: gambar video jadi hitam, gambar dan teks tetap ada.
        if (!Layers.on(this, track)) effects += Brightness(-1f)
        // Warna sebelum ukuran hasil, supaya bilah hitam tetap hitam.
        if (look.brightness != 0) effects += Brightness(look.brightness / 100f)
        if (look.contrast != 0) effects += Contrast(look.contrast / 100f)
        if (look.saturation != 0) {
            effects += HslAdjustment.Builder().adjustSaturation(look.saturation.toFloat()).build()
        }
        // Nuansa sebelum bilah hitam ditambahkan.
        if (look.style != 0 && Layers.on(this, track)) effects += StyleFx.effect(look.style)
        if (look.trimmed) effects += OverlayEffect(listOf(EdgeMask(look)))
        if (!look.plain) effects += reposition(look)
        if (look.motion != 0) effects += cameraMotion(look.motion, length)
        if (output != null) {
            val fit = Presentation.createForWidthAndHeight(output.first, output.second, Presentation.LAYOUT_SCALE_TO_FIT)
            // Latar hanya untuk kanvas dengan isi "video utuh".
            val kind = if (backdrop && choice.ratio != 0 && !choice.crop && Layers.on(this, track)) Backdrop.kind(this)
            else Backdrop.BLACK
            val photo = if (kind == Backdrop.PHOTO) Backdrop.photo(this) else null
            if (kind == Backdrop.VIDEO) effects += Backdrop.BlurredVideo(output.first, output.second)
            else {
                effects += fit
                if (photo != null && ratio > 0f) {
                    effects += OverlayEffect(listOf(Backdrop.Photo(photo, ratio, output.first, output.second)))
                }
            }
        }
        return effects
    }

    /** Rasio video utama di dalam bingkai hasil, sesudah diputar dan dipotong kanvas. */
    private fun contentRatio(look: EditParts.Look, output: Pair<Int, Int>, from: Uri): Float {
        val choice = EditSettings.load(this)
        var ratio = videoRatio(from)
        if (ratio <= 0f) return output.first.toFloat() / output.second
        if (look.rotation % 180 != 0) ratio = 1f / ratio
        return if (choice.crop && choice.ratio != 0) EditCanvas.frameRatio(choice, ratio) else ratio
    }

    private fun outputSize(parts: List<EditParts.Part>): Pair<Int, Int>? {
        // "Asli" mengikuti video pada bagian pertama.
        val (width, height) = sourceSize(sources[parts.firstOrNull()?.source ?: 0])
        // Ukuran semua bagian harus sama: berlaku juga bila videonya berbeda atau ada yang diputar.
        val fixed = parts.any { it.look.rotation % 180 != 0 || it.cells.isNotEmpty() } || parts.map { it.source }.distinct().size > 1 ||
            baseRows.any { it != Layers.VIDEO }
        return EditCanvas.size(EditSettings.load(this), width, height, fixed)
    }

    /** Lebar dan tinggi video sumber sebagaimana ditampilkan; 0 bila tidak terbaca. */
    private fun sourceSize(uri: Uri): Pair<Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            fun read(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
            val w = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0) h to w else w to h
        } catch (_: Exception) {
            0 to 0
        } finally {
            retriever.release()
        }
    }

    private fun frameEffects(): List<Effect> {
        val mode = FrameSettings.mode(this)
        if (mode == Framing.ORIGINAL) return emptyList()
        val fit = Presentation.createForWidthAndHeight(Framing.WIDTH, Framing.HEIGHT, Presentation.LAYOUT_SCALE_TO_FIT)
        if (mode == Framing.FIT) {
            val shape = videoRatio()
            if (Backdrop.kind(this) == Backdrop.VIDEO) return listOf(Backdrop.BlurredVideo())
            val photo = Backdrop.photo(this)
            if (Backdrop.kind(this) == Backdrop.PHOTO && photo != null && shape > 0f) {
                return listOf(fit, OverlayEffect(listOf(Backdrop.Photo(photo, shape))))
            }
            return listOf(fit)
        }
        val ratio = videoRatio()
        if (ratio <= 0f) return listOf(fit)
        val area = Framing.cropArea(ratio, FrameSettings.position(this) / 100f)
        return listOf(Crop(area.left, area.right, area.bottom, area.top), fit)
    }

    /** Lebar/tinggi video sumber setelah rotasi; 0 bila tidak terbaca. */
    private fun videoRatio(uri: Uri = source): Float {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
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
    private fun save(temp: File, job: Job) {
        Thread {
            val name = if (job.parts != null) {
                if (job.label != null) "edit_${stamp}_${job.label}.mp4" else if (jobs.size > 1) "edit_${stamp}_klip${index + 1}.mp4" else "edit_$stamp.mp4"
            } else {
                val range = "${fileTime(job.startMs)}-${fileTime(job.cut?.endMs ?: job.clip!!.endMs)}"
                val prefix = if (job.cut != null) "potongan" else "klip"
                "${prefix}_${range}_$stamp.mp4"
            }
            val saved = copyToGallery(temp, name)
            temp.delete()
            ui.post {
                if (!active) return@post
                val recorded = saved != null &&
                    (job.cut == null || ClipStore.add(this, job.cut.copy(file = saved.toString()), replaced))
                if (!recorded) return@post finish("Gagal menyimpan klip. Cek ruang penyimpanan.")
                // Hasil editor didaftarkan supaya bisa dipilih di Transkripsi.
                job.parts?.let { done ->
                    val record = dev.cukurmantep.plan.RenderedClip(
                        ClipStore.videoKey(this, source), job.startMs, job.startMs + lengthOf(done), "Editor",
                        saved.toString(), project = ProjectLibrary.activeId(this),
                    )
                    ClipStore.add(this, record, emptySet())
                }
                if (job.cut == null && job.parts == null) ClipStore.markDone(this, job.input.toString(), "1")
                done++
                index++
                exportNext()
            }
        }.start()
    }

    private fun fileTime(ms: Long) = CutList.time(ms).replace(':', '.')

    private fun copyToGallery(file: File, name: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/$sub")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        var target: Uri? = null
        return try {
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = contentResolver.insert(collection, values) ?: return null
            target = uri
            val output = contentResolver.openOutputStream(uri) ?: error("tidak bisa menulis")
            output.use { out -> file.inputStream().use { it.copyTo(out) } }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            target?.let { runCatching { contentResolver.delete(it, null, null) } }
            null
        }
    }

    /** caption_<waktu>.txt di folder yang sama dengan klip. */
    private fun saveCaption(): Boolean = try {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "caption_$stamp.txt")
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/$sub")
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
        if (index >= jobs.size) return
        val suffix = if (percent >= 0) " $percent%" else ""
        val text = if (cutting) "Memotong klip...$suffix" else if (jobs[index].parts != null && jobs.size > 1) "Render klip ${index + 1}/${jobs.size}...$suffix" else if (jobs[index].parts != null) "Mengekspor video...$suffix" else "Render final ${index + 1}/${jobs.size}...$suffix"
        ExportState.text = text
        ExportState.percent = (index * 100 + percent.coerceAtLeast(0)) / jobs.size
        manager().notify(NOTIF_ID, progressNotification(text, percent))
    }

    private fun finish(message: String) {
        if (!active) return
        active = false
        ui.removeCallbacks(tick)
        transformer = null
        tempFile().delete()
        val text = if (done > 0) "$message $done klip tersimpan di $folder/$sub." else message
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
        // Kembali ke layar yang terakhir dibuka.
        packageManager.getLaunchIntentForPackage(packageName)!!.setPackage(null),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(text: String, percent: Int): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("CukurMantep sedang merender")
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

    companion object {
        const val EXTRA_CUT_START = "cut_start"
        const val EXTRA_CUT_END = "cut_end"
        const val EXTRA_CUT_TITLE = "cut_title"
        const val EXTRA_REPLACED = "replaced"
        const val EXTRA_FILE = "clip_file"
        const val EXTRA_EDIT = "edit_parts"
        const val EXTRA_PER_CLIP = "per_clip"
        const val EXTRA_BLOCK = "block"
        private const val CHANNEL_ID = "proses"
        private const val NOTIF_ID = 3
        private const val DONE_ID = 4
        private const val MAX_WAKE_MS = 2L * 60 * 60 * 1000
    }
}
