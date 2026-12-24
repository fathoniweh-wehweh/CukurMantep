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
    const val VIDEO2 = 3
    const val SOUND = 4
    const val MUSIC = 5
    val NAMES = listOf("Gambar", "Teks", "Video 1", "Video 2", "Sound", "Musik")

    private fun prefs(c: Context) = c.getSharedPreferences("lapisan", Context.MODE_PRIVATE)
    fun on(c: Context, i: Int) = prefs(c).getBoolean("on$i", true)
    fun toggle(c: Context, i: Int) = prefs(c).edit().putBoolean("on$i", !on(c, i)).apply()
    fun volume(c: Context, i: Int) = prefs(c).getInt("vol$i", if (i == MUSIC) 40 else 100)
    fun nextVolume(c: Context, i: Int) {
        val v = volume(c, i)
        prefs(c).edit().putInt("vol$i", if (v <= 0) 100 else maxOf(v - 20, 0)).apply()
    }
    fun file(c: Context, i: Int): Uri? = prefs(c).getString("uri$i", null)?.let(Uri::parse)
    fun setFile(c: Context, i: Int, uri: Uri?) = prefs(c).edit().putString("uri$i", uri?.toString()).apply()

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
        for (i in listOf(Layers.SOUND, Layers.MUSIC)) {
            val uri = Layers.file(context, i)
            var entry = players[i]
            if (entry != null && entry.first != uri) {
                entry.second.release()
                players.remove(i)
                entry = null
            }
            if (uri == null) continue
            if (entry == null) {
                val made = MediaPlayer.create(context, uri) ?: continue
                made.isLooping = i == Layers.MUSIC
                entry = uri to made
                players[i] = entry
            }
            val p = entry.second
            val length = p.duration.coerceAtLeast(1)
            val wanted = if (i == Layers.MUSIC) position % length else position
            if (playing && Layers.on(context, i) && wanted < length) {
                val v = Layers.volume(context, i) / 100f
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
