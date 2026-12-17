package com.example.theremin.engine

import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.ThereminCircuit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 音高吸附:把连续的音高量化到最近的十二平均律半音(标准音高)。
 *
 * 特雷门琴的音高是连续的,手停在音高标尺两格之间时,听起来总是"偏一点"。
 * 打开吸附之后,发声的音高会被吸到最近的标准音上,像一把没有品格限制的琴突然有了品格;
 * 测距、手部控制点、音域和音量手势都不变,只是发声的频率变成离散的半音。
 *
 * 量化带一点**滞回**([hysteresisSemitones]):手停在两个半音的正中间时,
 * 手部追踪的一两音分抖动会让量化结果来回跳,听起来像"打嗝"。
 * 所以吸上某一个音之后,要越过中点再多走 [hysteresisSemitones] 个半音才换音;
 * 换音之后滞回也跟着换到新音的边界上,不会卡住。
 *
 * 纯 Kotlin,只依赖 [NoteNames],可以直接在 JVM 上做单元测试。
 */
class PitchSnap(
    /** 越过中点多少半音才换音(1 半音 = 100 音分,默认 0.06 = 6 音分)。 */
    var hysteresisSemitones: Double = DEFAULT_HYSTERESIS_SEMITONES,
) {
    /** 当前吸附到的 MIDI 音符号;null 表示还没有吸附过(下一帧直接取最近半音)。 */
    var latchedMidi: Int? = null
        private set

    /** 忘记当前的吸附音:换音域、关掉再打开吸附、切到游戏简单演奏时调用。 */
    fun reset() {
        latchedMidi = null
    }

    /**
     * 返回 [hz] 吸附后的标准音频率;频率无效(不是有限正数)时返回 null 并且不动锁存。
     */
    fun snappedHz(hz: Double): Double? {
        val midi = snappedMidi(hz) ?: return null
        return NoteNames.hzFromMidi(midi)
    }

    /**
     * 返回 [hz] 吸附到的 MIDI 音符号;频率无效时返回 null。
     *
     * 已经在吸附某个音时,只有偏离超过"半个半音 + 滞回"才换音;
     * 刚换过来的那个音成为新的锁存,下一次换音又以它为中心。
     */
    fun snappedMidi(hz: Double): Int? {
        if (!hz.isFinite() || hz <= 0.0) return null
        val exact = NoteNames.midiFromHz(hz)
        if (!exact.isFinite()) return null
        val current = latchedMidi
        if (current != null && abs(exact - current) <= 0.5 + hysteresisSemitones) return current
        val next = exact.roundToInt()
        latchedMidi = next
        return next
    }

    companion object {
        /** 默认滞回 6 音分:吃掉手部追踪在中点附近的抖动,又不会让人觉得"换音迟滞"。 */
        const val DEFAULT_HYSTERESIS_SEMITONES = 0.06
    }
}

/**
 * 吸附后的**发声距离**(米):把 [distanceM] 对应的差频吸到最近的标准音,再反解回距离。
 *
 * 发声距离才是合成器真正用的那个值;测距线、手部标记和面板上的"厘米"读数仍然是手到天线的真实距离。
 * [lowMidi] / [highMidi] 是当前音域,音域外的标准音会被钳回两端,免得吸附把声音顶到音域外面。
 * 距离无效(手不在场)时返回 null,调用方保持原来的连续音高。
 */
fun snappedSoundingDistance(
    quantizer: PitchSnap,
    circuit: ThereminCircuit,
    distanceM: Float,
    lowMidi: Int,
    highMidi: Int,
    guideTarget: Int? = null,
): Double? {
    if (!distanceM.isFinite()) return null
    val rawHz = circuit.beatHz(distanceM.toDouble())
    val nearest = quantizer.snappedMidi(rawHz) ?: return null
    // 仅入门短句放宽目标环。相隔全音的两个目标之间仍须移动右手。
    val midi = if (guideTarget != null && abs(NoteNames.midiFromHz(rawHz) - guideTarget) <= .85)
        guideTarget else nearest
    // 音域用 MIDI 音符号比较;音域两端本身也是标准音(面板上就是从半音网格里选的)
    val clamped = midi.coerceIn(lowMidi, highMidi)
    return circuit.distanceForBeatHz(NoteNames.hzFromMidi(clamped))
}

/** 当前音域对应的 MIDI 音符号范围(由电路的两个差频端点推出来)。 */
fun ThereminCircuit.midiRange(): IntRange {
    val low = NoteNames.midiFromHz(lowBeatHz).roundToInt()
    val high = NoteNames.midiFromHz(topBeatHz).roundToInt()
    return low..high
}
