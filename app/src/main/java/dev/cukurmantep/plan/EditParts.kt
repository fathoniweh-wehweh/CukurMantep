package dev.cukurmantep.plan

/**
 * Potongan video di layar editor: bagian-bagian video sumber yang dipakai, berurutan.
 * Posisi "garis waktu" dihitung dari hasil sambungan, bukan dari video sumber. Kotlin murni.
 */
object EditParts {
    /** Bagian terpendek hasil belah. */
    const val MIN_MS = 500L

    /** Pengaturan per bagian. Persen dan derajat bulat supaya teks simpanannya pasti. */
    data class Look(
        val speed: Int = 100,
        val volume: Int = 100,
        /** 0, 90, 180, atau 270 searah jarum jam. */
        val rotation: Int = 0,
        val flip: Boolean = false,
        val brightness: Int = 0,
        val contrast: Int = 0,
        val saturation: Int = 0,
        /** Ukuran dalam persen, sudut dalam derajat, geser dan potong tepi dalam persen. */
        val scaleX: Int = 100,
        val scaleY: Int = 100,
        val angle: Int = 0,
        val moveX: Int = 0,
        val moveY: Int = 0,
        val cropLeft: Int = 0,
        val cropTop: Int = 0,
        val cropRight: Int = 0,
        val cropBottom: Int = 0,
        /** Animasi kamera, lihat [CameraMotion]; 0 = diam. */
        val motion: Int = 0,
        /** Nuansa video (jadul, sketsa, dll); 0 = tanpa. */
        val style: Int = 0,
    ) {
        val plain get() = scaleX == 100 && scaleY == 100 && angle == 0 && moveX == 0 && moveY == 0
        val trimmed get() = cropLeft + cropTop + cropRight + cropBottom > 0
    }

    val SPEEDS = listOf(25, 50, 75, 100, 125, 150, 200, 300, 400)

    data class Part(
        val startMs: Long,
        val endMs: Long,
        val look: Look = Look(),
        /** Nomor video sumber; 0 = video utama proyek. */
        val source: Int = 0,
        /** Transisi dari klip sebelumnya ke klip ini; 0 = tanpa. */
        val transition: Int = 0,
        /** Klip yang digabung memakai nomor yang sama dan selalu berurutan; 0 = sendiri. */
        val group: Int = 0,
        /** Susunan layar bagi, lihat SplitLayout. */
        val layout: Int = 0,
        /** Potongan ke-2 dan ke-3 yang tampil bersamaan; lamanya mengikuti bagian ini. */
        val cells: List<Part> = emptyList(),
        /** Waktu mulai di garis waktu; -1 = menyambung bagian sebelumnya. */
        val at: Long = -1,
        /** Nomor tetap klip di trek selain Video 1, supaya pilihan di layar tidak lepas; 0 = tanpa. */
        val id: Int = 0,
    ) {
        /** Lama di garis waktu (sudah memperhitungkan kecepatan). */
        val length get() = (endMs - startMs) * 100 / look.speed

        /** Posisi video sumber (dihitung dari [startMs]) menjadi lama di garis waktu, dan sebaliknya. */
        fun toTimeline(source: Long) = source * 100 / look.speed
        fun toSource(timeline: Long) = timeline * look.speed / 100
    }

    fun total(parts: List<Part>): Long = offset(parts, parts.size)

    /** Awal bagian [index] di garis waktu; [index] = jumlah bagian berarti akhir video. */
    fun offset(parts: List<Part>, index: Int): Long {
        var end = 0L
        for (i in 0 until minOf(index, parts.size)) end = maxOf(end, parts[i].at) + parts[i].length
        return if (index < parts.size) maxOf(end, parts[index].at) else end
    }

    /** Celah yang lebih pendek dari satu frame diabaikan (sisa pembulatan kecepatan). */
    const val MIN_GAP_MS = 40L

    /** Satu ruas yang diputar atau dirender berurutan; [part] = -1 berarti celah hitam. */
    data class Segment(val part: Int, val start: Long, val length: Long)

    /** Garis waktu sebagai ruas berurutan: bagian video, dengan celah di antaranya. */
    fun segments(parts: List<Part>, length: Long = 0): List<Segment> {
        val result = ArrayList<Segment>()
        var end = 0L
        parts.forEachIndexed { i, p ->
            val start = offset(parts, i)
            if (start - end >= MIN_GAP_MS) result.add(Segment(-1, end, start - end))
            result.add(Segment(i, start, p.length))
            end = start + p.length
        }
        // Trek lain lebih panjang: sisanya hitam.
        if (length - end >= MIN_GAP_MS) result.add(Segment(-1, end, length - end))
        return result
    }

