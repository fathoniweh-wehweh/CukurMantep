package dev.cukurmantep.plan

/** Pilihan konverter dan hitungannya. Kotlin murni. */
object ConvertPlan {
    const val READY = 0
    const val SMALL = 1
    const val AUDIO = 2
    const val MUTE = 3

    /** Tinggi gambar baru bila sisi pendek melebihi [limit]; null = ukuran tetap. */
    fun height(width: Int, height: Int, limit: Int): Int? {
        val short = minOf(width, height)
        if (short <= 0 || short <= limit) return null
        return (height.toLong() * limit / short).toInt() / 2 * 2
    }

    /** Bitrate video hasil (bit per detik). */
    fun bitrate(limit: Int) = when {
        limit >= 1080 -> 8_000_000
        limit >= 720 -> 4_000_000
        else -> 1_500_000
    }

    /** Perkiraan byte hasil, untuk memeriksa sisa penyimpanan. */
    fun bytes(durationMs: Long, videoBitrate: Int) = durationMs * (videoBitrate + 192_000L) / 8000

    fun name(original: String, extension: String): String {
        val base = original.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().take(60)
        return "${base.ifEmpty { "hasil" }}_konversi.$extension"
    }
}
