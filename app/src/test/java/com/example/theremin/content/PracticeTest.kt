package com.example.theremin.content

import com.example.theremin.audio.SongParser
import org.junit.Assert.*
import org.junit.Test

class PracticeTest {
    private val song = SongParser.parse("# bpm: 120\nC4:1 C4:1 G4:1 G4:1 A4:1 A4:1 G4:2 F4:1", "test")
    private fun start() = checkNotNull(Practice.prepare(song, 60, 72))

    @Test fun rejectsNarrowRangeAndTransposesWholeSong() {
        assertNull(Practice.prepare(song, 60, 65))
        assertEquals(48, Practice.prepare(song, 48, 59)?.target)
    }

    @Test fun passageRequiresStablePitchAndBothHands() {
        val lesson = start()
        repeat(40) {
            lesson.update(.02f, 60, .8f, false)
            lesson.update(.02f, 61, .8f, true)
            lesson.update(.02f, 60, .05f, true)
        }
        lesson.update(.7f, 60, .8f, true)
        assertEquals(0, lesson.index)
        repeat(12) { lesson.update(.02f, 60, .8f, true) }
        assertEquals(1, lesson.index)
    }

    @Test fun repeatedNoteNeedsDeliberateRelease() {
        val lesson = start()
        repeat(100) { lesson.update(.02f, 60, .8f, true) }
        assertEquals(1, lesson.index)
        assertTrue(lesson.liftAgain)
        repeat(10) { lesson.update(.02f, null, 0f, false) }
        assertTrue(lesson.liftAgain)
        repeat(5) { lesson.update(.02f, 60, .03f, true) }
        assertFalse(lesson.liftAgain)
        repeat(12) { lesson.update(.02f, 60, .8f, true) }
        assertEquals(67, lesson.target)
    }

    @Test fun phraseThenFullSong() {
        val lesson = start()
        repeat(7) {
            repeat(5) { lesson.update(.02f, lesson.target, .02f, true) }
            repeat(12) { lesson.update(.02f, lesson.target, .8f, true) }
        }
        assertNull(lesson.target)
        assertEquals(8, lesson.fullSong().length)
        assertEquals(0, lesson.fullSong().index)
    }
}