    /** Potongan sebagian garis waktu untuk dirender sendiri: waktu mulainya dilepas. */
    fun alone(parts: List<Part>, range: IntRange): List<Part> =
        parts.subList(range.first, range.last + 1).map { it.copy(at = -1) }

    /** Bagian yang berada di posisi [ms] garis waktu (celah ikut bagian sesudahnya); -1 bila kosong. */
    fun indexAt(parts: List<Part>, ms: Long): Int {
        var end = 0L
        parts.forEachIndexed { i, p ->
            end = maxOf(end, p.at) + p.length
            if (ms < end) return i
        }
        return parts.lastIndex
    }

    /** Rentang kosong di antara bagian, urut dari awal; akhir rentang tidak ikut. */
    fun gaps(parts: List<Part>): List<LongRange> = parts.indices.mapNotNull { i ->
        val before = if (i == 0) 0L else offset(parts, i - 1) + parts[i - 1].length
        val start = offset(parts, i)
        if (start > before) before until start else null
    }

    /**
     * Geser bagian [index] supaya mulai di [at] tanpa mengubah urutan. Tidak menimpa tetangganya,
     * dan bagian sesudahnya tetap di tempatnya. Klip gabungan bergeser sebagai satu blok.
     */
    fun moveTo(parts: List<Part>, index: Int, at: Long): List<Part> {
        if (index !in parts.indices) return parts
        val block = block(parts, index)
        val before = if (block.first == 0) 0L else offset(parts, block.first - 1) + parts[block.first - 1].length
        val length = offset(parts, block.last) + parts[block.last].length - offset(parts, block.first)
        val next = if (block.last < parts.lastIndex) offset(parts, block.last + 1) else null
        val latest = if (next == null) Long.MAX_VALUE else maxOf(before, next - length)
        val start = at.coerceIn(before, latest)
        if (start == offset(parts, block.first)) return parts
        return parts.mapIndexed { i, p ->
            when {
                i == block.first -> p.copy(at = if (start == before) -1 else start)
                i in block -> p.copy(at = -1)
                // Bila jadi menempel, bagian sesudahnya kembali ikut menyambung.
                i == block.last + 1 -> p.copy(at = if (next!! > start + length) next else -1)
                else -> p
            }
        }
    }

    /** Sesudah urutan ditukar, celah tetap di nomor urutnya; klipnya yang berpindah. */
    private fun keepGaps(old: List<Part>, new: List<Part>): List<Part> {
        var oldEnd = 0L
        var end = 0L
        return new.mapIndexed { i, p ->
            val oldStart = offset(old, i)
            val gap = oldStart - oldEnd
            oldEnd = oldStart + old[i].length
            val start = end + gap
            end = start + p.length
            p.copy(at = if (gap > 0) start else -1)
        }
    }

    /** Titik potong di video sumber untuk posisi [ms]; null bila terlalu dekat dengan tepi bagian. */
    private fun cutPoint(parts: List<Part>, ms: Long): Pair<Int, Long>? {
        val i = indexAt(parts, ms)
        if (i < 0) return null
        val p = parts[i]
        val at = p.startMs + p.toSource(ms - offset(parts, i))
        if (at - p.startMs < MIN_MS || p.endMs - at < MIN_MS) return null
        return i to at
    }

    private fun replace(parts: List<Part>, index: Int, part: Part) =
        parts.mapIndexed { i, old -> if (i == index) part else old }

    /** Buang awal bagian sampai posisi [ms]. */
    fun trimStart(parts: List<Part>, ms: Long): List<Part>? =
        cutPoint(parts, ms)?.let { (i, at) -> replace(parts, i, parts[i].copy(startMs = at)) }

    /** Buang akhir bagian mulai posisi [ms]. */
    fun trimEnd(parts: List<Part>, ms: Long): List<Part>? =
        cutPoint(parts, ms)?.let { (i, at) -> replace(parts, i, parts[i].copy(endMs = at)) }

    /** Geser tepi klip [index] ke waktu sumber baru; boleh melebar lagi sampai [sourceEnd]. */
    fun resize(parts: List<Part>, index: Int, startMs: Long, endMs: Long, sourceEnd: Long): List<Part>? {
        val p = parts.getOrNull(index) ?: return null
        val last = maxOf(sourceEnd, p.endMs)
        val start = startMs.coerceIn(0L, maxOf(0L, last - MIN_MS))
        val end = endMs.coerceIn(minOf(last, start + MIN_MS), last)
        if (end <= start || (start == p.startMs && end == p.endMs)) return null
        return replace(parts, index, p.copy(startMs = start, endMs = end))
    }

