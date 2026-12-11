package com.example.theremin.game

import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.ThereminCircuit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 演奏区域和两种演奏模式的音高 → 跑道位置换算。 */
class PlayAreaTest {
    @Test
    fun `play area width matches the antenna near to far range`() {
        val area = PlayArea(rodX = 0.30f)
        assertEquals(0.57f, area.widthM, 1e-5f)
        assertEquals(0f, area.normalizedForDistance(0.03f), 1e-5f)
        assertEquals(1f, area.normalizedForDistance(0.60f), 1e-5f)
        // 手越过天线(比近端还近)夹到 0,比最远端还远夹到 1
        assertEquals(0f, area.normalizedForHandX(0.30f), 1e-5f)
        assertEquals(1f, area.normalizedForHandX(1.50f), 1e-5f)
        // 手在演奏区域中间
        assertEquals(0.5f, area.normalizedForHandX(area.handXFor(0.5f)), 1e-5f)
    }

    private fun circuitFor(range: IntRange): ThereminCircuit = ThereminCircuit().apply {
        lowBeatHz = NoteNames.hzFromMidi(range.first)
        topBeatHz = NoteNames.hzFromMidi(range.last)
    }

    @Test
    fun `real mode puts notes at the hand distance the circuit needs`() {
        val song = IntRange(60, 69)
        val circuit = circuitFor(song)
        val lane = LaneLayout(song.first, song.last)
        val mapper = RunwayMapper(circuit, PlayArea(rodX = 0.30f), lane, GamePlayMode.REAL)
        // 最高音贴天线(位置 0),最低音在手能到的最远处(位置 1)
        assertEquals(0f, mapper.positionForMidi(song.last), 1e-4f)
        assertEquals(1f, mapper.positionForMidi(song.first), 1e-4f)
        // 手到天线的距离直接映射到位置
        assertEquals(0.5f, mapper.positionForHand(0.03f + 0.57f * 0.5f, 0.5f), 1e-4f)
    }

    @Test
    fun `simple mode spreads the current range across the whole runway`() {
        val lane = LaneLayout(60, 64)
        val mapper = RunwayMapper(circuitFor(60..64), PlayArea(rodX = 0.30f), lane, GamePlayMode.SIMPLE)
        // 简单演奏:音域均匀铺满跑道(lane 自身会给一个八度的最小跨度),手在哪一格就是哪个音
        assertEquals(0f, mapper.positionForMidi(lane.topMidi), 1e-5f)
        assertEquals(1f, mapper.positionForMidi(lane.bottomMidi), 1e-5f)
        assertEquals(lane.topMidi, mapper.noteAtPosition(0f))
        assertEquals(lane.bottomMidi, mapper.noteAtPosition(1f))
        assertEquals(
            (lane.topMidi + lane.bottomMidi) / 2f,
            mapper.noteAtPosition(0.5f).toFloat(),
            1f,
        )
        // 简单模式的手位置按手本身的横向位置算,而不是到天线的距离
        assertEquals(0.5f, mapper.positionForHand(0.60f, PlayArea(0.30f).handXFor(0.5f)), 1e-5f)
    }

    @Test
    fun `octave positions follow the active mapping`() {
        val lane = LaneLayout(60, 72)
        val circuit = circuitFor(60..72)
        val real = RunwayMapper(circuit, PlayArea(0.30f), lane, GamePlayMode.REAL)
        val simple = RunwayMapper(circuit, PlayArea(0.30f), lane, GamePlayMode.SIMPLE)
        // C5(72)是最左端、C4(60)是最右端
        assertEquals(0f, real.octavePositions().minOrNull() ?: -1f, 1e-4f)
        assertEquals(1f, real.octavePositions().maxOrNull() ?: -1f, 1e-4f)
        assertEquals(0f, simple.octavePositions().minOrNull() ?: -1f, 1e-5f)
        assertTrue(simple.octavePositions().size >= 2)
    }
}
