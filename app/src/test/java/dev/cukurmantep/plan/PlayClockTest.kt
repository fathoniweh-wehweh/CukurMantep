package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayClockTest {
    private var time = 1000L
    private val clock = PlayClock { time }

    @Test fun berjalanHanyaSaatDiputar() {
        time += 500
        assertEquals(0L, clock.position())
        clock.play()
        time += 500
        assertEquals(500L, clock.position())
        clock.pause()
        time += 500
        assertEquals(500L, clock.position())
    }

    @Test fun kecepatanDanLompatan() {
        clock.play()
        time += 1000
        clock.rate = 2f
        time += 1000
        assertEquals(3000L, clock.position())
        clock.seek(100)
        time += 100
        assertEquals(300L, clock.position())
    }

    @Test fun menungguVideoMemuat() {
        clock.play()
        time += 200
        clock.hold(true)
        time += 900
        assertEquals(200L, clock.position())
        clock.hold(false)
        time += 100
        assertEquals(300L, clock.position())
    }
}
