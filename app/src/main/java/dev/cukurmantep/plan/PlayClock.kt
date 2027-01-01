package dev.cukurmantep.plan

/**
 * Jam pratinjau: satu-satunya penentu waktu di editor. Tidak bergantung pada trek video mana pun;
 * semua pemutar mengikuti jam ini. [now] = waktu perangkat dalam milidetik. Kotlin murni.
 */
class PlayClock(private val now: () -> Long) {
    private var base = 0L
    private var since = 0L
    private var held = false

    var playing = false
        private set

    /** Sedang berjalan: diputar dan tidak menunggu video. */
    val running get() = playing && !held

    /** Kecepatan pratinjau. */
    var rate = 1f
        set(value) {
            mark()
            field = value
        }

    fun position(): Long = if (running) base + ((now() - since) * rate).toLong() else base

    private fun mark() {
        base = position()
        since = now()
    }

    fun play() {
        mark()
        playing = true
    }

    fun pause() {
        mark()
        playing = false
    }

    fun seek(ms: Long) {
        base = maxOf(0L, ms)
        since = now()
    }

    /** true selama video masih memuat, supaya jam tidak lari mendahului gambar. */
    fun hold(on: Boolean) {
        if (on == held) return
        mark()
        held = on
    }
}
