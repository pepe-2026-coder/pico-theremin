package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteNamesTest {
    @Test
    fun `midi helpers convert both ways`() {
        assertEquals(440.0, NoteNames.hzFromMidi(69), 1e-9)
        assertEquals(261.6256, NoteNames.hzFromMidi(60), 1e-3)
        assertEquals(1046.5023, NoteNames.hzFromMidi(84), 1e-3)
        assertEquals("C4", NoteNames.nameOf(60))
        assertEquals("A4", NoteNames.nameOf(69))
        assertEquals("C♯4", NoteNames.nameOf(61))
        assertEquals("C3", NoteNames.nameOf(48))
    }

    @Test
    fun `a4 is exactly 440 hz`() {
        val note = NoteNames.nearest(440.0)
        assertEquals("A", note.name)
        assertEquals(4, note.octave)
        assertEquals(0, note.cents)
        assertEquals(69, note.midi)
    }

    @Test
    fun `octaves and semitones map correctly`() {
        assertEquals("C", NoteNames.nearest(261.6256).name)
        assertEquals(4, NoteNames.nearest(261.6256).octave)
        assertEquals("A", NoteNames.nearest(880.0).name)
        assertEquals(5, NoteNames.nearest(880.0).octave)
        assertEquals("A", NoteNames.nearest(220.0).name)
        assertEquals(3, NoteNames.nearest(220.0).octave)
        assertEquals("C", NoteNames.nearest(1046.5).name)
        assertEquals(6, NoteNames.nearest(1046.5).octave)
    }

    @Test
    fun `cents are within half a semitone and signed`() {
        val flat = NoteNames.nearest(320.3)
        assertEquals("E", flat.name)
        assertEquals(4, flat.octave)
        assertEquals(-50, flat.cents)

        val sharp = NoteNames.nearest(452.0)
        assertEquals("A", sharp.name)
        assertEquals(47, sharp.cents)

        for (hz in listOf(150.0, 233.1, 466.16, 987.77, 1500.0)) {
            val cents = NoteNames.nearest(hz).cents
            assert(kentsInRange(cents))
        }
    }

    private fun kentsInRange(cents: Int): Boolean = cents >= -50 && cents <= 50
}
