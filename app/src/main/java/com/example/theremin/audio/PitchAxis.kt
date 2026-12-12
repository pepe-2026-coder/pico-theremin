package com.example.theremin.audio

/**
 * 音高轨迹竖轴上的音名刻度。
 *
 * 只标自然音(白键 C D E F G A B):默认音域 C2–C6 跨 4 个八度、48 个半音,
 * 每个半音都标一行会挤成一团;而按音名找音时用的恰好就是这 7 个自然音。
 * 每个八度的 C 仍然单独强调(线和标签更亮、更长),方便数八度。
 *
 * 音域拉得很宽(比如 A1–C7)时每行放不下,就退化成只标 C —— 和音高标尺"太密只留 C"是同一个套路。
 * 纯 Kotlin:行高阈值和刻度生成都可以在 JVM 上直接测。
 */
object PitchAxis {
    /** 一排音名至少要有这么高(dp)才画得开;再挤就退化成只标 C(八度)。 */
    const val MIN_LABEL_ROW_DP = 10.5f

    /** 音高轨迹竖轴上的一个音名刻度。 */
    data class Tick(
        val midi: Int,
        /** 是不是 C:每个八度的第一格,线和标签都要更亮、更长。 */
        val octaveMark: Boolean,
    )

    /** 一个八度 12 个音级里哪几个是自然音:C(0)、D(2)、E(4)、F(5)、G(7)、A(9)、B(11)。 */
    private val NATURAL_PITCH_CLASSES = booleanArrayOf(
        true, false, true, false, true, true, false, true, false, true, false, true,
    )

    /** 这个音是八度里的第几级:0 = C,1 = C♯,……,11 = B。 */
    fun pitchClass(midi: Int): Int {
        val count = PitchRuler.PITCH_CLASS_COUNT
        return ((midi % count) + count) % count
    }

    /** 这个音是不是自然音(白键):C D E F G A B。 */
    fun isNatural(midi: Int): Boolean = NATURAL_PITCH_CLASSES[pitchClass(midi)]

    /** 音域内所有自然音的音名刻度,由低到高(包含两端落在音域里的自然音)。 */
    fun naturalTicks(lowMidi: Int, highMidi: Int): List<Tick> {
        if (highMidi < lowMidi) return emptyList()
        val low = lowMidi.coerceAtLeast(0)
        val high = highMidi.coerceAtMost(127)
        val ticks = ArrayList<Tick>((high - low) / 12 * 7 + 8)
        for (midi in low..high) {
            if (!isNatural(midi)) continue
            ticks += Tick(midi, octaveMark = pitchClass(midi) == 0)
        }
        return ticks
    }

    /**
     * 按当前轨迹区高度抽稀:行高够就每个自然音标一条,不够只留 C(八度)。
     * [rowHeightDp] 由调用方按"轨迹像素高 ÷ 自然音个数"换算成 dp 传进来。
     */
    fun ticks(lowMidi: Int, highMidi: Int, rowHeightDp: Float): List<Tick> {
        val naturals = naturalTicks(lowMidi, highMidi)
        if (naturals.size <= 1 || rowHeightDp >= MIN_LABEL_ROW_DP) return naturals
        return naturals.filter { it.octaveMark }
    }
}
