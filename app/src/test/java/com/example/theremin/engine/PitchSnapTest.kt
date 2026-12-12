package com.example.theremin.engine

import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.ThereminCircuit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * 音高吸附(半音量化 + 滞回)的单元测试。
 *
 * 音高用 MIDI 音符号的浮点值表达,方便直接构造"偏了多少音分"的频率。
 */
class PitchSnapTest {
    /** 浮点 MIDI 音符号 → 频率(Hz),和引擎里唯一那套换算保持一致。 */
    private fun hz(midi: Double): Double = NoteNames.hzFromMidi(midi)

    @Test
    fun `a slightly flat note snaps up to the standard pitch`() {
        val snap = PitchSnap()
        // C4(60)偏低 20 音分 → 应该吸回 C4
        val snapped = snap.snappedHz(hz(59.8))!!
        assertEquals(NoteNames.hzFromMidi(60), snapped, 1e-9)
        assertEquals(60, snap.latchedMidi)
    }

    @Test
    fun `a slightly sharp note snaps down to the standard pitch`() {
        val snap = PitchSnap()
        // A4(69)偏高 35 音分 → 吸回 A4(440 Hz)
        val snapped = snap.snappedHz(hz(69.35))!!
        assertEquals(440.0, snapped, 1e-6)
        assertEquals(69, snap.latchedMidi)
    }

    @Test
    fun `a note far from any standard pitch still lands on the nearest semitone`() {
        val snap = PitchSnap()
        // 61.4 离 61 更近 → 吸到 61
        assertEquals(61, snap.snappedMidi(hz(61.4)))
        // 再往高走到 61.7:离 62 更近 → 换到 62
        assertEquals(62, snap.snappedMidi(hz(61.7)))
    }

    @Test
    fun `hysteresis keeps the current note when jittering around the midpoint`() {
        val snap = PitchSnap()
        // 先吸在 60 上;然后手停在两个半音的中点附近来回抖
        assertEquals(60, snap.snappedMidi(hz(60.10)))
        assertEquals(60, snap.snappedMidi(hz(60.50)))
        assertEquals(60, snap.snappedMidi(hz(60.54)))
        assertEquals(60, snap.snappedMidi(hz(60.46)))
        // 越过中点 + 滞回才换音
        assertEquals(61, snap.snappedMidi(hz(60.57)))
        // 换过去之后就在 61 上,抖回中点以内也不会弹回去
        assertEquals(61, snap.snappedMidi(hz(60.55)))
        assertEquals(61, snap.snappedMidi(hz(60.45)))
        // 反向越过 61 的边界才回到 60
        assertEquals(60, snap.snappedMidi(hz(60.43)))
    }

    @Test
    fun `hysteresis is symmetric for downward movement`() {
        val snap = PitchSnap()
        assertEquals(61, snap.snappedMidi(hz(61.0)))
        // 往低处走:过了"中点 − 滞回"才换到 60
        assertEquals(61, snap.snappedMidi(hz(60.56)))
        assertEquals(60, snap.snappedMidi(hz(60.43)))
    }

    @Test
    fun `invalid input returns null and keeps the latch`() {
        val snap = PitchSnap()
        assertEquals(60, snap.snappedMidi(hz(60.0)))
        assertNull(snap.snappedHz(Double.NaN))
        assertNull(snap.snappedHz(Double.POSITIVE_INFINITY))
        assertNull(snap.snappedHz(0.0))
        assertNull(snap.snappedHz(-12.0))
        // 无效输入不动锁存:手短暂丢失后回来,还是同一个音
        assertEquals(60, snap.latchedMidi)
        assertEquals(60, snap.snappedMidi(hz(60.2)))
    }

    @Test
    fun `reset forgets the latched note`() {
        val snap = PitchSnap()
        assertEquals(60, snap.snappedMidi(hz(60.0)))
        snap.reset()
        assertNull(snap.latchedMidi)
        // reset 之后直接按最近半音取,不受旧滞回影响
        assertEquals(61, snap.snappedMidi(hz(60.6)))
    }

    @Test
    fun `zero hysteresis quantizes at the exact midpoint`() {
        val snap = PitchSnap(hysteresisSemitones = 0.0)
        assertEquals(60, snap.snappedMidi(hz(60.49)))
        assertEquals(61, snap.snappedMidi(hz(60.51)))
    }

    @Test
    fun `snapped sounding distance maps back to a standard pitch`() {
        val circuit = ThereminCircuit()
        val snap = PitchSnap()
        // 手的位置对应"偏高 20 音分的 A4":发声距离必须反解回 A4 标准音
        val detuned = 440.0 * 2.0.pow(20.0 / 1200.0)
        val distance = circuit.distanceForBeatHz(detuned).toFloat()
        val range = circuit.midiRange()
        val out = snappedSoundingDistance(snap, circuit, distance, range.first, range.last)!!
        val midi = NoteNames.midiFromHz(circuit.beatHz(out))
        assertEquals(midi.roundToLong().toDouble(), midi, 1e-6)
        assertEquals(69, midi.roundToLong().toInt())
    }

    @Test
    fun `snapped distance clamps to the current range`() {
        val circuit = ThereminCircuit()
        val snap = PitchSnap()
        // 手放到最远端(本来是最低音 C2),但当前音域是 C4–C6:吸附后的音必须收进音域
        val far = circuit.pitchFarM.toFloat()
        val out = snappedSoundingDistance(snap, circuit, far, 60, 84)!!
        val midi = NoteNames.midiFromHz(circuit.beatHz(out)).roundToLong().toInt()
        assertEquals(60, midi)
    }

    @Test
    fun `no hand means no snapped distance`() {
        val circuit = ThereminCircuit()
        assertNull(snappedSoundingDistance(PitchSnap(), circuit, Float.POSITIVE_INFINITY, 36, 84))
    }

    @Test
    fun `default circuit range is C2 to C6`() {
        assertEquals(36..84, ThereminCircuit().midiRange())
    }

    @Test
    fun `snapped frequency is always an equal tempered standard pitch`() {
        val snap = PitchSnap()
        // 从偏低 30 音分扫到偏高 30 音分:每次输出都必须正好落在半音网格上
        var previousMidi: Int? = null
        for (step in -30..30) {
            val inputMidi = 60.0 + step / 100.0
            val snappedHz = snap.snappedHz(hz(inputMidi))!!
            val back = NoteNames.midiFromHz(snappedHz)
            assertEquals("input midi $inputMidi", back.roundToLong().toDouble(), back, 1e-9)
            // 半音之间是单调的:不会忽然跳两个半音以上
            val midi = back.roundToLong().toInt()
            previousMidi?.let { previous -> assertEquals(true, kotlin.math.abs(midi - previous) <= 1) }
            previousMidi = midi
        }
    }
}
