package com.example.theremin.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 音分换算、单音评级、实时采样缓冲和音高带的横轴换算。 */
class PitchJudgeTest {
    @Test
    fun `centsOff is one hundred per semitone`() {
        assertEquals(100f, PitchJudge.centsOff(61f, 60), 1e-4f)
        assertEquals(-50f, PitchJudge.centsOff(60.5f, 61), 1e-4f)
        assertEquals(0f, PitchJudge.centsOff(60f, 60), 1e-4f)
    }

    /** 按 120Hz 喂一串音分偏差,返回攒好的采样。 */
    private fun samplesOf(vararg cents: Float?): PitchJudge.NoteSamples {
        val samples = PitchJudge.NoteSamples()
        cents.forEachIndexed { index, value ->
            samples.add(index / 120f, value?.let { 60f + it / 100f })
        }
        return samples
    }

    @Test
    fun `a steady in tune note is perfect`() {
        val result = samplesOf(*Array(20) { 5f }).evaluate(60, GameDifficulty.NORMAL)
        assertEquals(GameRating.PERFECT, result.rating)
        assertEquals(5f, result.meanAbsCents, 1e-4f)
        assertEquals(20, result.validFrames)
    }

    @Test
    fun `a note that is off by a semitone is a miss`() {
        assertEquals(GameRating.MISS, samplesOf(*Array(20) { 100f }).evaluate(60, GameDifficulty.NORMAL).rating)
    }

    @Test
    fun `a steady note is good inside the good window and a miss on hard`() {
        val samples = samplesOf(*Array(20) { 35f })
        assertEquals(GameRating.GOOD, samples.evaluate(60, GameDifficulty.NORMAL).rating)
        assertEquals(GameRating.MISS, samples.evaluate(60, GameDifficulty.HARD).rating)
        // 宽松档完美线是 30 音分,35 音分只能算良好
        assertEquals(GameRating.GOOD, samples.evaluate(60, GameDifficulty.EASY).rating)
    }

    @Test
    fun `no valid frames is a miss`() {
        val result = samplesOf(*Array(20) { null }).evaluate(60, GameDifficulty.NORMAL)
        assertEquals(GameRating.MISS, result.rating)
        assertEquals(0, result.validFrames)
    }

    @Test
    fun `too many dropped frames is a miss even if the rest are in tune`() {
        val samples = samplesOf(*Array(30) { null }, *Array(20) { 0f })
        assertEquals(GameRating.MISS, samples.evaluate(60, GameDifficulty.NORMAL).rating)
    }

    @Test
    fun `a short note is not hurt by the smoothing window at its start`() {
        // 只攒了 6 帧(50ms)的短音,而且开头没有"历史":照样要能判成完美
        val result = samplesOf(*Array(6) { 3f }).evaluate(60, GameDifficulty.NORMAL)
        assertEquals(GameRating.PERFECT, result.rating)
    }

    @Test
    fun `trace smooths over the trailing window and drops invalid frames`() {
        val trace = PitchJudge.PitchTrace()
        trace.push(1.00f, 60.0f)
        trace.push(1.02f, 60.4f)
        trace.push(1.04f, 60.0f)
        trace.push(1.06f, null)
        trace.push(1.08f, 60.2f)

        // 四个有效采样排序后取中位:60.0、60.0、60.2、60.4 → 60.2
        assertEquals(60.2f, trace.smoothedAt(1.08f, 0.12f)!!, 1e-4f)
        // 窗口里没有有效采样时返回 null
        assertNull(trace.smoothedAt(5f, 0.12f))
        assertNull(PitchJudge.PitchTrace().smoothedAt(0f, 0.12f))
    }

    @Test
    fun `trace ignores samples before notBefore`() {
        val trace = PitchJudge.PitchTrace()
        trace.push(1.00f, 55f)
        trace.push(1.02f, 55f)
        trace.push(1.04f, 60f)
        trace.push(1.06f, 60f)
        assertEquals(60f, trace.smoothedAt(1.06f, 0.12f, notBefore = 1.03f)!!, 1e-4f)
    }

    @Test
    fun `in tune but with the volume plane below the note block is a volume miss`() {
        val samples = PitchJudge.NoteSamples(requiredVolume = 0.6f)
        repeat(20) { index -> samples.add(index / 120f, 60f, 0.25f) }
        val result = samples.evaluate(60, GameDifficulty.NORMAL)
        assertEquals(GameRating.MISS, result.rating)
        assertEquals(MissReason.VOLUME, result.missReason)
    }

