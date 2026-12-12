package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ScopeTraceTest {
    @Test
    fun `keeps the newest samples in time order`() {
        val scope = ScopeTrace(tracePoints = 8, wavePoints = 4)
        for (i in 1..3) scope.pushPitch(60f + i, 0.1f * i)
        val frame = scope.snapshot()
        assertEquals(3, frame.count)
        assertEquals(listOf(61f, 62f, 63f), frame.pitch.take(3))
        assertEquals(63f, frame.lastPitchMidi, 1e-6f)
        assertEquals(0.3f, frame.lastGain, 1e-6f)
    }

    @Test
    fun `wraps around and keeps only the last window`() {
        val scope = ScopeTrace(tracePoints = 4, wavePoints = 4)
        for (i in 1..6) scope.pushPitch(60f + i, 0.5f)
        val frame = scope.snapshot()
        assertEquals(4, frame.count)
        // 只留最后四个:63, 64, 65, 66
        assertEquals(listOf(63f, 64f, 65f, 66f), frame.pitch.take(4))
        assertEquals(66f, frame.lastPitchMidi, 1e-6f)
    }

    @Test
    fun `silence is stored as nan and does not hide the last real pitch`() {
        val scope = ScopeTrace(tracePoints = 4, wavePoints = 4)
        scope.pushPitch(64f, 0.4f)
        scope.pushPitch(Float.NaN, 0f)
        scope.pushPitch(Float.NaN, 0f)
        val frame = scope.snapshot()
        assertEquals(3, frame.count)
        assertTrue(frame.pitch[1].isNaN())
        assertTrue(frame.pitch[2].isNaN())
        assertEquals(64f, frame.lastPitchMidi, 1e-6f)
        assertEquals(0f, frame.lastGain, 1e-6f)
    }

    @Test
    fun `newest pitch follows silence so the readout cannot go stale`() {
        val scope = ScopeTrace(tracePoints = 8, wavePoints = 4)
        scope.pushPitch(64f, 0.4f)
        assertEquals(64f, scope.snapshot().newestPitchMidi, 1e-6f)
        // 手拿开:最新一帧是 NaN,面板应该立刻显示"待命",
        // 而 lastPitchMidi 还留着几秒前的音,给轨迹末端的圆点用。
        scope.pushPitch(Float.NaN, 0f)
        val frame = scope.snapshot()
        assertTrue(frame.newestPitchMidi.isNaN())
        assertEquals(64f, frame.lastPitchMidi, 1e-6f)
    }

    @Test
    fun `volume is clamped to 0 until 1`() {
        val scope = ScopeTrace(tracePoints = 4, wavePoints = 4)
        scope.pushPitch(60f, 3f)
        scope.pushPitch(60f, -2f)
        val frame = scope.snapshot()
        assertEquals(1f, frame.volume[0], 1e-6f)
        assertEquals(0f, frame.volume[1], 1e-6f)
    }

    @Test
    fun `wave keeps the newest samples and stays inside minus one to one`() {
        val scope = ScopeTrace(tracePoints = 4, wavePoints = 4)
        val pcm = shortArrayOf(0, 16384, -16384, 32767, 100)
        scope.pushWave(pcm, pcm.size)
        val frame = scope.snapshot()
        assertEquals(4, frame.waveCount)
        // 只留最后四个:16384, -16384, 32767, 100
        assertEquals(0.5f, frame.wave[0], 0.01f)
        assertEquals(-0.5f, frame.wave[1], 0.01f)
        assertTrue(frame.wave.all { abs(it) <= 1f })
    }

    @Test
    fun `wave chunks append in order`() {
        val scope = ScopeTrace(tracePoints = 4, wavePoints = 8)
        scope.pushWave(shortArrayOf(1, 2, 3), 3)
        scope.pushWave(shortArrayOf(4, 5), 2)
        val frame = scope.snapshot()
        assertEquals(5, frame.waveCount)
        val expected = listOf(1f, 2f, 3f, 4f, 5f).map { it / 32768f }
        for (i in expected.indices) assertEquals(expected[i], frame.wave[i], 1e-6f)
    }

    @Test
    fun `empty scope has no samples and no pitch`() {
        val frame = ScopeTrace(tracePoints = 4, wavePoints = 4).snapshot()
        assertEquals(0, frame.count)
        assertEquals(0, frame.waveCount)
        assertTrue(frame.lastPitchMidi.isNaN())
        assertTrue(frame.newestPitchMidi.isNaN())
        assertEquals(0f, frame.lastGain, 1e-6f)
    }
}
