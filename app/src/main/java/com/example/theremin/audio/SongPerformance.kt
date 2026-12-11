package com.example.theremin.audio

/**
 * 一首曲子的"演奏方案":把乐谱和当前音域,变成两只手到两根天线的距离。
 *
 *  - 右手(音高):每个音对应一个到音高天线的距离,音与音之间平滑移动,所以是滑音;
 *  - 左手(音量):由 [SongPhrasing] 生成的目标增益,反解成到音量环的距离。
 *
 * 曲子按当前音域整体移调;音域比曲子还窄时放不下,[noteDistances] 为空,
 * 右手停在感应范围之外,演示静音。
 *
 * 纯 Kotlin,不依赖 Android:虚拟手和单元测试共用这一份。
 */
class SongPerformance(val circuit: ThereminCircuit) {
    /** 当前在演的曲子。 */
    var song: Song? = null
        private set

    /** 整首曲子的移调量(半音);音域放不下时是 null。 */
    var shift: Int? = null
        private set

    /** 每个音对应的手到音高天线的距离(米),与 [Song.notes] 一一对应;放不下整首曲子时为空。 */
    var noteDistances: FloatArray = FloatArray(0)
        private set

    private var lowMidi = Int.MIN_VALUE
    private var highMidi = Int.MIN_VALUE
    private var softeningM = Double.NaN

    /** 这首曲子当前能不能演(音域放得下)。 */
    val playable: Boolean get() = noteDistances.isNotEmpty()

    /**
     * 曲子、音域或线性度变了才重算每个音对应的距离。
     * 音域放不下整首曲子时 [noteDistances] 为空,演示不出声。
     */
    fun update(song: Song, lowMidi: Int, highMidi: Int) {
        if (song === this.song && lowMidi == this.lowMidi && highMidi == this.highMidi &&
            circuit.softeningM == softeningM
        ) {
            return
        }
        this.song = song
        this.lowMidi = lowMidi
        this.highMidi = highMidi
        softeningM = circuit.softeningM
        val shift = song.transposition(lowMidi, highMidi)
        this.shift = shift
        noteDistances = if (shift == null) {
            FloatArray(0)
        } else {
            FloatArray(song.notes.size) { i ->
                circuit.distanceForBeatHz(NoteNames.hzFromMidi(song.notes[i].midi + shift)).toFloat()
            }
        }
    }

    /** 第 [index] 个音实际演奏的音高(原谱 + 移调);放不下时是 null。 */
    fun midiAt(index: Int): Int? {
        val song = song ?: return null
        val shift = shift ?: return null
        return song.notes[index.mod(song.notes.size)].midi + shift
    }

    /** 第 [time] 秒时,右手到音高天线的距离(米)。曲子在当前音域放不下时,手停在感应范围之外(静音)。 */
    fun pitchDistanceAt(time: Float): Float {
        val song = song ?: return outOfRange()
        if (noteDistances.isEmpty()) return outOfRange()
        return SongPhrasing.distanceAt(song, time, noteDistances)
    }

    /** 第 [time] 秒时左手的目标增益(0..1)。 */
    fun volumeAt(time: Float): Float {
        val song = song ?: return 0f
        return SongPhrasing.volumeAt(song, time)
    }

    /** 第 [time] 秒时,左手到音量环的距离(米):手在环的正上方,这个距离就是手抬起的高度。 */
    fun volumeDistanceAt(time: Float): Float {
        val song = song ?: return circuit.volumeNearM.toFloat()
        return circuit.distanceForVolumeGain(SongPhrasing.volumeAt(song, time).toDouble()).toFloat()
    }

    private fun outOfRange(): Float = (circuit.pitchFarM + OUT_OF_RANGE_M).toFloat()

    private companion object {
        /** 曲子在当前音域放不下时,右手停在超出感应范围多远的地方(米)。 */
        const val OUT_OF_RANGE_M = 0.25f
    }
}
