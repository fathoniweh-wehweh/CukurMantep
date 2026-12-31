package dev.cukurmantep.plan

import dev.cukurmantep.plan.EditParts.Look
import dev.cukurmantep.plan.EditParts.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrackMoveTest {
    private val frame = TrackMove.Frame(16f / 9, 16f / 9, false)

    @Test fun pergiPulangTidakMengubahPengaturan() {
        val look = Look(
            speed = 150, volume = 60, rotation = 90, flip = true, brightness = 10, contrast = -5, saturation = 20,
            scaleX = 250, scaleY = 130, angle = 15, moveX = 70, moveY = -40, cropLeft = 5, motion = 1, style = 2,
        )
        val part = Part(1001, 7003, look, source = 2, transition = 3)
        val clip = TrackMove.toClip(part, frame)
        assertEquals(part, TrackMove.toPart(clip, frame, 2, 10_000))
    }

    @Test fun ukuranAsliMemenuhiBingkai() {
        val clip = TrackMove.toClip(Part(0, 4000), frame)
        assertEquals(100, clip.size)
        assertEquals(0f, clip.x, 0.001f)
        assertEquals(0f, clip.y, 0.001f)
    }

    @Test fun diubahDiTrekTambahanIkutTerbawa() {
        val clip = TrackMove.toClip(Part(0, 4000, Look(angle = 10)), frame)
        val part = TrackMove.toPart(clip.copy(size = 40, x = 0f, y = 0f, length = 2000), frame, 0, 4000)!!
        assertEquals(40, part.look.scaleX)
        assertEquals(-30, part.look.moveX)
        assertEquals(-30, part.look.moveY)
        assertEquals(10, part.look.angle)
        assertEquals(2000L, part.endMs)
    }

    @Test fun sudutPotongDanNuansaDariTrekTambahanTerbawa() {
        val clip = TrackMove.toClip(Part(0, 4000), frame).copy(angle = 20, cropTop = 10, style = 2)
        val part = TrackMove.toPart(clip, frame, 0, 4000)!!
        assertEquals(20, part.look.angle)
        assertEquals(10, part.look.cropTop)
        assertEquals(2, part.look.style)
    }

    @Test fun layarBagiDanGabunganDitahan() {
        assertNotNull(TrackMove.blocker(Part(0, 1000, cells = listOf(Part(0, 1000)))))
        assertNotNull(TrackMove.blocker(Part(0, 1000, group = 1)))
        assertNull(TrackMove.blocker(Part(0, 1000)))
    }

    @Test fun keluarMeninggalkanCelah() {
        val parts = listOf(Part(0, 1000), Part(1000, 2000), Part(2000, 3000))
        val rest = TrackMove.takeOut(parts, 1)!!
        assertEquals(2000L, EditParts.offset(rest, 1))
        assertEquals(emptyList<Part>(), TrackMove.takeOut(listOf(Part(0, 1000)), 0))
    }

    @Test fun masukCelahTanpaMenggeserKlipLain() {
        val parts = listOf(Part(0, 1000), Part(2000, 3000, at = 3000))
        val (next, index) = TrackMove.putIn(parts, Part(0, 1000), 1500, 10_000)!!
        assertEquals(1, index)
        assertEquals(1500L, EditParts.offset(next, 1))
        assertEquals(3000L, EditParts.offset(next, 2))
    }

    @Test fun tidakAdaTempat() {
        assertNull(TrackMove.putIn(listOf(Part(0, 1000)), Part(0, 2000), 0, 1500))
    }
}
