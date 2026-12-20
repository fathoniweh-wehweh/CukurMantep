package dev.cukurmantep.diag

import java.io.File

/**
 * Membaca angka memori proses dari `/proc/self/status` (Linux/Android).
 * `VmHWM` = puncak RSS sejak proses dimulai; `VmRSS` = RSS saat ini. Satuan kB.
 * Pemisahan [parseKb] dari pembacaan file membuatnya mudah diuji unit.
 */
object ProcStatus {

    fun parseKb(statusText: String, key: String): Long? {
        for (line in statusText.lineSequence()) {
            if (line.startsWith("$key:")) {
                return line.substringAfter(':').trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull()
            }
        }
        return null
    }

    private fun read(key: String): Long? = try {
        parseKb(File("/proc/self/status").readText(), key)
    } catch (_: Exception) {
        null
    }

    /** Puncak RSS proses (kB), atau null jika tidak terbaca. */
    fun peakRssKb(): Long? = read("VmHWM")

    /** RSS saat ini (kB), atau null jika tidak terbaca. */
    fun currentRssKb(): Long? = read("VmRSS")
}
