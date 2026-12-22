package dev.cukurmantep.plan

/** Rentang panjang klip. */
data class ClipLength(val minMs: Long, val maxMs: Long) {
    companion object {
        val SHORT = ClipLength(15_000, 30_000)
        val MEDIUM = ClipLength(30_000, 60_000)
        val LONG = ClipLength(60_000, 90_000)
        val PRESETS = listOf(SHORT, MEDIUM, LONG)
        val CUSTOM_SECONDS = 10..600

        /** Panjang pilihan sendiri, diberi kelonggaran 10 detik supaya kalimat bisa selesai. */
        fun custom(seconds: Int) = ClipLength(maxOf(5, seconds - 10) * 1000L, (seconds + 10) * 1000L)
    }
}

/** Pilihan panjang dan jumlah klip: dikirim ke perencana, lalu dicek pada jawabannya. */
data class ClipOptions(val length: ClipLength = ClipLength.MEDIUM, val count: Int = AUTO) {

    /** Video yang lebih pendek dari batas bawah dipakai utuh. */
    fun minMs(videoDurationMs: Long): Long = minOf(length.minMs, videoDurationMs)

    /** Jumlah klip terbanyak yang muat di video. */
    private fun fits(videoDurationMs: Long): Int =
        (videoDurationMs / length.minMs).coerceIn(1L, PlanValidator.MAX_CLIPS.toLong()).toInt()

    fun countRange(videoDurationMs: Long): IntRange {
        val most = fits(videoDurationMs)
        if (count != AUTO) return minOf(count, most).let { it..it }
        val least = (videoDurationMs / length.maxMs).coerceIn(1L, 5L).toInt()
        return minOf(least, most)..most
    }

    fun check(plan: Plan, videoDurationMs: Long): List<String> {
        val errors = ArrayList<String>()
        val wanted = countRange(videoDurationMs)
        if (plan.clips.size !in wanted) {
            errors += "jumlah klip harus ${wanted.first} sampai ${wanted.last} (sekarang ${plan.clips.size})"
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
        /** Sebanyak momen yang layak. */
        const val AUTO = 0
        val COUNTS = listOf(AUTO, 1, 3, 5)
    }
}
