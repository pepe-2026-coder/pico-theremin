package com.example.theremin.audio

import kotlin.math.abs

/**
 * 一首曲子:只记谱,不记录"怎么演奏"。
 *
 * 音符用 MIDI 音符号(12 平均律)和拍数记录,时间从曲子的第一拍开始算。
 * 曲子不绑定音色和音域:同一首曲子可以换任何音色、任何音域来弹,
 * 放不下时用 [transposition] 整体移调。
 *
 * 滑音、音头、收音这些演奏细节不在这里,由 [SongPhrasing] 按规则生成;
 * 真正录下来的左手动态属于一次具体的演奏(Take),不属于乐谱。
 *
 * 纯 Kotlin,不依赖 Android:解析、演示、单元测试共用这一份。
 */
class Song(
    val id: String,
    val title: String,
    val composer: String? = null,
    val license: String? = null,
    val bpm: Double,
    val beatsPerBar: Int = DEFAULT_BEATS_PER_BAR,
    val notes: List<Note>,
    /** 曲库里的显示顺序,小的在前。 */
    val order: Int = Int.MAX_VALUE,
) {
    /**
     * 一个音:从第 [startBeat] 拍开始,持续 [beats] 拍,音高是 [midi]。
     * [velocity] 是这个音的力度(0..1,MIDI 的力度直接搬过来),用来缩放它的音量。
     */
    data class Note(
        val startBeat: Float,
        val midi: Int,
        val beats: Float,
        val velocity: Float = 1f,
    )

    init {
        require(id.isNotBlank()) { "曲子 id 不能为空" }
        require(bpm > 0.0) { "$id: bpm 必须是正数,当前是 $bpm" }
        require(beatsPerBar > 0) { "$id: 每小节拍数必须是正数,当前是 $beatsPerBar" }
        require(notes.isNotEmpty()) { "$id: 曲子里没有音符" }
        var previousEnd = 0f
        for ((i, note) in notes.withIndex()) {
            require(note.startBeat >= 0f) { "$id: 第 $i 个音从 ${note.startBeat} 拍开始,不能是负数" }
            require(note.beats > 0f) { "$id: 第 $i 个音的时值是 ${note.beats} 拍,必须是正数" }
            require(note.startBeat >= previousEnd - OVERLAP_EPSILON) {
                "$id: 第 $i 个音从 ${note.startBeat} 拍开始,和上一个音的结尾($previousEnd 拍)重叠了"
            }
            require(note.midi in 0..127) { "$id: 第 $i 个音的音高 ${note.midi} 超出 MIDI 范围" }
            require(note.velocity in 0f..1f) { "$id: 第 $i 个音的力度 ${note.velocity} 不在 0..1 之间" }
            previousEnd = note.startBeat + note.beats
        }
    }

    /** 一拍多少秒。 */
    val beatSeconds: Float = (60.0 / bpm).toFloat()

    private val starts = FloatArray(notes.size) { notes[it].startBeat * beatSeconds }
    private val durations = FloatArray(notes.size) { notes[it].beats * beatSeconds }
    private val ends = FloatArray(notes.size) { starts[it] + durations[it] }

    /** 全曲多少拍(最后一个音的结尾)。 */
    val totalBeats: Float = notes.last().startBeat + notes.last().beats

    /** 全曲多少秒(循环一次的长度)。 */
    val totalSeconds: Float = ends.last()

    /** 全曲最低 / 最高的音(MIDI 音符号)。 */
    val lowMidi: Int = notes.minOf { it.midi }
    val highMidi: Int = notes.maxOf { it.midi }

    /** 第 [index] 个音开始的时间(秒)。 */
    fun startSeconds(index: Int): Float = starts[index.mod(notes.size)]

    /** 第 [index] 个音的时值(秒)。 */
    fun durationSeconds(index: Int): Float = durations[index.mod(notes.size)]

    /** 第 [index] 个音结束的时间(秒)。 */
    fun endSeconds(index: Int): Float = ends[index.mod(notes.size)]

    /** 把任意时间折回 [0, totalSeconds)。 */
    fun wrap(seconds: Float): Float {
        val wrapped = seconds.mod(totalSeconds)
        return if (wrapped == totalSeconds) 0f else wrapped
    }

    /**
     * 第 [seconds] 秒时"正在响"的音的下标:开始时间不晚于这个时刻的最后一个音。
     * 落在休止里时返回上一个音(它的时值已经结束,用 [endSeconds] 就能判断出来);
     * 落在曲子开头的休止里时返回最后一个音,这样循环处的处理是连贯的。
     */
    fun indexAt(seconds: Float): Int {
        val t = wrap(seconds)
        if (t < starts[0]) return notes.size - 1
        var low = 0
        var high = notes.size - 1
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (starts[mid] <= t) low = mid else high = mid - 1
        }
        return low
    }

    /** 第 [seconds] 秒是否落在某个音的时值之内(休止处是 false)。 */
    fun soundingAt(seconds: Float): Boolean {
        val i = indexAt(seconds)
        return wrap(seconds) < ends[i]
    }

    /**
     * 选一个平移量(半音数),让整首曲子落进音域 [[lowMidi], [highMidi]],并尽量居中。
     * 优先按八度平移(保持原调);原调放不下时,退而求其次移到别的调。
     * 音域比曲子还窄时返回 null。
     */
    fun transposition(lowMidi: Int, highMidi: Int): Int? {
        var best: Int? = null
        var bestScore = Int.MAX_VALUE
        for (shift in -48..48) {
            if (this.lowMidi + shift < lowMidi || this.highMidi + shift > highMidi) continue
            // 离音域中心越近越好;不是整八度的平移要付出代价,只在必要时才用
            val score = abs((this.lowMidi + this.highMidi) / 2 + shift - (lowMidi + highMidi) / 2) +
                if (shift % 12 != 0) NON_OCTAVE_PENALTY else 0
            if (score < bestScore) {
                bestScore = score
                best = shift
            }
        }
        return best
    }

    /**
     * 演示时优先用乐器录音覆盖的音域:把 [[lowMidi], [highMidi]] 收窄到 [naturalLow]..[naturalHigh] 之内,
     * 免得整首曲子被转调得不自然。收窄后放不下整首曲子时保持原样。
     */
    fun preferRange(lowMidi: Int, highMidi: Int, naturalLow: Int, naturalHigh: Int): Pair<Int, Int> {
        val low = maxOf(lowMidi, naturalLow)
        val high = minOf(highMidi, naturalHigh)
        return if (high - low >= this.highMidi - this.lowMidi) low to high else lowMidi to highMidi
    }

    override fun toString(): String = "$id($title, ${notes.size} 个音, $totalBeats 拍)"

    companion object {
        const val DEFAULT_BEATS_PER_BAR = 4

        /** 非整八度平移的额外代价(半音),用来优先保持原调。 */
        private const val NON_OCTAVE_PENALTY = 100

        /** 判定"两个音是否重叠"时容忍的浮点误差(拍)。 */
        private const val OVERLAP_EPSILON = 1e-3f
    }
}
