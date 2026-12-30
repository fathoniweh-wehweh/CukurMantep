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

    /** Bitrate video file asli, dihitung dari ukuran dan lamanya; 0 bila tidak diketahui. */
    fun sourceBitrate(fileBytes: Long, durationMs: Long): Int =
        if (fileBytes <= 0 || durationMs <= 0) 0
        else (fileBytes * 8000 / durationMs - 128_000).coerceIn(150_000, 100_000_000).toInt()

    /**
     * Bitrate video hasil (bit per detik). Tidak pernah jauh di atas file asli, karena konversi
     * tidak menambah ketajaman. [efficient] = asal H.265/VP9/AV1, yang butuh lebih banyak di H.264.
     */
    fun bitrate(mode: Int, limit: Int, source: Int, efficient: Boolean): Int {
        val top = when {
            limit >= 1080 -> 8_000_000
            limit >= 720 -> 4_000_000
            else -> 1_500_000
        }
        if (source <= 0) return top
        val percent = (if (mode == SMALL) 65 else 115) * (if (efficient) 160 else 100) / 100
        return (source.toLong() * percent / 100).coerceIn(200_000L, top.toLong()).toInt()
    }

    /** Perkiraan byte hasil, untuk memeriksa sisa penyimpanan. */
    fun bytes(durationMs: Long, videoBitrate: Int) = durationMs * (videoBitrate + 192_000L) / 8000

    fun name(original: String, extension: String): String {
        val base = original.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().take(60)
        return "${base.ifEmpty { "hasil" }}_konversi.$extension"
    }
}
