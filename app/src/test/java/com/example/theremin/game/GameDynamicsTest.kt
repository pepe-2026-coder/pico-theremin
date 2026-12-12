package com.example.theremin.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 音量 = 高度 的换算:谱面力度 → 音符块高度 → 抬手要求。 */
class GameDynamicsTest {
    @Test
    fun `stronger notes sit higher above the runway`() {
        val piano = GameDynamics.requiredVolume(0.2f)
        val forte = GameDynamics.requiredVolume(0.9f)
        val uniform = GameDynamics.requiredVolume(1f)
        assertTrue(piano < forte)
        assertTrue(forte < uniform)
        // 没写力度的曲子 parser 统一给 1,所有音符块一样高
        assertEquals(uniform, GameDynamics.requiredVolume(1f), 0f)
        assertTrue(uniform <= GameDynamics.MAX_REQUIRED_VOLUME + 1e-6f)
    }

    @Test
    fun `volume level is the hand height above the ring`() {
        assertEquals(0f, GameDynamics.volumeLevel(0f, aboveRing = true), 1e-6f)
        assertEquals(0f, GameDynamics.volumeLevel(0.15f, aboveRing = false), 1e-6f)
        assertEquals(0.5f, GameDynamics.volumeLevel(GameDynamics.FULL_VOLUME_HEIGHT_M * 0.5f, true), 1e-5f)
        // 超过满音量被夹到 1
        assertEquals(1f, GameDynamics.volumeLevel(2f, true), 1e-6f)
        // 不在环上方时不发声
        assertEquals(0f, GameDynamics.volumeLevel(Float.POSITIVE_INFINITY, true), 0f)
    }

    @Test
    fun `note block height follows the required volume`() {
        assertEquals(0f, GameDynamics.heightM(0f), 0f)
        assertEquals(GameDynamics.MAX_HEIGHT_M, GameDynamics.heightM(1f), 1e-6f)
        val required = 0.5f
        assertEquals(GameDynamics.MAX_HEIGHT_M * 0.5f, GameDynamics.heightM(required), 1e-6f)
    }

    @Test
    fun `volume gate is forgiving by the tolerance`() {
        val required = 0.5f
        assertTrue(GameDynamics.volumeReaches(0.5f, required))
        assertTrue(GameDynamics.volumeReaches(required - GameDynamics.VOLUME_TOLERANCE, required))
        assertFalse(GameDynamics.volumeReaches(required - GameDynamics.VOLUME_TOLERANCE - 0.01f, required))
    }
}
