package com.example.theremin.audio

/**
 * 可调音域的约束。音高用 MIDI 音符号表示(60 = C4,69 = A4)。
 * 最低音和最高音之间至少隔一个八度。
 */
object PitchRange {
    /** 最低音可调范围:A1 – C5。 */
    const val MIN_LOW_MIDI = 33
    const val MAX_LOW_MIDI = 72

    /** 最高音可调范围:C4 – C7。 */
    const val MIN_HIGH_MIDI = 60
    const val MAX_HIGH_MIDI = 96

    const val MIN_SPAN_SEMITONES = 12

    /** 调整最低音:返回调整后的 (最低音, 最高音);最高音不够高时自动抬高。 */
    fun clampLow(low: Int, high: Int): Pair<Int, Int> {
        val l = low.coerceIn(MIN_LOW_MIDI, MAX_LOW_MIDI)
        val h = high.coerceAtLeast(l + MIN_SPAN_SEMITONES).coerceAtMost(MAX_HIGH_MIDI)
        return l to h
    }

    /** 调整最高音:返回调整后的 (最低音, 最高音);最低音不够低时自动压低。 */
    fun clampHigh(low: Int, high: Int): Pair<Int, Int> {
        val h = high.coerceIn(MIN_HIGH_MIDI, MAX_HIGH_MIDI)
        val l = low.coerceAtMost(h - MIN_SPAN_SEMITONES).coerceAtLeast(MIN_LOW_MIDI)
        return l to h
    }
}
