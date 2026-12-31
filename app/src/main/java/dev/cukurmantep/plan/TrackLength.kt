package dev.cukurmantep.plan

/**
 * Panjang video mengikuti klip paling akhir di trek mana pun. Klip "sampai akhir" (diulang atau
 * teks/gambar) hanya mengikuti, tidak memanjangkan sendiri. Kotlin murni.
 */
object TrackLength {
    /** Ruang yang boleh dilewati di kanan ujung video saat klip digeser atau ditarik. */
    const val HEADROOM = 3_600_000L

    /** Titik akhir klip di garis waktu; [length] = lama file (0 = tidak diketahui). */
    fun end(p: AudioPiece, length: Long, loop: Boolean): Long {
        val start = maxOf(0L, p.span.start)
        val file = if (!loop && length > 0) start + maxOf(0L, length - p.offset) else null
        return when {
            p.span.end >= 0 -> if (file == null) p.span.end else minOf(p.span.end, file)
            else -> file ?: (start + Span.DEFAULT_MS)
        }
    }

    /**
     * Geser atau tarik tepi klip yang boleh melewati ujung video. [total] = panjang sekarang,
     * [video] = ujung Video 1. Tepi akhir yang dilepas dekat ujung Video 1 (saat Video 1 yang paling
     * panjang) kembali menjadi "sampai akhir".
     */
    fun edit(p: AudioPiece, mode: Int, delta: Long, total: Long, video: Long, length: Long, loop: Boolean): AudioPiece {
        // Tepi awal tetap tidak boleh melewati ujung klipnya.
        if (mode == 1) return AudioCut.edit(p, mode, delta, total, length, loop)
        if (mode != 2) return AudioCut.edit(p, mode, delta, total + HEADROOM, length, loop)
        // Klip "sampai akhir" ditarik dari ujung yang sekarang terlihat.
        val now = p.copy(span = AudioCut.shown(p, total, length, loop))
        val next = AudioCut.edit(now, mode, delta, total + HEADROOM, length, loop)
        val snap = maxOf(300L, total / 100)
        val open = loop && video > 0 && video >= total && kotlin.math.abs(next.span.end - video) <= snap
        return if (open) next.copy(span = Span(next.span.start, Span.OPEN)) else next
    }

    /** Rentang klip untuk digambar, termasuk yang sedang diseret melewati ujung video. */
    fun shown(span: Span, total: Long): Span {
        val limit = if (span.end < 0) total else maxOf(total, span.end)
        return Span(span.startIn(maxOf(limit, span.start + Span.MIN_MS)), span.endIn(limit))
    }
}
