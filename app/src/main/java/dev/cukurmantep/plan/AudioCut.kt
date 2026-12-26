package dev.cukurmantep.plan

/** Satu klip audio: waktu tampil di garis waktu, dan mulai dari detik ke berapa file aslinya. Kotlin murni. */
data class AudioPiece(val span: Span, val offset: Long = 0)

/**
 * Aturan geser, tarik tepi, dan potong klip audio. [total] = lama video di garis waktu,
 * [length] = lama file audio (0 = tidak diketahui), [loop] = diulang.
 */
object AudioCut {
    /** Rentang yang benar-benar berbunyi: audio sekali putar berhenti saat filenya habis. */
    fun shown(p: AudioPiece, total: Long, length: Long, loop: Boolean): Span {
        val from = p.span.startIn(total)
        var to = p.span.endIn(total)
        if (!loop && length > 0) to = minOf(to, from + maxOf(0L, length - p.offset))
        return Span(from, to)
    }

    /** [mode] 0 = geser, 1 = tarik tepi awal, 2 = tarik tepi akhir. */
    fun edit(p: AudioPiece, mode: Int, delta: Long, total: Long, length: Long, loop: Boolean): AudioPiece {
        val now = shown(p, total, length, loop)
        return when (mode) {
            1 -> {
                // Sekali putar: tepi awal tidak bisa ditarik melewati awal file.
                val low = if (loop) 0L else maxOf(0L, now.start - p.offset)
                val from = (now.start + delta).coerceIn(low, maxOf(low, now.end - Span.MIN_MS))
                AudioPiece(Span(from, p.span.end), wrap(p.offset + from - now.start, length, loop))
            }
            2 -> {
                val max = if (loop || length <= 0) total else minOf(total, now.start + length - p.offset)
                val to = (now.end + delta).coerceIn(minOf(max, now.start + Span.MIN_MS), max)
                p.copy(span = Span(now.start, if (loop && to >= total) Span.OPEN else to))
            }
            else -> {
                val from = (now.start + delta).coerceIn(0L, maxOf(0L, total - Span.MIN_MS))
                // Lama aslinya disimpan, jadi klip yang sempat terpotong ujung video utuh lagi saat digeser balik.
                val end = if (p.span.end < 0) Span.OPEN else from + (p.span.end - now.start)
                p.copy(span = Span(from, end))
            }
        }
    }

    /** Belah di posisi [at]; null bila terlalu dekat tepi atau di luar klip. */
    fun split(p: AudioPiece, at: Long, total: Long, length: Long, loop: Boolean): Pair<AudioPiece, AudioPiece>? {
        val now = shown(p, total, length, loop)
        if (at - now.start < Span.MIN_MS || now.end - at < Span.MIN_MS) return null
        return AudioPiece(Span(now.start, at), p.offset) to
            AudioPiece(Span(at, p.span.end), wrap(p.offset + at - now.start, length, loop))
    }

    /** Posisi di file audio pada waktu [ms] garis waktu. */
    fun source(p: AudioPiece, ms: Long, total: Long, length: Long, loop: Boolean): Long =
        wrap(p.offset + ms - p.span.startIn(total), length, loop)

    /** Untuk ekspor bagian [from]..[to]: hening di depan, lalu potongan-potongan file (awal, akhir) berurutan. */
    fun segments(
        p: AudioPiece, from: Long, to: Long, total: Long, length: Long, loop: Boolean,
    ): Pair<Long, List<Pair<Long, Long>>>? {
        val now = shown(p, total, length, loop)
        val first = maxOf(now.start, from)
        val last = minOf(now.end, to)
        if (last <= first) return null
        var at = source(p, first, total, length, loop)
        var rest = last - first
        val pieces = ArrayList<Pair<Long, Long>>()
        while (rest > 0) {
            val step = if (length > 0) minOf(rest, length - at) else rest
            if (step <= 0) break
            pieces += at to at + step
            rest -= step
            if (!loop) break
            at = 0
        }
        return if (pieces.isEmpty()) null else (first - from) to pieces
    }

    private fun wrap(at: Long, length: Long, loop: Boolean) =
        if (loop && length > 0) Math.floorMod(at, length) else maxOf(0L, at)
}
