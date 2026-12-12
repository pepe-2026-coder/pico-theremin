package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PitchRulerTest {
    private val circuit = ThereminCircuit()

    @Test
    fun `every note in the default range gets a mark`() {
        // 线性度 0(现在的默认)时靠天线那一头太挤,半音会被 MIN_GAP_M 去掉;
        // 这里检查"做过一点线性化"的设定下 C2 – C6 的 49 个半音一个不少。
        val linearised = ThereminCircuit().apply { softeningM = 0.07 }
        val marks = PitchRuler.marks(linearised, 36, 84)

        assertEquals(49, marks.size)
        assertEquals(84, marks.first().midi)
        assertEquals(36, marks.last().midi)
        marks.forEach { mark ->
            assertTrue(mark.distanceM >= linearised.pitchNearM.toFloat() - 1e-4f)
            assertTrue(mark.distanceM <= linearised.pitchFarM.toFloat() + 1e-4f)
        }
    }

    @Test
    fun `a mark is exactly where that note sounds`() {
        val marks = PitchRuler.marks(circuit, 36, 84)
        marks.forEach { mark ->
            val expectedHz = NoteNames.hzFromMidi(mark.midi)
            val actualHz = circuit.beatHz(mark.distanceM.toDouble())
            assertEquals("mark for ${NoteNames.nameOf(mark.midi)}", expectedHz, actualHz, expectedHz * 0.001)
        }
    }

    @Test
    fun `marks run from near-high to far-low without crossing`() {
        val marks = PitchRuler.marks(circuit, 36, 84)
        marks.zipWithNext().forEach { (near, far) ->
            assertTrue("${near.midi} -> ${far.midi}", near.distanceM < far.distanceM)
            assertTrue(near.midi > far.midi)
        }
    }

    @Test
    fun `only Cs are marked as octave marks`() {
        val octaves = PitchRuler.marks(circuit, 36, 84).filter { it.octaveMark }.map { it.midi }
        assertEquals(listOf(84, 72, 60, 48, 36), octaves)
        assertTrue(PitchRuler.isOctaveMark(60))
        assertTrue(!PitchRuler.isOctaveMark(61))
        assertTrue(PitchRuler.isOctaveMark(96))
    }

    @Test
    fun `notes outside the chosen range are left out`() {
        val marks = PitchRuler.marks(circuit, 55, 67)

        assertEquals((55..67).toList().reversed(), marks.map { it.midi })
    }

    @Test
    fun `changing the tuning moves the marks`() {
        val soft = ThereminCircuit().apply { softeningM = 0.0 }
        val flat = ThereminCircuit().apply { softeningM = 0.15 }
        val softC4 = PitchRuler.marks(soft, 36, 84).first { it.midi == 60 }.distanceM
        val flatC4 = PitchRuler.marks(flat, 36, 84).first { it.midi == 60 }.distanceM

        assertTrue(kotlin.math.abs(softC4 - flatC4) > 0.01f)
    }

    @Test
    fun `crowded semitones are dropped but octaves stay`() {
        // 比界面允许的更宽的音域:靠天线那一头会挤到 4 毫米以内
        val wide = ThereminCircuit().apply {
            lowBeatHz = ThereminCircuit.MIN_BEAT_HZ
            topBeatHz = ThereminCircuit.MAX_BEAT_HZ
        }
        val marks = PitchRuler.marks(wide, 33, 96)

        assertTrue(marks.size < 64)
        marks.zipWithNext().forEach { (near, far) ->
            assertTrue(far.distanceM - near.distanceM >= PitchRuler.MIN_GAP_M - 1e-6f)
        }
        assertEquals(listOf(96, 84, 72, 60, 48, 36), marks.filter { it.octaveMark }.map { it.midi })
    }

    @Test
    fun `an empty range has no marks`() {
        assertTrue(PitchRuler.marks(circuit, 60, 59).isEmpty())
    }

    @Test
    fun `pitch class is the position inside the octave`() {
        assertEquals(0, PitchRuler.pitchClass(60))
        assertEquals(1, PitchRuler.pitchClass(61))
        assertEquals(11, PitchRuler.pitchClass(59))
        assertEquals(0, PitchRuler.pitchClass(84))
        // 负数也落在 0…11 里
        assertEquals(9, PitchRuler.pitchClass(-3))
        assertEquals(9, PitchRuler.pitchClass(33))
    }

    @Test
    fun `every pitch class fits in its tick pool`() {
        // 界面上能选的每个音域都试一遍:音域最宽 64 个半音,同一音级的刻度最多 6 根,
        // 所以场景里给每个音级准备 6 个刻度实体就永远够用(见 [PitchRuler.MARKS_PER_PITCH_CLASS])。
        for (low in PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI) {
            for (high in PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI) {
                if (high - low < PitchRange.MIN_SPAN_SEMITONES) continue
                val counts = IntArray(PitchRuler.PITCH_CLASS_COUNT)
                PitchRuler.marks(circuit, low, high).forEach {
                    counts[PitchRuler.pitchClass(it.midi)]++
                }
                counts.forEachIndexed { pitchClass, count ->
                    assertTrue(
                        "range $low–$high: pitch class $pitchClass needs $count ticks",
                        count <= PitchRuler.MARKS_PER_PITCH_CLASS,
                    )
                }
            }
        }
    }
}
