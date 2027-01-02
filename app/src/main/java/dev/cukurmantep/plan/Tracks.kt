package dev.cukurmantep.plan

/**
 * Catatan semua trek video: tiap trek hanyalah daftar [EditParts.Part], dengan satu cara hitung
 * waktu ([EditParts.offset]). Kotlin murni.
 */
object Tracks {
    data class Track(val id: Int, val parts: List<EditParts.Part> = emptyList())

    /** Satu klip beserta trek dan waktu mulainya di garis waktu. */
    data class Placed(val track: Int, val start: Long, val part: EditParts.Part)

    fun placed(tracks: List<Track>): List<Placed> = tracks.flatMap { track ->
        track.parts.mapIndexed { i, part -> Placed(track.id, EditParts.offset(track.parts, i), part) }
    }

    /** Ganti isi trek [id]; trek yang belum ada ditambahkan. */
    fun put(tracks: List<Track>, id: Int, parts: List<EditParts.Part>): List<Track> =
        if (tracks.none { it.id == id }) tracks + Track(id, parts)
        else tracks.map { if (it.id == id) it.copy(parts = parts) else it }

    /**
     * Susun ulang semua trek kecuali [fixed] dari klip [items]. Klip dalam satu trek tidak boleh
     * bertumpuk: yang belakangan di daftar naik ke trek baru ([newId] menerima trek asalnya),
     * supaya waktunya tidak bergeser. Trek yang kosong dibuang.
     */
    fun settle(tracks: List<Track>, fixed: Int, items: List<Placed>, newId: (Int) -> Int): List<Track> {
        val byTrack = items.groupBy { it.track }
        val order = (tracks.map { it.id } + byTrack.keys).distinct()
        return order.flatMap { id ->
            if (id == fixed) return@flatMap tracks.filter { it.id == fixed }
            val lanes = ArrayList<ArrayList<Placed>>()
            for (item in byTrack[id].orEmpty()) {
                val lane = lanes.firstOrNull { lane -> lane.none { overlaps(it, item) } }
                    ?: ArrayList<Placed>().also { lanes.add(it) }
                lane.add(item)
            }
            lanes.mapIndexed { i, lane -> Track(if (i == 0) id else newId(id), line(lane)) }
        }
    }

    /** Selisih di bawah satu frame (pembulatan kecepatan) bukan tumpukan. */
    private fun overlaps(a: Placed, b: Placed) =
        minOf(a.start + a.part.length, b.start + b.part.length) - maxOf(a.start, b.start) >= EditParts.MIN_GAP_MS

    private fun line(lane: List<Placed>): List<EditParts.Part> {
        var end = 0L
        return lane.sortedBy { it.start }.map {
            val part = it.part.copy(at = if (it.start > end) it.start else -1)
            end = maxOf(end, it.start) + part.length
            part
        }
    }

