package dev.cukurmantep.plan

/**
 * Catatan waktu satu klip, sama bentuknya untuk semua trek video. Kotlin murni.
 * [start] dan [end] waktu di garis waktu; [sourceStart] posisi awal di file video.
 * Belum dipakai render: ini dasar untuk memindah klip dari dan ke Video 1.
 */
data class TimeRecord(
    val track: Int, val start: Long, val end: Long, val sourceStart: Long, val speed: Int = 100,
) {
    val length get() = end - start
    val sourceEnd get() = sourceStart + length * speed / 100

    /** Bentuk yang dipakai trek tambahan: rentang tampil, dan awal file menurut waktu garis waktu. */
    fun toPiece() = AudioPiece(Span(start, end), sourceStart * 100 / speed)

    /** Bentuk yang dipakai Video 1. */
    fun toPart(source: Int = 0) = EditParts.Part(
        sourceStart, sourceEnd, look = EditParts.Look(speed = speed), source = source, at = start,
    )

    companion object {
        fun ofParts(track: Int, parts: List<EditParts.Part>) = parts.mapIndexed { i, p ->
            val start = EditParts.offset(parts, i)
            TimeRecord(track, start, start + p.length, p.startMs, p.look.speed)
        }

        /** [shown] = rentang klip trek tambahan yang benar-benar tampil (tanpa ujung terbuka). */
        fun ofPiece(track: Int, shown: Span, offset: Long, speed: Int) =
            TimeRecord(track, shown.start, shown.end, offset * speed / 100, speed)

        /** Video berjalan sampai klip paling akhir di trek mana pun. */
        fun total(all: List<TimeRecord>) = all.maxOfOrNull { it.end } ?: 0L
    }
}
