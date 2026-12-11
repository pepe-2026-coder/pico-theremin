package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 演示的端到端检查:按 [SongPerformance] 给出的距离逐帧驱动合成器,
 * 确认每首曲子渲染出来每个音都有音头、音高仍然准。
 */
class SongPerformanceTest {
    private val circuit = ThereminCircuit()
    private val sampleRate = 48_000

    /** 像 ThereminSystem 那样,每帧更新两只手的距离,渲染 [seconds] 秒。 */
    private fun renderDemo(song: Song, seconds: Double = song.totalSeconds + 0.5): ShortArray {
        val demo = SongPerformance(circuit)
        demo.update(song, 36, 84)
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.masterGain = 1.0
        val frameSamples = sampleRate / FRAMES_PER_SECOND
        val out = ShortArray((seconds * sampleRate).toInt())
        var written = 0
        while (written < out.size) {
            val time = written.toFloat() / sampleRate
            val pitch = demo.pitchDistanceAt(time)
            synth.targetPitchDistanceM = pitch.toDouble()
            synth.targetVolumeDistanceM = demo.volumeDistanceAt(time).toDouble()
            synth.rangeGate = if (pitch <= circuit.pitchFarM) 1.0 else 0.0
            val n = minOf(frameSamples, out.size - written)
            synth.render(out, written, n)
            written += n
        }
        return out
    }

    /** [from]..[to] 秒之间的均方根(满幅为 1)。 */
    private fun rms(pcm: ShortArray, from: Double, to: Double): Double {
        val a = (from * sampleRate).toInt().coerceIn(0, pcm.size)
        val b = (to * sampleRate).toInt().coerceIn(a, pcm.size)
        var sum = 0.0
        for (i in a until b) {
            val v = pcm[i] / Short.MAX_VALUE.toDouble()
            sum += v * v
        }
        return sqrt(sum / (b - a))
    }

    /** [from]..[to] 秒之间,每 10 ms 一段里最响一段的均方根。 */
    private fun loudestWindow(pcm: ShortArray, from: Double, to: Double): Double {
        var loudest = 0.0
        var t = maxOf(from, 0.0)
        while (t < to) {
            loudest = maxOf(loudest, rms(pcm, t, t + 0.01))
            t += 0.01
        }
        return loudest
    }

    /** [from]..[to] 秒之间,每 10 ms 一段里最轻一段的均方根。 */
    private fun quietestWindow(pcm: ShortArray, from: Double, to: Double): Double {
        var quietest = Double.POSITIVE_INFINITY
        var t = maxOf(from, 0.0)
        while (t < to) {
            quietest = minOf(quietest, rms(pcm, t, t + 0.01))
            t += 0.01
        }
        return quietest
    }

    /** 用上升过零点的间隔估计 [from]..[to] 秒之间的频率。 */
    private fun estimateHz(pcm: ShortArray, from: Double, to: Double): Double {
        val a = (from * sampleRate).toInt().coerceIn(1, pcm.size)
        val b = (to * sampleRate).toInt().coerceIn(a, pcm.size)
        val crossings = mutableListOf<Double>()
        for (i in a until b) {
            val x = pcm[i - 1]
            val y = pcm[i]
            if (x < 0 && y >= 0) crossings.add((i - 1) + (-x.toDouble() / (y - x).toDouble()))
        }
        if (crossings.size < 2) return 0.0
        return (crossings.size - 1) * sampleRate.toDouble() / (crossings.last() - crossings.first())
    }

    @Test
    fun `every note starts with an audible attack`() {
        for (timbre in Timbre.entries) {
            val song = SongFixtures.forTimbre(timbre)
            val pcm = renderDemo(song)
            for (i in song.notes.indices) {
                val start = song.startSeconds(i).toDouble()
                val duration = song.durationSeconds(i).toDouble()
                val onset = quietestWindow(pcm, start - 0.02, start + 0.02)
                val attack = loudestWindow(pcm, start, start + minOf(0.12, 0.6 * duration))
                // 音头:从收音电平涨上去,至少高出 2 dB
                assertTrue("$timbre note $i onset=$onset attack=$attack", attack > onset * 1.25)
            }
        }
    }

    @Test
    fun `long notes settle below their attack`() {
        for (timbre in Timbre.entries) {
            val song = SongFixtures.forTimbre(timbre)
            val pcm = renderDemo(song)
            for (i in song.notes.indices) {
                val start = song.startSeconds(i).toDouble()
                val duration = song.durationSeconds(i).toDouble()
                if (duration < 0.6) continue
                val attack = loudestWindow(pcm, start, start + 0.12)
                val hold = rms(pcm, start + 0.6 * duration, start + 0.8 * duration)
                assertTrue("$timbre note $i attack=$attack hold=$hold", attack > hold * 1.25)
            }
        }
    }

