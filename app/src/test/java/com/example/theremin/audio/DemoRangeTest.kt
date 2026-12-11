package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class DemoRangeTest {
    private val theremin = Timbre.THEREMIN
    private val tuneWidth = DemoMelody.notes(theremin).max() - DemoMelody.notes(theremin).min() // 9 个半音

    @Test
    fun `narrows the range to the instrument's recorded range`() {
        // 默认 C2–C6,笛子录音 F5–G6(各放宽 2 个半音):收窄到 F4–C6
        assertEquals(75 to 84, DemoMelody.preferRange(theremin, 36, 84, 75, 93))
        // 二胡 D4–A5:收窄到 C4–A5
        assertEquals(60 to 83, DemoMelody.preferRange(theremin, 36, 84, 60, 83))
    }

    @Test
    fun `keeps the user's range when it already fits inside the recorded range`() {
        assertEquals(60 to 72, DemoMelody.preferRange(theremin, 60, 72, 53, 93))
    }

    @Test
    fun `keeps the user's range when the recorded range is too narrow for the tune`() {
        assertEquals(36 to 84, DemoMelody.preferRange(theremin, 36, 84, 70, 75))
        // 完全不相交
        assertEquals(36 to 84, DemoMelody.preferRange(theremin, 36, 84, 90, 100))
    }

    @Test
    fun `the narrowed range always fits the tune and stays inside the user's range`() {
        for (timbre in Timbre.entries) {
            val notes = DemoMelody.notes(timbre)
            val width = notes.max() - notes.min()
            for (low in PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI) {
                for (high in PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI) {
                    if (high - low < PitchRange.MIN_SPAN_SEMITONES) continue
                    for ((naturalLow, naturalHigh) in listOf(62 to 81, 55 to 91, 77 to 91)) {
                        val (l, h) = DemoMelody.preferRange(timbre, low, high, naturalLow - 2, naturalHigh + 2)
                        assert(l >= low && h <= high)
                        if (h - l >= width) {
                            assertNotNull("$timbre low=$low high=$high", DemoMelody.transposition(timbre, l, h))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `every tune plays inside its instrument's recorded range by default`() {
        // 默认音域 C2–C6、录音音域各放宽 2 个半音时,每首演示曲都落在录音音域之内
        val recorded = mapOf(Timbre.ERHU to (62..81), Timbre.VIOLIN to (55..91), Timbre.DIZI to (77..91))
        for ((timbre, range) in recorded) {
            val notes = DemoMelody.notes(timbre)
            val (low, high) = DemoMelody.preferRange(timbre, 36, 84, range.first - 2, range.last + 2)
            val shift = DemoMelody.transposition(timbre, low, high)
            assertNotNull("$timbre 放不进 $low..$high", shift)
            val transposed = notes.map { it + shift!! }
            assert(transposed.min() >= range.first - 2 && transposed.max() <= range.last + 2) {
                "$timbre: ${transposed.min()}..${transposed.max()} 超出录音音域 ${range.first}..${range.last}"
            }
        }
    }
}
