package com.example.theremin.game

import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.Song
import com.example.theremin.audio.SongFixtures
import com.example.theremin.audio.SongParser
import com.example.theremin.audio.ThereminCircuit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一局游戏的时钟、判定、计分和结算。用假时钟 + 假的玩家音高驱动,不需要设备。 */
class GameSessionTest {
    private fun songOf(text: String = "# bpm: 120\nC4:1 D4:1 E4:1 F4:1 G4:1 A4:1 G4:1 E4:1"): Song =
        SongParser.parse(text, "game-test")

    /** 测试用的跑道映射器:两种模式共用同一套按曲子音域铺开的横轴。 */
    private fun mapperOf(session: GameSession, mode: GamePlayMode = GamePlayMode.SIMPLE): RunwayMapper =
        RunwayMapper(
            playArea = PlayArea(halfWidthM = 0.24f),
            lane = session.lane,
            mode = mode,
        )

    private fun prepare(
        song: Song = songOf(),
        lowMidi: Int = 48,
        highMidi: Int = 84,
        difficulty: GameDifficulty = GameDifficulty.NORMAL,
    ): GameSession =
        GameSession.prepare(song, lowMidi, highMidi, difficulty)
            ?: error("默认音域放不下测试曲子")

    /** 以 120Hz 的步长跑一局,直到结算。[feed] 返回这一帧的玩家音高。 */
    private fun run(session: GameSession, feed: (GameSession, Float) -> Float?): GameSession {
        var now = 0f
        session.start(now)
        while (session.phase != GameSession.Phase.FINISHED && now < MAX_GAME_SECONDS) {
            session.update(now, feed(session, now))
            now += STEP_SECONDS
        }
        return session
    }

    /** 理想演奏:这一帧正好停在当前正在响的音上(倒计时里先停在第一个音上)。 */
    private fun perfectFeed(session: GameSession, now: Float): Float? =
        GameAutoPlayer.pitchMidi(session, now)

    @Test
    fun `prepare refuses a range narrower than the song`() {
        val song = songOf("# bpm: 120\nC4:1 D4:1 E4:1 F4:1 G4:1 A4:1") // C4–A4, 9 个半音
        assertNull(GameSession.prepare(song, 60, 62, GameDifficulty.NORMAL))
        assertNotNull(GameSession.prepare(song, 60, 72, GameDifficulty.NORMAL))
    }

    @Test
    fun `perfect play scores every note perfect and ranks S`() {
        val session = run(prepare(), ::perfectFeed)
        val summary = session.summary
        assertNotNull(summary)
        assertEquals(8, summary!!.noteCount)
        assertEquals(8, summary.perfect)
        assertEquals(0, summary.good)
        assertEquals(0, summary.miss)
        assertEquals(8, summary.maxCombo)
        assertEquals("S", summary.rank)
        assertEquals(0, summary.pitchMiss + summary.volumeMiss + summary.trackingMiss)
        // 连击加成:1.05 + 1.10 + … + 1.40 = 9.8,即 980 分
        assertEquals(980, summary.score)
        assertTrue(summary.meanAbsCents < 5f)
    }

    @Test
    fun `playing two semitones off misses every note`() {
        val session = run(prepare()) { s, now ->
            val perfect = perfectFeed(s, now)
            perfect?.plus(2f)
        }
        val summary = session.summary!!
        assertEquals(0, summary.perfect)
        assertEquals(0, summary.good)
        assertEquals(8, summary.miss)
        assertEquals(0, summary.maxCombo)
        assertEquals(0, summary.score)
        assertEquals("C", summary.rank)
    }

    @Test
    fun `no hands means every note is missed`() {
        val session = run(prepare()) { _, _ -> null }
        val summary = session.summary!!
        assertEquals(8, summary.miss)
        assertEquals(0, summary.score)
    }

    @Test
    fun `latency compensated play stays perfect when the player leads by the latency`() {
        // 手部追踪 + 音频链路有延迟时,玩家实际上会"提前一点"演奏;
        // 判定按 LATENCY_SECONDS 把采样往前挪,应该仍然判成完美。
        val session = run(prepare()) { s, now ->
            val songTime = s.songTimeAt(now) + PitchJudge.LATENCY_SECONDS
            if (songTime < 0f) {
                s.targetMidiOf(0).toFloat()
            } else {
                s.soundingTargetMidi(songTime)?.toFloat()
                    ?: s.targetMidiOf(s.song.notes.size - 1).toFloat()
            }
        }
        val summary = session.summary!!
        assertEquals(8, summary.perfect)
        assertEquals(0, summary.miss)
    }

