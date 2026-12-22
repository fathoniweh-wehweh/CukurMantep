package dev.cukurmantep.plan

/**
 * Permintaan AI ke-1: memilih momen dari link video, tanpa transkrip.
 * Format jawabannya sengaja sama dengan yang dibaca [ClipRanges]. Kotlin murni.
 */
object MomentPrompt {
    fun build(videoUrl: String): String = """
        Tonton video ini: ${videoUrl.trim()}
        Pilih momen terbaik untuk dijadikan klip pendek. Bila ada file atau teks syarat kampanye
        di chat ini, ikuti seluruhnya (durasi, angle, larangan). Bila tidak ada, buat klip 30-90 detik.

        Aturan:
        - Tiap momen utuh: dibuka hook yang kuat, punchline tidak terpotong, klip tidak tumpang tindih.
        - Maksimal 10 momen.
        - Jawab hanya daftar, satu momen per baris, persis seperti format ini:
          02:10-03:05 | judul konteks singkat
        - Jangan menulis waktu lain di baris itu.
        - Bila kamu tidak bisa membuka videonya, katakan saja. Jangan mengarang waktu.
    """.trimIndent()
}
