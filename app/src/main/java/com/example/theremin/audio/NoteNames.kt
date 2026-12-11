package com.example.theremin.audio

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** 频率、MIDI 音符号和音名之间的换算,用于面板显示和音域标注。 */
object NoteNames {
    private val NAMES = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
    private const val A4_HZ = 440.0

    data class Note(val midi: Int, val name: String, val octave: Int, val cents: Int)

    /** 把频率换算成最接近的音名和音分偏差。 */
    fun nearest(hz: Double): Note {
        val exact = midiFromHz(hz)
        val midi = exact.roundToInt()
        val cents = ((exact - midi) * 100.0).roundToInt()
        val pitchClass = ((midi % 12) + 12) % 12
        return Note(midi, NAMES[pitchClass], midi / 12 - 1, cents)
    }

    /** MIDI 音符号对应的频率(Hz)。 */
    fun hzFromMidi(midi: Int): Double = hzFromMidi(midi.toDouble())

    /** 浮点 MIDI 音符号对应的频率(Hz),用来画连续的音高轨迹。 */
    fun hzFromMidi(midi: Double): Double = A4_HZ * 2.0.pow((midi - 69) / 12.0)

    /** 频率换算成浮点 MIDI 音符号(不是整数,保留音分)。 */
    fun midiFromHz(hz: Double): Double = 69.0 + 12.0 * ln(hz / A4_HZ) / ln(2.0)

    /** MIDI 音符号对应的音名,例如 60 → "C4",61 → "C♯4"。 */
    fun nameOf(midi: Int): String = NAMES[((midi % 12) + 12) % 12] + (midi / 12 - 1)
}
