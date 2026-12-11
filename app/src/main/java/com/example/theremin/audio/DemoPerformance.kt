package com.example.theremin.audio

/**
 * 虚拟手演示的"演奏方案":把 [DemoMelody] 里当前音色那首曲子的旋律和音量包络,
 * 变成两只手到两根天线的距离。
 *
 *  - 右手(音高):每个音对应一个到音高天线的距离,音符之间平滑移动,所以是滑音;
 *  - 左手(音量):目标音量反解成到音量环的距离,每个音开头快速抬起(音头),随后回落。
 *
 * 纯 Kotlin,不依赖 Android:虚拟手和单元测试共用这一份。
 */
class DemoPerformance(val circuit: ThereminCircuit) {
    /** 每个音对应的手到音高天线的距离(米),与 [DemoMelody.notes] 一一对应;放不下整首曲子时为空。 */
    var noteDistances: FloatArray = FloatArray(0)
        private set

    private var timbre: Timbre? = null
    private var lowMidi = Int.MIN_VALUE
    private var highMidi = Int.MIN_VALUE
    private var softeningM = Double.NaN

    /**
     * 音色、音域或线性度变了才重算每个音对应的距离。
     * 音域放不下整首曲子时 [noteDistances] 为空,演示不出声。
     */
    fun update(timbre: Timbre, lowMidi: Int, highMidi: Int) {
        if (timbre == this.timbre && lowMidi == this.lowMidi && highMidi == this.highMidi &&
            circuit.softeningM == softeningM
        ) {
            return
        }
        this.timbre = timbre
        this.lowMidi = lowMidi
        this.highMidi = highMidi
        softeningM = circuit.softeningM
        val notes = DemoMelody.notes(timbre)
        val shift = DemoMelody.transposition(timbre, lowMidi, highMidi)
        noteDistances = if (shift == null) {
            FloatArray(0)
        } else {
            FloatArray(notes.size) { i ->
                circuit.distanceForBeatHz(NoteNames.hzFromMidi(notes[i] + shift)).toFloat()
            }
        }
    }

    /** 第 [time] 秒时,右手到音高天线的距离(米)。曲子在当前音域放不下时,手停在感应范围之外(静音)。 */
    fun pitchDistanceAt(time: Float): Float {
        val timbre = timbre ?: return outOfRange()
        return if (noteDistances.isEmpty()) outOfRange() else DemoMelody.distanceAt(timbre, time, noteDistances)
    }

    /** 第 [time] 秒时,左手到音量环的距离(米):手在环的正上方,这个距离就是手抬起的高度。 */
    fun volumeDistanceAt(time: Float): Float {
        val timbre = timbre ?: return circuit.volumeNearM.toFloat()
        return circuit.distanceForVolumeGain(DemoMelody.volumeAt(timbre, time).toDouble()).toFloat()
    }

    private fun outOfRange(): Float = (circuit.pitchFarM + OUT_OF_RANGE_M).toFloat()

    private companion object {
        /** 曲子在当前音域放不下时,右手停在超出感应范围多远的地方(米)。 */
        const val OUT_OF_RANGE_M = 0.25
    }
}
