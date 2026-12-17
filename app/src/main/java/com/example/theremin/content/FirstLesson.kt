package com.example.theremin.content

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.theremin.audio.Song

/** 一次引导只用同一首短句，不改用户正在练的曲子或琴的设置。 */
internal class FirstLesson private constructor(val phrase: Song, val step: Step) {
    enum class Step(val title: String, val instruction: String, val singleHand: Boolean) {
        SOUND("让琴发声", "把右手伸到琴身上方，左右移动听音高变化。放低手就能收音。", true),
        MELODY("弹出第一句", "跟着彩色圆环左右移动右手，找准后停一下。相同的音保持不动。", true),
        RHYTHM("跟上节拍", "看跑道前沿，右手移到音符所在列，保持到尾迹收完。", true),
        HANDS("加入左手", "右手继续找音。左手放在音量环正上方，抬起发声，压低收音。", false),
        LIVE("真实演奏", "用双手自由演奏。右手越靠近竖天线，音越高。左手控制强弱。", false),
    }

    val rhythm get() = step == Step.RHYTHM
    val singleHand get() = step.singleHand
    val simplified get() = step != Step.LIVE
    val practice = if (step == Step.MELODY || step == Step.HANDS)
        Practice.prepare(phrase, LOW, HIGH) else null
    private var held = 0f
    var sounded by mutableStateOf(false)
        private set

    fun observe(dt: Float, audible: Boolean) {
        if (sounded || step != Step.SOUND && step != Step.LIVE) return
        held = if (audible && dt in 0f..0.12f) held + dt else 0f
        if (held >= .35f) sounded = true
    }

    fun go(index: Int) = FirstLesson(phrase, Step.entries[index.coerceIn(0, Step.entries.lastIndex)])

    companion object {
        // 给 C4 到 A4 留出伸手余量。真实演奏阶段恢复个人音域。
        const val LOW = 57
        const val HIGH = 72
        fun start(song: Song) = FirstLesson(
            Song(song.id, song.title, song.composer, song.license, song.bpm, song.beatsPerBar, song.notes.take(7)),
            Step.SOUND,
        )
    }
}
