package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class InstrumentSamplesTest {
    private val sampleRate = 48_000

    /** 造一段锯齿波"录音"。频率取 200 / 400 Hz,这样每个周期恰好是整数个采样,循环点落在整周期上。 */
    private fun sawZone(midi: Int, hz: Double): SampleZone {
        val period = (sampleRate / hz).toInt()
        val data = FloatArray(sampleRate) { i ->
            val phase = (i % period).toDouble() / period
            (2.0 * phase - 1.0).toFloat() * 0.5f
        }
        // 跳过前 0.1 秒作为"起音",循环 0.25 秒
        val loopStart = 4800
        val loopEnd = loopStart + period * (sampleRate / 4 / period)
        return SampleZone(midi, hz, data, loopStart, loopEnd)
    }

    /** 上升过零点估计频率(锯齿波每个周期一个上升过零)。 */
    private fun estimateHz(values: FloatArray): Double {
        var crossings = 0
        var first = -1
        var last = -1
        for (i in 1 until values.size) {
            if (values[i - 1] < 0f && values[i] >= 0f) {
                crossings++
                if (first < 0) first = i
                last = i
            }
        }
        return if (crossings < 2) 0.0 else (crossings - 1) * sampleRate.toDouble() / (last - first)
    }

    @Test
    fun `playing at the base pitch keeps the pitch`() {
        val samples = InstrumentSamples(listOf(sawZone(43, 200.0)))
        samples.select(200.0)
        val out = FloatArray(sampleRate) { samples.read(200.0) }
        assertEquals(200.0, estimateHz(out), 1.0)
    }

    @Test
    fun `playing at double speed doubles the pitch`() {
        val samples = InstrumentSamples(listOf(sawZone(43, 200.0)))
        samples.select(400.0)
        val out = FloatArray(sampleRate) { samples.read(400.0) }
        assertEquals(400.0, estimateHz(out), 2.0)
    }

    @Test
    fun `loop keeps playing well past the end of the recording`() {
        val zone = sawZone(43, 200.0)
        val samples = InstrumentSamples(listOf(zone))
        samples.select(200.0)
        // 读 10 秒,远超录音的 1 秒
        var peak = 0f
        var silentRun = 0
        var longestSilentRun = 0
        repeat(sampleRate * 10) {
            val v = samples.read(200.0)
            peak = maxOf(peak, kotlin.math.abs(v))
            if (v == 0f) {
                silentRun++
                longestSilentRun = maxOf(longestSilentRun, silentRun)
            } else {
                silentRun = 0
            }
        }
        assertTrue("peak=$peak", peak in 0.4f..0.6f)
        // 锯齿波每 240 个采样过一次零,静音段最多几个采样
        assertTrue("longest silent run=$longestSilentRun", longestSilentRun < 8)
    }

    @Test
    fun `zones are selected by pitch and crossfaded at the boundary`() {
        val low = sawZone(43, 200.0)
        val high = sawZone(55, 400.0)
        val samples = InstrumentSamples(listOf(high, low)) // 故意乱序传入

        samples.select(200.0)
        assertEquals(low, samples.selection().first)
        assertNull(samples.selection().second)

        samples.select(400.0)
        assertEquals(high, samples.selection().first)
        assertNull(samples.selection().second)

        // 低于最低音区:用最低音区
        samples.select(100.0)
        assertEquals(low, samples.selection().first)
        assertNull(samples.selection().second)

        // 两个音区的几何中点(282.8 Hz):各占一半
        samples.select(kotlin.math.sqrt(200.0 * 400.0))
        assertEquals(low, samples.selection().first)
        assertEquals(high, samples.selection().second)
        assertEquals(0.5, samples.selection().third, 1e-9)

        // 交界处两个音区都按目标频率播放,合成后仍是目标音高
        val out = FloatArray(sampleRate) { samples.read(kotlin.math.sqrt(200.0 * 400.0)) }
        assertEquals(kotlin.math.sqrt(200.0 * 400.0), estimateHz(out), 2.0)
    }

    @Test
    fun `voice plays the recording at the requested pitch`() {
        val voice = TimbreVoice(sampleRate)
        voice.timbre = Timbre.VIOLIN
        voice.sampleBank = mapOf(Timbre.VIOLIN to InstrumentSamples(listOf(sawZone(43, 200.0))))
        val warm = ShortArray(sampleRate / 2)
        voice.render(warm, 0, warm.size, 300.0, 1.0, 1.0)
        val out = ShortArray(sampleRate)
        voice.render(out, 0, out.size, 300.0, 1.0, 1.0)
        val floats = FloatArray(out.size) { out[it] / 32768f }
        assertEquals(300.0, estimateHz(floats), 2.0)
        assertTrue(floats.maxOf { kotlin.math.abs(it) } > 0.2f)
    }

    @Test
    fun `voice is silent when the gate is closed and restarts with the attack`() {
        val voice = TimbreVoice(sampleRate)
        voice.timbre = Timbre.ERHU
        voice.sampleBank = mapOf(Timbre.ERHU to InstrumentSamples(listOf(sawZone(43, 200.0))))
        val warm = ShortArray(sampleRate)
        voice.render(warm, 0, warm.size, 300.0, 1.0, 1.0)
        val silent = ShortArray(sampleRate)
        voice.render(silent, 0, silent.size, 300.0, 1.0, 0.0)
        assertTrue(silent.all { it == 0.toShort() })

        // 再次出声:从头播放,前几个采样幅度很小(起音包络)
        val onset = ShortArray(240)
        voice.render(onset, 0, onset.size, 300.0, 1.0, 1.0)
        assertTrue(onset.first() == 0.toShort() || kotlin.math.abs(onset.first().toInt()) < 200)
    }

    @Test
    fun `voice falls back to synthesis when no recording is available`() {
        val voice = TimbreVoice(sampleRate)
        voice.timbre = Timbre.DIZI
        val out = ShortArray(sampleRate)
        voice.render(out, 0, out.size, 440.0, 1.0, 1.0)
        val floats = FloatArray(out.size) { out[it] / 32768f }
        assertTrue(floats.maxOf { kotlin.math.abs(it) } > 0.1f)
        // 合成的笛子基音最强:440 Hz 的能量明显大于二次谐波 880 Hz
        val steady = floats.copyOfRange(sampleRate / 2, sampleRate)
        assertTrue(goertzel(steady, 440.0) > 2.0 * goertzel(steady, 880.0))
    }

    /** 加 Hann 窗的 Goertzel,返回某一频率分量的幅度。 */
    private fun goertzel(samples: FloatArray, hz: Double): Double {
        val n = samples.size
        val w = 2.0 * PI * hz / sampleRate
        val coeff = 2.0 * kotlin.math.cos(w)
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until n) {
            val hann = 0.5 - 0.5 * kotlin.math.cos(2.0 * PI * i / (n - 1))
            val s0 = samples[i] * hann + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        return kotlin.math.sqrt(s1 * s1 + s2 * s2 - coeff * s1 * s2) / n
    }

    @Test
    fun `recording is loud enough and soft-limited instead of clipped`() {
        val voice = TimbreVoice(sampleRate)
        voice.timbre = Timbre.ERHU
        voice.sampleBank = mapOf(Timbre.ERHU to InstrumentSamples(listOf(sawZone(43, 200.0))))
        val warm = ShortArray(sampleRate / 2)
        voice.render(warm, 0, warm.size, 200.0, 1.0, 1.0)
        val out = ShortArray(sampleRate)
        voice.render(out, 0, out.size, 200.0, 1.0, 1.0)
        val floats = FloatArray(out.size) { out[it] / 32768f }
        val peak = floats.maxOf { kotlin.math.abs(it) }
        // 录音幅度 0.5,补偿后超过满幅:软限幅后接近 1,但不会削成平顶(没有连续相同的满幅采样)
        assertTrue("peak=$peak", peak > 0.7f && peak < 1.0f)
        assertTrue(out.count { it == Short.MAX_VALUE || it == Short.MIN_VALUE } < 50)
        assertEquals(200.0, estimateHz(floats), 1.0)
    }

    @Test
    fun `a sine recording stays a sine at any speed`() {
        val hz = 300.0
        val period = sampleRate / hz
        val data = FloatArray(sampleRate) { i -> sin(2.0 * PI * i / period).toFloat() }
        val zone = SampleZone(62, hz, data, 4800, 4800 + (period * 40).toInt())
        val samples = InstrumentSamples(listOf(zone))
        samples.select(600.0)
        val out = FloatArray(sampleRate) { samples.read(600.0) }
        assertEquals(600.0, estimateHz(out), 2.0)
    }
}
