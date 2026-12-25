package dev.cukurmantep

import android.graphics.Matrix
import androidx.media3.common.Effect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix
import dev.cukurmantep.plan.EditParts

/** Transisi antar klip: separuh di ujung klip lama, separuh di awal klip baru. */
object Transitions {
    val NAMES = listOf("Tanpa transisi", "Pudar hitam", "Kilat putih", "Zoom", "Geser")
    /** Lama tiap separuh, dalam waktu hasil. */
    const val HALF_MS = 300L

    /** 0 = gambar normal, 1 = tepat di sambungan. */
    fun amount(ms: Long, length: Long, fadeIn: Boolean, fadeOut: Boolean): Float {
        var a = 0f
        if (fadeIn) a = maxOf(a, 1f - ms.toFloat() / HALF_MS)
        if (fadeOut) a = maxOf(a, 1f - (length - ms).toFloat() / HALF_MS)
        return a.coerceIn(0f, 1f)
    }

    /** Efek render untuk bagian [i]. */
    fun effects(parts: List<EditParts.Part>, i: Int): List<Effect> {
        val part = parts[i]
        val enter = if (i > 0) part.transition else 0
        val leave = parts.getOrNull(i + 1)?.transition ?: 0
        return listOf(enter, leave).filter { it != 0 }.distinct().map { type ->
            var first = -1L
            // Waktu dihitung dari frame pertama klip, dalam waktu sumber.
            fun level(us: Long): Float {
                if (first < 0) first = us
                val ms = (us - first) / 1000 * 100 / part.look.speed
                return amount(ms, part.length, enter == type, leave == type)
            }
            if (type <= 2) RgbMatrix { us, _ ->
                val a = level(us)
                val k = 1f - a
                val add = if (type == 2) a else 0f
                floatArrayOf(k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, k, 0f, add, add, add, 1f)
            } else MatrixTransformation { us ->
                val a = level(us)
                Matrix().apply { if (type == 3) setScale(1f + a, 1f + a) else setTranslate(2f * a, 0f) }
            }
        }
    }
}
