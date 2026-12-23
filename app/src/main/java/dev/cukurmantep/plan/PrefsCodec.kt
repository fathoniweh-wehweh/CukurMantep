package dev.cukurmantep.plan

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Isi SharedPreferences menjadi teks dan sebaliknya, dengan tipe tiap nilai tetap. Kotlin murni. */
object PrefsCodec {
    fun encode(values: Map<String, Any?>): String {
        val out = LinkedHashMap<String, JsonElement>()
        for ((key, value) in values) {
            val (type, json) = when (value) {
                is String -> "s" to JsonPrimitive(value)
                is Int -> "i" to JsonPrimitive(value)
                is Long -> "l" to JsonPrimitive(value)
                is Float -> "f" to JsonPrimitive(value)
                is Boolean -> "b" to JsonPrimitive(value)
                is Set<*> -> "a" to JsonArray(value.map { JsonPrimitive(it.toString()) })
                else -> continue
            }
            out[key] = JsonArray(listOf(JsonPrimitive(type), json))
        }
        return Json.encodeToString(JsonElement.serializer(), kotlinx.serialization.json.JsonObject(out))
    }

    /** null bila teks rusak, supaya proyek tidak dimuat setengah-setengah. */
    fun decode(text: String): Map<String, Any>? = runCatching {
        (Json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject).mapValues { (_, entry) ->
            val (type, json) = entry.jsonArray
            when (type.jsonPrimitive.content) {
                "s" -> json.jsonPrimitive.content
                "i" -> json.jsonPrimitive.content.toInt()
                "l" -> json.jsonPrimitive.content.toLong()
                "f" -> json.jsonPrimitive.content.toFloat()
                "b" -> json.jsonPrimitive.content.toBooleanStrict()
                "a" -> json.jsonArray.map { it.jsonPrimitive.content }.toSet()
                else -> error("tipe tidak dikenal")
            }
        }
    }.getOrNull()
}
