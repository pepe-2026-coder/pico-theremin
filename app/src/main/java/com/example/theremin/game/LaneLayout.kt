package com.example.theremin.game

/**
 * 音高在跑道横轴上的换算。
 *
 * 跑道是琴身平面的延伸:音高天线在琴的右侧,右手一般在音高天线的**左边**活动,
 * 所以跑道横轴 = 右手到音高天线的左右位置:**左边低音、右边高音**(和钢琴一样,
 * 手越往右离天线越近、音越高)。
 *
 * 0 = 跑道最左(最低音),1 = 最右(最高音)。真实演奏模式下这个位置由
 * "手到天线的距离"反解(见 [RunwayMapper]);简单演奏模式下右手横移到哪一格就发哪个音。
 *
 * 带子至少铺 [MIN_SPAN_SEMITONES] 个半音(一个八度),免得一首只有一个音的曲子把整条带子撑满;
 * 曲子跨得比这宽时按曲子铺满。多出来的半音平均分到两端:
 * 音域正中间的音永远画在带子正中间。
 */
class LaneLayout(lowMidi: Int, highMidi: Int) {
    /** 带子右端(最高音)的音高。 */
    val topMidi: Int

    /** 带子左端(最低音)的音高。 */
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

    /** 音高在带子上的横向位置:0 = 最左(最低音),1 = 最右(最高音)。超出音域的音被夹到两端。 */
    fun positionOf(midi: Int): Float = positionOfFloat(midi.toFloat())

    /** 浮点音高的横向位置:用来画"手现在在哪"的光标,不必四舍五入到半音。 */
    fun positionOfFloat(midi: Float): Float {
        val span = spanSemitones
        if (span <= 0) return 0.5f
        return ((midi - bottomMidi) / span).coerceIn(0f, 1f)
    }

    /** [position] 位置对应的浮点音高(连续,用来做简单演奏的取整)。 */
    fun midiAtFloat(position: Float): Float =
        bottomMidi + position.coerceIn(0f, 1f) * spanSemitones

    /** [position] 位置对应的音高(向下取整,用来画参考线)。 */
    fun midiAt(position: Float): Int = midiAtFloat(position).toInt()

    companion object {
        /** 带子最少铺一个八度。 */
        const val MIN_SPAN_SEMITONES = 12
    }
}