    /**
     * Tumpuk bagian [picks] (nomor urut di trek [from], urut sesuai pilihan). Bagian pertama tetap di
     * tempatnya; sisanya pindah ke trek di atasnya, mulai di waktu yang sama. [tracks] dari belakang ke
     * depan. Trek baru diberi nomor negatif. null = pilihan salah atau butuh lebih dari [max] trek.
     */
    fun stack(tracks: List<Track>, from: Int, picks: List<Int>, max: Int): List<Track>? {
        var level = tracks.indexOfFirst { it.id == from }
        if (level < 0 || picks.size < 2 || picks.distinct().size != picks.size) return null
        val source = tracks[level].parts
        if (picks.any { it !in source.indices }) return null
        val start = EditParts.offset(source, picks.first())
        val moved = picks.drop(1).toSet()
        val result = tracks.toMutableList()
        // Sisa klip di trek asal tetap di waktunya; transisi dari klip yang pergi dilepas.
        result[level] = Track(from, line(source.indices.filter { it !in moved }.map { i ->
            val part = if (i - 1 in moved) source[i].copy(transition = 0) else source[i]
            Placed(from, EditParts.offset(source, i), part)
        }))
        var fresh = 0
        for (i in picks.drop(1)) {
            val item = Placed(0, start, source[i].copy(transition = 0, group = 0, id = 0))
            var above = (level + 1 until result.size).firstOrNull { n ->
                placed(listOf(result[n])).none { overlaps(it, item) }
            }
            if (above == null) {
                if (result.size >= max) return null
                result.add(Track(--fresh))
                above = result.lastIndex
            }
            val track = result[above]
            result[above] = track.copy(parts = line(placed(listOf(track)) + item))
            level = above
        }
        return result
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

    /** Bagian klip dari [from] sampai [to], dihitung dari awal klipnya di garis waktu. */
    fun slice(part: EditParts.Part, from: Long, to: Long): EditParts.Part? {
        if (from <= 0 && to >= part.length) return part
        val start = part.startMs + part.toSource(maxOf(0, from))
        val end = if (to >= part.length) part.endMs else part.startMs + part.toSource(to)
        if (end <= start) return null
        val cells = part.cells.map {
            it.copy(startMs = minOf(it.startMs + it.toSource(maxOf(0, from)), maxOf(it.startMs, it.endMs - 100)))
        }
        return part.copy(startMs = start, endMs = end, cells = cells, transition = if (from <= 0) part.transition else 0)
    }

    /**
     * Isi semua trek antara [from] dan [to], waktunya dihitung ulang dari [from]. Klip yang
     * terpotong batas dipangkas sesuai kecepatannya. Trek tetap ada walau jadi kosong.
     */
    fun window(tracks: List<Track>, from: Long, to: Long): List<Track> = tracks.map { track ->
        Track(track.id, track.parts.mapIndexedNotNull { i, part ->
            val start = EditParts.offset(track.parts, i)
            val end = start + part.length
            if (minOf(end, to) - maxOf(start, from) < EditParts.MIN_GAP_MS) null
            else slice(part, from - start, to - start)?.copy(at = maxOf(start, from) - from)
        })
    }

    /** Klip asal sebuah potongan: waktu mulainya, klipnya, dan transisi di awal serta akhir potongan. */
    data class Origin(val start: Long, val part: EditParts.Part, val enter: Int, val leave: Int)

    /** Asal potongan [start]..[start]+[length] di trek berisi [parts]; sama dengan yang dipakai pratinjau. */
    fun origin(parts: List<EditParts.Part>, start: Long, length: Long): Origin? {
        val i = parts.indices.lastOrNull { EditParts.offset(parts, it) <= start + EditParts.MIN_GAP_MS } ?: return null
        val part = parts[i]
        val from = EditParts.offset(parts, i)
        // Transisi hanya ikut bila potongan ini memang menyentuh ujung klipnya.
        val enter = if (i > 0 && start - from < EditParts.MIN_GAP_MS) part.transition else 0
        val last = from + part.length - (start + length) < EditParts.MIN_GAP_MS
        val leave = if (last) parts.getOrNull(i + 1)?.transition ?: 0 else 0
        return Origin(from, part, enter, leave)
    }

    /** [base] berurutan seperti satu trek, [baseTracks] trek asalnya, [above] dari belakang ke depan. */
    data class Render(val base: List<EditParts.Part>, val baseTracks: List<Int>, val above: List<Placed>)

    /** Susunan ekspor. [tracks] diurutkan dari paling belakang ke paling depan. */
    fun render(tracks: List<Track>, canBase: (Placed) -> Boolean): Render {
        val clips = placed(tracks)
        val levels = tracks.map { it.id }
        val shown = clips.map { Shown(levels.indexOf(it.track), it.start, it.start + it.part.length, canBase(it)) }
        val base = ArrayList<EditParts.Part>()
        val baseTracks = ArrayList<Int>()
        val above = ArrayList<Placed>()
        var end = 0L
        for (piece in arrange(shown).sortedBy { it.start }) {
            val clip = clips[piece.clip]
            if (piece.base && piece.end - piece.start < EditParts.MIN_GAP_MS) continue
            val part = slice(clip.part, piece.start - clip.start, piece.end - clip.start) ?: continue
            if (piece.base) {
                base.add(part.copy(at = if (piece.start > end) piece.start else -1))
                baseTracks.add(clip.track)
                end = maxOf(end, piece.start) + part.length
            } else above.add(Placed(clip.track, piece.start, part))
        }
        return Render(base, baseTracks, above.sortedBy { levels.indexOf(it.track) })
    }

    /** Satu baris per trek: "nomor:isi", isinya sama dengan [EditParts.format]. */
    fun format(tracks: List<Track>): String =
        tracks.joinToString("\n") { "${it.id}:${EditParts.format(it.parts)}" }

    fun parse(raw: String): List<Track> = raw.lines().mapNotNull { line ->
        val id = line.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
        val body = line.substringAfter(':', "")
        Track(id, if (body.isEmpty()) emptyList() else EditParts.parse(body))
    }
}
