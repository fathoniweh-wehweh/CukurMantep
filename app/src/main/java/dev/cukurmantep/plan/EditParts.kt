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
    ) {
        /** Lama di garis waktu (sudah memperhitungkan kecepatan). */
        val length get() = (endMs - startMs) * 100 / look.speed

        /** Posisi video sumber (dihitung dari [startMs]) menjadi lama di garis waktu, dan sebaliknya. */
        fun toTimeline(source: Long) = source * 100 / look.speed
        fun toSource(timeline: Long) = timeline * look.speed / 100
    }

    fun total(parts: List<Part>): Long = parts.sumOf { it.length }

    /** Awal bagian [index] di garis waktu. */
    fun offset(parts: List<Part>, index: Int): Long = parts.take(index).sumOf { it.length }

    /** Bagian yang berada di posisi [ms] garis waktu; -1 bila kosong. */
    fun indexAt(parts: List<Part>, ms: Long): Int {
        var end = 0L
        parts.forEachIndexed { i, p ->
            end += p.length
            if (ms < end) return i
        }
        return parts.lastIndex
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
        return parts.subList(0, index + 1) + p + parts.subList(index + 1, parts.size)
    }

    /** Tukar dengan tetangganya; [step] -1 ke kiri, 1 ke kanan. */
    fun move(parts: List<Part>, index: Int, step: Int): List<Part>? {
        val other = index + step
        if (index !in parts.indices || other !in parts.indices) return null
        return parts.toMutableList().apply { this[index] = parts[other]; this[other] = parts[index] }
    }

    /** Posisi sisip (0..jumlah) untuk titik [ms]: sesudah semua bagian yang titik tengahnya di kiri. */
    fun slotAt(parts: List<Part>, ms: Long): Int =
        parts.indices.count { offset(parts, it) + parts[it].length / 2 < ms }

    /** Seret bagian [from] ke posisi sisip [slot]; null bila tidak pindah. */
    fun reorder(parts: List<Part>, from: Int, slot: Int): List<Part>? {
        if (from !in parts.indices || slot !in 0..parts.size) return null
        val to = if (slot > from) slot - 1 else slot
        if (to == from) return null
        return parts.toMutableList().apply { add(to, removeAt(from)) }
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
        return parts.subList(0, i) + p.copy(endMs = at) + p.copy(startMs = at, transition = 0) + parts.subList(i + 1, parts.size)
    }

    /** null bila [index] salah atau hanya tersisa satu bagian. */
    fun delete(parts: List<Part>, index: Int): List<Part>? =
        if (parts.size < 2 || index !in parts.indices) null else parts.filterIndexed { i, _ -> i != index }

    /**
     * Satukan [index] dengan bagian sesudahnya. Hanya bila keduanya bersambung di video sumber,
     * supaya bagian yang sudah dihapus tidak muncul lagi.
     */
    fun merge(parts: List<Part>, index: Int): List<Part>? {
        val a = parts.getOrNull(index) ?: return null
        val b = parts.getOrNull(index + 1) ?: return null
        if (a.source != b.source || a.endMs != b.startMs || a.look != b.look) return null
        return parts.subList(0, index) + a.copy(endMs = b.endMs) + parts.subList(index + 2, parts.size)
    }

    /** "awal-akhir" dan, bila diubah, "@kecepatan,volume,putar,balik,terang,kontras,warna". */
    fun format(parts: List<Part>): String = parts.joinToString(";") {
        val l = it.look
        val extra = if (l == Look()) "" else
            "@${l.speed},${l.volume},${l.rotation},${if (l.flip) 1 else 0},${l.brightness},${l.contrast},${l.saturation}" +
                if (l.plain && !l.trimmed) "" else ",${l.scaleX},${l.scaleY},${l.angle},${l.moveX},${l.moveY},${l.cropLeft},${l.cropTop},${l.cropRight},${l.cropBottom}"
        val from = if (it.source == 0) "" else "#${it.source}"
        val fade = if (it.transition == 0) "" else "~${it.transition}"
        "${it.startMs}-${it.endMs}$extra$from$fade"
    }

    /** Daftar kosong bila teksnya rusak. */
    fun parse(raw: String): List<Part> = raw.split(';').map { whole ->
        val item = whole.substringBefore('~')
        val transition = whole.substringAfter('~', "0").toIntOrNull() ?: return emptyList()
        val body = item.substringBefore('#')
        val source = if ('#' in item) item.substringAfter('#').toIntOrNull() ?: return emptyList() else 0
        val times = body.substringBefore('@')
        val start = times.substringBefore('-').toLongOrNull()
        val end = times.substringAfter('-', "").toLongOrNull()
        if (start == null || end == null || start < 0 || end <= start) return emptyList()
        Part(start, end, parseLook(body.substringAfter('@', "")) ?: return emptyList(), source, transition)
    }

    private fun parseLook(raw: String): Look? {
        if (raw.isEmpty()) return Look()
        val n = raw.split(',').map { it.toIntOrNull() ?: return null }
        if ((n.size != 7 && n.size != 16) || n[0] !in SPEEDS) return null
        val look = Look(n[0], n[1], n[2], n[3] == 1, n[4], n[5], n[6])
        if (n.size == 7) return look
        return look.copy(scaleX = n[7], scaleY = n[8], angle = n[9], moveX = n[10], moveY = n[11], cropLeft = n[12], cropTop = n[13], cropRight = n[14], cropBottom = n[15])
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
