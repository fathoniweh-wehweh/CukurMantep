package dev.cukurmantep.transcribe

/**
 * Prompt pembuka untuk decoder Whisper, per bahasa. Kotlin murni.
 *
 * Whisper meniru gaya prompt: ejaan, tanda baca, dan huruf kapital. Tanpa prompt, model kecil
 * sering menghasilkan teks tanpa tanda baca atau dengan ejaan yang tidak konsisten.
 *
 * Aturan: hanya ASCII (JNI membaca string sebagai UTF-8 termodifikasi), pendek (prompt dibaca
 * di setiap jendela 30 detik), dan berbentuk kalimat biasa, bukan perintah, supaya tidak
 * "dibacakan ulang" oleh Whisper saat audio hening.
 */
object WhisperPrompts {

    const val ID = "Berikut transkrip percakapan berbahasa Indonesia, lengkap dengan tanda baca dan huruf kapital yang benar."

    /** Prompt untuk [language] (kode ISO 639-1); string kosong berarti tanpa prompt. */
    fun forLanguage(language: String): String = when (language.lowercase()) {
        "id" -> ID
        else -> ""
    }
}
