package dev.cukurmantep.plan

/**
 * Alur satu klip untuk cliper: gambar awal (thumbnail), hook, dan penutup. Berlaku untuk semua klip,
 * berapa pun panjangnya. Kotlin murni. Semua waktu dalam milidetik.
 */
data class ClipFlow(
    val thumbMs: Long = 300,
    /** true = gambar awal menambah durasi (tanpa suara); false = menimpa awal video. */
    val thumbInsert: Boolean = false,
    val hook: Int = HOOK_TEXT,
    val hookMs: Long = 3000,
    /** Kosong = judul tiap klip. */
    val hookText: String = "",
    val closing: Boolean = true,
    val closingMs: Long = 3000,
    /** Kosong = tidak ada tulisan penutup. */
    val closingText: String = "",
) {
    /** Satu potongan garis waktu hasil. */
    data class Block(val kind: Int, val start: Long, val end: Long)

    /** Lama cuplikan di depan klip sepanjang [length]; 0 bila tidak dipakai. */
    fun teaserMs(length: Long) = if (hook == HOOK_TEASER) minOf(hookMs, length) else 0L

    fun insertMs(hasImage: Boolean) = if (hasImage && thumbInsert) thumbMs else 0L

    /** Lama hasil render. */
    fun total(length: Long, hasImage: Boolean) = insertMs(hasImage) + teaserMs(length) + length

    /** Awal cuplikan di dalam klip, dijaga supaya tidak melewati ujungnya. */
    fun teaserStart(wanted: Long, length: Long) = wanted.coerceIn(0L, maxOf(0L, length - teaserMs(length)))

    /** Letak tiap bagian pada hasil render, untuk digambar di garis waktu. */
    fun blocks(length: Long, hasImage: Boolean): List<Block> {
        val out = ArrayList<Block>()
        val inserted = insertMs(hasImage)
        val teaser = teaserMs(length)
        val total = total(length, hasImage)
        if (hasImage) out += Block(THUMB, 0, minOf(thumbMs, total))
        if (hook == HOOK_TEXT) out += Block(HOOK, inserted, inserted + minOf(hookMs, length))
        if (hook == HOOK_TEASER) out += Block(HOOK, inserted, inserted + teaser)
        out += Block(VIDEO, inserted + teaser, total)
        if (closing) out += Block(CLOSING, total - minOf(closingMs, length), total)
        return out
    }

    fun encode() = listOf(
        "thumbMs=$thumbMs", "thumbInsert=$thumbInsert", "hook=$hook", "hookMs=$hookMs", "hookText=${flat(hookText)}",
        "closing=$closing", "closingMs=$closingMs", "closingText=${flat(closingText)}",
    ).joinToString("\n")

    private fun flat(s: String) = s.replace('\n', ' ')

    companion object {
        const val HOOK_OFF = 0
        const val HOOK_TEXT = 1
        const val HOOK_TEASER = 2

        const val THUMB = 0
        const val HOOK = 1
        const val VIDEO = 2
        const val CLOSING = 3

        const val MIN_THUMB = 100L
        const val MAX_THUMB = 3000L
        const val MIN_PART = 500L
        const val MAX_PART = 10_000L

        /** Tidak mengubah apa pun: proyek yang belum pernah mengatur alur. */
        val NONE = ClipFlow(hook = HOOK_OFF, closing = false)

        fun decode(raw: String): ClipFlow {
            val map = raw.lines().mapNotNull {
                val at = it.indexOf('=')
                if (at < 0) null else it.substring(0, at) to it.substring(at + 1)
            }.toMap()
            val base = ClipFlow()
            fun ms(key: String, fallback: Long, min: Long, max: Long) =
                map[key]?.toLongOrNull()?.coerceIn(min, max) ?: fallback
            return ClipFlow(
                ms("thumbMs", base.thumbMs, MIN_THUMB, MAX_THUMB),
                map["thumbInsert"] == "true",
                map["hook"]?.toIntOrNull()?.coerceIn(HOOK_OFF, HOOK_TEASER) ?: base.hook,
                ms("hookMs", base.hookMs, MIN_PART, MAX_PART),
                map["hookText"].orEmpty(),
                map["closing"]?.let { it == "true" } ?: base.closing,
                ms("closingMs", base.closingMs, MIN_PART, MAX_PART),
                map["closingText"].orEmpty(),
            )
        }
    }
}
