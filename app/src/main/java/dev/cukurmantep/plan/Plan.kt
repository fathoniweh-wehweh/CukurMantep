package dev.cukurmantep.plan

import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Plan(
    val version: Int,
    val clips: List<Clip>,
)

@Serializable
data class Clip(
    val id: Int,
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    val subtitles: List<Subtitle>,
    /** Teks konteks di layar (siapa bicara, bahas apa). Wajib ada di JSON, boleh kosong. */
    @Required @SerialName("context_text") val contextText: String = "",
)

@Serializable
data class Subtitle(
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    val text: String,
)
