package com.example.theremin.game

import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.ThereminCircuit
import java.util.Random

/**
 * 调试 / 测试用的"自动演奏":按曲子目标音高给出一帧的玩家音高。
 *
 * 用途:
 *  - 单元测试里模拟理想演奏(小星星应该 42 个音全完美);
 *  - 模拟器上没有手部追踪时,调试开关打开就能看到整局跑通(判定、连击、结算)。
 *
 * 纯 Kotlin,不依赖 Android。
 */
object GameAutoPlayer {
    /**
     * 理想演奏:这一帧玩家应该停的音高(浮点 MIDI)。
     * 倒计时里停在第一个音上;曲子开始后跟着当前正在响的音。
     */
    fun pitchMidi(session: GameSession, now: Float): Float? {
        val songTime = session.songTimeAt(now)
        if (songTime < 0f) return session.targetMidiOf(0).toFloat()
        return session.soundingTargetMidi(songTime)?.toFloat()
            ?: session.targetMidiOf(session.song.notes.size - 1).toFloat()
    }

    /**
     * 带手抖的理想演奏:[jitterCents] 是均匀噪声的半幅(音分)。
     * 用同一个 [random] 可以复现同一段抖动。
     */
    fun pitchMidi(session: GameSession, now: Float, random: Random, jitterCents: Float): Float? {
        val perfect = pitchMidi(session, now) ?: return null
        if (jitterCents <= 0f) return perfect
        return perfect + (random.nextFloat() - 0.5f) * (jitterCents * 2f / 100f)
    }
}

/**
 * 游戏里"目标音高 → 手应该在哪"的换算。
 *
 * 场景里的目标环、手→目标连线都靠它定位;和音高标尺用同一份电路反解,所以
 * 目标环会正好落在标尺上该音的那一格上。
 */
object GameTargets {
    /** 目标音高对应的手到音高天线的距离(米)。 */
    fun handDistanceM(circuit: ThereminCircuit, midi: Int): Float =
        circuit.distanceForBeatHz(NoteNames.hzFromMidi(midi)).toFloat()
}
