package dev.cukurmantep.plan

import kotlinx.serialization.json.Json

sealed interface DecodeResult {
    data class Ok(val plan: Plan) : DecodeResult
    data class Error(val message: String) : DecodeResult
}

/**
 * Parsing JSON Plan yang ketat: semua field wajib, field tambahan ditolak, tipe harus tepat
 * (angka dalam tanda kutip, mis. "1000", ditolak). Satu-satunya tempat Plan dibaca/ditulis.
 */
object PlanJson {
    private val strict = Json {
        ignoreUnknownKeys = false
        isLenient = false
        coerceInputValues = false
    }

    fun decode(text: String): DecodeResult = try {
        DecodeResult.Ok(strict.decodeFromString(Plan.serializer(), text))
    } catch (e: IllegalArgumentException) {
        // SerializationException turunan IllegalArgumentException. Pesannya bisa panjang
        // (ada saran konfigurasi di baris berikutnya); cukup baris pertama.
        val first = (e.message ?: "format tidak dikenal").lineSequence().first().take(240)
        DecodeResult.Error(first)
    }

    fun encode(plan: Plan): String = strict.encodeToString(Plan.serializer(), plan)
}
