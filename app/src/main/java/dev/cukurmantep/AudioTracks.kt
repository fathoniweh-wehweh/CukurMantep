package dev.cukurmantep

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import dev.cukurmantep.plan.AudioCut
import dev.cukurmantep.plan.AudioPiece
import dev.cukurmantep.plan.Span
import kotlin.math.abs

/** Pengaturan lapisan editor: hidup/mati, volume (persen), dan file musik atau sound. */
object Layers {
    const val IMAGE = 0
    const val TEXT = 1
    const val VIDEO = 2
    const val ANIM = 3

    /** Trek gambar, teks, dan animasi: satu-satunya yang boleh ditukar posisinya. Urutan bawaan, dari atas. */
    private val OVERLAYS = listOf(TEXT, IMAGE, ANIM)
    fun isOverlay(id: Int) = kind(id) in OVERLAYS

    /** Jenis trek suara tambahan yang dibuat lewat "Trek baru". */
    const val SOUND = 4
    private const val EXTRA = 1000

    /** Trek buatan pengguna bernomor 1000 ke atas; angka terakhirnya jenis trek. */
    fun kind(id: Int) = if (id >= EXTRA) id % 10 else id

    fun extras(c: Context): List<Int> =
        prefs(c).getString("lyr_extra", "")!!.split(",").mapNotNull { it.toIntOrNull() }

    fun addTrack(c: Context, kind: Int): Int {
        val n = prefs(c).getInt("lyr_next_track", 0)
        val id = EXTRA + n * 10 + kind
        prefs(c).edit().putInt("lyr_next_track", n + 1)
            .putString("lyr_extra", (extras(c) + id).joinToString(",")).apply()
        return id
    }

    fun removeTrack(c: Context, id: Int) {
        prefs(c).edit().putString("lyr_extra", (extras(c) - id).joinToString(",")).apply()
    }

    /** Urutan trek tempelan dari atas; yang di atas tampil paling depan. */
    fun overlayOrder(c: Context): List<Int> {
        val extra = extras(c).filter { isOverlay(it) }
        // Susunan bawaan selama "Fix Trek" mati.
        if (!EditSettings.deck(c).free) return (extra.reversed() + OVERLAYS).distinct()
        val known = order(c).filter { it in OVERLAYS || it in extra }
        // Trek baru yang belum pernah ditukar berada paling atas.
        return (extra.filter { it !in known }.reversed() + known + OVERLAYS).distinct()
    }

    /**
     * Satu klip musik (diulang) atau sound (sekali putar). Klip hasil potong memakai [row] yang sama,
     * jadi tetap satu trek dengan satu volume dan satu saklar.
     */
    data class Audio(
        val id: Int, val music: Boolean, val uri: Uri,
        val row: Int = id, val piece: AudioPiece = AudioPiece(Span()),
        /** Volume potongan ini saja, persen dari volume treknya. */
        val volume: Int = 100,
    )

    fun audio(c: Context): List<Audio> = prefs(c).getString("lyr_audio", "")!!.lines().mapNotNull {
        val f = it.split("\t")
        when (f.size) {
            // Simpanan lama: mulai dari awal video, tanpa potongan.
            3 -> Audio(f[0].toInt(), f[1] == "m", Uri.parse(f[2]))
            7, 8 -> Audio(
                f[0].toInt(), f[1] == "m", Uri.parse(f[2]), f[3].toInt(),
                AudioPiece(Span(f[4].toLong(), f[5].toLong()), f[6].toLong()),
                f.getOrNull(7)?.toIntOrNull() ?: 100,
            )
            else -> null
        }
    }

    private fun store(c: Context, list: List<Audio>) = prefs(c).edit()
        .putString("lyr_audio", list.joinToString("\n") {
            "${it.id}\t${if (it.music) "m" else "s"}\t${it.uri}\t${it.row}\t${it.piece.span.start}\t${it.piece.span.end}\t${it.piece.offset}\t${it.volume}"
        })
        .apply()

    /** Trek baru mulai di posisi [at]; [length] = lama file. Mengembalikan nomor klipnya. */
    fun add(c: Context, music: Boolean, uri: Uri, at: Long, length: Long, row: Int? = null): Int {
        val id = prefs(c).getInt("lyr_next", 10)
        prefs(c).edit().putInt("lyr_next", id + 1).apply()
        if (row == null || audio(c).none { it.row == row }) setVolume(c, row ?: id, if (music) 40 else 100)
        // Musik diulang sampai akhir video; sound selama filenya.
        val end = if (music || length <= 0) Span.OPEN else at + length
        store(c, audio(c) + Audio(id, music, uri, row ?: id, AudioPiece(Span(at, end))))
        return id
    }

    /** Ubah waktu satu klip (geser atau tarik tepi). */
    fun edit(c: Context, id: Int, piece: AudioPiece) =
        store(c, audio(c).map { if (it.id == id) it.copy(piece = piece) else it })

    fun setPieceVolume(c: Context, id: Int, percent: Int) =
        store(c, audio(c).map { if (it.id == id) it.copy(volume = percent) else it })

    /** Volume yang terdengar: volume trek dikali volume potongan. */
    fun loudness(c: Context, a: Audio) = volume(c, a.row) * a.volume / 100

