package dev.cukurmantep.transcribe

/**
 * Satu model Whisper yang boleh diunduh. Semua field wajib.
 * [sha256] dicek setelah unduhan selesai; file yang tidak cocok dihapus dan ditolak.
 * [approxSizeBytes] hanya perkiraan (untuk cek ruang kosong dan cek ukuran minimum).
 */
data class ModelSpec(
    val id: String,
    val fileName: String,
    val url: String,
    val sha256: String,
    val approxSizeBytes: Long,
)

/**
 * Katalog model. URL dikunci ke satu commit di Hugging Face (bukan `main`)
 * supaya isi file tidak berubah diam-diam dan checksum tetap berlaku.
 */
object WhisperModels {
    private const val BASE_URL =
        "https://huggingface.co/ggerganov/whisper.cpp/resolve/f281eb45af861ab5e5297d23694b7d46e090c02c"

    val TINY_Q5_1 = ModelSpec(
        id = "tiny-q5_1",
        fileName = "ggml-tiny-q5_1.bin",
        url = "$BASE_URL/ggml-tiny-q5_1.bin",
        sha256 = "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7",
        approxSizeBytes = 32_200_000L,
    )

    val BASE_Q5_1 = ModelSpec(
        id = "base-q5_1",
        fileName = "ggml-base-q5_1.bin",
        url = "$BASE_URL/ggml-base-q5_1.bin",
        sha256 = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
        approxSizeBytes = 59_700_000L,
    )

    /** Lebih akurat daripada `base` (terutama untuk audio berisik), tapi sekitar 3x lebih besar dan lebih lambat. */
    val SMALL_Q5_1 = ModelSpec(
        id = "small-q5_1",
        fileName = "ggml-small-q5_1.bin",
        url = "$BASE_URL/ggml-small-q5_1.bin",
        sha256 = "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
        approxSizeBytes = 190_000_000L,
    )

    /** Default: `base`. Urutan [ALL] dari yang tercepat ke yang paling akurat. */
    val DEFAULT = BASE_Q5_1

    val ALL = listOf(TINY_Q5_1, BASE_Q5_1, SMALL_Q5_1)

    fun byId(id: String): ModelSpec? = ALL.firstOrNull { it.id == id }
}
