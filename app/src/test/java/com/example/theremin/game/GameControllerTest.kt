package com.example.theremin.game

import com.example.theremin.audio.Song
import com.example.theremin.audio.SongParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 控制器:曲目/音域同步、命令、时钟、快照。用假时钟驱动,不需要设备。 */
class GameControllerTest {
    private fun songOf(text: String = "# bpm: 120\nC4:1 D4:1 E4:1 F4:1 G4:1 A4:1 G4:1 E4:1"): Song =
        SongParser.parse(text, "controller-test")

    private fun ready(
        song: Song = songOf(),
        lowMidi: Int = 48,
        highMidi: Int = 84,
    ): GameController {
        val controller = GameController()
        controller.refresh(song, "小星星", lowMidi, highMidi)
        return controller
    }

    /** 跑 [seconds] 秒,每 1/120 秒 tick 一次。[feed] 给出这一帧的玩家音高。 */
    private fun run(
        controller: GameController,
        seconds: Float,
        feed: (GameController) -> Float? = { null },
    ) {
        var elapsed = 0f
        while (elapsed < seconds) {
            controller.tick(STEP_SECONDS, feed(controller))
            elapsed += STEP_SECONDS
        }
    }

    /** 理想演奏:停在当前正在响的音上。 */
    private fun perfectFeed(controller: GameController): Float? {
        val session = controller.session ?: return null
        return GameAutoPlayer.pitchMidi(session, controller.time)
    }

    @Test
    fun `no song means not playable and a ready hud`() {
        val controller = GameController()
        assertFalse(controller.playable)
        assertNull(controller.session)
        assertEquals(GameSession.Phase.READY, controller.hud().phase)
        assertFalse(controller.hud().playable)
    }

    @Test
    fun `a playable song gets a session in ready phase`() {
        val controller = ready()
        assertTrue(controller.playable)
        assertNotNull(controller.session)
        assertEquals(GameSession.Phase.READY, controller.phase)
        assertEquals("小星星", controller.hud().songTitle)
    }

    @Test
    fun `start command enters the countdown then playing`() {
        val controller = ready()
        controller.submit(GameCommand.Start)
        controller.tick(STEP_SECONDS, controller.session!!.targetMidiOf(0).toFloat())
        assertEquals(GameSession.Phase.COUNTDOWN, controller.phase)
        run(controller, GameSession.COUNTDOWN_SECONDS + 0.1f) { controller.session!!.targetMidiOf(0).toFloat() }
        assertEquals(GameSession.Phase.PLAYING, controller.phase)
    }

    @Test
    fun `perfect play raises the score through the controller`() {
        val controller = ready()
        controller.submit(GameCommand.Start)
        run(controller, 12f, ::perfectFeed)
        val summary = controller.hud().summary
        assertNotNull(summary)
        assertEquals(8, summary!!.perfect)
        assertTrue(controller.hud().score > 0)
    }

    @Test
    fun `restart command clears the score`() {
        val controller = ready()
        controller.submit(GameCommand.Start)
        run(controller, 12f, ::perfectFeed)
        assertTrue(controller.session!!.score > 0)
        controller.submit(GameCommand.Restart)
        controller.tick(STEP_SECONDS, null)
        assertEquals(GameSession.Phase.COUNTDOWN, controller.phase)
        assertEquals(0, controller.session!!.score)
        assertNull(controller.hud().summary)
    }

    @Test
    fun `difficulty can change before the game starts`() {
        val controller = ready()
        controller.submit(GameCommand.SetDifficulty(GameDifficulty.HARD))
        controller.tick(STEP_SECONDS, null)
        assertEquals(GameDifficulty.HARD, controller.hud().difficulty)
        assertEquals(GameDifficulty.HARD, controller.session!!.difficulty)
    }

    @Test
    fun `exit command is visible to the host and reset clears the round`() {
        val controller = ready()
        controller.submit(GameCommand.Exit)
        controller.tick(STEP_SECONDS, null)
        assertTrue(controller.exitRequested)
        controller.reset()
        assertFalse(controller.exitRequested)
        assertNull(controller.session)
        assertEquals(0f, controller.time, 1e-5f)
        // 曲目设置保留,下次还能直接开始
        assertEquals("小星星", controller.songTitle)
    }

    @Test
    fun `a running round is not rebuilt when the same song and range are refreshed`() {
        val controller = ready()
        val song = controller.song!!
        controller.submit(GameCommand.Start)
        run(controller, 4f) { controller.session!!.targetMidiOf(0).toFloat() }
        val session = controller.session
        controller.refresh(song, "小星星", 48, 84)
        assertTrue(controller.session === session)
    }

    @Test
    fun `a too narrow range makes the hud unplayable`() {
        val controller = ready(lowMidi = 60, highMidi = 62)
        assertFalse(controller.playable)
        assertNull(controller.session)
        assertFalse(controller.hud().playable)
    }

    @Test
    fun `lane snapshot carries the player pitch and upcoming notes`() {
        val controller = ready()
        controller.submit(GameCommand.Start)
        run(controller, 4f, ::perfectFeed)
        val lane = controller.laneFrame()
        assertEquals(GameSession.Phase.PLAYING, lane.phase)
        assertNotNull(lane.playerMidi)
        assertTrue(lane.notes.isNotEmpty())
    }

    private companion object {
        const val STEP_SECONDS = 1f / 120f
    }
}
