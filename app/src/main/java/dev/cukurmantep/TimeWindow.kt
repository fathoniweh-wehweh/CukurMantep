package dev.cukurmantep

import dev.cukurmantep.plan.Span

/** Ekspor: kapan sebuah tempelan tampil. [offset] = awal bagian di garis waktu, [total] = lama seluruhnya. */
class TimeWindow(private val span: Span, private val offset: Long, private val speed: Int, private val total: Long) {
    private var first = -1L

    /** Lama sejak tempelan mulai tampil pada bingkai ini; null bila sedang tidak tampil. */
    fun since(presentationTimeUs: Long): Long? {
        if (first < 0) first = presentationTimeUs
        val at = offset + (presentationTimeUs - first) / 1000 * 100 / speed
        val from = span.startIn(total)
        val to = span.endIn(total)
        return if (at >= from && (at < to || to >= total)) at - from else null
    }

    /** Apakah bagian sepanjang [length] ini sempat menampilkannya. */
    fun touches(length: Long) = span.startIn(total) < offset + length && span.endIn(total) > offset
}
