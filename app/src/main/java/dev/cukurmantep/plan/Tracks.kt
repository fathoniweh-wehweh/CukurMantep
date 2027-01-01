package dev.cukurmantep.plan

/**
 * Semua trek video memakai satu kode: tiap trek hanyalah daftar [EditParts.Part].
 * Tidak ada trek induk. Urutan daftar = dari paling belakang ke paling depan. Kotlin murni.
 */
object Tracks {
    data class Track(val id: Int, val parts: List<EditParts.Part> = emptyList())

    fun total(tracks: List<Track>): Long = tracks.maxOfOrNull { EditParts.total(it.parts) } ?: 0L

    fun name(tracks: List<Track>, id: Int) = "Video " + (tracks.indexOfFirst { it.id == id } + 1)

    private fun nextId(tracks: List<Track>) = (tracks.maxOfOrNull { it.id } ?: 0) + 1

    fun add(tracks: List<Track>): List<Track> = tracks + Track(nextId(tracks))

    fun remove(tracks: List<Track>, id: Int): List<Track> = tracks.filter { it.id != id }

    /**
     * Satu pintu untuk semua tombol (belah, hapus, warna, dan lainnya) di trek mana pun.
     * null bila treknya tidak ada atau [change] menolak.
     */
    fun edit(tracks: List<Track>, id: Int, change: (List<EditParts.Part>) -> List<EditParts.Part>?): List<Track>? {
        val track = tracks.firstOrNull { it.id == id } ?: return null
        val parts = change(track.parts) ?: return null
        return tracks.map { if (it.id == id) it.copy(parts = parts) else it }
    }

    /** Pindahkan klip ke trek lain; null bila trek tujuan tidak punya tempat. */
    fun move(tracks: List<Track>, from: Int, index: Int, to: Int, wanted: Long): List<Track>? {
        if (from == to || tracks.none { it.id == to }) return null
        val source = tracks.firstOrNull { it.id == from } ?: return null
        val part = source.parts.getOrNull(index) ?: return null
        val rest = TrackMove.takeOut(source.parts, index) ?: return null
        val limit = total(tracks) + TrackLength.HEADROOM
        val taken = edit(tracks, from) { rest } ?: return null
        return edit(taken, to) { TrackMove.putIn(it, part.copy(group = 0, at = -1), wanted, limit)?.first }
    }

    /** Klip apa pun yang tampil. [level] 0 = paling belakang. [canBase] = boleh jadi gambar dasar. */
    data class Shown(val level: Int, val start: Long, val end: Long, val canBase: Boolean = true)

    /** Potongan waktu klip nomor [clip]; [base] = gambar dasar, selain itu ditempel di atas. */
    data class Piece(val clip: Int, val start: Long, val end: Long, val base: Boolean)

    /**
     * Di tiap saat, gambar dasar adalah klip paling belakang yang sedang tampil, dari trek mana pun.
     * Sisanya ditempel di atasnya.
     */
    fun arrange(clips: List<Shown>): List<Piece> {
        val cuts = clips.flatMap { listOf(it.start, it.end) }.distinct().sorted()
        val result = ArrayList<Piece>()
        for ((from, to) in cuts.zipWithNext()) {
            val active = clips.indices.filter { clips[it].start <= from && clips[it].end >= to }
            val back = active.minByOrNull { clips[it].level } ?: continue
            for (i in active) {
                val base = i == back && clips[i].canBase
                val last = result.indexOfLast { it.clip == i }
                if (last >= 0 && result[last].end == from && result[last].base == base) {
                    result[last] = result[last].copy(end = to)
                } else result.add(Piece(i, from, to, base))
            }
        }
        return result
    }

    /** Satu klip dari simpanan lama Video 2 ke atas. */
    data class Old(
        val row: Int, val start: Long, val clip: TrackMove.Clip,
        val frame: TrackMove.Frame, val source: Int, val fileLength: Long,
    )

    /**
     * Gabungkan Video 1 lama dan klip trek tambahan lama menjadi trek yang sama jenisnya.
     * [old] diurutkan per trek dari belakang ke depan. Klip yang bertumpuk di satu trek
     * dipindah ke trek baru di depannya, supaya waktunya tidak bergeser.
     * Transisi "Pudar masuk" trek tambahan belum ikut terbawa.
     */
    fun fromOld(main: List<EditParts.Part>, old: List<Old>): List<Track> {
        val tracks = arrayListOf(Track(1, main))
        for (rowClips in old.groupBy { it.row }.values) {
            val lanes = ArrayList<ArrayList<EditParts.Part>>()
            for (o in rowClips.sortedBy { it.start }) {
                val part = TrackMove.toPart(o.clip, o.frame, o.source, o.fileLength) ?: continue
                val lane = lanes.firstOrNull { EditParts.total(it) <= o.start }
                    ?: ArrayList<EditParts.Part>().also { lanes.add(it) }
                val end = EditParts.total(lane)
                lane.add(part.copy(at = if (o.start > end) o.start else -1))
            }
            for (lane in lanes) tracks.add(Track(nextId(tracks), lane))
        }
        return tracks
    }

    /** Satu baris per trek: "nomor:isi", isinya sama dengan simpanan [EditParts.format]. */
    fun format(tracks: List<Track>): String =
        tracks.joinToString("\n") { "${it.id}:${EditParts.format(it.parts)}" }

    fun parse(raw: String): List<Track> = raw.lines().mapNotNull { line ->
        val id = line.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
        val body = line.substringAfter(':', "")
        Track(id, if (body.isEmpty()) emptyList() else EditParts.parse(body))
    }
}
