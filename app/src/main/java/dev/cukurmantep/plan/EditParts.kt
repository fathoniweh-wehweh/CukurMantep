package dev.cukurmantep.plan

/**
 * Potongan video di layar editor: bagian-bagian video sumber yang dipakai, berurutan.
 * Posisi "garis waktu" dihitung dari hasil sambungan, bukan dari video sumber. Kotlin murni.
 */
object EditParts {
    /** Bagian terpendek hasil belah. */
    const val MIN_MS = 500L

    data class Part(val startMs: Long, val endMs: Long) {
        val length get() = endMs - startMs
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

    /** null bila titik belah terlalu dekat dengan tepi. */
    fun split(parts: List<Part>, ms: Long): List<Part>? {
        val i = indexAt(parts, ms)
        if (i < 0) return null
        val p = parts[i]
        val at = p.startMs + (ms - offset(parts, i))
        if (at - p.startMs < MIN_MS || p.endMs - at < MIN_MS) return null
        return parts.subList(0, i) + Part(p.startMs, at) + Part(at, p.endMs) + parts.subList(i + 1, parts.size)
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
        if (a.endMs != b.startMs) return null
        return parts.subList(0, index) + Part(a.startMs, b.endMs) + parts.subList(index + 2, parts.size)
    }

    fun format(parts: List<Part>): String = parts.joinToString(";") { "${it.startMs}-${it.endMs}" }

    /** Daftar kosong bila teksnya rusak. */
    fun parse(raw: String): List<Part> {
        val out = raw.split(';').map { item ->
            val start = item.substringBefore('-').toLongOrNull()
            val end = item.substringAfter('-', "").toLongOrNull()
            if (start == null || end == null || start < 0 || end <= start) return emptyList()
            Part(start, end)
        }
        return out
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
