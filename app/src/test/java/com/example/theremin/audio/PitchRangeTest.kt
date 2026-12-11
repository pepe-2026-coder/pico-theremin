package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class PitchRangeTest {
    @Test
    fun `defaults are kept`() {
        assertEquals(48 to 84, PitchRange.clampLow(48, 84))
        assertEquals(48 to 84, PitchRange.clampHigh(48, 84))
    }

    @Test
    fun `raising the low note pushes the high note up`() {
        assertEquals(72 to 84, PitchRange.clampLow(72, 80))
    }

    @Test
    fun `lowering the high note pushes the low note down`() {
        assertEquals(48 to 60, PitchRange.clampHigh(55, 60))
    }

    @Test
    fun `values outside the sliders are clamped`() {
        assertEquals(33 to 84, PitchRange.clampLow(10, 84))
        assertEquals(72 to 84, PitchRange.clampLow(100, 84))
        assertEquals(48 to 96, PitchRange.clampHigh(48, 200))
        assertEquals(48 to 60, PitchRange.clampHigh(48, 30))
    }

    @Test
    fun `range is always at least an octave`() {
        for (low in PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI) {
            for (high in PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI) {
                val (l, h) = PitchRange.clampLow(low, high)
                assert(h - l >= PitchRange.MIN_SPAN_SEMITONES)
                val (l2, h2) = PitchRange.clampHigh(low, high)
                assert(h2 - l2 >= PitchRange.MIN_SPAN_SEMITONES)
            }
        }
    }
}
