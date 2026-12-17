package com.example.theremin.content

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.theremin.audio.Song

enum class PlayView(val title: String, val subtitle: String) {
    LESSON("跟弹", "逐音引导"),
    CLEAR("独奏", "收起大屏"),
    SCOPE("示波器", "音高轨迹"),
}

/** 不催拍的逐音练习。唱准并保持才前进，同音连奏必须先用左手收音。 */
class Practice private constructor(val song: Song, val shift: Int, val length: Int) {
    var index by mutableStateOf(0)
        private set
    var liftAgain by mutableStateOf(false)
        private set
    private var held = 0f
    private var released = 0f
    val target: Int? get() = if (index < length) midi(index) else null
    fun midi(i: Int) = song.notes[i].midi + shift

    fun update(delta: Float, midi: Int?, gain: Float, tracked: Boolean, assisted: Boolean = false) {
        val note = target ?: return
        if (!tracked || !gain.isFinite() || delta !in 0f..0.12f) {
            held = 0f
            released = 0f
            return
        }
        if (liftAgain) {
            released = if (assisted || gain < .10f) released + delta else 0f
            if (released >= (if (assisted) .10f else .07f)) {
                liftAgain = false
                released = 0f
            }
            return
        }
        held = if (midi == note && gain >= .17f) held + delta else 0f
        if (held >= (if (assisted) .32f else .22f)) {
            index++
            liftAgain = target == note
            held = 0f
        }
    }

    fun fullSong() = Practice(song, shift, song.notes.size)

    companion object {
        fun prepare(song: Song, low: Int, high: Int): Practice? {
            val shift = song.transposition(low, high) ?: return null
            return Practice(song, shift, minOf(7, song.notes.size))
        }
    }
}
