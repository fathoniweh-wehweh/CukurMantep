package dev.cukurmantep.plan

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Satu klip hasil render pertama (sudah dibingkai), disimpan di folder siap-transkrip. */
@Serializable
data class RenderedClip(
    /** Identitas video sumber (nama dan ukuran file). */
    val video: String,
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    val title: String = "",
    val file: String = "",
    /** Penanda isi render final terakhir; kosong = belum pernah. */
    val done: String = "",
    /** Teks sudah diperiksa dan klip dikirim ke daftar siap render. */
    val approved: Boolean = false,
    /** Proyek pembuat klip; kosong = catatan dari versi lama. */
    val project: String = "",
) {
    /**
     * Catatan lama belum menyimpan proyek, jadi dikenali dari folder filenya.
     * [fileFolder] mengembalikan null bila file sudah tidak ada.
     */
    fun belongsTo(id: String, folder: String, fileFolder: (String) -> String?): Boolean =
        if (project.isNotEmpty()) project == id
        else fileFolder(file) == "$folder/${ProjectFolder.READY}/"
}

/** Area video yang sudah dipakai jadi klip. Kotlin murni. */
object UsedAreas {

    /** Bagian 0..1 dari [startMs]..[endMs] yang sudah dipakai [used]. */
    fun fraction(startMs: Long, endMs: Long, used: List<LongRange>): Double {
        if (endMs <= startMs) return 0.0
        var covered = 0L
        var at = startMs
        for (r in used.sortedBy { it.first }) {
            val from = maxOf(at, r.first)
            val to = minOf(endMs, r.last)
            if (to > from) {
                covered += to - from
                at = to
            }
        }
        return covered.toDouble() / (endMs - startMs)
    }

    /**
     * Klip lama yang membuat rentang ini terhitung upload ulang: lebih dari separuh klip baru
     * sudah dipakai, atau lebih dari separuh klip terpendek bertumpuk. Kosong = boleh dirender.
     */
    fun conflicts(startMs: Long, endMs: Long, clips: List<RenderedClip>): List<RenderedClip> {
        fun shared(c: RenderedClip) = minOf(endMs, c.endMs) - maxOf(startMs, c.startMs)
        val touching = clips.filter { shared(it) > 0 }
        if (fraction(startMs, endMs, touching.map { it.startMs..it.endMs }) > 0.5) return touching
        return touching.filter { shared(it) * 2 > minOf(endMs - startMs, it.endMs - it.startMs) }
    }
}
