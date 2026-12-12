package com.example.theremin.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 演奏区域(琴身正前方那块)和两种演奏模式的音高 → 跑道位置换算。 */
class PlayAreaTest {
    @Test
    fun `play area is centered on the instrument and as wide as the runway`() {
        val area = PlayArea(halfWidthM = 0.27f)
        assertEquals(0.54f, area.widthM, 1e-5f)
        assertEquals(0f, area.centerXM, 0f)
        // 0 = 最左(低音),1 = 最右(高音)
        assertEquals(0f, area.positionForHandX(-0.27f), 1e-5f)
        assertEquals(1f, area.positionForHandX(0.27f), 1e-5f)
        assertEquals(0.5f, area.positionForHandX(area.handXFor(0.5f)), 1e-5f)
        // 越界的手被夹在两端
        assertEquals(0f, area.positionForHandX(-3f), 1e-5f)
        assertEquals(1f, area.positionForHandX(3f), 1e-5f)
    }

    @Test
    fun `hand distance maps to the runway with the antenna side high`() {
        val area = PlayArea(halfWidthM = 0.27f)
        // 贴天线 = 最高音 = 最右;最远 = 最低音 = 最左
        assertEquals(1f, area.positionForDistance(0.03f), 1e-5f)
        assertEquals(0f, area.positionForDistance(0.60f), 1e-5f)
        assertEquals(0.5f, area.positionForDistance(0.315f), 1e-5f)
        assertTrue(area.positionForDistance(0.2f) > area.positionForDistance(0.5f))
    }

    @Test
    fun `simple mode only accepts a hand in front of the instrument`() {
        val area = PlayArea(halfWidthM = 0.27f)
        assertTrue(area.containsHand(0f, 0.20f))
        assertTrue(area.containsHand(-0.27f, 0.05f))
        // 手伸到琴外侧的跑道上也算(简单演奏就是把手移到那一栏)
        assertTrue(area.containsHand(0f, -0.45f))
        // 手在身体侧面、背后太远时不算在演奏区域里
        assertFalse(area.containsHand(0f, -0.90f))
        assertFalse(area.containsHand(0.60f, 0.20f))
    }

    @Test
    fun `real mode still spreads notes by the song range`() {
        val song = IntRange(60, 69)
        val lane = LaneLayout(song.first, song.last)
        val mapper = RunwayMapper(PlayArea(halfWidthM = 0.27f), lane, GamePlayMode.REAL)
        // 不按当前音域的距离挤在中间,而是按曲子音域铺满整条跑道
        assertEquals(lane.positionOf(song.last), mapper.positionForMidi(song.last), 1e-4f)
        assertEquals(lane.positionOf(song.first), mapper.positionForMidi(song.first), 1e-4f)
        assertTrue(mapper.positionForMidi(song.last) > 0.7f)
        assertTrue(mapper.positionForMidi(song.first) < 0.3f)
        // 跑道光标:当前音高落在横轴哪一格
        assertEquals(lane.positionOfFloat(64.5f), mapper.positionForPlayerMidi(64.5f), 1e-5f)
    }

    @Test
    fun `simple mode spreads the current range across the whole runway`() {
        val lane = LaneLayout(60, 64)
        val mapper = RunwayMapper(PlayArea(halfWidthM = 0.27f), lane, GamePlayMode.SIMPLE)
        // 简单演奏:音域均匀铺满跑道(左低右高),手在哪一格就是哪个音
        assertEquals(0f, mapper.positionForMidi(lane.bottomMidi), 1e-5f)
        assertEquals(1f, mapper.positionForMidi(lane.topMidi), 1e-5f)
        assertEquals(lane.bottomMidi, mapper.noteAtPosition(0f))
        assertEquals(lane.topMidi, mapper.noteAtPosition(1f))
        assertEquals(
            (lane.topMidi + lane.bottomMidi) / 2f,
            mapper.noteAtPosition(0.5f).toFloat(),
            1f,
        )
        // 简单模式的手位置按手本身的横向位置算,而不是到天线的距离
        assertEquals(0.5f, mapper.positionForHandX(PlayArea(0.27f).handXFor(0.5f)), 1e-5f)
    }

    @Test
    fun `octave positions follow the active mapping`() {
        val lane = LaneLayout(60, 72)
        val real = RunwayMapper(PlayArea(0.27f), lane, GamePlayMode.REAL)
        val simple = RunwayMapper(PlayArea(0.27f), lane, GamePlayMode.SIMPLE)
        // C4 在最左、C5 在最右
        assertEquals(0f, real.octavePositions().minOrNull() ?: -1f, 1e-4f)
        assertEquals(1f, real.octavePositions().maxOrNull() ?: -1f, 1e-4f)
        assertEquals(0f, simple.octavePositions().minOrNull() ?: -1f, 1e-5f)
        assertEquals(1f, simple.octavePositions().maxOrNull() ?: -1f, 1e-5f)
        assertTrue(simple.octavePositions().size >= 2)
    }
}