    fun duplicate(parts: List<Part>, index: Int): List<Part>? {
        val p = parts.getOrNull(index) ?: return null
        return parts.subList(0, index + 1) + p.copy(at = -1) + parts.subList(index + 1, parts.size)
    }

    /** Tukar dengan tetangganya; [step] -1 ke kiri, 1 ke kanan. */
    fun move(parts: List<Part>, index: Int, step: Int): List<Part>? {
        val other = index + step
        if (index !in parts.indices || other !in parts.indices) return null
        return keepGaps(parts, parts.toMutableList().apply { this[index] = parts[other]; this[other] = parts[index] })
    }

    /** Posisi sisip (0..jumlah) untuk titik [ms]: sesudah semua bagian yang titik tengahnya di kiri. */
    fun slotAt(parts: List<Part>, ms: Long): Int =
        parts.indices.count { offset(parts, it) + parts[it].length / 2 < ms }

    /** Seret bagian [from] ke posisi sisip [slot]; null bila tidak pindah. */
    fun reorder(parts: List<Part>, from: Int, slot: Int): List<Part>? {
        if (from !in parts.indices || slot !in 0..parts.size) return null
        // Klip gabungan pindah sebagai satu blok, dan tidak bisa disisipi.
        val block = block(parts, from)
        var at = slot
        if (at > 0 && at < parts.size && parts[at].group != 0 && parts[at - 1].group == parts[at].group) {
            val other = block(parts, at)
            at = if (at > from) other.last + 1 else other.first
        }
        if (at >= block.first && at <= block.last + 1) return null
        val moving = parts.subList(block.first, block.last + 1).toList()
        val rest = parts.toMutableList().apply { subList(block.first, block.last + 1).clear() }
        rest.addAll(if (at > block.last) at - moving.size else at, moving)
        return keepGaps(parts, rest)
    }

    /** Nomor-nomor klip gabungan tempat [index] berada. */
    fun block(parts: List<Part>, index: Int): IntRange {
        val id = parts.getOrNull(index)?.group ?: return index..index
        if (id == 0) return index..index
        var first = index
        var last = index
        while (first > 0 && parts[first - 1].group == id) first--
        while (last < parts.lastIndex && parts[last + 1].group == id) last++
        return first..last
    }

    /** Letakkan [items] di tempat klip pilihan paling kiri, lalu buang klip pilihan yang lain. */
    private fun replacePicks(parts: List<Part>, picks: List<Int>, items: List<Part>): List<Part> {
        val at = picks.minOrNull()!!
        val before = parts.indices.filter { it < at }.map { parts[it] }
        val after = parts.indices.filter { it > at && it !in picks }.map { parts[it] }
        // Celah di depan blok dipertahankan; di dalam blok, klip menempel.
        val placed = items.mapIndexed { n, p -> p.copy(at = if (n == 0) parts[at].at else -1) }
        return before + placed + after
    }

    /** Gabung klip pilihan menjadi satu blok, urut sesuai urutan memilih. */
    fun join(parts: List<Part>, picks: List<Int>): List<Part>? {
        if (picks.size < 2 || picks.distinct().size != picks.size || picks.any { it !in parts.indices }) return null
        val id = parts.maxOf { it.group } + 1
        return replacePicks(parts, picks, picks.mapIndexed { n, i ->
            parts[i].copy(group = id, transition = if (n == 0) parts[i].transition else 0)
        })
    }

    fun unjoin(parts: List<Part>, index: Int): List<Part>? {
        val id = parts.getOrNull(index)?.group ?: return null
        if (id == 0) return null
        return parts.map { if (it.group == id) it.copy(group = 0) else it }
    }

    /** Layar bagi: pilihan pertama jadi potongan 1, sisanya menumpang; lamanya mengikuti klip terpendek. */
    fun splitScreen(parts: List<Part>, picks: List<Int>): List<Part>? {
        if (picks.size < 2 || picks.distinct().size != picks.size) return null
        if (picks.any { it !in parts.indices }) return null
        // Ukuran dan geser dipakai ulang sebagai zoom dan geser di dalam kotak, jadi mulai dari awal.
        fun clean(p: Part) = p.copy(
            look = p.look.copy(scaleX = 100, scaleY = 100, angle = 0, moveX = 0, moveY = 0, cropLeft = 0, cropTop = 0, cropRight = 0, cropBottom = 0),
            transition = 0, group = 0, layout = 0,
        )
        val first = parts[picks[0]]
        // Klip yang sudah dibagi ikut digabung; potongannya mempertahankan skala dan posisinya.
        val all = picks.flatMap { i ->
            val p = parts[i]
            if (p.cells.isEmpty()) listOf(clean(p))
            else listOf(p.copy(cells = emptyList(), transition = 0, group = 0, layout = 0)) + p.cells
        }
        val shortest = picks.minOf { parts[it].length }
        val host = all[0].copy(
            endMs = all[0].startMs + all[0].toSource(shortest), transition = first.transition, cells = all.drop(1),
        )
        return replacePicks(parts, picks, listOf(host))
    }

