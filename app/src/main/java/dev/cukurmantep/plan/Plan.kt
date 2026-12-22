package dev.cukurmantep.plan

import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Plan(
    val version: Int,
    val clips: List<Clip>,
    /** Hanya ada bila pengguna melampirkan syarat kampanye. */
    val campaign: Campaign? = null,
)

/** Syarat kampanye yang dibaca AI dari file lampiran. Bila objeknya ada, semua field wajib. */
@Serializable
data class Campaign(
    @SerialName("persistent_text") val persistentText: String,
    val caption: String,
    val hashtags: List<String>,
    val tags: List<String>,
    /** Syarat yang tidak bisa dikerjakan aplikasi. */
    val todo: List<String>,
    /** Kutipan larangan editing AI dari syarat; kosong bila tidak ada. */
    @SerialName("ai_ban") val aiBan: String,
    /** 0 berarti syarat tidak menyebut batas. */
    @SerialName("min_seconds") val minSeconds: Int,
    @SerialName("max_seconds") val maxSeconds: Int,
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
