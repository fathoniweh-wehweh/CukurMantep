package dev.cukurmantep

import android.content.Context
import dev.cukurmantep.plan.AudioPiece
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.TrackLength

/** Panjang video: ujung Video 1 atau klip paling akhir di trek lain, mana yang lebih jauh. */
fun timelineLength(c: Context, parts: List<EditParts.Part>): Long {
    var end = EditParts.total(parts)
    fun add(piece: AudioPiece, length: Long, loop: Boolean) {
        end = maxOf(end, TrackLength.end(piece, length, loop))
    }
    for (e in Ornaments.list(c)) add(AudioPiece(e.span), 0, true)
    for (id in HeaderText.ids(c)) {
        if (HeaderLayout.lines(HeaderText.load(c, id), "").isNotEmpty()) add(AudioPiece(HeaderText.span(c, id)), 0, true)
    }
    for (a in Layers.audio(c)) add(a.piece, Layers.length(c, a.uri), a.music)
    if (VideoLayers.multi(c)) for (l in VideoLayers.list(c)) add(l.piece, VideoLayers.length(c, l), false)
    return end
}