    @Test
    fun `in tune with enough volume is perfect`() {
        val samples = PitchJudge.NoteSamples(requiredVolume = 0.6f)
        repeat(20) { index -> samples.add(index / 120f, 60f, 0.62f) }
        val result = samples.evaluate(60, GameDifficulty.NORMAL)
        assertEquals(GameRating.PERFECT, result.rating)
        assertNull(result.missReason)
    }

    @Test
    fun `a note with no hand at all is a no-hand miss`() {
        val samples = PitchJudge.NoteSamples(requiredVolume = 0.6f)
        repeat(20) { index -> samples.add(index / 120f, null, 0.9f) }
        val result = samples.evaluate(60, GameDifficulty.NORMAL)
        assertEquals(GameRating.MISS, result.rating)
        assertEquals(MissReason.NO_HAND, result.missReason)
    }

    @Test
    fun `lane layout puts low pitch on the left and high pitch on the right`() {
        val lane = LaneLayout(60, 64)
        assertEquals(LaneLayout.MIN_SPAN_SEMITONES, lane.spanSemitones)
        assertEquals(0f, lane.positionOf(lane.bottomMidi), 1e-5f)
        assertEquals(1f, lane.positionOf(lane.topMidi), 1e-5f)
        assertTrue(lane.positionOf(63) > lane.positionOf(62))
    }

    @Test
    fun `lane layout maps fractional pitch for the hand cursor`() {
        val lane = LaneLayout(60, 72)
        val middle = lane.positionOfFloat((lane.topMidi + lane.bottomMidi) / 2f)
        assertEquals(0.5f, middle, 1e-5f)
        // 浮点音高:同一个半音里,音高越高越靠右(位置值越大)
        assertTrue(lane.positionOfFloat(65.6f) > lane.positionOfFloat(65.4f))
        // 超出音域被夹到两端
        assertEquals(0f, lane.positionOfFloat(-10f), 1e-5f)
        assertEquals(1f, lane.positionOfFloat(127f), 1e-5f)
    }

    @Test
    fun `target ring distance matches the pitch ruler direction`() {
        val circuit = com.example.theremin.audio.ThereminCircuit()
        circuit.lowBeatHz = com.example.theremin.audio.NoteNames.hzFromMidi(36)
        circuit.topBeatHz = com.example.theremin.audio.NoteNames.hzFromMidi(84)
        val low = GameTargets.handDistanceM(circuit, 48)
        val mid = GameTargets.handDistanceM(circuit, 60)
        val high = GameTargets.handDistanceM(circuit, 72)
        // 音越高离天线越近
        assertTrue(high < mid && mid < low)
        // 反解出来的距离必须真的发这个音(误差在几个音分内)
        val cents = 1200.0 * kotlin.math.ln(circuit.beatHz(mid.toDouble()) / com.example.theremin.audio.NoteNames.hzFromMidi(60)) / kotlin.math.ln(2.0)
        assertEquals(0.0, cents, 5.0)
    }

    @Test
    fun `auto player follows the current note`() {
        val song = com.example.theremin.audio.SongParser.parse("# bpm: 120\nC4:1 D4:1 E4:1 F4:1", "auto")
        val session = GameSession.prepare(song, 48, 84, GameDifficulty.NORMAL)!!
        session.start(0f)
        // 倒计时里停在第一个音
        assertEquals(session.targetMidiOf(0).toFloat(), GameAutoPlayer.pitchMidi(session, 0f)!!, 1e-5f)
        // 曲子开始后跟着当前音;C4 在 0..0.5 秒
        session.update(3.05f, null)
        assertEquals(session.targetMidiOf(0).toFloat(), GameAutoPlayer.pitchMidi(session, 3.05f)!!, 1e-5f)
        // D4 从 0.5 秒开始
        assertEquals(session.targetMidiOf(1).toFloat(), GameAutoPlayer.pitchMidi(session, 3.6f)!!, 1e-5f)
        // 带抖动的自动演奏落在 ±jitter 内
        val random = java.util.Random(3)
        repeat(20) {
            val value = GameAutoPlayer.pitchMidi(session, 3.6f, random, jitterCents = 25f)!!
            assertTrue(kotlin.math.abs(value - session.targetMidiOf(1)) <= 0.25f + 1e-4f)
        }
    }
}
