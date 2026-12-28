package dev.cukurmantep.plan

/**
 * Waktu tampil aset pada cetakan Bingkai. Panjang tiap klip berbeda, jadi yang disimpan adalah
 * patokannya: [Span.start] >= 0 dihitung dari awal klip, [Span.start] < 0 dihitung dari akhir klip.
 * Span() = sepanjang klip. Kotlin murni.
 */
object TemplateSpan {
    /** Sejauh ini dari ujung klip dianggap menempel di ujung. */
    const val SNAP_MS = 300L

    /** Rentang nyata pada klip sepanjang [length]; null bila klipnya terlalu pendek untuk menampilkannya. */
    fun resolve(span: Span, length: Long): LongRange? {
        val from = if (span.start < 0) maxOf(0L, length + span.start) else span.start
        val to = if (span.end < 0) length else minOf(span.end, length)
        return if (to > from) from..to else null
    }

    /** Dari blok yang digeser di garis waktu klip contoh sepanjang [length]. */
    fun of(from: Long, to: Long, length: Long): Span {
        val head = from <= SNAP_MS
        val tail = to >= length - SNAP_MS
        return when {
            tail && head -> Span()
            tail -> Span(from - length, Span.OPEN)
            head -> Span(0, to)
            else -> Span(from, to)
        }
    }
}
