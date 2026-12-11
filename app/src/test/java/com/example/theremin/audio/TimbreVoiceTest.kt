package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

class TimbreVoiceTest {
    private val sampleRate = 48_000

    private fun voice(timbre: Timbre, brightness: Double = HeterodyneSynth.DEFAULT_BRIGHTNESS): TimbreVoice =
        TimbreVoice(sampleRate).apply {
            this.timbre = timbre
            this.brightness = brightness
        }

    /** 先预热 [warmUp] 秒(让起音和颤音稳定),再返回 [seconds] 秒的输出。 */
    private fun render(
        timbre: Timbre,
        hz: Double,
        seconds: Double,
        gate: Double = 1.0,
        warmUp: Double = 1.0,
        brightness: Double = HeterodyneSynth.DEFAULT_BRIGHTNESS,
    ): ShortArray {
        val v = voice(timbre, brightness)
        val warm = ShortArray((warmUp * sampleRate).toInt())
        v.render(warm, 0, warm.size, hz, 1.0, gate)
        val out = ShortArray((seconds * sampleRate).toInt())
        v.render(out, 0, out.size, hz, 1.0, gate)
        return out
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

    /** [center] 附近 [halfWidth] 范围内的能量(几个频点之和),对颤音造成的频谱展宽不敏感。 */
    private fun band(samples: ShortArray, center: Double, halfWidth: Double): Double {
        var sum = 0.0
        for (k in -4..4) sum += goertzel(samples, center + k * halfWidth / 4.0)
        return sum
    }

    /** 在 [lo]–[hi] 范围内找幅度最大的频率(基音的位置)。 */
    private fun peakHz(samples: ShortArray, lo: Double, hi: Double): Double {
        var best = lo
        var bestMagnitude = -1.0
        var hz = lo
        while (hz <= hi) {
            val m = goertzel(samples, hz)
            if (m > bestMagnitude) {
                bestMagnitude = m
                best = hz
            }
            hz += 1.0
        }
        return best
    }

    private fun rms(samples: ShortArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in from until to) sum += samples[i].toDouble() * samples[i].toDouble()
        return sqrt(sum / (to - from)) / Short.MAX_VALUE
    }

    @Test
    fun `every timbre plays the requested pitch`() {
        for (timbre in Timbre.entries) {
            val pcm = render(timbre, 440.0, 2.0)
            val hz = peakHz(pcm, 310.0, 620.0)
            assertEquals(timbre.name, 440.0, hz, 440.0 * 0.01)
        }
    }

    @Test
    fun `every timbre is audible and never clips`() {
        for (timbre in Timbre.entries) {
            val pcm = render(timbre, 440.0, 1.0)
            assertTrue(timbre.name, rms(pcm, 0, pcm.size) > 0.05)
            assertTrue(timbre.name, pcm.none { it == Short.MIN_VALUE })
        }
    }

    @Test
    fun `each instrument has its own harmonic balance`() {
        val f = 440.0
        val dizi = render(Timbre.DIZI, f, 2.0)
        val erhu = render(Timbre.ERHU, f, 2.0)
        val violin = render(Timbre.VIOLIN, f, 2.0)

        // 笛子:基音远强于二次谐波
        assertTrue(band(dizi, f, 15.0) > 2.5 * band(dizi, 2 * f, 15.0))
        // 二胡:六次谐波(2640 Hz,琴筒共鸣区)相对基音很强
        assertTrue(band(erhu, 6 * f, 45.0) / band(erhu, f, 15.0) > 0.3)
        // 小提琴:基音强于二次谐波
        assertTrue(band(violin, f, 15.0) > 2.0 * band(violin, 2 * f, 15.0))
        // 二胡比小提琴更亮:六次谐波相对基音的比例更高
        val erhuRatio = band(erhu, 6 * f, 45.0) / band(erhu, f, 15.0)
        val violinRatio = band(violin, 6 * f, 45.0) / band(violin, f, 15.0)
        assertTrue("erhu=$erhuRatio violin=$violinRatio", erhuRatio > 2.0 * violinRatio)
    }

    @Test
    fun `bowed and blown timbres have a soft attack`() {
        for (timbre in listOf(Timbre.ERHU, Timbre.VIOLIN, Timbre.DIZI)) {
            val v = voice(timbre)
            val pcm = ShortArray(sampleRate)
            v.render(pcm, 0, pcm.size, 440.0, 1.0, 1.0)
            val early = rms(pcm, 0, 480)
            val steady = rms(pcm, sampleRate / 2, sampleRate)
            assertTrue("$timbre early=$early steady=$steady", early < 0.5 * steady)
        }
    }

    @Test
    fun `gate closed silences every timbre`() {
        for (timbre in Timbre.entries) {
            val v = voice(timbre)
            val warm = ShortArray(sampleRate)
            v.render(warm, 0, warm.size, 440.0, 1.0, 1.0)
            val pcm = ShortArray(sampleRate)
            v.render(pcm, 0, pcm.size, 440.0, 1.0, 0.0)
            assertTrue(timbre.name, rms(pcm, 0, pcm.size) < 1e-4)
        }
    }

    @Test
    fun `theremin keeps only odd harmonics`() {
        val pcm = render(Timbre.THEREMIN, 440.0, 1.0, warmUp = 0.0, brightness = 2.5)
        val fundamental = band(pcm, 440.0, 5.0)
        assertTrue(band(pcm, 3 * 440.0, 5.0) / fundamental > 0.05)
        assertTrue(band(pcm, 2 * 440.0, 5.0) / fundamental < 0.01)
    }

    @Test
    fun `brightness tilts the spectrum of the bowed timbres`() {
        val f = 440.0
        val dark = render(Timbre.VIOLIN, f, 1.0, brightness = 0.3)
        val bright = render(Timbre.VIOLIN, f, 1.0, brightness = 3.0)
        val darkRatio = band(dark, 5 * f, 30.0) / band(dark, f, 15.0)
        val brightRatio = band(bright, 5 * f, 30.0) / band(bright, f, 15.0)
        assertTrue("dark=$darkRatio bright=$brightRatio", brightRatio > 2.0 * darkRatio)
    }

    @Test
    fun `high notes stay in tune without aliasing`() {
        // C7 (2093 Hz):谐波个数自动收窄,基音位置仍然准确
        val pcm = render(Timbre.ERHU, 2093.0, 2.0)
        assertEquals(2093.0, peakHz(pcm, 1500.0, 2900.0), 2093.0 * 0.01)
    }

    @Test
    fun `low notes stay in tune`() {
        val pcm = render(Timbre.DIZI, 110.0, 2.0)
        assertEquals(110.0, peakHz(pcm, 80.0, 150.0), 110.0 * 0.01)
    }
}
