package dev.cukurmantep

import android.content.Context
import dev.cukurmantep.plan.Span
import dev.cukurmantep.plan.TemplateSpan

/**
 * Waktu tampil kutipan wajib pada klip. Patokannya panjang tiap klip, jadi "paruh akhir" tetap benar
 * untuk klip pendek maupun panjang. Teks wajib (nomor 0) selalu sepanjang klip.
 */
object TextTiming {
    /** Rentang pada klip sepanjang [length]; null bila klipnya terlalu pendek. */
    fun range(c: Context, id: Int, length: Long): LongRange? = TemplateSpan.resolve(HeaderText.span(c, id), length)

    /** [from] = posisi potongan di dalam klip (cuplikan mulai di tengah). */
    fun window(length: Long, range: LongRange, from: Long) =
        TimeWindow(Span(range.first, range.last), from, 100, length)
}
