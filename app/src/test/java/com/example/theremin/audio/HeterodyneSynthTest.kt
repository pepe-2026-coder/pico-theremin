package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

class HeterodyneSynthTest {
    private val circuit = ThereminCircuit()
    private val sampleRate = 48_000

    private fun renderSteady(
        pitchDistanceM: Double,
        volumeDistanceM: Double,
        seconds: Double,
        brightness: Double = HeterodyneSynth.DEFAULT_BRIGHTNESS,
        masterGain: Double = 1.0,
        gate: Double = 1.0,
    ): ShortArray {
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.targetPitchDistanceM = pitchDistanceM
        synth.targetVolumeDistanceM = volumeDistanceM
        synth.brightness = brightness
        synth.masterGain = masterGain
        synth.rangeGate = gate
        val out = ShortArray((seconds * sampleRate).toInt())
        synth.render(out)
        return out
    }

    /** 用上升过零点的间隔估计频率。 */
    private fun estimateHz(samples: ShortArray): Double {
        val crossings = mutableListOf<Double>()
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            if (a < 0 && b >= 0) crossings.add((i - 1) + (-a.toDouble() / (b - a).toDouble()))
        }
        if (crossings.size < 2) return 0.0
        return (crossings.size - 1) * sampleRate.toDouble() / (crossings.last() - crossings.first())
    }

    /** 加 Hann 窗的 Goertzel,返回某一频率分量的幅度。 */
    private fun goertzel(samples: ShortArray, hz: Double): Double {
        val n = samples.size
        val w = 2.0 * PI * hz / sampleRate
        val coeff = 2.0 * cos(w)
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until n) {
            val hann = 0.5 - 0.5 * cos(2.0 * PI * i / (n - 1))
            val s0 = samples[i] * hann + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        return sqrt(s1 * s1 + s2 * s2 - coeff * s1 * s2) / n
    }

    @Test
    fun `steady hand distance produces the circuit beat frequency`() {
        for (hz in listOf(220.0, 440.0, 880.0)) {
            val pcm = renderSteady(circuit.distanceForBeatHz(hz), circuit.volumeFarM, 1.0)
            // 跳过开头一小段,避开平滑建立的过渡
            assertEquals(hz, estimateHz(pcm.copyOfRange(4800, pcm.size)), hz * 0.005)
        }
    }

    @Test
    fun `hand out of range is silent`() {
        val pcm = renderSteady(circuit.pitchFarM + 0.5, circuit.volumeFarM, 0.5, gate = 0.0)
        assertTrue(pcm.all { it == 0.toShort() })
    }

    @Test
    fun `lowest note sounds when the hand is at the far end`() {
        val pcm = renderSteady(circuit.pitchFarM, circuit.volumeFarM, 1.0)
        val hz = estimateHz(pcm.copyOfRange(4800, pcm.size))
        assertEquals(circuit.lowBeatHz, hz, circuit.lowBeatHz * 0.005)
    }

    @Test
    fun `coming back from silence starts at the target pitch without a glide`() {
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.masterGain = 1.0
        synth.targetVolumeDistanceM = circuit.volumeFarM
        synth.targetPitchDistanceM = 0.1
        synth.rangeGate = 0.0
        val silent = ShortArray(4800)
        synth.render(silent)
        assertTrue(silent.all { it == 0.toShort() })

        synth.targetPitchDistanceM = circuit.distanceForBeatHz(440.0)
        synth.rangeGate = 1.0
        val onset = ShortArray(2400)
        synth.render(onset)

        // 开头两个上升过零点之间的间隔应该就是 440 Hz 的周期(约 109 个采样),没有从低处滑上来
        val crossings = mutableListOf<Double>()
        for (i in 1 until onset.size) {
            val a = onset[i - 1]
            val b = onset[i]
            if (a < 0 && b >= 0) crossings.add((i - 1) + (-a.toDouble() / (b - a).toDouble()))
            if (crossings.size == 2) break
        }
        assertEquals(2, crossings.size)
        assertEquals(sampleRate / 440.0, crossings[1] - crossings[0], 3.0)
    }

    @Test
    fun `hand resting on the volume loop is silent`() {
        val pcm = renderSteady(circuit.distanceForBeatHz(440.0), circuit.volumeNearM, 0.5)
        assertTrue(pcm.all { it == 0.toShort() })
    }

    @Test
    fun `closed volume gate is silent until the hand is above the loop`() {
        val pitch = circuit.distanceForBeatHz(440.0)
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.masterGain = 1.0
        synth.targetPitchDistanceM = pitch
        synth.targetVolumeDistanceM = circuit.volumeFarM
        // 左手不在音量环上方:门限关到 0,哪怕音高一直在跟手也要静音
        synth.volumeGate = 0.0
        val silent = ShortArray(4800)
        synth.render(silent)
        assertTrue(silent.all { it == 0.toShort() })

        // 手移到环上方:门限打开,几毫秒内出声
        synth.volumeGate = 1.0
        val audible = ShortArray(2400)
        synth.render(audible)
        assertTrue(audible.any { it != 0.toShort() })
    }

    @Test
    fun `mute silences the output`() {
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.targetPitchDistanceM = circuit.distanceForBeatHz(440.0)
        synth.targetVolumeDistanceM = circuit.volumeFarM
        synth.muted = true
        val out = ShortArray(4800)
        synth.render(out)
        assertTrue(out.all { it == 0.toShort() })
    }

    @Test
    fun `peak level follows the volume gain`() {
        val pitch = circuit.distanceForBeatHz(440.0)
        fun peak(volumeDistanceM: Double): Double {
            val pcm = renderSteady(pitch, volumeDistanceM, 0.5)
            return pcm.maxOf { abs(it.toDouble()) } / Short.MAX_VALUE
        }
        assertEquals(1.0, peak(circuit.volumeFarM), 0.01)
        assertEquals(circuit.volumeGain(0.12), peak(0.12), 0.01)
        assertEquals(circuit.volumeGain(0.05), peak(0.05), 0.01)
    }

    @Test
    fun `brightness adds odd harmonics only`() {
        val hz = 440.0
        val pitch = circuit.distanceForBeatHz(hz)
        val bright = renderSteady(pitch, circuit.volumeFarM, 1.0, brightness = 2.5)
        val pure = renderSteady(pitch, circuit.volumeFarM, 1.0, brightness = 0.0)

        val fundamental = goertzel(bright, hz)
        assertTrue(goertzel(bright, 3 * hz) / fundamental > 0.05)
        assertTrue(goertzel(bright, 5 * hz) / fundamental > 0.01)
        assertTrue(goertzel(bright, 2 * hz) / fundamental < 0.005)

        val pureFundamental = goertzel(pure, hz)
        assertTrue(goertzel(pure, 3 * hz) / pureFundamental < 0.005)
    }

    @Test
    fun `glide stays continuous without clicks or clipping`() {
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.masterGain = 1.0
        synth.targetVolumeDistanceM = circuit.volumeFarM
        val n = sampleRate
        val out = ShortArray(n)
        var written = 0
        while (written < n) {
            val chunk = minOf(64, n - written)
            val t = written.toDouble() / n
            synth.targetPitchDistanceM = 0.30 + (0.04 - 0.30) * t
            synth.render(out, written, chunk)
            written += chunk
        }

        var maxStep = 0.0
        for (i in 1 until n) {
            val step = abs((out[i] - out[i - 1]).toDouble())
            if (step > maxStep) maxStep = step
        }
        assertTrue("max step $maxStep", maxStep < 8000)
        assertTrue(out.none { it == Short.MIN_VALUE })

        val early = estimateHz(out.copyOfRange(4800, 14400))
        val late = estimateHz(out.copyOfRange(n - 9600, n))
        assertTrue("early=$early late=$late", late > early * 1.5)
    }

    /**
     * 看门狗:每帧逻辑已经停了(Stage 关闭 / 窗口不可见),音频线程不能继续用最后一次的 gate
     * 一直发声。手部位置超过 0.5 秒没更新时,输出必须静音。
     */
    @Test
    fun staleHandsAreSilent() {
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.targetPitchDistanceM = 0.20
        synth.targetVolumeDistanceM = 0.10
        synth.rangeGate = 1.0
        synth.volumeGate = 1.0
        synth.lastHandsUpdateNanos = System.nanoTime() - 2_000_000_000L

        val out = ShortArray(sampleRate / 4)
        synth.render(out)

        assertTrue("手部位置超时未更新时应静音", out.all { it == 0.toShort() })
    }

    /** 反过来:场景还在驱动(时间戳新鲜)时不能误静音。 */
    @Test
    fun freshHandsStillSound() {
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.targetPitchDistanceM = 0.20
        synth.targetVolumeDistanceM = 0.10
        synth.rangeGate = 1.0
        synth.volumeGate = 1.0
        synth.lastHandsUpdateNanos = System.nanoTime()

        val out = ShortArray(sampleRate / 4)
        synth.render(out)

        assertTrue("刚刚更新过手部位置时应该有声音", out.any { it != 0.toShort() })
    }
}
