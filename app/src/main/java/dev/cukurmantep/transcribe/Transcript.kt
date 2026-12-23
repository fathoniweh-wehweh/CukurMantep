package dev.cukurmantep.transcribe

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Hasil transkripsi. Ini bahan yang dikirim ke perencana (M4), jadi bentuknya dibuat kaku:
 * semua field wajib dan semua waktu berupa milidetik relatif terhadap video sumber.
 */
@Serializable
data class Transcript(
    val language: String,
    val model: String,
    val segments: List<Segment>,
)

@Serializable
data class Segment(
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    val text: String,
    /** True bila waktu mulainya berasal dari waktu kata pertama (DTW). Tidak ikut disimpan. */
    @Transient val wordTimed: Boolean = false,
)
