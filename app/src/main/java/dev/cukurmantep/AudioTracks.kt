package dev.cukurmantep

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import kotlin.math.abs

/** Pengaturan lapisan editor: hidup/mati, volume (persen), dan file musik atau sound. */
object Layers {
    const val IMAGE = 0
    const val TEXT = 1
    const val VIDEO = 2
    const val ANIM = 3

    /** Trek gambar, teks, dan animasi: satu-satunya yang boleh ditukar posisinya. Urutan bawaan, dari atas. */
    private val OVERLAYS = listOf(TEXT, IMAGE, ANIM)
    fun isOverlay(id: Int) = id in OVERLAYS

    /** Urutan trek tempelan dari atas; yang di atas tampil paling depan. */
    fun overlayOrder(c: Context): List<Int> = (order(c).filter { it in OVERLAYS } + OVERLAYS).distinct()

    /** Satu lapisan musik (diulang) atau sound (sekali putar). */
    data class Audio(val id: Int, val music: Boolean, val uri: Uri)

    fun audio(c: Context): List<Audio> = prefs(c).getString("lyr_audio", "")!!.lines().mapNotNull {
        val f = it.split("\t")
        if (f.size == 3) Audio(f[0].toInt(), f[1] == "m", Uri.parse(f[2])) else null
    }

    private fun store(c: Context, list: List<Audio>) = prefs(c).edit()
        .putString("lyr_audio", list.joinToString("\n") { "${it.id}\t${if (it.music) "m" else "s"}\t${it.uri}" })
        .apply()

    fun add(c: Context, music: Boolean, uri: Uri) {
        val id = prefs(c).getInt("lyr_next", 10)
        prefs(c).edit().putInt("lyr_next", id + 1).putInt("lyr_vol$id", if (music) 40 else 100).apply()
        store(c, audio(c) + Audio(id, music, uri))
    }

    fun remove(c: Context, id: Int) = store(c, audio(c).filter { it.id != id })

    fun name(c: Context, a: Audio) =
        "Audio " + (audio(c).indexOf(a) + 1)

    fun order(c: Context): List<Int> =
        prefs(c).getString("lyr_order", "")!!.split(",").mapNotNull { it.toIntOrNull() }

    /** Pindahkan trek tempelan [from] ke tempat [to]; trek video dan suara tidak ikut. */
    fun moveOverlay(c: Context, from: Int, to: Int) {
        if (from == to || !isOverlay(from) || !isOverlay(to)) return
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

    fun sync(playing: Boolean, position: Long) {
        val layers = Layers.audio(context)
        players.keys.filter { id -> layers.none { it.id == id } }.forEach { players.remove(it)?.second?.release() }
        for (a in layers) {
            val entry = players[a.id] ?: run {
                val made = runCatching { MediaPlayer.create(context, a.uri) }.getOrNull() ?: return@run null
                made.isLooping = a.music
                (a.uri to made).also { players[a.id] = it }
            } ?: continue
            val p = entry.second
            val length = p.duration.coerceAtLeast(1)
            val wanted = if (a.music) position % length else position
            if (playing && Layers.on(context, a.id) && wanted < length) {
                val v = Layers.volume(context, a.id) / 100f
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
