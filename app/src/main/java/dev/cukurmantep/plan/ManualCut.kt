package dev.cukurmantep.plan

/** Isian waktu manual di layar potong, mis. `clip 2 01:00-02:30`. Kotlin murni. */
object ManualCut {
    sealed interface Result {
        /** [index] = potongan yang diubah atau ditambahkan di [cuts]. */
        data class Ok(val cuts: List<Cut>, val index: Int, val added: Boolean) : Result
        data class Error(val message: String) : Result
    }

    private val NUMBER = Regex("^\\s*clip\\s*(\\d{1,4})(?![\\d:.])", RegexOption.IGNORE_CASE)

    /** Nomor yang sudah ada = ubah clip itu. Tanpa nomor atau nomor berikutnya = clip baru. */
    fun apply(cuts: List<Cut>, input: String, durationMs: Long): Result {
        val range = ClipRanges.parse(input)?.singleOrNull()
            ?: return Result.Error("Tulis seperti: clip 1 01:00-02:30. Detik dua angka, 00 sampai 59.")
        if (range.last - range.first < 1000) return Result.Error("Clip minimal 1 detik.")
        if (durationMs > 0 && range.last > durationMs) {
            return Result.Error("Melewati ujung video (${CutList.time(durationMs)}).")
        }
        val number = NUMBER.find(input)?.groupValues?.get(1)?.toInt()
        if (number != null && number !in 1..cuts.size + 1) {
            return Result.Error("Belum ada clip $number. Nomor yang bisa dipakai: 1 sampai ${cuts.size + 1}.")
        }
        val old = number?.let { cuts.getOrNull(it - 1) }
        val new = Cut(range.first, range.last, old?.title.orEmpty())
        val rest = if (old == null) cuts else cuts.filterIndexed { i, _ -> i != number - 1 }
        val out = (rest + new).sortedBy { it.startMs }
        return Result.Ok(out, out.indexOfFirst { it === new }, old == null)
    }
}
