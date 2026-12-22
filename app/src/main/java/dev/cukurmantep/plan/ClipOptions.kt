package dev.cukurmantep.plan

/** Rentang panjang klip. */
data class ClipLength(val minMs: Long, val maxMs: Long) {
    companion object {
        val SHORT = ClipLength(15_000, 30_000)
        val MEDIUM = ClipLength(30_000, 60_000)
        val LONG = ClipLength(60_000, 90_000)
        val PRESETS = listOf(SHORT, MEDIUM, LONG)
        val CUSTOM_SECONDS = 5..600

        /**
         * Batas buatan sendiri. Min sama dengan maks berarti durasi pas. Selain itu diberi
         * jarak aman 0,2 detik supaya pembulatan frame tidak melanggar aturan kampanye.
         */
        fun custom(minSeconds: Int, maxSeconds: Int): ClipLength =
            if (minSeconds == maxSeconds) ClipLength(minSeconds * 1000L, maxSeconds * 1000L)
            else ClipLength(minSeconds * 1000L + 200, maxSeconds * 1000L - 200)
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
        // Durasi pas: sisakan ruang supaya AI tidak dipaksa mengambil seluruh video.
        val usable = if (length.minMs == length.maxMs) videoDurationMs * 4 / 5 else videoDurationMs
        val least = (usable / length.maxMs).coerceIn(1L, 5L).toInt()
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
