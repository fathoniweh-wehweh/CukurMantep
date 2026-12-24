package dev.cukurmantep.plan

/** Mencari teks subtitle pada satu titik waktu. Waktu dihitung dari awal klip. */
object SubtitleCues {
    fun textAt(clip: Clip, relativeMs: Long): String = textAt(clip.subtitles, clip.startMs + relativeMs)

    /** [sourceMs] dihitung dari awal video sumber. */
    fun textAt(subtitles: List<Subtitle>, sourceMs: Long): String =
        subtitles.firstOrNull { sourceMs >= it.startMs && sourceMs < it.endMs }?.text.orEmpty()
}
