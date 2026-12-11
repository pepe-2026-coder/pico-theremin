package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DemoMelodyTest {
    private val theremin = Timbre.THEREMIN

    /** 第 [index] 个音"保持段"的中点时刻(滑音开始之前)。 */
    private fun holdTime(timbre: Timbre, index: Int): Float {
        val duration = DemoMelody.beats(timbre)[index] * DemoMelody.beatSeconds(timbre)
        val glide = minOf(DemoMelody.GLIDE_SECONDS, duration * 0.5f)
        return DemoMelody.startSeconds(timbre, index) + (duration - glide) / 2f
    }

    @Test
    fun `each timbre has its own tune`() {
        val tunes = Timbre.entries.map { DemoMelody.notes(it).toList() }
        assertEquals(4, tunes.distinct().size)
        for (timbre in Timbre.entries) {
            assertTrue(DemoMelody.notes(timbre).isNotEmpty())
            assertEquals(DemoMelody.notes(timbre).size, DemoMelody.beats(timbre).size)
            assertTrue(DemoMelody.beats(timbre).all { it > 0f })
        }
    }

    @Test
    fun `melody is twinkle twinkle in c major`() {
        val notes = DemoMelody.notes(theremin)
        assertEquals(42, notes.size)
        assertEquals(60, notes.first())
        assertEquals(60, notes.last())
        assertEquals(9, notes.max() - notes.min())
        // 6 句,每句 6 个一拍 + 1 个两拍
        assertEquals(48f, DemoMelody.beats(theremin).sum(), 1e-3f)
    }

    @Test
    fun `each note is held at its own distance`() {
        for (timbre in Timbre.entries) {
            val notes = DemoMelody.notes(timbre)
            val distances = FloatArray(notes.size) { notes[it].toFloat() }
            for (i in notes.indices) {
                assertEquals("$timbre note $i", notes[i].toFloat(), DemoMelody.distanceAt(timbre, holdTime(timbre, i), distances), 1e-3f)
            }
        }
    }

    @Test
    fun `hand glides smoothly between notes without jumps`() {
        for (timbre in Timbre.entries) {
            // 距离直接取音符号(半音),逐毫秒检查没有跳变
            val notes = DemoMelody.notes(timbre)
            val distances = FloatArray(notes.size) { notes[it].toFloat() }
            var previous = DemoMelody.distanceAt(timbre, 0f, distances)
            var maxStep = 0f
            val steps = (DemoMelody.totalSeconds(timbre) * 1000f).toInt()
            for (step in 1..steps) {
                val current = DemoMelody.distanceAt(timbre, step / 1000f, distances)
                maxStep = maxOf(maxStep, abs(current - previous))
                previous = current
            }
            // 最快的是《二泉映月》里九度大跳的十六分音符(9 个半音分摊在 112 ms 的滑音里);
            // 真正的手跳会是 1 毫秒里跳几个半音
            assertTrue("$timbre maxStep=$maxStep", maxStep < 0.25f)
            // 首尾相接:循环处没有跳变
            assertEquals(
                "$timbre",
                distances[0],
                DemoMelody.distanceAt(timbre, DemoMelody.totalSeconds(timbre) - 1e-3f, distances),
                0.05f,
            )
        }
    }

    @Test
    fun `melody loops`() {
        for (timbre in Timbre.entries) {
            val notes = DemoMelody.notes(timbre)
            val distances = FloatArray(notes.size) { notes[it].toFloat() }
            val t = holdTime(timbre, notes.size / 2)
            assertEquals(
                "$timbre",
                DemoMelody.distanceAt(timbre, t, distances),
                DemoMelody.distanceAt(timbre, t + DemoMelody.totalSeconds(timbre), distances),
                1e-3f,
            )
        }
    }

    @Test
    fun `transposition keeps the tune inside the range`() {
        // 默认音域 C3–C6:原调(C4–A4)即可
        assertEquals(0, DemoMelody.transposition(theremin, 48, 84))
        // 音域整体升高(C5–C7):C 大调有两个八度可放,取更居中的(上移两个八度)
        assertEquals(24, DemoMelody.transposition(theremin, 72, 96))
        // 音域整体降低(A1–A3):下移两个八度
        assertEquals(-24, DemoMelody.transposition(theremin, 33, 57))
        // 只有一个八度宽:也放得下(曲子宽 9 个半音)
        assertEquals(0, DemoMelody.transposition(theremin, 60, 72))
        // 比曲子还窄:放不下
        assertNull(DemoMelody.transposition(theremin, 60, 66))
    }

    @Test
    fun `falls back to another key when c major cannot fit`() {
        // C♯3–C♯4:C 大调怎么按八度挪都放不下,应该换一个调
        val shift = DemoMelody.transposition(theremin, 49, 61)
        assertNotNull(shift)
        assertTrue("shift=$shift", shift!! % 12 != 0)
        val notes = DemoMelody.notes(theremin).map { it + shift }
        assertTrue(notes.min() >= 49)
        assertTrue(notes.max() <= 61)
    }

    @Test
    fun `transposed tune stays within range`() {
        for (timbre in Timbre.entries) {
            val notes = DemoMelody.notes(timbre)
            val width = notes.max() - notes.min()
            for (low in PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI) {
                for (high in PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI) {
                    if (high - low < PitchRange.MIN_SPAN_SEMITONES) continue
                    val shift = DemoMelody.transposition(timbre, low, high)
                    if (high - low < width) {
                        assertNull("$timbre low=$low high=$high", shift)
                        continue
                    }
                    assertNotNull("$timbre low=$low high=$high", shift)
                    val transposed = notes.map { it + shift!! }
                    assertTrue(transposed.min() >= low)
                    assertTrue(transposed.max() <= high)
                }
            }
        }
    }

    @Test
    fun `every note starts with an attack and settles to a quieter sustain`() {
        for (timbre in Timbre.entries) {
            val notes = DemoMelody.notes(timbre)
            val beats = DemoMelody.beats(timbre)
            for (i in notes.indices) {
                val start = DemoMelody.startSeconds(timbre, i)
                val duration = beats[i] * DemoMelody.beatSeconds(timbre)
                val attack = minOf(DemoMelody.ATTACK_SECONDS, duration * 0.3f)
                val onset = DemoMelody.volumeAt(timbre, start)
                val peak = DemoMelody.volumeAt(timbre, start + attack)
                // 音头:从收音电平快速涨到本音的峰值
                assertEquals("$timbre note $i", DemoMelody.onsetLevel(timbre, i), onset, 1e-3f)
                assertEquals("$timbre note $i", DemoMelody.peakLevel(timbre, i), peak, 1e-3f)
                assertTrue("$timbre note $i onset=$onset peak=$peak", peak - onset > 0.4f)
                // 够长的音:随后回落到保持音量,音头明显比保持段响
                if (duration >= 0.6f) {
                    val hold = DemoMelody.volumeAt(timbre, start + attack + 0.25f)
                    assertTrue("$timbre note $i peak=$peak hold=$hold", hold < peak * 0.7f)
                }
            }
        }
    }

    @Test
    fun `repeated notes are re-articulated more deeply than slurred notes`() {
        for (timbre in Timbre.entries) {
            val notes = DemoMelody.notes(timbre)
            for (i in notes.indices) {
                val previous = notes[(i - 1).mod(notes.size)]
                val expected = if (notes[i] == previous) DemoMelody.REPEATED_DIP else DemoMelody.SLUR_DIP
                assertEquals("$timbre note $i", expected, DemoMelody.onsetLevel(timbre, i), 1e-6f)
            }
        }
        // 《一闪一闪亮晶晶》首尾都是 C,循环处也是重复音
        assertEquals(DemoMelody.REPEATED_DIP, DemoMelody.onsetLevel(theremin, 0), 1e-6f)
    }

    @Test
    fun `long notes fade`() {
        for (timbre in Timbre.entries) {
            val beats = DemoMelody.beats(timbre)
            for (i in beats.indices) {
                if (beats[i] < 2f) continue
                val start = DemoMelody.startSeconds(timbre, i)
                val duration = beats[i] * DemoMelody.beatSeconds(timbre)
                val end = DemoMelody.volumeAt(timbre, start + duration - DemoMelody.RELEASE_SECONDS)
                assertEquals(
                    "$timbre note $i",
                    DemoMelody.peakLevel(timbre, i) * DemoMelody.SUSTAIN_RATIO * DemoMelody.LONG_NOTE_END_RATIO,
                    end,
                    0.02f,
                )
                assertTrue("$timbre note $i", DemoMelody.volumeAt(timbre, start + 0.5f * duration) > end * 1.1f)
            }
        }
    }

    @Test
    fun `short notes do not fade`() {
        // 短音的保持音量只比 SUSTAIN_RATIO 高出音头回落剩下的一点尾巴
        val peak = DemoMelody.peakLevel(theremin, 0)
        val end = DemoMelody.volumeAt(theremin, DemoMelody.beatSeconds(theremin) - DemoMelody.RELEASE_SECONDS)
        assertEquals(peak * DemoMelody.SUSTAIN_RATIO, end, 0.05f * peak)
    }

    @Test
    fun `higher notes are louder`() {
        for (timbre in Timbre.entries) {
            val notes = DemoMelody.notes(timbre)
            assertEquals("$timbre", DemoMelody.PEAK_MIN, DemoMelody.peakLevel(timbre, notes.indexOf(notes.min())), 1e-6f)
            assertEquals(
                "$timbre",
                DemoMelody.PEAK_MIN + DemoMelody.CONTOUR_RANGE,
                DemoMelody.peakLevel(timbre, notes.indexOf(notes.max())),
                1e-6f,
            )
        }
        // 《一闪一闪亮晶晶》的走向:C < G < A
        assertTrue(DemoMelody.peakLevel(theremin, 4) > DemoMelody.peakLevel(theremin, 2))
        assertTrue(DemoMelody.peakLevel(theremin, 2) > DemoMelody.peakLevel(theremin, 0))
    }

    @Test
    fun `volume envelope is continuous and loops`() {
        for (timbre in Timbre.entries) {
            var previous = DemoMelody.volumeAt(timbre, 0f)
            var maxStep = 0f
            var lowest = previous
            var loudest = previous
            val steps = (DemoMelody.totalSeconds(timbre) * 1000f).toInt()
            for (step in 1..steps) {
                val current = DemoMelody.volumeAt(timbre, step / 1000f)
                maxStep = maxOf(maxStep, abs(current - previous))
                lowest = minOf(lowest, current)
                loudest = maxOf(loudest, current)
                previous = current
            }
            // 最陡的是重复音的音头(0.08 → 最高 1.0),分摊在 45 ms 里,每毫秒变化不超过 0.035
            assertTrue("$timbre maxStep=$maxStep", maxStep < 0.035f)
            assertTrue("$timbre lowest=$lowest loudest=$loudest", lowest >= 0f && loudest <= 1f)
            // 最低点是重复音的收音电平,或者长音渐弱后的保持音量
            val softestOnset = DemoMelody.notes(timbre).indices.minOf { DemoMelody.onsetLevel(timbre, it) }
            assertTrue("$timbre lowest=$lowest softestOnset=$softestOnset", lowest <= softestOnset + 1e-3f)
            // 首尾相接:循环处没有跳变
            assertEquals("$timbre", DemoMelody.volumeAt(timbre, 0f), DemoMelody.volumeAt(timbre, DemoMelody.totalSeconds(timbre)), 1e-3f)
            assertEquals("$timbre", DemoMelody.volumeAt(timbre, 1.3f), DemoMelody.volumeAt(timbre, 1.3f + DemoMelody.totalSeconds(timbre)), 1e-3f)
        }
    }
}
