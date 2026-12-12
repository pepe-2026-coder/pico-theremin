package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThereminCircuitTest {
    private val circuit = ThereminCircuit()

    @Test
    fun `hand at the far end gives the lowest note`() {
        assertEquals(circuit.lowBeatHz, circuit.beatHz(circuit.pitchFarM), 1e-6)
        assertEquals(circuit.lowBeatHz, circuit.beatHz(5.0), 1e-6)
    }

    @Test
    fun `hand at pitch antenna gives the top beat`() {
        assertEquals(circuit.topBeatHz, circuit.beatHz(circuit.pitchNearM), 1e-6)
        assertEquals(circuit.topBeatHz, circuit.beatHz(0.0), 1e-6)
    }

    @Test
    fun `beat rises monotonically as the hand approaches the pitch antenna`() {
        var previous = circuit.beatHz(circuit.pitchFarM)
        var d = circuit.pitchFarM
        while (d > circuit.pitchNearM) {
            d -= 0.005
            val beat = circuit.beatHz(d)
            assertTrue("beat should rise at d=$d", beat > previous)
            previous = beat
        }
    }

    @Test
    fun `variable oscillator stays below the fixed oscillator while the hand is in range`() {
        var d = circuit.pitchNearM
        while (d < circuit.pitchFarM) {
            assertTrue(circuit.variableOscillatorHzAt(d) < circuit.fixedOscillatorHz)
            d += 0.01
        }
        assertEquals(circuit.fixedOscillatorHz - circuit.lowBeatHz, circuit.variableOscillatorHzAt(circuit.pitchFarM), 1e-6)
    }

    @Test
    fun `pitch field becomes more linear with softening`() {
        fun octaveSpan(softening: Double): Double {
            val c = ThereminCircuit().apply { softeningM = softening }
            return c.distanceForBeatHz(220.0) - c.distanceForBeatHz(880.0)
        }
        val physical = octaveSpan(0.0)
        val linearised = octaveSpan(0.07)
        assertTrue("linearised=$linearised physical=$physical", linearised > physical * 1.5)
    }

    @Test
    fun `default softening is zero`() {
        // 默认线性度为 0:音高分布最接近真实电路,要"好弹"由用户自己往上推滑块
        assertEquals(0.0, ThereminCircuit().softeningM, 1e-12)
    }

    @Test
    fun `default range spans the whole playing distance`() {
        assertEquals(circuit.pitchFarM, circuit.distanceForBeatHz(circuit.lowBeatHz), 1e-9)
        assertEquals(circuit.pitchNearM, circuit.distanceForBeatHz(circuit.topBeatHz), 1e-9)
        val middle = circuit.distanceForBeatHz(440.0)
        assertTrue("middle=$middle", middle > circuit.pitchNearM && middle < circuit.pitchFarM)
        assertTrue(circuit.distanceForBeatHz(220.0) > circuit.distanceForBeatHz(880.0))
    }

    @Test
    fun `low and top beat knobs set the range`() {
        val c = ThereminCircuit().apply {
            lowBeatHz = 220.0
            topBeatHz = 500.0
        }
        assertEquals(220.0, c.beatHz(c.pitchFarM), 1e-6)
        assertEquals(500.0, c.beatHz(c.pitchNearM), 1e-6)
        assertTrue(c.beatHz(0.1) in 220.0..500.0)
    }

    @Test
    fun `volume gain is zero at the loop and one far away`() {
        assertEquals(0.0, circuit.volumeGain(circuit.volumeNearM), 1e-12)
        assertEquals(0.0, circuit.volumeGain(0.0), 1e-12)
        assertEquals(1.0, circuit.volumeGain(circuit.volumeFarM), 1e-12)
        assertEquals(1.0, circuit.volumeGain(3.0), 1e-12)
    }

    @Test
    fun `volume gain rises monotonically as the hand leaves the loop`() {
        var previous = -1.0
        var d = circuit.volumeNearM
        while (d <= circuit.volumeFarM) {
            val gain = circuit.volumeGain(d)
            assertTrue("gain should not drop at d=$d", gain >= previous)
            previous = gain
            d += 0.005
        }
    }

    @Test
    fun `distance for volume gain inverts the volume gain`() {
        val softenings = listOf(0.0, 0.07, ThereminCircuit.MAX_SOFTENING_M)
        for (softening in softenings) {
            val c = ThereminCircuit().apply { softeningM = softening }
            for (gain in listOf(0.0, 0.05, 0.1, 0.35, 0.55, 0.8, 1.0)) {
                val d = c.distanceForVolumeGain(gain)
                assertEquals("softening=$softening gain=$gain", gain, c.volumeGain(d), 1e-9)
                assertTrue(d in c.volumeNearM..c.volumeFarM)
            }
            assertEquals(c.volumeNearM, c.distanceForVolumeGain(0.0), 1e-12)
            assertEquals(c.volumeFarM, c.distanceForVolumeGain(1.0), 1e-12)
            // 超出 0..1 的目标被钳位
            assertEquals(c.volumeNearM, c.distanceForVolumeGain(-1.0), 1e-12)
            assertEquals(c.volumeFarM, c.distanceForVolumeGain(3.0), 1e-12)
        }
    }

    @Test
    fun `distance for beat inverts the beat frequency`() {
        for (hz in listOf(circuit.lowBeatHz, 220.0, 440.0, 880.0, circuit.topBeatHz)) {
            val d = circuit.distanceForBeatHz(hz)
            assertEquals(hz, circuit.beatHz(d), hz * 1e-6)
        }
    }
}