    @Test
    fun `countdown runs before the song starts`() {
        val session = prepare()
        session.start(0f)
        assertEquals(GameSession.Phase.COUNTDOWN, session.phase)
        session.update(1f, session.targetMidiOf(0).toFloat())
        assertEquals(GameSession.Phase.COUNTDOWN, session.phase)
        assertEquals(2f, session.countdownRemaining, 1e-4f)
        session.update(3f, session.targetMidiOf(0).toFloat())
        assertEquals(GameSession.Phase.PLAYING, session.phase)
    }

    @Test
    fun `restart clears the score and starts over`() {
        val session = run(prepare(), ::perfectFeed)
        assertTrue(session.score > 0)
        session.restart(100f)
        assertEquals(GameSession.Phase.COUNTDOWN, session.phase)
        assertEquals(0, session.score)
        assertEquals(0, session.combo)
        assertEquals(0f, session.progressAt(100f), 1e-4f)
        assertNull(session.summary)
        assertNull(session.ratingOf(0))
    }

    @Test
    fun `lane notes cover the upcoming window in song order`() {
        val session = prepare()
        val notes = session.laneNotes(songTime = 0f, lookahead = 1.2f)
        assertEquals(listOf(0, 1, 2), notes.map { it.index })
        assertEquals(session.targetMidiOf(0), notes[0].midi)
        assertEquals(0.5f, notes[0].durationSeconds, 1e-5f)
        assertEquals(((session.targetMidiOf(0) % 12) + 12) % 12, notes[0].pitchClass)
        // 往前的音不在窗口里
        assertTrue(session.laneNotes(songTime = 10f, lookahead = 1f).isEmpty())
    }

    @Test
    fun `hud and lane snapshots are built from the session`() {
        val session = prepare()
        session.start(0f)
        session.update(1f, session.targetMidiOf(0).toFloat())

        val hud = GameHud.from(session, "小星星", GameDifficulty.NORMAL, playable = true, now = 1f)
        assertEquals(GameSession.Phase.COUNTDOWN, hud.phase)
        assertEquals(2f, hud.countdown, 1e-4f)
        assertEquals("小星星", hud.songTitle)

        val lane = GameLaneFrame.from(session, now = 1f, mapper = mapperOf(session), playerPosition = 0.4f)
        assertEquals(GameSession.Phase.COUNTDOWN, lane.phase)
        assertTrue(lane.notes.isNotEmpty())
        assertEquals(0.4f, lane.playerPosition!!, 1e-5f)
        // 倒计时里预告第一个音
        assertEquals(mapperOf(session).positionForMidi(session.targetMidiOf(0)), lane.activePosition!!, 1e-4f)
    }

    @Test
    fun `an unplayable hud is ready with no session`() {
        val hud = GameHud.from(
            session = null,
            songTitle = "小星星",
            difficulty = GameDifficulty.HARD,
            playable = false,
            now = 0f,
        )
        assertEquals(GameSession.Phase.READY, hud.phase)
        assertEquals(false, hud.playable)
        assertEquals(GameDifficulty.HARD, hud.difficulty)
        assertNull(hud.currentTargetMidi)
        val lane = GameLaneFrame.from(
            session = null,
            now = 0f,
            mapper = RunwayMapper(
                playArea = PlayArea(halfWidthM = 0.24f),
                lane = LaneLayout(48, 84),
                mode = GamePlayMode.REAL,
            ),
            playerPosition = null,
        )
        assertTrue(lane.notes.isEmpty())
        assertEquals(GameSession.Phase.READY, lane.phase)
    }

    @Test
    fun `a session that has not started is not treated as playing`() {
        val session = prepare()
        assertEquals(Float.NEGATIVE_INFINITY, session.songTimeAt(0f), 0f)
        assertEquals(0f, session.progressAt(0f), 1e-5f)
        assertNull(session.displayTargetMidi(session.songTimeAt(0f)))

        // 准备页的 hud / 跑道:没有目标音,也不该有音符在流(这是之前的 bug)
        val hud = GameHud.from(session, "小星星", GameDifficulty.NORMAL, playable = true, now = 0f)
        assertNull(hud.currentTargetMidi)
        val lane = GameLaneFrame.from(session, now = 0f, mapper = mapperOf(session), playerPosition = null)
        assertTrue(lane.notes.isEmpty())
        assertNull(lane.activePosition)

        // 开始后倒计时里预告第一个音
        session.start(0f)
        session.update(0.5f, null)
        assertEquals(GameSession.Phase.COUNTDOWN, session.phase)
        assertEquals(session.targetMidiOf(0), session.displayTargetMidi(session.songTimeAt(0.5f)))
    }

