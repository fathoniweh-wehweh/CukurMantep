package dev.cukurmantep.plan

import dev.cukurmantep.transcribe.Transcript
import java.io.File
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Bahan M4 yang disimpan oleh uji M3: transkrip bersih + durasi + glosarium. */
@Serializable
data class SavedSession(
    @SerialName("video_duration_ms") val videoDurationMs: Long,
    val glossary: List<String>,
    val transcript: Transcript,
    /** Video sumber untuk eksekutor. Kosong pada data lama (sebelum M5). */
    @SerialName("video_uri") val videoUri: String = "",
    /** Rentang [mulai, selesai] ms yang ditranskrip; kosong = seluruh video. */
    val ranges: List<List<Long>> = emptyList(),
)

/** Simpan/baca file kecil di penyimpanan internal. Penulisan atomik (tulis sementara, lalu ganti nama). */
object PlannerInputStore {
    const val INPUT_FILE = "planner_input.json"
    const val PLAN_FILE = "plan.json"

    private val json = Json

    fun saveInput(file: File, session: SavedSession): Boolean =
        writeAtomic(file, json.encodeToString(SavedSession.serializer(), session))

    fun loadInput(file: File): SavedSession? = try {
        if (file.isFile) json.decodeFromString(SavedSession.serializer(), file.readText()) else null
    } catch (e: Exception) {
        null
    }

    fun writeAtomic(file: File, text: String): Boolean = try {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file) || run {
            file.delete()
            tmp.renameTo(file)
        }
    } catch (e: Exception) {
        false
    }
}
