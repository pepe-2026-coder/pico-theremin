package com.example.theremin.game

import org.junit.Assert.*
import org.junit.Test

class RunwayMotionTest {
    @Test fun crestIsLocalSmoothAndSymmetric() {
        assertEquals(1f, RunwayMotion.envelope(0f), .00001f)
        assertEquals(.5f, RunwayMotion.envelope(.5f), .00001f)
        assertEquals(0f, RunwayMotion.envelope(1.1f), .00001f)
        assertTrue(RunwayMotion.envelope(.999f) < .00001f)
        for (i in 1..100) {
            val x = i / 100f
            val y = RunwayMotion.envelope(x)
            assertEquals(y, RunwayMotion.envelope(-x), .00001f)
            assertTrue(y < RunwayMotion.envelope(x - .01f))
        }
    }

    @Test fun riseIsRefreshRateIndependentAndReleaseHasNoOvershoot() {
        fun value(fps: Int): Float {
            var level = 0f
            repeat(fps / 6) { level = RunwayMotion.approach(level, .68f, 1f / fps, .024f) }
            return level
        }
        val level = value(72)
        assertEquals(level, value(90), .00001f)
        assertTrue(level in .675f.. .68f)
        assertTrue(RunwayMotion.approach(level, 0f, .1f, .052f) in 0f.. .1f)
    }

    @Test fun longHoldDoesNotVanishAtEitherEndOfTrack() {
        assertNull(RunwayMotion.visibleSpan(3f, 5f, 0f))
        val arriving = checkNotNull(RunwayMotion.visibleSpan(3f, 5f, 1f))
        assertEquals(2f, arriving.head, .0001f)
        assertEquals(GameLaneFrame.LOOKAHEAD_SECONDS, arriving.tail, .0001f)
        val holding = checkNotNull(RunwayMotion.visibleSpan(3f, 5f, 7.75f))
        assertEquals(0f, holding.head, .0001f)
        assertEquals(.25f, holding.tail, .0001f)
        assertNull(RunwayMotion.visibleSpan(3f, 5f, 8f))
    }

    @Test fun beatLinesFollowMusicAndCountdown() {
        assertEquals(.25f, RunwayMotion.secondsToBeat(-.75f, .5f), .0001f)
        assertEquals(0f, RunwayMotion.secondsToBeat(1f, .5f), .0001f)
        assertEquals(.1f, RunwayMotion.secondsToBeat(1.4f, .5f), .0001f)
    }
}
