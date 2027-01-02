package dev.cukurmantep.plan

import org.junit.Assert.assertEquals
import org.junit.Test

class FramePlaceTest {
    @Test fun wholeVideoFitsInsideFrame() {
        assertEquals(FramePlace.Size(1080, 607, 0f), FramePlace.size(1080, 1920, 16f / 9, 0, false, 0.5f))
    }

    @Test fun croppedVideoCoversFrameAndFollowsPosition() {
        val left = FramePlace.size(1000, 1000, 2f, 0, true, 0f)
        assertEquals(FramePlace.Size(2000, 1000, 500f), left)
    }

    @Test fun quarterTurnSwapsRatio() {
        assertEquals(FramePlace.Size(500, 1000, 0f), FramePlace.size(1000, 1000, 2f, 90, false, 0.5f))
    }
}
