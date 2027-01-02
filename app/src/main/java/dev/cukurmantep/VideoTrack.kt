package dev.cukurmantep

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import dev.cukurmantep.plan.CameraMotion
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.SplitLayout
import dev.cukurmantep.plan.TrackPlayback

/**
 * Cetakan satu trek video di editor: isinya, pilihannya, pemutarnya, dan gambarnya di pratinjau.
 * Semua trek memakai kode ini; yang membedakan hanya [id].
 */
class VideoTrack(
    val id: Int,
    private val context: Context,
    private val screen: VideoPreview,
    val layer: VideoLayer,
) {
    var history = EditParts.History(emptyList())
    /** Nomor bagian yang dipilih. */
    var selected = 0
    /** Pengaturan potongan yang sedang diseret, belum disimpan. */
    var draft: EditParts.Part? = null

    private val player = ExoPlayer.Builder(context).build()
    /** Ruas yang sedang dimuat di pemutar; urutannya sama dengan daftar putarnya. */
    private var segments = emptyList<EditParts.Segment>()
    private var loaded = emptyList<Triple<Int, Long, Long>>()
    private var shown: EditParts.Look? = null

    /** Dipanggil saat pemutar pindah ruas, ukuran video diketahui, atau pemutar gagal. */
    var onItemChanged: () -> Unit = {}
    var onRatio: (Float) -> Unit = {}
    var onError: (String) -> Unit = {}

    init {
        player.setVideoTextureView(layer.texture)
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) = onItemChanged()

            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0) return
                onRatio(size.width * size.pixelWidthHeightRatio / size.height)
            }

            override fun onPlayerError(error: PlaybackException) = onError(error.errorCodeName)
        })
    }

    val parts: List<EditParts.Part> get() = history.parts

    private val on get() = Layers.on(context, id)
    private val volume get() = if (on) Layers.volume(context, id) / 100f else 0f

    fun read(): List<EditParts.Part>? = TrackStore.parts(context, id)

    fun save() = TrackStore.setParts(context, id, parts)

    /** Isi baru dari penyimpanan: riwayat dan tampilan diulang dari awal. */
    fun reset(parts: List<EditParts.Part>) {
        history = EditParts.History(parts)
        selected = 0
        loaded = emptyList()
        shown = null
    }

    /**
     * Samakan daftar putar dengan ruas garis waktu. Bila daftarnya berubah, [before] dipanggil
     * untuk membaca posisi dan menjeda, lalu [after] melanjutkan di posisi itu.
     * [hasVideo] false = proyek belum punya video.
     */
    fun load(hasVideo: Boolean, sources: List<Uri>, length: Long, before: () -> Long, after: (Long) -> Unit) {
        // Trek tanpa klip tidak memuat apa pun, supaya trek kosong tidak memakan memori.
        val playable = hasVideo && parts.isNotEmpty()
        val next = if (playable) EditParts.segments(parts, length) else emptyList()
        val ranges = TrackPlayback.ranges(parts, next)
        if (!playable) {
            player.clearMediaItems()
            segments = next
        } else if (ranges != loaded || player.mediaItemCount != ranges.size) {
            // Posisi dibaca dengan daftar lama, sebelum diganti.
            val at = before()
            segments = next
            player.setMediaItems(next.map { s ->
                // Celah diputar sebagai file hening kecil; layarnya dihitamkan di preview.
                if (s.part < 0) MediaItem.fromUri(Uri.fromFile(silenceFile(context.cacheDir, s.length, 8_000, 1)))
                else parts[s.part].let {
                    MediaItem.Builder().setUri(sources[it.source]).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(it.startMs)
                            .setEndPositionMs(it.endMs)
                            .build(),
                    ).build()
                }
            })
            player.prepare()
            after(at)
        } else {
            segments = next
        }
        loaded = ranges
    }

    fun clear() = player.clearMediaItems()

    fun play() = player.play()

    fun pause() = player.pause()

    fun release() = player.release()

    fun speed(rate: Float) = player.setPlaybackSpeed(rate)

    val buffering get() = player.playbackState == Player.STATE_BUFFERING
    val ready get() = player.playbackState == Player.STATE_READY

    /** Posisi pemutar menurut garis waktu; null bila tidak ada yang dimuat. */
    fun position(): Long? =
        TrackPlayback.timeline(parts, segments, player.currentMediaItemIndex, player.currentPosition)

    fun seek(ms: Long) {
        val (index, inside) = TrackPlayback.target(parts, segments, ms) ?: return
        if (index < player.mediaItemCount) player.seekTo(index, inside)
    }

    /** Nomor bagian yang sedang diputar; -1 di celah. */
    fun playingIndex() = segments.getOrNull(player.currentMediaItemIndex)?.part ?: -1

    fun playingPart(): EditParts.Part? {
        val at = playingIndex()
        return draft?.takeIf { at == selected } ?: parts.getOrNull(at)
    }

    /** Samakan potongan layar bagi dengan jam editor. */
    fun syncCells(sources: List<Uri>, playing: Boolean, time: Long, rate: Float) = layer.cells.sync(
        playingPart(), sources, playing,
        time - EditParts.offset(parts, maxOf(0, playingIndex())), rate, volume,
    )

    /** Samakan pratinjau dengan pengaturan bagian yang sedang diputar. */
    fun preview(time: Long, speed: Float) {
        layer.shown = on
        val part = playingPart()
        layer.blank = part == null
        if (part == null) {
            layer.split = null
            if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
            return
        }
        val look = part.look
        player.volume = volume * look.volume / 100f
        val rate = speed * look.speed / 100f
        if (player.playbackParameters.speed != rate) player.setPlaybackSpeed(rate)
        if (look != shown) {
            shown = look
            layer.look(look.rotation, look.flip, StyleFx.fallback(look.style, lookColors(look)), look.style)
            layer.shape(look)
        }
        layer.split = if (part.cells.isEmpty()) null
        else SplitLayout.boxes(part.cells.size + 1, part.layout)[0]
        val start = EditParts.offset(parts, EditParts.indexAt(parts, time).coerceAtLeast(0))
        layer.motion(
            CameraMotion.at(look.motion, (time - start) * look.speed / 100, part.endMs - part.startMs),
            screen.stageWidth, screen.stageHeight,
        )
    }
}
