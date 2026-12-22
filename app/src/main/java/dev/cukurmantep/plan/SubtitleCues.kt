package dev.cukurmantep.plan

/** Mencari teks subtitle pada satu titik waktu. Waktu dihitung dari awal klip. */
object SubtitleCues {
    fun textAt(clip: Clip, relativeMs: Long): String {
        val sourceMs = clip.startMs + relativeMs
        return clip.subtitles.firstOrNull { sourceMs >= it.startMs && sourceMs < it.endMs }?.text.orEmpty()
    }
}