    @Test
    fun `repeated notes are separated by a volume dip`() {
        for (timbre in Timbre.entries) {
            val song = SongFixtures.forTimbre(timbre)
            val pcm = renderDemo(song)
            for (i in song.notes.indices) {
                val previous = song.notes[(i - 1).mod(song.notes.size)].midi
                if (song.notes[i].midi != previous) continue
                val start = song.startSeconds(i).toDouble()
                val duration = song.durationSeconds(i).toDouble()
                val dip = quietestWindow(pcm, start - 0.02, start + 0.02)
                val hold = rms(pcm, start + 0.5 * duration, start + 0.75 * duration)
                // 重复音的音高没有变化,全靠音量这一下把它和上一个音分开
                assertTrue("$timbre note $i dip=$dip hold=$hold", dip < hold * 0.6)
            }
        }
    }

    @Test
    fun `demo stays in tune while the volume moves`() {
        for (timbre in Timbre.entries) {
            val song = SongFixtures.forTimbre(timbre)
            val pcm = renderDemo(song)
            val shift = song.transposition(36, 84)!!
            for (i in song.notes.indices) {
                val start = song.startSeconds(i).toDouble()
                val duration = song.durationSeconds(i).toDouble()
                // 在音高稳定的保持段里取样(滑音开始之前)
                val expected = NoteNames.hzFromMidi(song.notes[i].midi + shift)
                val hz = estimateHz(pcm, start + 0.3 * duration, start + 0.6 * duration)
                assertEquals("$timbre note $i", expected, hz, expected * 0.005)
            }
        }
    }

    @Test
    fun `demo is silent when the tune does not fit the range`() {
        val song = SongFixtures.twinkle
        val demo = SongPerformance(circuit)
        demo.update(song, 60, 66) // 只有 6 个半音,曲子宽 9 个半音
        assertTrue(demo.noteDistances.isEmpty())
        var t = 0f
        while (t < song.totalSeconds) {
            // 右手停在感应范围之外(引擎据此静音)
            assertTrue(demo.pitchDistanceAt(t) > circuit.pitchFarM + 0.15f)
            t += 0.05f
        }
        // 换回放得下的音域又能出声
        demo.update(song, 60, 72)
        assertEquals(song.notes.size, demo.noteDistances.size)
        assertTrue(demo.pitchDistanceAt(0f) <= circuit.pitchFarM)
    }

    @Test
    fun `performance is transposed into the current range`() {
        val song = SongFixtures.twinkle
        val demo = SongPerformance(circuit)
        demo.update(song, 72, 96) // 音域整体升高:整首上移两个八度
        assertEquals(24, demo.shift)
        assertEquals(song.notes[0].midi + 24, demo.midiAt(0))
        assertEquals(song.notes.size, demo.noteDistances.size)
    }

    @Test
    fun `left hand height reproduces the volume envelope`() {
        val softenings = listOf(0.0, ThereminCircuit.DEFAULT_SOFTENING_M, ThereminCircuit.MAX_SOFTENING_M)
        for (softening in softenings) {
            val c = ThereminCircuit().apply { softeningM = softening }
            for (song in SongFixtures.songs) {
                val demo = SongPerformance(c)
                demo.update(song, 36, 84)
                var t = 0f
                while (t < song.totalSeconds) {
                    val gain = c.volumeGain(demo.volumeDistanceAt(t).toDouble())
                    assertEquals("${song.id} softening=$softening t=$t", SongPhrasing.volumeAt(song, t).toDouble(), gain, 1e-6)
                    t += 0.007f
                }
            }
        }
    }

    @Test
    fun `demo output never clips or clicks`() {
        for (timbre in Timbre.entries) {
            val song = SongFixtures.forTimbre(timbre)
            val pcm = renderDemo(song)
            var maxStep = 0.0
            for (i in 1 until pcm.size) {
                maxStep = maxOf(maxStep, abs((pcm[i] - pcm[i - 1]).toDouble()))
            }
            // 相邻采样的最大跳变:音量变化最快时也不应该出现爆音
            assertTrue("$timbre max step $maxStep", maxStep < 9000)
            assertTrue("$timbre 有削波", pcm.none { it == Short.MIN_VALUE })
        }
    }

    private companion object {
        const val FRAMES_PER_SECOND = 72
    }
}
