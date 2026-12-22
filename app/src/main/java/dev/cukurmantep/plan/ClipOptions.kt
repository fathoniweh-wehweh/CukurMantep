package dev.cukurmantep.plan

/** Rentang panjang klip yang bisa dipilih pengguna. */
enum class ClipLength(val minMs: Long, val maxMs: Long, val label: String) {
    SHORT(15_000, 30_000, "15-30 detik"),
    MEDIUM(30_000, 60_000, "30-60 detik"),
    LONG(60_000, 90_000, "60-90 detik"),
}

/** Pilihan panjang dan jumlah klip: dikirim ke perencana, lalu dicek pada jawabannya. */
data class ClipOptions(val length: ClipLength = ClipLength.MEDIUM, val count: Int = 1) {

    /** Video yang lebih pendek dari batas bawah dipakai utuh. */
    fun minMs(videoDurationMs: Long): Long = minOf(length.minMs, videoDurationMs)

    /** Jumlah diturunkan bila video tidak cukup panjang untuk klip sebanyak itu. */
    fun clipCount(videoDurationMs: Long): Int =
        minOf(count.toLong(), maxOf(1L, videoDurationMs / length.maxMs)).toInt()

    fun check(plan: Plan, videoDurationMs: Long): List<String> {
        val errors = ArrayList<String>()
        val wanted = clipCount(videoDurationMs)
        if (plan.clips.size != wanted) {
            errors += "jumlah klip harus tepat $wanted (sekarang ${plan.clips.size})"
        }
        val min = minMs(videoDurationMs)
        for (clip in plan.clips) {
            val duration = clip.endMs - clip.startMs
            if (duration < min || duration > length.maxMs) {
                errors += "klip ${clip.id}: durasi harus $min..${length.maxMs} ms (sekarang $duration ms)"
            }
        }
        return errors
    }

    companion object {
        val COUNTS = listOf(1, 3, 5)
    }
}