    /** Kembalikan potongan layar bagi menjadi klip biasa yang berurutan. */
    fun unsplit(parts: List<Part>, index: Int): List<Part>? {
        val p = parts.getOrNull(index) ?: return null
        if (p.cells.isEmpty()) return null
        return parts.subList(0, index) + p.copy(cells = emptyList(), layout = 0) + p.cells.map { it.copy(group = p.group) } +
            parts.subList(index + 1, parts.size)
    }

    /** Ubah potongan [cell] layar bagi di klip [index]; 0 = potongan pertama. */
    fun cellLook(parts: List<Part>, index: Int, cell: Int, change: (Look) -> Look): List<Part> {
        val p = parts.getOrNull(index) ?: return parts
        if (cell == 0) return look(parts, index, change)
        if (cell - 1 !in p.cells.indices) return parts
        val cells = p.cells.mapIndexed { i, c -> if (i == cell - 1) c.copy(look = change(c.look)) else c }
        return replace(parts, index, p.copy(cells = cells))
    }

    fun look(parts: List<Part>, index: Int, change: (Look) -> Look): List<Part> =
        if (index !in parts.indices) parts
        else replace(parts, index, parts[index].copy(look = change(parts[index].look)))

    /** Sisipkan [part] sesudah bagian [index]. */
    fun insert(parts: List<Part>, index: Int, part: Part): List<Part> {
        val at = (index + 1).coerceIn(0, parts.size)
        return parts.subList(0, at) + part + parts.subList(at, parts.size)
    }

    /** null bila titik belah terlalu dekat dengan tepi. */
    fun split(parts: List<Part>, ms: Long): List<Part>? {
        val (i, at) = cutPoint(parts, ms) ?: return null
        val p = parts[i]
        // Potongan layar bagi di paruh kedua melanjutkan dari titik yang sama.
        val passed = p.toTimeline(at - p.startMs)
        val cells = p.cells.map {
            it.copy(startMs = minOf(it.startMs + it.toSource(passed), maxOf(it.startMs, it.endMs - 100)))
        }
        return parts.subList(0, i) + p.copy(endMs = at) + p.copy(startMs = at, transition = 0, cells = cells, at = -1) +
            parts.subList(i + 1, parts.size)
    }

    /**
     * Hapus bagian [index] dan tinggalkan celah: bagian sesudahnya tetap di tempatnya.
     * Di dalam klip gabungan, anggota lain tetap menempel dan celahnya pindah ke belakang blok.
     * null bila [index] salah atau hanya tersisa satu bagian.
     */
    fun delete(parts: List<Part>, index: Int): List<Part>? {
        if (parts.size < 2 || index !in parts.indices) return null
        val rest = parts.filterIndexed { i, _ -> i != index }
        if (index == parts.lastIndex) return rest
        val block = block(parts, index)
        // Yang ditahan posisinya: bagian sesudahnya, atau sesudah blok bila yang dihapus di tengah blok.
        val keep = if (index > block.first) block.last + 1 else index + 1
        if (keep > parts.lastIndex) return rest
        val old = offset(parts, keep)
        val at = keep - 1
        val free = rest.mapIndexed { i, p -> if (i == at) p.copy(at = -1) else p }
        return if (old <= offset(free, at)) free else free.mapIndexed { i, p -> if (i == at) p.copy(at = old) else p }
    }

    /**
     * Satukan [index] dengan bagian sesudahnya. Hanya bila keduanya bersambung di video sumber,
     * supaya bagian yang sudah dihapus tidak muncul lagi.
     */
    fun merge(parts: List<Part>, index: Int): List<Part>? {
        val a = parts.getOrNull(index) ?: return null
        val b = parts.getOrNull(index + 1) ?: return null
        if (a.source != b.source || a.endMs != b.startMs || a.look != b.look) return null
        if (a.group != b.group || a.cells.isNotEmpty() || b.cells.isNotEmpty()) return null
        // Ada celah di antaranya: jangan disatukan, nanti celahnya hilang.
        if (offset(parts, index + 1) > offset(parts, index) + a.length) return null
        return parts.subList(0, index) + a.copy(endMs = b.endMs) + parts.subList(index + 2, parts.size)
    }

