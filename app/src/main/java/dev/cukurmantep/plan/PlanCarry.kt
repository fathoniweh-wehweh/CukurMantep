package dev.cukurmantep.plan

/**
 * Menambah klip baru tidak boleh membuang hasil edit klip lama: klip dari [old] yang berada
 * di rentang yang sama dipakai lagi. Kotlin murni.
 */
object PlanCarry {
    fun merge(fresh: Plan, old: Plan?): Plan {
        if (old == null) return fresh
        val ranges = fresh.clips.map { it.startMs to it.endMs }.toSet()
        val clips = fresh.clips.flatMap { new ->
            val same = old.clips.filter { it.startMs == new.startMs && it.endMs == new.endMs }
            // Klip yang waktunya dirapikan AI ada di dalam rentang file.
            val inside = same.ifEmpty {
                old.clips.filter {
                    it.startMs >= new.startMs && it.endMs <= new.endMs && (it.startMs to it.endMs) !in ranges
                }
            }
            inside.ifEmpty { listOf(new) }
        }.distinctBy { it.startMs to it.endMs }.sortedBy { it.startMs }
        return fresh.copy(clips = clips.mapIndexed { i, c -> c.copy(id = i + 1) }, campaign = old.campaign)
    }
}
