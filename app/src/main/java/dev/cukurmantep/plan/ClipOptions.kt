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

/**
 * Pilihan panjang klip: dikirim ke perencana, lalu dicek pada jawabannya.
 * Jumlah klip selalu otomatis; angka di layar hanya perkiraan.
 */
data class ClipOptions(val length: ClipLength = ClipLength.MEDIUM) {

    /** Video yang lebih pendek dari batas bawah dipakai utuh. */
    fun minMs(videoDurationMs: Long): Long = minOf(length.minMs, videoDurationMs)

    /** Perkiraan jumlah klip. Batas atasnya wajib, batas bawahnya hanya anjuran untuk AI. */
    fun countRange(videoDurationMs: Long): IntRange {
        // Jumlah klip terbanyak yang muat di video.
        val most = (videoDurationMs / length.minMs).coerceIn(1L, PlanValidator.MAX_AI_CLIPS.toLong()).toInt()
        // Durasi pas: sisakan ruang supaya AI tidak dipaksa mengambil seluruh video.
        val usable = if (length.minMs == length.maxMs) videoDurationMs * 4 / 5 else videoDurationMs
        val least = (usable / length.maxMs).coerceIn(1L, 5L).toInt()
        return minOf(least, most)..most
    }

    fun check(plan: Plan, videoDurationMs: Long): List<String> {
        val errors = ArrayList<String>()
        val most = countRange(videoDurationMs).last
        if (plan.clips.size > most) {
            errors += "jumlah klip maksimal $most (sekarang ${plan.clips.size})"
        }
        // Batas durasi dari syarat kampanye menggantikan pilihan di layar.
        val campaignMin = (plan.campaign?.minSeconds ?: 0) * 1000L
        val campaignMax = (plan.campaign?.maxSeconds ?: 0) * 1000L
        var min = if (campaignMin > 0) minOf(campaignMin, videoDurationMs) else minMs(videoDurationMs)
        var max = if (campaignMax > 0) campaignMax else length.maxMs
        if (min > max) {
            if (campaignMin > 0) max = ClipLength.CUSTOM_SECONDS.last * 1000L else min = 0
        }
        for (clip in plan.clips) {
            val duration = clip.endMs - clip.startMs
            if (duration < min || duration > max) {
                errors += "klip ${clip.id}: durasi harus $min..$max ms (sekarang $duration ms)"
            }
        }
        return errors
    }
}
