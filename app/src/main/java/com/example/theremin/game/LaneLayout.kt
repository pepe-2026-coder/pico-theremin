package com.example.theremin.game

/**
 * 音高带(谱面)的横轴换算。
 *
 * 大屏音高带类似全民 K 歌:横轴 = 音高,纵深 = 时间。**高音画在左边**(靠近音高天线那一侧),
 * **低音画在右边** —— 演奏时手往右移音会变低,和带子的方向一致。
 *
 * 带子至少铺 [MIN_SPAN_SEMITONES] 个半音(一个八度),免得一首只有一个音的曲子把整条带子撑满;
 * 曲子跨得比这宽时按曲子铺满。多出来的半音平均分到两端:
 * 音域正中间的音永远画在带子正中间。
 */
class LaneLayout(lowMidi: Int, highMidi: Int) {
    /** 带子左端(高音)的音高。 */
    val topMidi: Int

    /** 带子右端(低音)的音高。 */
    val bottomMidi: Int

    init {
        val span = (highMidi - lowMidi).coerceAtLeast(MIN_SPAN_SEMITONES)
        val extra = span - (highMidi - lowMidi)
        bottomMidi = lowMidi - extra / 2
        topMidi = bottomMidi + span
    }

    /** 带子跨多少个半音。 */
    val spanSemitones: Int
        get() = topMidi - bottomMidi

    /** 音高在带子上的横向位置:0 = 最左(最高音),1 = 最右(最低音)。超出音域的音被夹到两端。 */
    fun positionOf(midi: Int): Float = positionOfFloat(midi.toFloat())

    /** 浮点音高的横向位置:用来画"手现在在哪"的光标,不必四舍五入到半音。 */
    fun positionOfFloat(midi: Float): Float {
        val span = spanSemitones
        if (span <= 0) return 0.5f
        return ((topMidi - midi) / span).coerceIn(0f, 1f)
    }

    /** [position] 位置对应的浮点音高(连续,用来做简单演奏的取整)。 */
    fun midiAtFloat(position: Float): Float = topMidi - position.coerceIn(0f, 1f) * spanSemitones

    /** [position] 位置对应的音高(向下取整,用来画参考线)。 */
    fun midiAt(position: Float): Int = midiAtFloat(position).toInt()

    companion object {
        /** 带子最少铺一个八度。 */
        const val MIN_SPAN_SEMITONES = 12
    }
}