    /** "awal-akhir" dan, bila diubah, "@kecepatan,volume,putar,balik,terang,kontras,warna". */
    fun format(parts: List<Part>): String = parts.joinToString(";") { p ->
        // Potongan layar bagi ditulis sesudah "|"; gabungan dan susunan sesudah "^".
        val time = if (p.id != 0) ",${p.at},${p.id}" else if (p.at < 0) "" else ",${p.at}"
        val mark = if (p.group == 0 && p.layout == 0 && time.isEmpty()) "" else "^${p.group},${p.layout}$time"
        item(p) + mark + p.cells.joinToString("") { "|" + item(it) }
    }

    private fun item(it: Part): String {
        val l = it.look
        val extra = if (l == Look()) "" else
            "@${l.speed},${l.volume},${l.rotation},${if (l.flip) 1 else 0},${l.brightness},${l.contrast},${l.saturation}" +
                if (l.plain && !l.trimmed && l.motion == 0 && l.style == 0) "" else ",${l.scaleX},${l.scaleY},${l.angle},${l.moveX},${l.moveY},${l.cropLeft},${l.cropTop},${l.cropRight},${l.cropBottom}" + (if (l.motion == 0 && l.style == 0) "" else ",${l.motion}") +
                    (if (l.style == 0) "" else ",${l.style}")
        val from = if (it.source == 0) "" else "#${it.source}"
        val fade = if (it.transition == 0) "" else "~${it.transition}"
        return "${it.startMs}-${it.endMs}$extra$from$fade"
    }

    /** Daftar kosong bila teksnya rusak. */
    fun parse(raw: String): List<Part> = raw.split(';').map { all ->
        val pieces = all.split('|')
        val head = pieces[0]
        val host = parseItem(head.substringBefore('^')) ?: return emptyList()
        val mark = head.substringAfter('^', "0,0").split(',').map { it.toLongOrNull() ?: return emptyList() }
        if (mark.size !in 2..4) return emptyList()
        val cells = pieces.drop(1).map { parseItem(it) ?: return emptyList() }
        host.copy(
            group = mark[0].toInt(), layout = mark[1].toInt(), cells = cells,
            at = mark.getOrElse(2) { -1L }, id = mark.getOrElse(3) { 0L }.toInt(),
        )
    }

    private fun parseItem(whole: String): Part? {
        val item = whole.substringBefore('~')
        val transition = whole.substringAfter('~', "0").toIntOrNull() ?: return null
        val body = item.substringBefore('#')
        val source = if ('#' in item) item.substringAfter('#').toIntOrNull() ?: return null else 0
        val times = body.substringBefore('@')
        val start = times.substringBefore('-').toLongOrNull()
        val end = times.substringAfter('-', "").toLongOrNull()
        if (start == null || end == null || start < 0 || end <= start) return null
        return Part(start, end, parseLook(body.substringAfter('@', "")) ?: return null, source, transition)
    }

    private fun parseLook(raw: String): Look? {
        if (raw.isEmpty()) return Look()
        val n = raw.split(',').map { it.toIntOrNull() ?: return null }
        if ((n.size != 7 && n.size != 16 && n.size != 17 && n.size != 18) || n[0] !in SPEEDS) return null
        val look = Look(n[0], n[1], n[2], n[3] == 1, n[4], n[5], n[6])
        if (n.size == 7) return look
        return look.copy(scaleX = n[7], scaleY = n[8], angle = n[9], moveX = n[10], moveY = n[11], cropLeft = n[12], cropTop = n[13], cropRight = n[14], cropBottom = n[15], motion = n.getOrElse(16) { 0 }, style = n.getOrElse(17) { 0 })
    }

    /** Riwayat untuk undo dan redo. */
    class History(initial: List<Part>, private val limit: Int = 100) {
        var parts: List<Part> = initial
            private set
        private val past = ArrayList<List<Part>>()
        private val future = ArrayList<List<Part>>()

        val canUndo get() = past.isNotEmpty()
        val canRedo get() = future.isNotEmpty()

        fun change(next: List<Part>) {
            if (next == parts) return
            past.add(parts)
            if (past.size > limit) past.removeAt(0)
            future.clear()
            parts = next
        }

        fun undo() {
            if (past.isEmpty()) return
            future.add(parts)
            parts = past.removeAt(past.lastIndex)
        }

        fun redo() {
            if (future.isEmpty()) return
            past.add(parts)
            parts = future.removeAt(future.lastIndex)
        }
    }
}
