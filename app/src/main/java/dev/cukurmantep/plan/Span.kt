package dev.cukurmantep.plan

/**
 * Rentang tampil gambar, animasi, atau teks di garis waktu editor. Kotlin murni.
 * [end] = [OPEN] berarti sampai akhir video, ikut memanjang bila videonya bertambah.
 */
data class Span(val start: Long = 0, val end: Long = OPEN) {
    fun startIn(total: Long) = start.coerceIn(0L, maxOf(0L, total - MIN_MS))

    fun endIn(total: Long) =
        if (end < 0) total else end.coerceIn(minOf(total, startIn(total) + MIN_MS), total)

    fun visible(ms: Long, total: Long): Boolean {
        val last = endIn(total)
        // Toleransi kecil untuk pembulatan posisi pemutar; di ujung video tetap tampil.
        return ms >= startIn(total) - SLACK_MS && (ms < last || (last >= total && ms <= total + SLACK_MS))
    }

    /** Geser seluruh rentang tanpa mengubah lamanya. */
    fun move(delta: Long, total: Long): Span {
        // Klip "sampai akhir" tetap begitu; yang pindah hanya awalnya.
        if (end < 0) return Span((startIn(total) + delta).coerceIn(0L, maxOf(0L, total - MIN_MS)), OPEN)
        val length = endIn(total) - startIn(total)
        val from = (startIn(total) + delta).coerceIn(0L, maxOf(0L, total - length))
        return Span(from, from + length)
    }

    fun resizeStart(delta: Long, total: Long): Span {
        val last = endIn(total)
        return Span((startIn(total) + delta).coerceIn(0L, maxOf(0L, last - MIN_MS)), end)
    }

    fun resizeEnd(delta: Long, total: Long): Span {
        val from = startIn(total)
        return of(from, (endIn(total) + delta).coerceIn(minOf(total, from + MIN_MS), total), total)
    }

    private fun of(from: Long, to: Long, total: Long) = Span(from, if (to >= total) OPEN else to)

    companion object {
        const val OPEN = -1L
        /** Lama bawaan saat baru dimasukkan. */
        const val DEFAULT_MS = 1000L
        const val MIN_MS = 200L
        private const val SLACK_MS = 40L

        /** Rentang baru mulai di posisi putar. */
        fun at(playhead: Long, total: Long): Span {
            val from = if (total <= 0) 0L else playhead.coerceIn(0L, maxOf(0L, total - DEFAULT_MS))
            return Span(from, from + DEFAULT_MS)
        }

        /** Baris bertumpuk untuk rentang yang waktunya bertabrakan: nomor baris tiap rentang. */
        fun lanes(spans: List<Span>, total: Long): List<Int> {
            val result = IntArray(spans.size)
            val ends = ArrayList<Long>()
            for (i in spans.indices.sortedBy { spans[it].startIn(total) }) {
                val from = spans[i].startIn(total)
                var lane = ends.indexOfFirst { it <= from }
                if (lane < 0) {
                    lane = ends.size
                    ends.add(0L)
                }
                ends[lane] = spans[i].endIn(total)
                result[i] = lane
            }
            return result.toList()
        }
    }
}
