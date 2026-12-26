package dev.cukurmantep.plan

/** Riwayat keadaan proyek untuk Urungkan dan Ulangi. Kotlin murni. */
class SnapshotHistory<T : Any>(private val limit: Int = 100) {
    var current: T? = null
        private set
    private val past = ArrayList<T>()
    private val future = ArrayList<T>()

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun reset(state: T) {
        past.clear()
        future.clear()
        current = state
    }

    fun record(state: T) {
        val old = current
        if (state == old) return
        if (old != null) past.add(old)
        if (past.size > limit) past.removeAt(0)
        future.clear()
        current = state
    }

    fun undo(): T? = step(past, future)
    fun redo(): T? = step(future, past)

    private fun step(from: ArrayList<T>, to: ArrayList<T>): T? {
        if (from.isEmpty()) return null
        current?.let { to.add(it) }
        return from.removeAt(from.lastIndex).also { current = it }
    }

    /** Ganti keadaan sekarang tanpa mencatat langkah baru (sesudah memulihkan). */
    fun settle(state: T) {
        current = state
    }
}
