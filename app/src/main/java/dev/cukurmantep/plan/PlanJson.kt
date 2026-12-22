package dev.cukurmantep.plan

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

sealed interface DecodeResult {
    data class Ok(val plan: Plan) : DecodeResult
    data class Error(val message: String) : DecodeResult
}

/**
 * Parsing JSON Plan yang ketat: semua field wajib, field tambahan ditolak, tipe harus tepat.
 * Angka dalam tanda kutip (mis. "1000") ditolak lewat pemeriksaan sendiri, karena
 * kotlinx.serialization menerimanya meski isLenient = false. Desimal untuk milidetik
 * ditolak oleh kotlinx. Satu-satunya tempat Plan dibaca/ditulis.
 */
object PlanJson {
    private val strict = Json {
        ignoreUnknownKeys = false
        isLenient = false
        coerceInputValues = false
    }

    /** Field yang harus berupa angka polos di JSON. */
    private val NUMERIC_KEYS = setOf(
        "version", "id", "start_ms", "end_ms", "min_seconds", "max_seconds",
    )

    fun decode(text: String): DecodeResult = try {
        // Thumbnail tidak dipakai lagi: buang diam-diam bila AI (atau Plan lama) masih menyertakannya.
        val root = strict.parseToJsonElement(text)
        val cleaned = if (root is JsonObject) JsonObject(root - "thumbnail") else root
        val quoted = findQuotedNumbers(cleaned, "plan")
        if (quoted.isNotEmpty()) {
            DecodeResult.Error(quoted.first())
        } else {
            DecodeResult.Ok(strict.decodeFromJsonElement(Plan.serializer(), cleaned))
        }
    } catch (e: IllegalArgumentException) {
        // SerializationException turunan IllegalArgumentException. Pesannya bisa panjang
        // (ada saran konfigurasi di baris berikutnya); cukup baris pertama.
        val first = (e.message ?: "format tidak dikenal").lineSequence().first().take(240)
        DecodeResult.Error(first)
    }

    fun encode(plan: Plan): String = strict.encodeToString(Plan.serializer(), plan)

    private fun findQuotedNumbers(el: JsonElement, path: String): List<String> {
        val out = ArrayList<String>()
        when (el) {
            is JsonObject -> for ((k, v) in el) {
                val p = "$path.$k"
                if (k in NUMERIC_KEYS && v is JsonPrimitive && v.isString) {
                    out += "$p harus berupa angka, bukan teks bertanda kutip"
                }
                out += findQuotedNumbers(v, p)
            }
            is JsonArray -> el.forEachIndexed { i, v -> out += findQuotedNumbers(v, "$path[$i]") }
            else -> Unit
        }
        return out
    }
}
