package com.example.theremin.content

import com.example.theremin.audio.SongParser
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.ThereminCircuit
import com.example.theremin.engine.PitchSnap
import com.example.theremin.engine.VolumeAssist
import com.example.theremin.engine.snappedSoundingDistance
import org.junit.Assert.*
import org.junit.Test

class FirstLessonTest {
    private val song = SongParser.parse("# bpm: 120\nC4:1 C4:1 G4:1 G4:1 A4:1 A4:1 G4:2 F4:1", "twinkle")
    private val guide = FirstLesson.start(song)

    @Test fun fiveStepsHaveIndependentSettingsAndProgress() {
        assertEquals(7, guide.phrase.notes.size)
        assertEquals(8, song.notes.size)
        assertTrue(guide.singleHand)
        assertTrue(guide.go(1).singleHand)
        assertTrue(guide.go(2).rhythm)
        assertTrue(guide.go(2).singleHand)
        assertFalse(guide.go(3).singleHand)
        assertNotNull(guide.go(3).practice)
        assertFalse(guide.go(4).simplified)
        assertFalse(guide.go(4).singleHand)
        assertNull(guide.go(4).practice)
        assertNull(guide.go(4).go(0).practice)
    }

    @Test fun soundRequiresSustainedTracking() {
        repeat(5) {
            guide.observe(.1f, true)
            guide.observe(.1f, false)
        }
        guide.observe(.6f, true)
        assertFalse(guide.sounded)
        repeat(4) { guide.observe(.1f, true) }
        assertTrue(guide.sounded)
        assertFalse(guide.go(0).sounded)
    }

    @Test fun oneHandCanRepeatButMustMoveToTheNextPitch() {
        val practice = guide.go(1).practice!!
        repeat(120) { practice.update(.02f, 60, .55f, true, assisted = true) }
        assertEquals(2, practice.index)
        repeat(60) { practice.update(.02f, 67, .55f, false, assisted = true) }
        assertEquals(2, practice.index)
        for (note in listOf(67, 69, 67)) {
            repeat(60) { practice.update(.02f, note, if (practice.liftAgain) 0f else .55f, true, assisted = true) }
        }
        assertNull(practice.target)
        assertEquals(0, guide.go(3).practice!!.index)
    }

    @Test fun oneHandReleasesWhenLoweredLostOutOfRangeOrMuted() {
        val assist = VolumeAssist()
        assertFalse(assist.active(.11f, true, false))
        assertTrue(assist.active(.15f, true, false))
        assertTrue(assist.active(.11f, true, false))
        assertFalse(assist.active(.09f, true, false))
        assertFalse(assist.active(null, true, false))
        assertFalse(assist.active(.25f, false, false))
        assertFalse(assist.active(.25f, true, true))
        assertFalse(assist.active(Float.NaN, true, false))
    }

    @Test fun widerTargetOnlyAppliesNearTheGuidedNote() {
        val circuit = ThereminCircuit()
        val hand = circuit.distanceForBeatHz(NoteNames.hzFromMidi(60) * 1.04).toFloat()
        fun pitch(target: Int?): Int {
            val d = snappedSoundingDistance(PitchSnap(), circuit, hand, 36, 84, target)!!
            return NoteNames.nearest(circuit.beatHz(d)).midi
        }
        assertEquals(61, pitch(null))
        assertEquals(60, pitch(60))
        assertEquals(61, pitch(67))
    }
}
