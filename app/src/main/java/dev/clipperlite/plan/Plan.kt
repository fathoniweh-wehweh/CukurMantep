package dev.clipperlite.plan

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Plan(
    val version: Int,
    val clips: List<Clip>,
    val thumbnail: Thumbnail,
)

@Serializable
data class Clip(
    val id: Int,
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    val subtitles: List<Subtitle>,
)

@Serializable
data class Subtitle(
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    val text: String,
)

@Serializable
data class Thumbnail(
    @SerialName("clip_id") val clipId: Int,
    @SerialName("at_ms") val atMs: Long,
    val title: String,
    @SerialName("title_position") val titlePosition: String,
    val width: Int,
    val height: Int,
    val format: String,
)