    /** Belah klip di posisi [at]; false bila posisinya di luar klip atau terlalu dekat tepi. */
    fun split(c: Context, id: Int, at: Long, total: Long): Boolean {
        val all = audio(c)
        val a = all.firstOrNull { it.id == id } ?: return false
        val (first, second) = AudioCut.split(a.piece, at, total, length(c, a.uri), a.music) ?: return false
        val next = prefs(c).getInt("lyr_next", 10)
        prefs(c).edit().putInt("lyr_next", next + 1).apply()
        store(c, all.flatMap {
            if (it.id != id) listOf(it) else listOf(it.copy(piece = first), it.copy(id = next, piece = second))
        })
        return true
    }

    /** Buang satu klip. */
    fun remove(c: Context, id: Int) = store(c, audio(c).filter { it.id != id })

    /** Buang satu trek beserta semua klipnya. */
    fun removeRow(c: Context, row: Int) = store(c, audio(c).filter { it.row != row })

    fun rows(c: Context): List<Int> = (audio(c).map { it.row } + extras(c).filter { kind(it) == SOUND }).distinct()

    /** Nama trek buatan pengguna; null = nama bawaan. */
    fun custom(c: Context, id: Int): String? = prefs(c).getString("lyr_name_$id", null)

    fun rename(c: Context, id: Int, name: String) {
        val edit = prefs(c).edit()
        if (name.isBlank()) edit.remove("lyr_name_$id") else edit.putString("lyr_name_$id", name.trim())
        edit.apply()
    }

    fun name(c: Context, row: Int) = "Audio " + (rows(c).indexOf(row) + 1)

    private val lengths = HashMap<Uri, Long>()

    /** Lama file audio; 0 bila tidak terbaca. */
    fun length(c: Context, uri: Uri): Long = lengths[uri] ?: run {
        val reader = MediaMetadataRetriever()
        val ms = try {
            reader.setDataSource(c, uri)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            reader.release()
        }
        if (ms > 0) lengths[uri] = ms
        ms
    }

    fun order(c: Context): List<Int> =
        prefs(c).getString("lyr_order", "")!!.split(",").mapNotNull { it.toIntOrNull() }

    /** Pindahkan trek tempelan [from] ke tempat [to]; trek video dan suara tidak ikut. */
    fun moveOverlay(c: Context, from: Int, to: Int) {
        if (from == to || !isOverlay(from) || !isOverlay(to) || !EditSettings.deck(c).free) return
        val next = overlayOrder(c).toMutableList()
        val at = next.indexOf(to)
        next.remove(from)
        next.add(at, from)
        val others = order(c).filter { it !in next }
        prefs(c).edit().putString("lyr_order", (next + others).joinToString(",")).apply()
    }

    /** Disimpan di meja proyek, jadi ikut berganti saat ganti proyek. */
    private fun prefs(c: Context) = ProjectFiles.prefs(c)
    fun on(c: Context, i: Int) = prefs(c).getBoolean("lyr_on$i", true)
    fun toggle(c: Context, i: Int) = prefs(c).edit().putBoolean("lyr_on$i", !on(c, i)).apply()
    fun volume(c: Context, i: Int) = prefs(c).getInt("lyr_vol$i", 100)
    fun setVolume(c: Context, i: Int, percent: Int) {
        prefs(c).edit().putInt("lyr_vol$i", percent.coerceIn(0, 100)).apply()
    }
    fun gain(percent: Int): List<AudioProcessor> {
        if (percent >= 100) return emptyList()
        val mixer = ChannelMixingAudioProcessor()
        for (channels in 1..2) {
            mixer.putChannelMixingMatrix(ChannelMixingMatrix.create(channels, channels).scaleBy(percent / 100f))
        }
        return listOf(mixer)
    }
}

/** Memutar musik dan sound mengikuti pratinjau video. */
class TrackPreview(private val context: Context) {
    private val players = HashMap<Int, Pair<Uri, MediaPlayer>>()

    fun sync(playing: Boolean, position: Long, total: Long) {
        // Pemutar hanya dibuat untuk klip yang sedang atau sebentar lagi berbunyi.
        val near = Layers.audio(context).filter {
            val s = AudioCut.shown(it.piece, total, Layers.length(context, it.uri), it.music)
            position >= s.start - 2000 && position < s.end
        }
        players.keys.filter { id -> near.none { it.id == id } }.forEach { players.remove(it)?.second?.release() }
        for (a in near) {
            val entry = players[a.id] ?: run {
                val made = runCatching { MediaPlayer.create(context, a.uri) }.getOrNull() ?: return@run null
                made.isLooping = a.music
                (a.uri to made).also { players[a.id] = it }
            } ?: continue
            val p = entry.second
            val length = Layers.length(context, a.uri)
            val span = AudioCut.shown(a.piece, total, length, a.music)
            if (playing && Layers.on(context, a.row) && position >= span.start) {
                val wanted = AudioCut.source(a.piece, position, total, length, a.music)
                val v = Layers.loudness(context, a) / 100f
                p.setVolume(v, v)
                if (!p.isPlaying) {
                    p.seekTo(wanted.toInt())
                    p.start()
                } else if (abs(p.currentPosition - wanted) > 600) {
                    p.seekTo(wanted.toInt())
                }
            } else if (p.isPlaying) {
                p.pause()
            }
        }
    }

    fun release() {
        players.values.forEach { it.second.release() }
        players.clear()
    }
}
