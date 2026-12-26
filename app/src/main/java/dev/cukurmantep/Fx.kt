package dev.cukurmantep

import android.content.Context
import androidx.media3.effect.OverlaySettings

/** Animasi masuk dan keluar sederhana untuk gambar, animasi, dan teks. */
object Fx {
    val NAMES = listOf("Tanpa", "Pudar", "Geser", "Zoom")
    private const val KEY = "lyr_fx"
    private const val MS = 500L

    data class Pair2(val enter: Int = 0, val exit: Int = 0) {
        val none get() = enter == 0 && exit == 0
    }

    /** Keadaan pada satu saat: kepekatan, geser ke bawah (bagian tinggi layar), dan skala. */
    class State(val alpha: Float = 1f, val down: Float = 0f, val scale: Float = 1f)

    fun textKey(id: Int) = "t:$id"

    fun all(c: Context): Map<String, Pair2> =
        ProjectFiles.prefs(c).getString(KEY, "").orEmpty().lines().mapNotNull {
            val f = it.split('\t')
            if (f.size != 3) null else f[0] to Pair2(f[1].toIntOrNull() ?: 0, f[2].toIntOrNull() ?: 0)
        }.toMap()

    fun set(c: Context, key: String, value: Pair2) {
        val next = all(c).toMutableMap()
        if (value.none) next.remove(key) else next[key] = value
        ProjectFiles.prefs(c).edit()
            .putString(KEY, next.entries.joinToString("\n") { "${it.key}\t${it.value.enter}\t${it.value.exit}" })
            .apply()
    }

    /** [since] = lama sejak mulai tampil, [shown] = lama tampil seluruhnya. */
    fun state(fx: Pair2?, since: Long, shown: Long): State {
        if (fx == null || fx.none) return State()
        val length = minOf(MS, shown / 2).coerceAtLeast(1)
        val entering = fx.enter != 0 && since < length
        val kind = if (entering) fx.enter else if (fx.exit != 0 && since > shown - length) fx.exit else return State()
        val p = ((if (entering) since else shown - since).toFloat() / length).coerceIn(0f, 1f)
        return when (kind) {
            2 -> State(alpha = p, down = (1 - p) * 0.15f)
            3 -> State(alpha = p, scale = 0.5f + 0.5f * p)
            else -> State(alpha = p)
        }
    }

    /** Letak overlay saat render, berporos di tengah benda berukuran [boxW] x [boxH]. */
    fun settings(left: Int, top: Int, boxW: Int, boxH: Int, width: Int, height: Int, s: State): OverlaySettings {
        val x = (left + boxW / 2f) * 2f / width - 1f
        val y = 1f - (top + boxH / 2f + s.down * height) * 2f / height
        return OverlaySettings.Builder()
            .setBackgroundFrameAnchor(x.coerceIn(-1f, 1f), y.coerceIn(-1f, 1f))
            .setOverlayFrameAnchor(0f, 0f)
            .setScale(s.scale, s.scale)
            .setAlphaScale(s.alpha)
            .build()
    }
}