    @Test
    fun `a finished session has no target note any more`() {
        val session = run(prepare(), ::perfectFeed)
        assertEquals(GameSession.Phase.FINISHED, session.phase)
        assertNull(session.displayTargetMidi(session.songTimeAt(1_000f)))
    }

    @Test
    fun `the real twinkle song can be played perfectly end to end`() {
        val song = SongFixtures.twinkle
        val session = GameSession.prepare(song, 36, 84, GameDifficulty.NORMAL)
            ?: error("默认音域应该放得下小星星")
        val summary = run(session, ::perfectFeed).summary!!
        assertEquals(song.notes.size, summary.noteCount)
        assertEquals(song.notes.size, summary.perfect)
        assertEquals(0, summary.miss)
        assertEquals("S", summary.rank)
        assertTrue(summary.score > 0)
        // 小星星前两个音一样高(C4 C4),相邻重复音也必须各判各的
        assertEquals(GameRating.PERFECT, session.ratingOf(0))
        assertEquals(GameRating.PERFECT, session.ratingOf(1))
    }

    @Test
    fun `a little hand jitter still scores without misses`() {
        // 真机上手指会抖:给 ±30 音分的均匀噪声,标准档下应该一个失误都没有
        val random = java.util.Random(7)
        val session = GameSession.prepare(SongFixtures.twinkle, 36, 84, GameDifficulty.NORMAL)
            ?: error("默认音域应该放得下小星星")
        val summary = run(session) { s, now ->
            GameAutoPlayer.pitchMidi(s, now, random, jitterCents = 30f)
        }.summary!!
        assertEquals(0, summary.miss)
        assertEquals(summary.noteCount, summary.perfect + summary.good)
    }

    @Test
    fun `good pitch with the volume plane too low misses every note`() {
        val session = prepare()
        var now = 0f
        session.start(now)
        while (session.phase != GameSession.Phase.FINISHED && now < MAX_GAME_SECONDS) {
            // 音准是理想的,但左手音量面一直贴着跑道(没抬起来)
            session.update(now, perfectFeed(session, now), volumeLevel = 0f)
            now += STEP_SECONDS
        }
        val summary = session.summary
        assertNotNull(summary)
        assertEquals(8, summary!!.miss)
        assertEquals(MissReason.VOLUME, session.missReasonOf(0))
        assertEquals(8, summary.volumeMiss)
        assertTrue(summary.practiceHint().contains("左手"))
        assertTrue(summary.practiceHint(singleHand = true).contains("右手"))
    }

    @Test
    fun `note blocks are as high as the song velocity requires`() {
        val song = songOf("# bpm: 120\nC4:1:0.2 D4:1:0.9 C4:1 D4:1")
        val session = prepare(song)
        // 有力度标记的音块低,没写的音按统一满力度(parser 默认 1)
        assertTrue(session.requiredVolumeOf(0)!! < session.requiredVolumeOf(1)!!)
        assertEquals(GameDynamics.requiredVolume(1f), session.requiredVolumeOf(2)!!, 1e-6f)
    }

    @Test
    fun `last judgement follows the newest note`() {
        val session = run(prepare(), ::perfectFeed)
        val last = session.lastJudgement
        assertNotNull(last)
        // 理想演奏的最后一个音也是完美,并且真的加了分;全曲判完剩余 0
        assertEquals(GameRating.PERFECT, last!!.rating)
        assertEquals(session.noteCount - 1, last.index)
        assertTrue(last.scoreGain > 0)
        assertEquals(session.noteCount, session.judgedCount)
        assertNull(last.missReason)
    }

    @Test
    fun `all missed notes end on a miss judgement`() {
        val session = run(prepare()) { _, _ -> null }
        val last = session.lastJudgement
        assertNotNull(last)
        assertEquals(GameRating.MISS, last!!.rating)
        assertEquals(0, last.scoreGain)
        assertEquals(MissReason.NO_HAND, last.missReason)
    }

    @Test
    fun assistedHintsOnlyAskForTheRightHand() {
        val summary = GameSession.Summary(
            score = 0, maxCombo = 0, perfect = 0, good = 0, miss = 7, noteCount = 7,
            meanAbsCents = Float.NaN, hitRatio = 0f, rank = "C", pitchMiss = 0, volumeMiss = 0, trackingMiss = 7,
        )
        assertTrue(summary.practiceHint(singleHand = true).contains("右手"))
        assertTrue(summary.practiceHint().contains("双手"))
    }

    private companion object {
        const val STEP_SECONDS = 1f / 120f
        const val MAX_GAME_SECONDS = 60f
    }
}
