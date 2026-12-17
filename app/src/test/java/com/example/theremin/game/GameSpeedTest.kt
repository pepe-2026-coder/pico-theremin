package com.example.theremin.game

import com.example.theremin.audio.SongParser
import org.junit.Assert.*
import org.junit.Test

class GameSpeedTest {
    private val song = SongParser.parse("# bpm: 120\nC4:1 C4:1 G4:1 G4:1 A4:1 A4:1 G4:2", "phrase")

    @Test fun slowerScoreStretchesBeatsWithoutChangingPitchOrOriginalSong() {
        for (speed in GameSpeed.entries) {
            val score = speed.score(song)
            assertEquals(song.totalSeconds / speed.factor, score.totalSeconds.toDouble(), .0001)
            assertEquals(song.beatSeconds / speed.factor, score.beatSeconds.toDouble(), .0001)
            assertEquals(song.notes, score.notes)
            assertEquals(song.startSeconds(3) / speed.factor, score.startSeconds(3).toDouble(), .0001)
        }
        assertSame(song, GameSpeed.NORMAL.score(song))
        assertEquals(120.0, song.bpm, 0.0)
    }

    @Test fun countdownKeepsRealTimeAndPlayingSpeedIsLocked() {
        val game = GameController()
        game.refresh(song, "练习", 48, 72, GameSpeed.HALF)
        val session = game.session!!
        game.submit(GameCommand.Start)
        game.tick(0f, null)
        game.refresh(song, "练习", 48, 72, GameSpeed.NORMAL)
        game.tick(2f, null)
        assertEquals(1f, game.hud().countdown, .001f)
        game.tick(1f, null)
        assertEquals(GameSession.Phase.PLAYING, game.phase)
        assertEquals(GameSpeed.HALF, game.speed)
        assertSame(session, game.session)
        assertEquals(8f, session.song.totalSeconds, .001f)
        game.tick(10f, null)
        game.submit(GameCommand.Prepare)
        game.tick(.01f, null)
        assertEquals(GameSession.Phase.READY, game.phase)
        game.refresh(song, "练习", 48, 72, GameSpeed.RELAXED)
        assertEquals(90.0, game.session!!.song.bpm, .001)
        assertEquals(0, game.hud().score)
    }

    @Test fun assistReleasesRepeatsAndCannotPlayWithoutTheRightHand() {
        val session = GameSession.prepare(GameSpeed.HALF.score(song), 48, 72, GameDifficulty.NORMAL)!!
        val now = GameSession.COUNTDOWN_SECONDS
        assertEquals(0f, session.assistedLevel(now, true), 0f)
        session.start(0f)
        assertEquals(0f, session.assistedLevel(now - .1f, true), 0f)
        assertEquals(0f, session.assistedLevel(now + .5f, false), 0f)
        assertTrue(session.assistedLevel(now + .5f, true) >= session.requiredVolumeOf(0)!!)
        assertEquals(0f, session.assistedLevel(now + .99f, true), 0f)
        assertTrue(session.assistedLevel(now + 1.01f, true) > 0f)
        assertEquals(0f, session.assistedLevel(now + 8f, true), 0f)
    }

    @Test fun assistRequiresAccuratePitchAtAllSpeeds() {
        for (speed in GameSpeed.entries) for (right in listOf(true, false)) {
            val session = GameSession.prepare(speed.score(song), 48, 72, GameDifficulty.NORMAL)!!
            session.start(0f)
            repeat(1400) { i ->
                val time = i / 90f
                val midi = session.soundingTargetMidi(session.songTimeAt(time))?.toFloat()
                session.update(time, if (right) midi else midi?.plus(4f), session.assistedLevel(time, true))
            }
            assertEquals(if (right) 7 else 0, session.summary!!.perfect)
            assertEquals(if (right) 0 else 7, session.summary!!.miss)
        }
    }

    @Test fun recordsPreserveOriginalKeyAndSeparateAllAssistConditions() {
        val keys = GameSpeed.entries.flatMap { speed ->
            listOf(true, false).map { speed.recordKey("twinkle", GameDifficulty.NORMAL, GamePlayMode.SIMPLE, it) }
        }
        assertTrue("best.twinkle.NORMAL.SIMPLE" in keys)
        assertEquals(6, keys.distinct().size)
    }
}
