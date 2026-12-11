package com.example.theremin.audio

import kotlin.math.abs

/**
 * 音高标尺:把音阶上的标准音换算成"手离音高天线多远"。
 *
 * 特雷门琴的音高只由右手到音高天线的距离决定(见 [ThereminCircuit]),
 * 所以每个标准音在"天线最近点 → 手"这根测距连线上都有一个确定的位置。
 * 演奏时把这些位置画成刻度、每一格就是一个音,手停在哪一格就发哪个音。
 *
 * 纯 Kotlin:刻度的位置由 [ThereminCircuit.distanceForBeatHz] 反解,可以在 JVM 上直接测。
 */
object PitchRuler {
    /**
     * 一根刻度:[distanceM] 米处(手离音高天线)刚好是这个音。
     * [octaveMark] 表示它是 C,即每个八度的第一格,画得长一点好数八度。
     */
    data class Mark(
        val midi: Int,
        val distanceM: Float,
        val octaveMark: Boolean,
    )

    /**
     * 最多画多少格。音域上限是 A1 – C7(#33 – #96,共 64 个半音),
     * 已经能把每个半音都画出来,再密也没有地方放了。
     */
    const val MAX_MARKS = 64

    /** 一个八度里的音级数(C…B)。标尺给每个音级一种颜色,方便一眼认出是哪个音。 */
    const val PITCH_CLASS_COUNT = 12

    /**
     * 每个音级最多几根刻度。音域最多 64 个半音、而且是连续的一段,
     * 同一音级在 64 个连续半音里最多出现 6 次,所以每个音级的实体池按 6 个准备就够。
     */
    const val MARKS_PER_PITCH_CLASS = 6

    /**
     * 相邻两格至少隔这么远(米)。音域越宽,靠近天线那一头越挤;
     * 挤到 4 毫米以内时只保留 C(八度),其余半音去掉,免得糊成一片。
     */
    const val MIN_GAP_M = 0.004f

    /**
     * 当前音域和线性度下,音域内每个标准音的刻度,按离天线的距离**由近到远**排好
     * (也就是由高音到低音,第一个是最高音)。落在感应范围外的音不会出现。
     */
    fun marks(circuit: ThereminCircuit, lowMidi: Int, highMidi: Int): List<Mark> {
        val near = circuit.pitchNearM.toFloat()
        val far = circuit.pitchFarM.toFloat()
        val candidates = ArrayList<Mark>(MAX_MARKS)
        for (midi in lowMidi.coerceAtLeast(0)..highMidi.coerceAtMost(127)) {
            val distance = circuit.distanceForBeatHz(NoteNames.hzFromMidi(midi)).toFloat()
            if (distance < near || distance > far) continue
            candidates += Mark(midi, distance, isOctaveMark(midi))
        }
        if (candidates.isEmpty()) return emptyList()

        // 先把 C 全部留下(它们最稀疏、也最有用),再按由近到远补上其余标准音;
        // 离已经保留的刻度不到 MIN_GAP_M 的就不画了。
        val kept = ArrayList<Mark>(candidates.size)
        candidates.filterTo(kept) { it.octaveMark }
        for (mark in candidates) {
            if (mark.octaveMark) continue
            if (kept.any { abs(it.distanceM - mark.distanceM) < MIN_GAP_M }) continue
            kept += mark
        }
        kept.sortBy { it.distanceM }
        return if (kept.size > MAX_MARKS) kept.take(MAX_MARKS) else kept
    }

    /** 这个音是八度里的第几级:0 = C,1 = C#,……,11 = B。同一个音级跨八度同色。 */
    fun pitchClass(midi: Int): Int = ((midi % PITCH_CLASS_COUNT) + PITCH_CLASS_COUNT) % PITCH_CLASS_COUNT

    /** 这个音是不是 C(每个八度的第一格)。 */
    fun isOctaveMark(midi: Int): Boolean = pitchClass(midi) == 0
}
